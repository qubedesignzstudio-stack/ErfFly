package com.example

import com.example.data.ErfPin
import com.example.survey.ErfGeometry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ErfGeometryTest {

    @Test
    fun rectangularErfComputesAccurateAreaAndPerimeter() {
        // ~100m x 100m parcel near equator / mid-latitude
        val pins = listOf(
            ErfPin(label = "P1", latitude = -26.000000, longitude = 28.000000, orderIndex = 0),
            ErfPin(label = "P2", latitude = -26.000000, longitude = 28.000999, orderIndex = 1),
            ErfPin(label = "P3", latitude = -26.000902, longitude = 28.000999, orderIndex = 2),
            ErfPin(label = "P4", latitude = -26.000902, longitude = 28.000000, orderIndex = 3),
        )
        val metrics = ErfGeometry.computeMetrics(pins)
        assertTrue("Area should be ~10,000 m²", metrics.areaSqMeters in 9500.0..10500.0)
        assertTrue("Perimeter should be ~400 m", metrics.perimeterMeters in 390.0..410.0)
        assertEquals(4, metrics.edges.size)
        assertEquals(4, metrics.interiorAnglesDeg.size)
        assertFalse(metrics.isSelfIntersecting)
        metrics.interiorAnglesDeg.forEach { angle ->
            assertTrue("Interior angle should be ~90°", angle in 88.0..92.0)
        }
    }

    @Test
    fun crossedBowtieParcelIsDetectedAndUntangled() {
        val crossedPins = listOf(
            ErfPin(label = "P1", latitude = -26.0000, longitude = 28.0000, orderIndex = 0),
            ErfPin(label = "P2", latitude = -26.0010, longitude = 28.0010, orderIndex = 1),
            ErfPin(label = "P3", latitude = -26.0000, longitude = 28.0010, orderIndex = 2),
            ErfPin(label = "P4", latitude = -26.0010, longitude = 28.0000, orderIndex = 3),
        )
        val crossedMetrics = ErfGeometry.computeMetrics(crossedPins)
        assertTrue(crossedMetrics.isSelfIntersecting)

        val sorted = ErfGeometry.sortPinsCounterClockwise(crossedPins)
        val sortedMetrics = ErfGeometry.computeMetrics(sorted)
        assertFalse(sortedMetrics.isSelfIntersecting)
        assertTrue(sortedMetrics.areaSqMeters > 10000.0)
    }
}
