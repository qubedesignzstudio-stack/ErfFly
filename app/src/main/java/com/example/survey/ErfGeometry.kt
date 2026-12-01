package com.example.survey

import com.example.data.ErfPin
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

data class Point2D(
    val xMeters: Double,
    val yMeters: Double,
)

data class EdgeSegment(
    val fromIndex: Int,
    val toIndex: Int,
    val fromLabel: String,
    val toLabel: String,
    val lengthMeters: Double,
    val bearingDegrees: Double,
    val cardinalBearing: String,
)

data class ErfMetrics(
    val areaSqMeters: Double = 0.0,
    val areaHectares: Double = 0.0,
    val areaAcres: Double = 0.0,
    val areaSqFeet: Double = 0.0,
    val perimeterMeters: Double = 0.0,
    val widthMeters: Double = 0.0,
    val depthMeters: Double = 0.0,
    val centroidLat: Double = 0.0,
    val centroidLon: Double = 0.0,
    val edges: List<EdgeSegment> = emptyList(),
    val interiorAnglesDeg: List<Double> = emptyList(),
    val localPointsMeters: List<Point2D> = emptyList(),
    val isSelfIntersecting: Boolean = false,
)

object ErfGeometry {
    private const val EARTH_RADIUS_METERS = 6371000.0
    private const val SQ_METERS_PER_HECTARE = 10000.0
    private const val SQ_METERS_PER_ACRE = 4046.8564224
    private const val SQ_FEET_PER_SQ_METER = 10.7639104167

    fun computeMetrics(pins: List<ErfPin>): ErfMetrics {
        if (pins.isEmpty()) return ErfMetrics()

        val centroidLat = pins.map { it.latitude }.average()
        val centroidLon = pins.map { it.longitude }.average()

        if (pins.size == 1) {
            return ErfMetrics(
                centroidLat = centroidLat,
                centroidLon = centroidLon,
                localPointsMeters = listOf(Point2D(0.0, 0.0)),
            )
        }

        val latRad = Math.toRadians(centroidLat)
        val metersPerDegLat =
            111132.92 - 559.82 * cos(2.0 * latRad) + 1.175 * cos(4.0 * latRad)
        val metersPerDegLon =
            111412.84 * cos(latRad) - 93.5 * cos(3.0 * latRad)

        val localPoints = pins.map { pin ->
            Point2D(
                xMeters = (pin.longitude - centroidLon) * metersPerDegLon,
                yMeters = (pin.latitude - centroidLat) * metersPerDegLat,
            )
        }

        val edgeCount = if (pins.size >= 3) pins.size else 1
        val edges = (0 until edgeCount).map { i ->
            val j = (i + 1) % pins.size
            val p1 = pins[i]
            val p2 = pins[j]
            val dist = haversineMeters(p1.latitude, p1.longitude, p2.latitude, p2.longitude)
            val bearing = bearingDegrees(p1.latitude, p1.longitude, p2.latitude, p2.longitude)
            EdgeSegment(
                fromIndex = i,
                toIndex = j,
                fromLabel = p1.label.ifBlank { "P${i + 1}" },
                toLabel = p2.label.ifBlank { "P${j + 1}" },
                lengthMeters = dist,
                bearingDegrees = bearing,
                cardinalBearing = toCardinal(bearing),
            )
        }

        val perimeter = edges.sumOf { it.lengthMeters }
        val minX = localPoints.minOf { it.xMeters }
        val maxX = localPoints.maxOf { it.xMeters }
        val minY = localPoints.minOf { it.yMeters }
        val maxY = localPoints.maxOf { it.yMeters }

        if (pins.size < 3) {
            return ErfMetrics(
                perimeterMeters = perimeter,
                widthMeters = maxX - minX,
                depthMeters = maxY - minY,
                centroidLat = centroidLat,
                centroidLon = centroidLon,
                edges = edges,
                localPointsMeters = localPoints,
            )
        }

        var signedArea2 = 0.0
        for (i in localPoints.indices) {
            val a = localPoints[i]
            val b = localPoints[(i + 1) % localPoints.size]
            signedArea2 += (a.xMeters * b.yMeters) - (b.xMeters * a.yMeters)
        }
        val areaSqM = abs(signedArea2) * 0.5
        val isCcw = signedArea2 >= 0.0

        val interiorAngles = localPoints.indices.map { i ->
            val prev = localPoints[(i - 1 + localPoints.size) % localPoints.size]
            val curr = localPoints[i]
            val next = localPoints[(i + 1) % localPoints.size]
            val v1x = prev.xMeters - curr.xMeters
            val v1y = prev.yMeters - curr.yMeters
            val v2x = next.xMeters - curr.xMeters
            val v2y = next.yMeters - curr.yMeters
            val len1 = hypotSafe(v1x, v1y)
            val len2 = hypotSafe(v2x, v2y)
            if (len1 < 1e-6 || len2 < 1e-6) {
                0.0
            } else {
                val dot = ((v1x * v2x + v1y * v2y) / (len1 * len2)).coerceIn(-1.0, 1.0)
                val angle = Math.toDegrees(acos(dot))
                val cross = v1x * v2y - v1y * v2x
                // Adjust for reflex interior corners depending on polygon winding
                val isReflex = if (isCcw) cross > 0 else cross < 0
                if (isReflex) 360.0 - angle else angle
            }
        }

        val selfIntersecting = checkSelfIntersection(localPoints)

        return ErfMetrics(
            areaSqMeters = areaSqM,
            areaHectares = areaSqM / SQ_METERS_PER_HECTARE,
            areaAcres = areaSqM / SQ_METERS_PER_ACRE,
            areaSqFeet = areaSqM * SQ_FEET_PER_SQ_METER,
            perimeterMeters = perimeter,
            widthMeters = maxX - minX,
            depthMeters = maxY - minY,
            centroidLat = centroidLat,
            centroidLon = centroidLon,
            edges = edges,
            interiorAnglesDeg = interiorAngles,
            localPointsMeters = localPoints,
            isSelfIntersecting = selfIntersecting,
        )
    }

