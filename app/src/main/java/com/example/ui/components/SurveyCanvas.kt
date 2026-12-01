package com.example.ui.components

import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.data.ErfPin
import com.example.survey.AerialLayerMode
import com.example.survey.AerialTileManager
import com.example.survey.ErfGeometry
import com.example.survey.ErfMetrics
import com.example.survey.TileCoord
import com.example.survey.WebMercator
import com.example.ui.LiveGpsFix
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

@Composable
fun ErfMapCanvas(
    pins: List<ErfPin>,
    metrics: ErfMetrics,
    centerLat: Double,
    centerLon: Double,
    zoomLevel: Double,
    layerMode: AerialLayerMode,
    useSatelliteTiles: Boolean,
    tileManager: AerialTileManager,
    tileRevision: Int,
    onRequestMissingTiles: (List<TileCoord>) -> Unit,
    modifier: Modifier = Modifier,
    liveGpsFix: LiveGpsFix? = null,
    selectedPinIndex: Int? = null,
    showCrosshair: Boolean = false,
    showEdgeLengths: Boolean = true,
    showBearings: Boolean = false,
    showAngles: Boolean = false,
    showCoordinates: Boolean = false,
    showNorthAndScale: Boolean = true,
    showCentroidBadge: Boolean = true,
    isInteractive: Boolean = true,
    allowTapToPlacePin: Boolean = false,
    onViewportChanged: ((Double, Double, Double) -> Unit)? = null,
    onTapCoordinate: ((Double, Double) -> Unit)? = null,
    onSelectPin: ((Int?) -> Unit)? = null,
    onDragPin: ((Int, Double, Double) -> Unit)? = null,
) {
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }

    val latestCenterLat by rememberUpdatedState(centerLat)
    val latestCenterLon by rememberUpdatedState(centerLon)
    val latestZoom by rememberUpdatedState(zoomLevel)
    val latestPins by rememberUpdatedState(pins)
    val latestSelectedPin by rememberUpdatedState(selectedPinIndex)

    LaunchedEffect(
        centerLat,
        centerLon,
        zoomLevel,
        canvasSize,
        useSatelliteTiles,
        layerMode,
    ) {
        if (useSatelliteTiles && layerMode == AerialLayerMode.SATELLITE &&
            canvasSize.width > 0 && canvasSize.height > 0
        ) {
            val (_, coords) = WebMercator.visibleTiles(
                centerLat = centerLat,
                centerLon = centerLon,
                zoom = zoomLevel,
                viewWidthPx = canvasSize.width,
                viewHeightPx = canvasSize.height,
            )
            onRequestMissingTiles(coords)
        }
    }

    val canvasBg = when (layerMode) {
        AerialLayerMode.SATELLITE -> Color(0xFF0E1D1A)
        AerialLayerMode.BLUEPRINT -> Color(0xFF0B192C)
        AerialLayerMode.SURVEY_SHEET -> Color(0xFFF6F7F2)
    }

    Box(
        modifier = modifier
            .background(canvasBg)
            .onSizeChanged { canvasSize = it },
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (isInteractive) {
                        Modifier.pointerInput(allowTapToPlacePin) {
                            awaitEachGesture {
                                val firstDown = awaitFirstDown(requireUnconsumed = false)
                                val downPos = firstDown.position
                                val downTime = System.currentTimeMillis()
                                val w = size.width.toFloat()
                                val h = size.height.toFloat()
                                val hitRadiusPx = 30.dp.toPx()

                                val (cwx, cwy) = WebMercator.latLonToWorldPixel(
                                    latestCenterLat,
                                    latestCenterLon,
                                    latestZoom,
                                )

                                // Check if user pressed on the currently selected pin to drag it
                                val draggedPinIdx = latestSelectedPin?.takeIf { it in latestPins.indices }?.let { idx ->
                                    val pin = latestPins[idx]
                                    val (pwx, pwy) = WebMercator.latLonToWorldPixel(
                                        pin.latitude,
                                        pin.longitude,
                                        latestZoom,
                                    )
                                    val sx = w * 0.5f + (pwx - cwx).toFloat()
                                    val sy = h * 0.5f + (pwy - cwy).toFloat()
                                    if (hypot(downPos.x - sx, downPos.y - sy) <= hitRadiusPx) idx else null
                                }

                                var totalMove = 0f
                                var isPinDragging = draggedPinIdx != null

                                while (true) {
                                    val event = awaitPointerEvent()
                                    val pressedCount = event.changes.count { it.pressed }
                                    if (pressedCount == 0) break

                                    if (pressedCount >= 2) {
                                        isPinDragging = false
                                    }

                                    if (isPinDragging && draggedPinIdx != null && pressedCount == 1) {
                                        val change = event.changes.first()
                                        if (change.positionChanged()) {
                                            val delta = change.position - downPos
                                            totalMove = hypot(delta.x, delta.y)
                                            if (totalMove > 6f) {
                                                val (curCwx, curCwy) = WebMercator.latLonToWorldPixel(
                                                    latestCenterLat,
                                                    latestCenterLon,
                                                    latestZoom,
                                                )
                                                val targetWx = curCwx + (change.position.x - w * 0.5)
                                                val targetWy = curCwy + (change.position.y - h * 0.5)
                                                val (newLat, newLon) = WebMercator.worldPixelToLatLon(
                                                    targetWx,
                                                    targetWy,
                                                    latestZoom,
                                                )
                                                onDragPin?.invoke(draggedPinIdx, newLat, newLon)
                                            }
                                            change.consume()
                                        }
                                    } else {
                                        val zoomDelta = event.calculateZoom()
                                        val pan = event.calculatePan()
                                        if (zoomDelta != 1f || pan != Offset.Zero) {
                                            totalMove += hypot(pan.x, pan.y)
                                            val newZoom = (latestZoom + ln(zoomDelta.toDouble()) / ln(2.0))
                                                .coerceIn(3.0, 21.0)
                                            val (curCwx, curCwy) = WebMercator.latLonToWorldPixel(
                                                latestCenterLat,
                                                latestCenterLon,
                                                latestZoom,
                                            )
                                            val scaleRatio = 2.0.pow(newZoom - latestZoom)
                                            val shiftedWx = (curCwx - pan.x) * scaleRatio
                                            val shiftedWy = (curCwy - pan.y) * scaleRatio
                                            val (newLat, newLon) = WebMercator.worldPixelToLatLon(
                                                shiftedWx,
                                                shiftedWy,
                                                newZoom,
                                            )
                                            onViewportChanged?.invoke(newLat, newLon, newZoom)
                                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                                        }
                                    }
                                }

                                // Single quick tap
                                val elapsed = System.currentTimeMillis() - downTime
                                if (totalMove < 14f && elapsed < 350L) {
                                    val (curCwx, curCwy) = WebMercator.latLonToWorldPixel(
                                        latestCenterLat,
                                        latestCenterLon,
                                        latestZoom,
                                    )
                                    val hitIdx = latestPins.indexOfFirst { pin ->
                                        val (pwx, pwy) = WebMercator.latLonToWorldPixel(
                                            pin.latitude,
                                            pin.longitude,
                                            latestZoom,
                                        )
                                        val sx = w * 0.5f + (pwx - curCwx).toFloat()
                                        val sy = h * 0.5f + (pwy - curCwy).toFloat()
                                        hypot(downPos.x - sx, downPos.y - sy) <= hitRadiusPx
                                    }

                                    if (hitIdx >= 0) {
                                        onSelectPin?.invoke(
                                            if (latestSelectedPin == hitIdx) null else hitIdx,
                                        )
                                    } else {
                                        onSelectPin?.invoke(null)
                                        if (allowTapToPlacePin) {
                                            val tapWx = curCwx + (downPos.x - w * 0.5)
                                            val tapWy = curCwy + (downPos.y - h * 0.5)
                                            val (tapLat, tapLon) = WebMercator.worldPixelToLatLon(
                                                tapWx,
                                                tapWy,
                                                latestZoom,
                                            )
                                            onTapCoordinate?.invoke(tapLat, tapLon)
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        Modifier
                    },
                ),
        ) {
            // Read tileRevision so Compose redraws immediately as tiles arrive
            @Suppress("UNUSED_VARIABLE")
            val rev = tileRevision

            val viewW = size.width
            val viewH = size.height
            val halfW = viewW * 0.5f
            val halfH = viewH * 0.5f
            val (centerWx, centerWy) = WebMercator.latLonToWorldPixel(centerLat, centerLon, zoomLevel)

            // 1. Satellite Tile Layer or Cartographic Survey Grid
            if (useSatelliteTiles && layerMode == AerialLayerMode.SATELLITE) {
                val tileZoom = floor(zoomLevel).toInt().coerceIn(2, WebMercator.MAX_TILE_ZOOM)
                val zoomDiffScale = 2.0.pow(zoomLevel - tileZoom)
                val tileScreenSize = (WebMercator.TILE_SIZE * zoomDiffScale)

                val minTx = floor((centerWx - halfW) / tileScreenSize).toInt()
                val maxTx = ceil((centerWx + halfW) / tileScreenSize).toInt()
                val minTy = floor((centerWy - halfH) / tileScreenSize).toInt()
                val maxTy = ceil((centerWy + halfH) / tileScreenSize).toInt()
                val maxIndex = 1 shl tileZoom

                var anyTileDrawn = false
                for (ty in minTy..maxTy) {
                    if (ty < 0 || ty >= maxIndex) continue
                    for (tx in minTx..maxTx) {
                        val wrappedX = ((tx % maxIndex) + maxIndex) % maxIndex
                        val bmp = tileManager.getCachedTile(TileCoord(tileZoom, wrappedX, ty))
                        if (bmp != null) {
                            anyTileDrawn = true
                            val left = (halfW + (tx * tileScreenSize - centerWx)).roundToInt()
                            val top = (halfH + (ty * tileScreenSize - centerWy)).roundToInt()
                            val right = (halfW + ((tx + 1) * tileScreenSize - centerWx)).roundToInt()
                            val bottom = (halfH + ((ty + 1) * tileScreenSize - centerWy)).roundToInt()
                            drawImage(
                                image = bmp.asImageBitmap(),
                                dstOffset = IntOffset(left, top),
                                dstSize = IntSize((right - left).coerceAtLeast(1), (bottom - top).coerceAtLeast(1)),
                            )
                        }
                    }
                }
                if (anyTileDrawn) {
                    drawRect(color = Color.Black.copy(alpha = 0.22f))
                } else {
                    drawCartographicGrid(viewW, viewH, isBlueprint = false, isLight = false)
                }
            } else {
                drawCartographicGrid(
                    viewW = viewW,
                    viewH = viewH,
                    isBlueprint = layerMode == AerialLayerMode.BLUEPRINT,
                    isLight = layerMode == AerialLayerMode.SURVEY_SHEET,
                )
            }

            // 2. Live GPS fix marker
            if (liveGpsFix != null) {
                val (gwx, gwy) = WebMercator.latLonToWorldPixel(
                    liveGpsFix.latitude,
                    liveGpsFix.longitude,
                    zoomLevel,
                )
                val gx = halfW + (gwx - centerWx).toFloat()
                val gy = halfH + (gwy - centerWy).toFloat()
                val mpp = WebMercator.metersPerPixel(liveGpsFix.latitude, zoomLevel)
                val accuracyPx = (liveGpsFix.accuracyMeters / mpp).toFloat().coerceIn(14f, 180f)
                drawCircle(
                    color = Color(0xFF38BDF8).copy(alpha = 0.18f),
                    radius = accuracyPx,
                    center = Offset(gx, gy),
                )
                drawCircle(
                    color = Color(0xFF38BDF8).copy(alpha = 0.65f),
                    radius = accuracyPx,
                    center = Offset(gx, gy),
                    style = Stroke(width = 1.5.dp.toPx()),
                )
                drawCircle(
                    color = Color.White,
                    radius = 8.dp.toPx(),
                    center = Offset(gx, gy),
                )
                drawCircle(
                    color = Color(0xFF0284C7),
                    radius = 5.5.dp.toPx(),
                    center = Offset(gx, gy),
                )
            }

            // 3. ERF Polygon Fill & Boundary Lines
            val screenPts = pins.map { pin ->
                val (pwx, pwy) = WebMercator.latLonToWorldPixel(pin.latitude, pin.longitude, zoomLevel)
                Offset(
                    x = halfW + (pwx - centerWx).toFloat(),
                    y = halfH + (pwy - centerWy).toFloat(),
                )
            }

            val lineColor = when {
                metrics.isSelfIntersecting -> Color(0xFFF87171)
                layerMode == AerialLayerMode.SURVEY_SHEET -> Color(0xFF0F766E)
                layerMode == AerialLayerMode.BLUEPRINT -> Color(0xFF38BDF8)
                else -> Color(0xFF2DD4BF)
            }

            if (screenPts.size >= 3) {
                val polyPath = Path().apply {
                    moveTo(screenPts[0].x, screenPts[0].y)
                    for (i in 1 until screenPts.size) {
                        lineTo(screenPts[i].x, screenPts[i].y)
                    }
                    close()
                }
                drawPath(
                    path = polyPath,
                    color = lineColor.copy(alpha = if (layerMode == AerialLayerMode.SURVEY_SHEET) 0.16f else 0.24f),
                )
                drawPath(
                    path = polyPath,
                    color = lineColor,
                    style = Stroke(
                        width = 3.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )
            } else if (screenPts.size == 2) {
                drawLine(
                    color = lineColor,
                    start = screenPts[0],
                    end = screenPts[1],
                    strokeWidth = 3.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(18f, 10f)),
                )
            }

            // 4. Edge Dimension Callouts
            if (screenPts.size >= 2 && (showEdgeLengths || showBearings)) {
                val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = android.graphics.Color.argb(215, 11, 25, 23)
                }
                val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = android.graphics.Color.WHITE
                    textSize = 11.dp.toPx()
                    typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                    textAlign = Paint.Align.CENTER
                }
                metrics.edges.forEach { edge ->
                    if (edge.fromIndex in screenPts.indices && edge.toIndex in screenPts.indices) {
                        val a = screenPts[edge.fromIndex]
                        val b = screenPts[edge.toIndex]
                        if (hypot(a.x - b.x, a.y - b.y) > 48f) {
                            val mx = (a.x + b.x) * 0.5f
                            val my = (a.y + b.y) * 0.5f
                            val label = buildString {
                                if (showEdgeLengths) append(ErfGeometry.formatDistance(edge.lengthMeters))
                                if (showEdgeLengths && showBearings) append(" • ")
                                if (showBearings) append("${edge.bearingDegrees.toInt()}°${edge.cardinalBearing}")
                            }
                            val bounds = Rect()
                            textPaint.getTextBounds(label, 0, label.length, bounds)
                            val padH = 8.dp.toPx()
                            val padV = 4.dp.toPx()
                            val rect = RectF(
                                mx - bounds.width() * 0.5f - padH,
                                my - bounds.height() * 0.5f - padV,
                                mx + bounds.width() * 0.5f + padH,
                                my + bounds.height() * 0.5f + padV,
                            )
                            drawContext.canvas.nativeCanvas.drawRoundRect(
                                rect,
                                8.dp.toPx(),
                                8.dp.toPx(),
                                pillPaint,
                            )
                            drawContext.canvas.nativeCanvas.drawText(
                                label,
                                mx,
                                my + bounds.height() * 0.38f,
                                textPaint,
                            )
                        }
                    }
                }
            }

            // 5. Centroid Area Badge
            if (showCentroidBadge && screenPts.size >= 3) {
                val (cwx, cwy) = WebMercator.latLonToWorldPixel(
                    metrics.centroidLat,
                    metrics.centroidLon,
                    zoomLevel,
                )
                val cx = halfW + (cwx - centerWx).toFloat()
                val cy = halfH + (cwy - centerWy).toFloat()
                val areaStr = ErfGeometry.formatAreaSqMeters(metrics.areaSqMeters)
                val haStr = ErfGeometry.formatHectares(metrics.areaHectares)

                val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = android.graphics.Color.argb(232, 12, 32, 29)
                }
                val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 1.8.dp.toPx()
                    color = android.graphics.Color.parseColor("#2DD4BF")
                }
                val bigPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = android.graphics.Color.WHITE
                    textSize = 15.dp.toPx()
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                    textAlign = Paint.Align.CENTER
                }
                val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = android.graphics.Color.parseColor("#2DD4BF")
                    textSize = 11.dp.toPx()
                    typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                    textAlign = Paint.Align.CENTER
                }
                val boxW = 128.dp.toPx()
                val boxH = 44.dp.toPx()
                val rect = RectF(cx - boxW * 0.5f, cy - boxH * 0.5f, cx + boxW * 0.5f, cy + boxH * 0.5f)
                drawContext.canvas.nativeCanvas.drawRoundRect(rect, 12.dp.toPx(), 12.dp.toPx(), bgPaint)
                drawContext.canvas.nativeCanvas.drawRoundRect(rect, 12.dp.toPx(), 12.dp.toPx(), strokePaint)
                drawContext.canvas.nativeCanvas.drawText(areaStr, cx, cy - 2.dp.toPx(), bigPaint)
                drawContext.canvas.nativeCanvas.drawText(haStr, cx, cy + 14.dp.toPx(), subPaint)
            }

            // 6. Corner Beacon Pins
            val pinLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (layerMode == AerialLayerMode.SURVEY_SHEET) {
                    android.graphics.Color.parseColor("#111C1A")
                } else {
                    android.graphics.Color.WHITE
                }
                textSize = 11.dp.toPx()
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            }
            val coordLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.parseColor("#FBBF24")
                textSize = 9.5.dp.toPx()
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
            }

            screenPts.forEachIndexed { idx, pt ->
                val isSelected = selectedPinIndex == idx
                val outerRadius = if (isSelected) 14.dp.toPx() else 10.dp.toPx()
                if (isSelected) {
                    drawCircle(
                        color = Color(0xFFFBBF24).copy(alpha = 0.35f),
                        radius = 22.dp.toPx(),
                        center = pt,
                    )
                }
                drawCircle(
                    color = if (isSelected) Color.White else Color(0xFFFBBF24),
                    radius = outerRadius,
                    center = pt,
                )
                drawCircle(
                    color = Color(0xFF0C201D),
                    radius = outerRadius * 0.45f,
                    center = pt,
                )

                val pin = pins[idx]
                val baseLabel = pin.label.ifBlank { "P${idx + 1}" }
                val angleSuffix = if (showAngles && idx < metrics.interiorAnglesDeg.size) {
                    " ${String.format(Locale.US, "%.0f°", metrics.interiorAnglesDeg[idx])}"
                } else ""
                drawContext.canvas.nativeCanvas.drawText(
                    "$baseLabel$angleSuffix",
                    pt.x + outerRadius + 4.dp.toPx(),
                    pt.y - 4.dp.toPx(),
                    pinLabelPaint,
                )
                if (showCoordinates) {
                    drawContext.canvas.nativeCanvas.drawText(
                        "${String.format(Locale.US, "%.5f", pin.latitude)}, ${String.format(Locale.US, "%.5f", pin.longitude)}",
                        pt.x + outerRadius + 4.dp.toPx(),
                        pt.y + 10.dp.toPx(),
                        coordLabelPaint,
                    )
                }
            }

            // 7. Center placement crosshair (when on interactive Map Pins screen)
            if (showCrosshair) {
                val crossLen = 12.dp.toPx()
                val crossColor = Color.White.copy(alpha = 0.7f)
                drawLine(crossColor, Offset(halfW - crossLen, halfH), Offset(halfW + crossLen, halfH), 1.5.dp.toPx())
                drawLine(crossColor, Offset(halfW, halfH - crossLen), Offset(halfW, halfH + crossLen), 1.5.dp.toPx())
                drawCircle(crossColor, radius = 4.dp.toPx(), center = Offset(halfW, halfH), style = Stroke(1.dp.toPx()))
            }

            // 8. North Compass & Scale Bar
            if (showNorthAndScale) {
                val mpp = WebMercator.metersPerPixel(centerLat, zoomLevel)
                val targetMeters = mpp * 100.dp.toPx()
                val niceMeters = listOf(5.0, 10.0, 20.0, 25.0, 50.0, 100.0, 250.0, 500.0, 1000.0)
                    .minByOrNull { kotlin.math.abs(it - targetMeters) } ?: 20.0
                val scalePx = (niceMeters / mpp).toFloat().coerceIn(36.dp.toPx(), 140.dp.toPx())

                val sbLeft = 14.dp.toPx()
                val sbY = viewH - 16.dp.toPx()
                val scaleBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = android.graphics.Color.argb(190, 12, 32, 29)
                }
                val scaleTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = android.graphics.Color.WHITE
                    textSize = 10.dp.toPx()
                    typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                }
                drawContext.canvas.nativeCanvas.drawRoundRect(
                    RectF(sbLeft - 6.dp.toPx(), sbY - 22.dp.toPx(), sbLeft + scalePx + 8.dp.toPx(), sbY + 6.dp.toPx()),
                    6.dp.toPx(),
                    6.dp.toPx(),
                    scaleBg,
                )
                drawLine(Color.White, Offset(sbLeft, sbY), Offset(sbLeft + scalePx, sbY), 2.dp.toPx())
                drawLine(Color.White, Offset(sbLeft, sbY - 5.dp.toPx()), Offset(sbLeft, sbY + 2.dp.toPx()), 2.dp.toPx())
                drawLine(Color.White, Offset(sbLeft + scalePx, sbY - 5.dp.toPx()), Offset(sbLeft + scalePx, sbY + 2.dp.toPx()), 2.dp.toPx())
                drawContext.canvas.nativeCanvas.drawText("${niceMeters.toInt()} m", sbLeft, sbY - 8.dp.toPx(), scaleTxt)

                // North indicator bottom-right
                val nx = viewW - 26.dp.toPx()
                val ny = viewH - 26.dp.toPx()
                drawCircle(Color(0xCC0C201D), radius = 16.dp.toPx(), center = Offset(nx, ny))
                drawLine(Color.White, Offset(nx, ny + 8.dp.toPx()), Offset(nx, ny - 8.dp.toPx()), 2.dp.toPx())
                drawLine(Color.White, Offset(nx, ny - 8.dp.toPx()), Offset(nx - 4.dp.toPx(), ny - 2.dp.toPx()), 2.dp.toPx())
                drawLine(Color.White, Offset(nx, ny - 8.dp.toPx()), Offset(nx + 4.dp.toPx(), ny - 2.dp.toPx()), 2.dp.toPx())
                val nTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = android.graphics.Color.parseColor("#FBBF24")
                    textSize = 9.dp.toPx()
                    typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                    textAlign = Paint.Align.CENTER
                }
                drawContext.canvas.nativeCanvas.drawText("N", nx, ny + 4.dp.toPx(), nTxt)
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawCartographicGrid(
    viewW: Float,
    viewH: Float,
    isBlueprint: Boolean,
    isLight: Boolean,
) {
    val lineColor = when {
        isBlueprint -> Color(0xFF38BDF8).copy(alpha = 0.16f)
        isLight -> Color(0xFF0F766E).copy(alpha = 0.12f)
        else -> Color(0xFF2DD4BF).copy(alpha = 0.13f)
    }
    val step = 32.dp.toPx()
    var x = 0f
    while (x <= viewW) {
        drawLine(lineColor, Offset(x, 0f), Offset(x, viewH), strokeWidth = 1f)
        x += step
    }
    var y = 0f
    while (y <= viewH) {
        drawLine(lineColor, Offset(0f, y), Offset(viewW, y), strokeWidth = 1f)
        y += step
    }
}

