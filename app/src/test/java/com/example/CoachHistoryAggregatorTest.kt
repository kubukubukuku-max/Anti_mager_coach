package com.example

import com.example.domain.CoachHistoryAggregator
import com.example.domain.DateTimeHelper
import com.example.model.SessionSource
import com.example.model.SportType
import com.example.model.TodayStatus
import com.example.model.WorkoutSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class CoachHistoryAggregatorTest {

    private fun millisFor(year: Int, monthOneBased: Int, day: Int, hour: Int = 7): Long {
        return Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, monthOneBased - 1)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, 30)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    @Test
    fun emptyHistoryReturnsZeroStatsAndWarmOnboardingContext() {
        val now = millisFor(2026, 11, 30, 9)
        val profile = CoachHistoryAggregator.aggregate(emptyList(), now)

        assertNull(profile.firstWorkoutDateLabel)
        assertEquals(0, profile.totalSessions)
        assertEquals(0, profile.totalMinutes)
        assertEquals(0, profile.currentStreakDays)
        assertEquals(0, profile.longestStreakDays)
        assertTrue(profile.recent15Sessions.isEmpty())

        val promptContext = CoachHistoryAggregator.buildPromptContext(emptyList(), now)
        assertTrue(promptContext.contains("belum ada sesi olahraga tercatat"))
    }

    @Test
    fun aggregatesAllTimeStatsMonthlyTrendsPersonalRecordsHabitDaysAndRecent15Sessions() {
        val now = millisFor(2026, 11, 30, 10) // Monday 30 Nov 2026

        val sessions = mutableListOf<WorkoutSession>()

        // 1. Earliest session 6 months ago (May 10, 2026) — longest & highest calories PR
        sessions += WorkoutSession(
            id = "s_old_pr",
            externalId = "hc_old_pr",
            sportType = SportType.RUNNING,
            source = SessionSource.HEALTH,
            startedAtIso = DateTimeHelper.formatNowIso(millisFor(2026, 5, 10, 6)),
            durationMin = 75,
            distanceKm = 11.4,
            avgHr = 152,
            caloriesKcal = 720,
            rpe = 7,
            notes = "Long run minggu pagi"
        )

        // 2. A 4-day historical streak in October 2026 (Oct 12, 13, 14, 15)
        for (day in 12..15) {
            sessions += WorkoutSession(
                id = "s_oct_$day",
                sportType = SportType.DUMBBELL,
                source = SessionSource.MANUAL,
                startedAtIso = DateTimeHelper.formatNowIso(millisFor(2026, 10, day, 18)),
                durationMin = 30,
                caloriesKcal = 210,
                rpe = 6
            )
        }

        // 3. Twelve sessions in November 2026 including a 2-day current streak (Nov 29 & Nov 30)
        val novDays = listOf(2, 4, 6, 8, 10, 13, 15, 18, 21, 24, 29, 30)
        novDays.forEachIndexed { idx, day ->
            sessions += WorkoutSession(
                id = "s_nov_$day",
                externalId = "hc_nov_$day",
                sportType = if (idx % 3 == 0) SportType.RUNNING else SportType.WALKING,
                source = SessionSource.HEALTH,
                startedAtIso = DateTimeHelper.formatNowIso(millisFor(2026, 11, day, 7)),
                durationMin = 25,
                distanceKm = if (idx % 3 == 0) 4.2 else 2.0,
                avgHr = 135,
                caloriesKcal = 180,
                rpe = 5
            )
        }

        // Total = 1 + 4 + 12 = 17 sessions (more than 15, spans 7 months!)
        val profile = CoachHistoryAggregator.aggregate(sessions, now)

        assertEquals("10 Mei 2026", profile.firstWorkoutDateLabel)
        assertEquals(17, profile.totalSessions)
        assertEquals(17, profile.totalActiveSessions)
        assertEquals(75 + (4 * 30) + (12 * 25), profile.totalMinutes)
        assertEquals(SportType.WALKING, profile.mostFrequentSport)
        assertEquals(8, profile.mostFrequentSportCount)
        assertEquals(2, profile.currentStreakDays)
        assertEquals(4, profile.longestStreakDays)

        // Monthly trend comparison: Nov 2026 (12 sessions, 300 min) vs Oct 2026 (4 sessions, 120 min)
        assertEquals(12, profile.currentMonthSessions)
        assertEquals(300, profile.currentMonthMinutes)
        assertEquals(4, profile.previousMonthSessions)
        assertEquals(120, profile.previousMonthMinutes)
        assertEquals(12, profile.monthlyTrends.size)

        // Personal records
        assertEquals("s_old_pr", profile.longestSession?.id)
        assertEquals("s_old_pr", profile.furthestDistanceSession?.id)
        assertEquals("s_old_pr", profile.highestCaloriesSession?.id)

        // Habit days populated
        assertNotNull(profile.mostActiveDayLabel)
        assertNotNull(profile.mostInactiveDayLabel)

        // Recent list capped at 15 and sorted newest-first
        assertEquals(15, profile.recent15Sessions.size)
        assertEquals("s_nov_30", profile.recent15Sessions.first().id)

        // Prompt context includes all 4 required sections + full metrics
        val context = CoachHistoryAggregator.buildPromptContext(sessions, now)
        assertTrue(context.contains("=== A. PROFIL & STATISTIK SEPANJANG MASA ==="))
        assertTrue(context.contains("10 Mei 2026"))
        assertTrue(context.contains("Rekor streak terpanjang: 4 hari"))
        assertTrue(context.contains("=== B. TREN BULANAN (12 BULAN TERAKHIR) ==="))
        assertTrue(context.contains("Bulan ini 12 sesi (300 mnt) vs Bulan lalu 4 sesi (120 mnt)"))
        assertTrue(context.contains("=== C. REKOR PRIBADI & POLA KEBIASAAN ==="))
        assertTrue(context.contains("11.40 km"))
        assertTrue(context.contains("720 kkal"))
        assertTrue(context.contains("=== D. DETAIL 15 SESI TERBARU ==="))
    }

    @Test
    fun aiCoachPromptsUseFullHistoryAndPersonalFitnessCoachGuidance() {
        val now = millisFor(2026, 11, 30, 8)
        val oldSession = WorkoutSession(
            id = "s_first",
            sportType = SportType.BADMINTON,
            source = SessionSource.MANUAL,
            startedAtIso = DateTimeHelper.formatNowIso(millisFor(2026, 2, 14, 19)),
            durationMin = 60,
            caloriesKcal = 480,
            rpe = 7,
            notes = "Sparring rutin"
        )

        val dailyPrompt = AiCoachService.buildDailyUserPrompt(
            sessions = listOf(oldSession),
            energyState = TodayStatus.FRESH,
            nowMillis = now
        )
        assertTrue(dailyPrompt.contains("Personal Fitness Coach"))
        assertTrue(dailyPrompt.contains("progressive overload"))
        assertTrue(dailyPrompt.contains("active recovery"))
        assertTrue(dailyPrompt.contains("14 Feb 2026"))
        assertTrue(dailyPrompt.contains("480 kkal"))

        val weeklyPrompt = AiCoachService.buildWeeklyUserPrompt(
            sessions = listOf(oldSession),
            nowMillis = now
        )
        assertTrue(weeklyPrompt.contains("Personal Fitness Coach"))
        assertTrue(weeklyPrompt.contains("14 Feb 2026"))
        assertTrue(weeklyPrompt.contains("TREN BULANAN"))
    }
}
