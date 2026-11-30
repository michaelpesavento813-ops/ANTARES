package com.antares.prototype

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BodyOffsetTest {
    private val region = Region(0.1f, 0.3f, 0.9f, 0.8f)

    @Test fun signedOffsetsIndependentlyScaleCenter() {
        val shift = BodyOffset(region, 22, -11)
        assertEquals(1.22f, (shift.coordinate(0.75f, 0.5f, shift.widthPercent) -
            shift.coordinate(0.25f, 0.5f, shift.widthPercent)) * 2f, 0.00001f)
        assertEquals(0.89f, (shift.coordinate(0.75f, 0.5f, shift.heightPercent) -
            shift.coordinate(0.25f, 0.5f, shift.heightPercent)) * 2f, 0.00001f)
        assertEquals("+22% width · -11% height", shift.description)
    }

    @Test fun extremesHoldBoundaryAndStayOrdered() {
        for (percent in listOf(-50, -11, 0, 22, 50)) {
            val shift = BodyOffset(region, percent, 1)
            for (cross in listOf(0f, .05f, .125f, .25f, .5f, .86f, 1f)) {
                val samples = List(65) { shift.coordinate(it / 64f, cross, percent) }
                assertEquals(0f, samples.first(), 0f)
                assertEquals(1f, samples.last(), 0f)
                assertTrue(samples.zipWithNext().all { (left, right) -> right > left })
            }
            for (x in listOf(0f, .125f, .5f, .7f, 1f)) {
                assertEquals(x, shift.coordinate(x, 0f, percent), 0f)
                assertEquals(x, shift.coordinate(x, 1f, percent), 0f)
            }
        }
    }

    @Test fun invalidOrOverlappingRegionsFailValidation() {
        assertTrue(runCatching { BodyOffset(region, 51, -11) }.isFailure)
        assertTrue(runCatching { BodyOffset(region, 22, -51) }.isFailure)
        assertTrue(runCatching { BodyOffset(region, 0, 0) }.isFailure)
        val offset = BodyOffset(region, 22, -11)
        assertTrue(runCatching { ForegroundStyle(0.5f, 0.5f, bodyOffsets = listOf(offset, offset)) }.isFailure)
    }
}
