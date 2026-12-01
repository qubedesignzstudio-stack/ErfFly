package com.example.survey

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.util.LruCache
import androidx.core.content.FileProvider
import com.example.data.ErfPin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.tan

enum class AerialLayerMode(val label: String) {
    SATELLITE("Satellite Aerial"),
    BLUEPRINT("Blueprint CAD"),
    SURVEY_SHEET("Survey Sheet"),
}

data class TileCoord(val z: Int, val x: Int, val y: Int)

object WebMercator {
    const val TILE_SIZE = 256.0
    const val MAX_TILE_ZOOM = 18

    fun latLonToWorldPixel(lat: Double, lon: Double, zoom: Double): Pair<Double, Double> {
        val clampedLat = lat.coerceIn(-85.0511, 85.0511)
        val scale = TILE_SIZE * 2.0.pow(zoom)
        val x = ((lon + 180.0) / 360.0) * scale
        val sinLat = sin(Math.toRadians(clampedLat))
        val y = (0.5 - ln((1.0 + sinLat) / (1.0 - sinLat)) / (4.0 * PI)) * scale
        return x to y
    }

    fun worldPixelToLatLon(worldX: Double, worldY: Double, zoom: Double): Pair<Double, Double> {
        val scale = TILE_SIZE * 2.0.pow(zoom)
        val lon = (worldX / scale) * 360.0 - 180.0
        val n = PI - (2.0 * PI * worldY) / scale
        val lat = Math.toDegrees(kotlin.math.atan(sinh(n)))
        return lat.coerceIn(-85.0511, 85.0511) to lon.coerceIn(-180.0, 180.0)
    }

    fun metersPerPixel(lat: Double, zoom: Double): Double {
        val earthCircumference = 40075016.686
        return (earthCircumference * cos(Math.toRadians(lat))) / (TILE_SIZE * 2.0.pow(zoom))
    }

    fun visibleTiles(
        centerLat: Double,
        centerLon: Double,
        zoom: Double,
        viewWidthPx: Int,
        viewHeightPx: Int,
    ): Pair<Int, List<TileCoord>> {
        val tileZoom = floor(zoom).toInt().coerceIn(2, MAX_TILE_ZOOM)
        val (centerWx, centerWy) = latLonToWorldPixel(centerLat, centerLon, zoom)
        val zoomDiffScale = 2.0.pow(zoom - tileZoom)
        val tileScreenSize = TILE_SIZE * zoomDiffScale

        val leftWorld = centerWx - viewWidthPx * 0.5
        val rightWorld = centerWx + viewWidthPx * 0.5
        val topWorld = centerWy - viewHeightPx * 0.5
        val bottomWorld = centerWy + viewHeightPx * 0.5

        val minTx = floor(leftWorld / tileScreenSize).toInt()
        val maxTx = floor(rightWorld / tileScreenSize).toInt()
        val minTy = floor(topWorld / tileScreenSize).toInt()
        val maxTy = floor(bottomWorld / tileScreenSize).toInt()

        val maxTileIndex = (1 shl tileZoom)
        val list = mutableListOf<TileCoord>()
        for (ty in minTy..maxTy) {
            if (ty < 0 || ty >= maxTileIndex) continue
            for (tx in minTx..maxTx) {
                val wrappedX = ((tx % maxTileIndex) + maxTileIndex) % maxTileIndex
                list.add(TileCoord(tileZoom, wrappedX, ty))
            }
        }
        return tileZoom to list
    }
}

class AerialTileManager {
    private val client = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    private val memoryCache = object : LruCache<String, Bitmap>(96) {}

    fun getCachedTile(coord: TileCoord): Bitmap? =
        memoryCache.get(keyFor(coord))

    suspend fun fetchMissingTiles(coords: List<TileCoord>): Int = coroutineScope {
        val missing = coords.distinct().filter { memoryCache.get(keyFor(it)) == null }.take(24)
        if (missing.isEmpty()) return@coroutineScope 0

        val results = missing.map { coord ->
            async(Dispatchers.IO) {
                fetchSingleTile(coord)
            }
        }.awaitAll()

        results.count { it != null }
    }