@Composable
fun MiniErfPolygonThumbnail(
    pins: List<ErfPin>,
    modifier: Modifier = Modifier,
    strokeColor: Color = Color(0xFF2DD4BF),
    pinColor: Color = Color(0xFFFBBF24),
) {
    Canvas(
        modifier = modifier.background(Color(0xFF0C201D)),
    ) {
        if (pins.isEmpty()) return@Canvas
        val minLat = pins.minOf { it.latitude }
        val maxLat = pins.maxOf { it.latitude }
        val minLon = pins.minOf { it.longitude }
        val maxLon = pins.maxOf { it.longitude }
        val spanLon = (maxLon - minLon).coerceAtLeast(1e-6)
        val spanLat = (maxLat - minLat).coerceAtLeast(1e-6)

        val pad = size.minDimension * 0.18f
        val availW = (size.width - 2f * pad).coerceAtLeast(1f)
        val availH = (size.height - 2f * pad).coerceAtLeast(1f)
        val scale = kotlin.math.min(availW / spanLon.toFloat(), availH / spanLat.toFloat())
        val offsetX = (size.width - spanLon.toFloat() * scale) * 0.5f
        val offsetY = (size.height - spanLat.toFloat() * scale) * 0.5f

        val pts = pins.map { pin ->
            Offset(
                x = offsetX + ((pin.longitude - minLon).toFloat() * scale),
                y = offsetY + ((maxLat - pin.latitude).toFloat() * scale),
            )
        }
        if (pts.size >= 3) {
            val path = Path().apply {
                moveTo(pts[0].x, pts[0].y)
                for (i in 1 until pts.size) lineTo(pts[i].x, pts[i].y)
                close()
            }
            drawPath(path, strokeColor.copy(alpha = 0.25f))
            drawPath(path, strokeColor, style = Stroke(width = 2.dp.toPx(), join = StrokeJoin.Round))
        }
        pts.forEach { pt ->
            drawCircle(pinColor, radius = 3.dp.toPx(), center = pt)
        }
    }
}
