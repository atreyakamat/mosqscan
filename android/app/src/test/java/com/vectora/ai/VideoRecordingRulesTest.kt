package com.vectora.ai

import com.vectora.ai.video.VideoRecordingRules
import org.junit.Assert.*
import org.junit.Test

class VideoRecordingRulesTest {

    @Test
    fun testDurationBoundaries() {
        val short = VideoRecordingRules.validateDuration(0.99f)
        assertFalse(short.isValid)
        assertEquals(VideoRecordingRules.ErrorCode.VIDEO_TOO_SHORT, short.errorCode)

        listOf(1.0f, 3.0f, 5.0f, 5.5f).forEach {
            assertTrue("$it should be accepted", VideoRecordingRules.validateDuration(it).isValid)
        }

        val long = VideoRecordingRules.validateDuration(5.51f)
        assertFalse(long.isValid)
        assertEquals(VideoRecordingRules.ErrorCode.VIDEO_TOO_LONG, long.errorCode)
    }

    @Test
    fun testManualStopDisabledBeforeOneSecond() {
        assertFalse(VideoRecordingRules.canStopManually(0.99f))
        assertTrue(VideoRecordingRules.canStopManually(1.0f))
    }

    @Test
    fun testAutoStopEnforcedAtFiveSeconds() {
        assertFalse(VideoRecordingRules.mustStopAutomatically(4.99f))
        assertTrue(VideoRecordingRules.mustStopAutomatically(5.0f))
    }

    @Test
    fun testInvalidAndZeroDuration() {
        val rZero = VideoRecordingRules.validateDuration(0.0f)
        assertFalse(rZero.isValid)
        assertEquals(VideoRecordingRules.ErrorCode.VIDEO_INVALID_DURATION, rZero.errorCode)

        val rNegative = VideoRecordingRules.validateDuration(-1.0f)
        assertFalse(rNegative.isValid)
        assertEquals(VideoRecordingRules.ErrorCode.VIDEO_INVALID_DURATION, rNegative.errorCode)

        val rNan = VideoRecordingRules.validateDuration(Float.NaN)
        assertFalse(rNan.isValid)
        assertEquals(VideoRecordingRules.ErrorCode.VIDEO_INVALID_DURATION, rNan.errorCode)
    }
}