    private fun fetchSingleTile(coord: TileCoord): Bitmap? {
        val key = keyFor(coord)
        memoryCache.get(key)?.let { return it }

        val url =
            "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/${coord.z}/${coord.y}/${coord.x}"
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "ErfMapper/1.0 Android")
            .build()

        return try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val bytes = response.body?.bytes() ?: return null
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
                memoryCache.put(key, bmp)
                bmp
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun keyFor(coord: TileCoord): String = "${coord.z}/${coord.x}/${coord.y}"

    suspend fun renderAerialSheetBitmap(
        erfNumber: String,
        suburb: String,
        pins: List<ErfPin>,
        metrics: ErfMetrics,
        mode: AerialLayerMode,
        showLengths: Boolean,
        showBearings: Boolean,
        showAngles: Boolean,
    ): Bitmap {
        val width = 1600
        val height = 2000
        val mapRect = RectF(72f, 220f, width - 72f, 1520f)
        val mapW = mapRect.width()
        val mapH = mapRect.height()

        val (centerLat, centerLon, bestZoom) = ErfGeometry.fitCenterAndZoom(
            pins = pins,
            viewportWidthPx = mapW,
            viewportHeightPx = mapH,
            paddingRatio = 0.66f,
        )

        if (mode == AerialLayerMode.SATELLITE) {
            val (_, coords) = WebMercator.visibleTiles(
                centerLat = centerLat,
                centerLon = centerLon,
                zoom = bestZoom,
                viewWidthPx = mapW.toInt(),
                viewHeightPx = mapH.toInt(),
            )
            fetchMissingTiles(coords)
        }

        return withContext(Dispatchers.Default) {
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)

            val isDarkCanvas = mode != AerialLayerMode.SURVEY_SHEET
            val sheetBg = if (isDarkCanvas) Color.parseColor("#0A1413") else Color.parseColor("#F5F7F4")
            val cardBg = if (isDarkCanvas) Color.parseColor("#11201E") else Color.WHITE
            val primaryText = if (isDarkCanvas) Color.parseColor("#ECF4F2") else Color.parseColor("#111C1A")
            val mutedText = if (isDarkCanvas) Color.parseColor("#9FB5B0") else Color.parseColor("#4B5E5A")
            val accentTeal = if (isDarkCanvas) Color.parseColor("#2DD4BF") else Color.parseColor("#0F766E")
            val accentAmber = if (isDarkCanvas) Color.parseColor("#FBBF24") else Color.parseColor("#D97706")

            canvas.drawColor(sheetBg)

            // Header Block
            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = primaryText
                textSize = 54f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = mutedText
                textSize = 30f
            }
            val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = accentTeal
                textSize = 26f
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            }
            canvas.drawText("AERIAL ERF SURVEY PLAN", 72f, 92f, badgePaint)
            canvas.drawText(erfNumber.ifBlank { "ERF SURVEY" }, 72f, 152f, titlePaint)
            val dateStr = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
            val locText = if (suburb.isNotBlank()) "$suburb  •  $dateStr" else "Surveyed $dateStr"
            canvas.drawText(locText, 72f, 194f, subPaint)

            // Map viewport clip
            canvas.save()
            val clipPath = Path().apply {
                addRoundRect(mapRect, 28f, 28f, Path.Direction.CW)
            }
            canvas.clipPath(clipPath)

            val mapBgColor = when (mode) {
                AerialLayerMode.SATELLITE -> Color.parseColor("#10201D")
                AerialLayerMode.BLUEPRINT -> Color.parseColor("#0D1C2E")
                AerialLayerMode.SURVEY_SHEET -> Color.parseColor("#FAFBF8")
            }
            canvas.drawColor(mapBgColor)

            // Draw Satellite tiles if SATELLITE mode
            val (centerWx, centerWy) = WebMercator.latLonToWorldPixel(centerLat, centerLon, bestZoom)
            val mapCenterX = mapRect.centerX()
            val mapCenterY = mapRect.centerY()

            if (mode == AerialLayerMode.SATELLITE) {
                val tileZoom = floor(bestZoom).toInt().coerceIn(2, WebMercator.MAX_TILE_ZOOM)
                val zoomDiffScale = 2.0.pow(bestZoom - tileZoom)
                val tileScreenSize = (WebMercator.TILE_SIZE * zoomDiffScale).toFloat()
                val minTx = floor((centerWx - mapW * 0.5) / tileScreenSize).toInt()
                val maxTx = ceil((centerWx + mapW * 0.5) / tileScreenSize).toInt()
                val minTy = floor((centerWy - mapH * 0.5) / tileScreenSize).toInt()
                val maxTy = ceil((centerWy + mapH * 0.5) / tileScreenSize).toInt()
                val maxIndex = 1 shl tileZoom

                val tilePaint = Paint(Paint.FILTER_BITMAP_FLAG)
                for (ty in minTy..maxTy) {
                    if (ty < 0 || ty >= maxIndex) continue
                    for (tx in minTx..maxTx) {
                        val wrappedX = ((tx % maxIndex) + maxIndex) % maxIndex
                        val bmp = getCachedTile(TileCoord(tileZoom, wrappedX, ty)) ?: continue
                        val left = mapCenterX + (tx * tileScreenSize - centerWx).toFloat()
                        val top = mapCenterY + (ty * tileScreenSize - centerWy).toFloat()
                        val dst = RectF(left, top, left + tileScreenSize + 0.5f, top + tileScreenSize + 0.5f)
                        canvas.drawBitmap(bmp, null, dst, tilePaint)
                    }
                }
                // Subtle darkening wash for vector legibility
                canvas.drawColor(Color.argb(64, 8, 18, 16))
            } else {
                // Draw crisp cartographic survey grid
                val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = if (mode == AerialLayerMode.BLUEPRINT) Color.argb(48, 56, 189, 248) else Color.argb(28, 15, 118, 110)
                    strokeWidth = 1.5f
                }
                val step = 64f
                var gx = mapRect.left
                while (gx <= mapRect.right) {
                    canvas.drawLine(gx, mapRect.top, gx, mapRect.bottom, gridPaint)
                    gx += step
                }
                var gy = mapRect.top
                while (gy <= mapRect.bottom) {
                    canvas.drawLine(mapRect.left, gy, mapRect.right, gy, gridPaint)
                    gy += step
                }
            }

            // Convert pins to canvas pixels
            val screenPts = pins.map { pin ->
                val (wx, wy) = WebMercator.latLonToWorldPixel(pin.latitude, pin.longitude, bestZoom)
                val sx = mapCenterX + (wx - centerWx).toFloat()
                val sy = mapCenterY + (wy - centerWy).toFloat()
                sx to sy
            }

            if (screenPts.size >= 3) {
                val polyPath = Path().apply {
                    moveTo(screenPts[0].first, screenPts[0].second)
                    for (i in 1 until screenPts.size) {
                        lineTo(screenPts[i].first, screenPts[i].second)
                    }
                    close()
                }
                val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.FILL
                    color = if (mode == AerialLayerMode.SURVEY_SHEET) {
                        Color.argb(46, 15, 118, 110)
                    } else {
                        Color.argb(66, 45, 212, 191)
                    }
                }
                canvas.drawPath(polyPath, fillPaint)

                val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    color = accentTeal
                    strokeWidth = 6f
                    strokeJoin = Paint.Join.ROUND
                }
                canvas.drawPath(polyPath, strokePaint)
            }

            // Draw edge dimension callouts
            if (screenPts.size >= 2) {
                val labelBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(220, 12, 32, 29)
                }
                val labelTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE
                    textSize = 24f
                    typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                    textAlign = Paint.Align.CENTER
                }
                metrics.edges.forEach { edge ->
                    val a = screenPts[edge.fromIndex]
                    val b = screenPts[edge.toIndex]
                    val mx = (a.first + b.first) * 0.5f
                    val my = (a.second + b.second) * 0.5f
                    val text = buildString {
                        if (showLengths) append(ErfGeometry.formatDistance(edge.lengthMeters))
                        if (showLengths && showBearings) append(" • ")
                        if (showBearings) append("${edge.bearingDegrees.toInt()}° ${edge.cardinalBearing}")
                    }
                    if (text.isNotEmpty()) {
                        val bounds = Rect()
                        labelTextPaint.getTextBounds(text, 0, text.length, bounds)
                        val padH = 14f
                        val padV = 10f
                        val pill = RectF(
                            mx - bounds.width() * 0.5f - padH,
                            my - bounds.height() * 0.5f - padV,
                            mx + bounds.width() * 0.5f + padH,
                            my + bounds.height() * 0.5f + padV,
                        )
                        canvas.drawRoundRect(pill, 12f, 12f, labelBgPaint)
                        canvas.drawText(text, mx, my + bounds.height() * 0.35f, labelTextPaint)
                    }
                }
            }

            // Draw Corner Pins
            val pinOuter = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentAmber }
            val pinInner = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0C201D") }
            val pinText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 22f
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            }
            screenPts.forEachIndexed { idx, (sx, sy) ->
                canvas.drawCircle(sx, sy, 18f, pinOuter)
                canvas.drawCircle(sx, sy, 8f, pinInner)
                val label = pins[idx].label.ifBlank { "P${idx + 1}" }
                val angleSuffix = if (showAngles && idx < metrics.interiorAnglesDeg.size) {
                    " (${String.format(Locale.US, "%.0f°", metrics.interiorAnglesDeg[idx])})"
                } else ""
                canvas.drawText("$label$angleSuffix", sx + 22f, sy - 12f, pinText)
            }

            // Centroid Area Callout
            if (pins.size >= 3) {
                val (cwx, cwy) = WebMercator.latLonToWorldPixel(metrics.centroidLat, metrics.centroidLon, bestZoom)
                val cx = mapCenterX + (cwx - centerWx).toFloat()
                val cy = mapCenterY + (cwy - centerWy).toFloat()
                val areaTitle = ErfGeometry.formatAreaSqMeters(metrics.areaSqMeters)
                val areaSub = ErfGeometry.formatHectares(metrics.areaHectares)
                val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(230, 12, 32, 29) }
                val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 3f
                    color = accentTeal
                }
                val bigPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE
                    textSize = 36f
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                    textAlign = Paint.Align.CENTER
                }
                val smallPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = accentTeal
                    textSize = 24f
                    typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                    textAlign = Paint.Align.CENTER
                }
                val rect = RectF(cx - 170f, cy - 52f, cx + 170f, cy + 52f)
                canvas.drawRoundRect(rect, 20f, 20f, boxPaint)
                canvas.drawRoundRect(rect, 20f, 20f, borderPaint)
                canvas.drawText(areaTitle, cx, cy - 2f, bigPaint)
                canvas.drawText(areaSub, cx, cy + 32f, smallPaint)
            }

            // North Arrow (top-right inside map)
            val nx = mapRect.right - 74f
            val ny = mapRect.top + 74f
            val compassBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(200, 12, 32, 29) }
            val compassText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = accentAmber
                textSize = 26f
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                strokeWidth = 4f
            }
            canvas.drawCircle(nx, ny, 40f, compassBg)
            canvas.drawLine(nx, ny + 22f, nx, ny - 22f, arrowPaint)
            canvas.drawLine(nx, ny - 22f, nx - 10f, ny - 8f, arrowPaint)
            canvas.drawLine(nx, ny - 22f, nx + 10f, ny - 8f, arrowPaint)
            canvas.drawText("N", nx, ny + 6f, compassText)

            // Scale Bar (bottom-left inside map)
            val mpp = WebMercator.metersPerPixel(centerLat, bestZoom)
            val rawScaleMeters = mpp * 220.0
            val niceScaleMeters = listOf(5.0, 10.0, 20.0, 25.0, 50.0, 100.0, 250.0, 500.0, 1000.0)
                .minByOrNull { kotlin.math.abs(it - rawScaleMeters) } ?: 20.0
            val barPx = (niceScaleMeters / mpp).toFloat().coerceIn(80f, 320f)
            val sbLeft = mapRect.left + 32f
            val sbBottom = mapRect.bottom - 34f
            val scaleBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(200, 12, 32, 29) }
            canvas.drawRoundRect(
                RectF(sbLeft - 14f, sbBottom - 44f, sbLeft + barPx + 14f, sbBottom + 16f),
                12f,
                12f,
                scaleBg,
            )
            val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                strokeWidth = 5f
            }
            canvas.drawLine(sbLeft, sbBottom, sbLeft + barPx, sbBottom, barPaint)
            canvas.drawLine(sbLeft, sbBottom - 10f, sbLeft, sbBottom + 4f, barPaint)
            canvas.drawLine(sbLeft + barPx, sbBottom - 10f, sbLeft + barPx, sbBottom + 4f, barPaint)
            val scaleLabel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 22f
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            }
            canvas.drawText("${niceScaleMeters.toInt()} m", sbLeft, sbBottom - 16f, scaleLabel)

            canvas.restore()

            // Outer map border
            val mapBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 3f
                color = accentTeal
            }
            canvas.drawRoundRect(mapRect, 28f, 28f, mapBorder)

            // Bottom Title-Block Summary Card
            val footerRect = RectF(72f, 1556f, width - 72f, 1936f)
            val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cardBg }
            canvas.drawRoundRect(footerRect, 28f, 28f, footerPaint)

            val metricLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = mutedText
                textSize = 24f
            }
            val metricValPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = primaryText
                textSize = 38f
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            }

            val col1X = 112f
            val col2X = 610f
            val col3X = 1110f
            canvas.drawText("TOTAL ERF AREA", col1X, 1618f, metricLabelPaint)
            canvas.drawText(ErfGeometry.formatAreaSqMeters(metrics.areaSqMeters), col1X, 1666f, metricValPaint)

            canvas.drawText("HECTARES / SQ FT", col2X, 1618f, metricLabelPaint)
            canvas.drawText(ErfGeometry.formatHectares(metrics.areaHectares), col2X, 1666f, metricValPaint)

            canvas.drawText("PERIMETER", col3X, 1618f, metricLabelPaint)
            canvas.drawText(ErfGeometry.formatDistance(metrics.perimeterMeters), col3X, 1666f, metricValPaint)

            val divPaint = Paint().apply {
                color = Color.argb(60, 159, 181, 176)
                strokeWidth = 2f
            }
            canvas.drawLine(112f, 1700f, width - 112f, 1700f, divPaint)

            val legPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = primaryText
                textSize = 24f
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
            }
            canvas.drawText(
                "CENTROID: ${ErfGeometry.formatCoord(metrics.centroidLat)}, ${ErfGeometry.formatCoord(metrics.centroidLon)}   •   SPAN: ${ErfGeometry.formatDistance(metrics.widthMeters)} × ${ErfGeometry.formatDistance(metrics.depthMeters)}   •   PINS: ${pins.size}",
                112f,
                1748f,
                legPaint,
            )

            // Print up to 4 boundary edge lines cleanly
            metrics.edges.take(4).forEachIndexed { idx, edge ->
                val yPos = 1796f + idx * 34f
                canvas.drawText(
                    "${edge.fromLabel} → ${edge.toLabel}:  ${ErfGeometry.formatDistance(edge.lengthMeters)}   (${edge.bearingDegrees.toInt()}° ${edge.cardinalBearing})",
                    112f,
                    yPos,
                    legPaint,
                )
            }
            if (metrics.edges.size > 4) {
                canvas.drawText(
                    "+ ${metrics.edges.size - 4} additional boundary legs mapped",
                    960f,
                    1898f,
                    metricLabelPaint,
                )
            }

            bitmap
        }
    }

    fun shareAerialBitmap(context: Context, bitmap: Bitmap, erfNumber: String) {
        val exportDir = File(context.cacheDir, "aerial_exports").apply { mkdirs() }
        val safeName = erfNumber.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").ifBlank { "erf_survey" }
        val outFile = File(exportDir, "${safeName}_aerial.png")
        FileOutputStream(outFile).use { stream ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
        }
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            outFile,
        )
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "$erfNumber Aerial Survey View")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(
            Intent.createChooser(shareIntent, "Share Aerial ERF View")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
