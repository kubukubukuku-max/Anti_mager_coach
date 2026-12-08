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
}