    fun sortPinsCounterClockwise(pins: List<ErfPin>): List<ErfPin> {
        if (pins.size < 3) return pins
        val cLat = pins.map { it.latitude }.average()
        val cLon = pins.map { it.longitude }.average()
        return pins.sortedBy { pin ->
            atan2(pin.latitude - cLat, pin.longitude - cLon)
        }.mapIndexed { idx, pin ->
            pin.copy(orderIndex = idx.toLong())
        }
    }

    fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val rLat1 = Math.toRadians(lat1)
        val rLat2 = Math.toRadians(lat2)
        val a = sin(dLat / 2).pow(2) + cos(rLat1) * cos(rLat2) * sin(dLon / 2).pow(2)
        val c = 2.0 * atan2(sqrt(a), sqrt((1.0 - a).coerceAtLeast(0.0)))
        return EARTH_RADIUS_METERS * c
    }

    fun bearingDegrees(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val phi1 = Math.toRadians(lat1)
        val phi2 = Math.toRadians(lat2)
        val dLambda = Math.toRadians(lon2 - lon1)
        val y = sin(dLambda) * cos(phi2)
        val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLambda)
        val raw = Math.toDegrees(atan2(y, x))
        return (raw + 360.0) % 360.0
    }

    fun toCardinal(bearingDeg: Double): String {
        val dirs = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
        val idx = (((bearingDeg + 22.5) % 360.0) / 45.0).toInt().coerceIn(0, 7)
        return dirs[idx]
    }

    data class ViewportFit(
        val centerLat: Double,
        val centerLon: Double,
        val zoom: Double,
    )

    fun fitCenterAndZoom(
        pins: List<ErfPin>,
        viewportWidthPx: Float,
        viewportHeightPx: Float,
        paddingRatio: Float = 0.68f,
    ): ViewportFit {
        if (pins.isEmpty()) return ViewportFit(-26.1076, 28.0567, 18.0)
        if (pins.size == 1) return ViewportFit(pins.first().latitude, pins.first().longitude, 18.5)

        val minLat = pins.minOf { it.latitude }
        val maxLat = pins.maxOf { it.latitude }
        val minLon = pins.minOf { it.longitude }
        val maxLon = pins.maxOf { it.longitude }
        val centerLat = (minLat + maxLat) * 0.5
        val centerLon = (minLon + maxLon) * 0.5

        // Compute normalized Web Mercator coordinates [0..1]
        fun normX(lon: Double) = (lon + 180.0) / 360.0
        fun normY(lat: Double): Double {
            val s = sin(Math.toRadians(lat.coerceIn(-85.0, 85.0)))
            return 0.5 - ln((1.0 + s) / (1.0 - s)) / (4.0 * PI)
        }

        val spanX = max(1e-7, abs(normX(maxLon) - normX(minLon)))
        val spanY = max(1e-7, abs(normY(minLat) - normY(maxLat)))

        val availW = max(100f, viewportWidthPx * paddingRatio)
        val availH = max(100f, viewportHeightPx * paddingRatio)

        val zoomX = ln(availW / (256.0 * spanX)) / ln(2.0)
        val zoomY = ln(availH / (256.0 * spanY)) / ln(2.0)
        val bestZoom = min(zoomX, zoomY).coerceIn(12.0, 20.5)

        return ViewportFit(centerLat, centerLon, bestZoom)
    }

    private fun checkSelfIntersection(pts: List<Point2D>): Boolean {
        val n = pts.size
        if (n < 4) return false
        for (i in 0 until n) {
            val a1 = pts[i]
            val a2 = pts[(i + 1) % n]
            for (j in i + 2 until n) {
                if (i == 0 && j == n - 1) continue
                val b1 = pts[j]
                val b2 = pts[(j + 1) % n]
                if (segmentsIntersect(a1, a2, b1, b2)) return true
            }
        }
        return false
    }

    private fun segmentsIntersect(p1: Point2D, p2: Point2D, q1: Point2D, q2: Point2D): Boolean {
        fun orient(a: Point2D, b: Point2D, c: Point2D): Double =
            (b.xMeters - a.xMeters) * (c.yMeters - a.yMeters) -
                (b.yMeters - a.yMeters) * (c.xMeters - a.xMeters)

        val o1 = orient(p1, p2, q1)
        val o2 = orient(p1, p2, q2)
        val o3 = orient(q1, q2, p1)
        val o4 = orient(q1, q2, p2)

        return (o1 * o2 < -1e-9) && (o3 * o4 < -1e-9)
    }

    private fun hypotSafe(x: Double, y: Double): Double = sqrt(x * x + y * y)

    fun formatAreaSqMeters(sqMeters: Double): String {
        return if (sqMeters >= 10000.0) {
            String.format(Locale.US, "%,.0f m²", sqMeters)
        } else {
            String.format(Locale.US, "%,.1f m²", sqMeters)
        }
    }

    fun formatHectares(hectares: Double): String =
        String.format(Locale.US, "%.4f ha", hectares)

    fun formatDistance(meters: Double): String =
        String.format(Locale.US, "%.2f m", meters)

    fun formatCoord(value: Double): String =
        String.format(Locale.US, "%.6f", value)
}
