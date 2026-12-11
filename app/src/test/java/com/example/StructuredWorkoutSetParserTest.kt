package com.example

import com.example.ui.components.WorkoutSetTimerParser
import org.junit.Assert.assertEquals
import org.junit.Test

class StructuredWorkoutSetParserTest {

    @Test
    fun parseSetCountHandlesIndonesianAndRangeFormats() {
        assertEquals(3, WorkoutSetTimerParser.parseSetCount("3 set"))
        assertEquals(4, WorkoutSetTimerParser.parseSetCount("4x"))
        assertEquals(3, WorkoutSetTimerParser.parseSetCount("2-3 set"))
        assertEquals(0, WorkoutSetTimerParser.parseSetCount("0 set"))
        assertEquals(0, WorkoutSetTimerParser.parseSetCount("-"))
        assertEquals(0, WorkoutSetTimerParser.parseSetCount(null))
    }

    @Test
    fun parseRestSecondsHandlesSecondsMinutesAndRanges() {
        assertEquals(60, WorkoutSetTimerParser.parseRestSeconds("60 detik"))
        assertEquals(60, WorkoutSetTimerParser.parseRestSeconds("45-60 detik"))
        assertEquals(60, WorkoutSetTimerParser.parseRestSeconds("1 menit"))
        assertEquals(90, WorkoutSetTimerParser.parseRestSeconds("1.5 menit"))
        assertEquals(0, WorkoutSetTimerParser.parseRestSeconds("-"))
        assertEquals(0, WorkoutSetTimerParser.parseRestSeconds("0 detik"))
        assertEquals("01:30", WorkoutSetTimerParser.formatRestSeconds(90))
        assertEquals("00:45", WorkoutSetTimerParser.formatRestSeconds(45))
    }

    @Test
    fun computeRemainingSecondsUsesWallClockCeilingAndNeverGoesNegative() {
        assertEquals(60, WorkoutSetTimerParser.computeRemainingSeconds(endEpochMs = 60_000L, nowEpochMs = 0L))
        assertEquals(2, WorkoutSetTimerParser.computeRemainingSeconds(endEpochMs = 1_001L, nowEpochMs = 0L))
        assertEquals(1, WorkoutSetTimerParser.computeRemainingSeconds(endEpochMs = 1_000L, nowEpochMs = 0L))
        assertEquals(1, WorkoutSetTimerParser.computeRemainingSeconds(endEpochMs = 1L, nowEpochMs = 0L))
        assertEquals(0, WorkoutSetTimerParser.computeRemainingSeconds(endEpochMs = 1_000L, nowEpochMs = 1_000L))
        assertEquals(0, WorkoutSetTimerParser.computeRemainingSeconds(endEpochMs = 500L, nowEpochMs = 1_000L))
    }
}
