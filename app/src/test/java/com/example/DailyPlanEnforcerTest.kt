package com.example

import com.example.domain.CoachingEngine
import com.example.domain.DailyPlanEnforcer
import com.example.domain.DateTimeHelper
import com.example.model.AthleteGoal
import com.example.model.AthleteProfile
import com.example.model.DailyCoachPlan
import com.example.model.EquipmentOption
import com.example.model.FitnessLevel
import com.example.model.IndonesianDayOfWeek
import com.example.model.ModeWorkoutProgram
import com.example.model.PlannedExercise
import com.example.model.ReadinessStatus
import com.example.model.RoutineOffDayTreatment
import com.example.model.RpeFeedbackRating
import com.example.model.SessionSource
import com.example.model.SportType
import com.example.model.TodayStatus
import com.example.model.WorkoutEvaluation
import com.example.model.WorkoutSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class DailyPlanEnforcerTest {

    private val defaultProfile = AthleteProfile(
        primaryGoal = AthleteGoal.MUSCLE_GAIN,
        fitnessLevel = FitnessLevel.INTERMEDIATE,
        weeklyFrequencyDays = 4,
        availableEquipment = listOf(EquipmentOption.DUMBBELL, EquipmentOption.BODYWEIGHT),
        bodyConditionNotes = "lutut kanan sensitif"
    )

    @Test
    fun parseUnifiedDailyPlanJsonHandlesThinkTagsAndBuildsSevenDaySplit() {
        val rawAiOutput = """
            <think>
            Analisis beban 14 hari: cukup segar, siap latihan kekuatan upper body.
            </think>
            ```json
            {
              "readinessStatus": "SIAP_LATIHAN",
              "readinessReason": "Pemulihan cukup 2 hari, otot siap menerima stimulus kekuatan.",
              "senggang": {
                "judulSesi": "Upper Body Dumbbell Push & Pull",
                "fokusOtot": "Dada, Punggung & Bahu",
                "sportType": "DUMBBELL",
                "estimasiMenit": 38,
                "pemanasanSingkat": "Arm circles dan band pull-apart 5 menit.",
                "catatanSingkat": "Fokus tempo terkontrol 2 detik turun.",
                "daftarGerakan": [
                  {
                    "namaGerakan": "Dumbbell Floor Press",
                    "set": "3 set",
                    "repetisiAtauDurasi": "10-12 rep",
                    "istirahatDetik": "60 detik",
                    "tipsTeknik": "Siku 45 derajat, jaga belikat stabil."
                  },
                  {
                    "namaGerakan": "One-Arm Dumbbell Row",
                    "set": "3 set",
                    "repetisiAtauDurasi": "10 rep/sisi",
                    "istirahatDetik": "60 detik",
                    "tipsTeknik": "Punggung lurus, tarik ke arah pinggul."
                  }
                ]
              },
              "waktuMepet": {
                "judulSesi": "Upper Body Padat 12 Menit",
                "fokusOtot": "Dada & Punggung",
                "sportType": "DUMBBELL",
                "estimasiMenit": 12,
                "pemanasanSingkat": "Rotasi bahu 2 menit.",
                "catatanSingkat": "Superset agar efisien.",
                "daftarGerakan": [
                  {
                    "namaGerakan": "Dumbbell Floor Press",
                    "set": "2 set",
                    "repetisiAtauDurasi": "10 rep",
                    "istirahatDetik": "40 detik",
                    "tipsTeknik": "Kontrol penuh."
                  }
                ]
              },
              "agakCapek": {
                "judulSesi": "Aktivitas Ringan Low-Impact",
                "fokusOtot": "Mobilitas & Core Ringan",
                "sportType": "WALKING",
                "estimasiMenit": 12,
                "pemanasanSingkat": "Napas pelan 1 menit.",
                "catatanSingkat": "Tetap gerak tanpa ngos-ngosan.",
                "daftarGerakan": [
                  {
                    "namaGerakan": "Jalan Santai",
                    "set": "1 set",
                    "repetisiAtauDurasi": "10 menit",
                    "istirahatDetik": "-",
                    "tipsTeknik": "Langkah rileks."
                  }
                ]
              },
              "rencanaMingguan": [
                {"hari": "Senin", "fokus": "Upper Push", "catatan": "Dada & bahu"},
                {"hari": "Rabu", "fokus": "Lower Body Ramah Lutut", "catatan": "Glutes & hamstring"}
              ]
            }
            ```
        """.trimIndent()

        val plan = DailyPlanEnforcer.parseUnifiedDailyPlanJson(
            rawJson = rawAiOutput,
            athleteProfile = defaultProfile,
            providerLabel = "Groq AI",
            dateKey = "2026-12-01"
        )

        assertNotNull(plan)
        val nonNull = plan!!
        assertEquals(ReadinessStatus.SIAP_LATIHAN, nonNull.readinessStatus)
        assertEquals(SportType.DUMBBELL, nonNull.senggang.sportType)
        assertEquals(38, nonNull.senggang.estimasiMenit)
        assertEquals(12, nonNull.waktuMepet.estimasiMenit)
        assertEquals(12, nonNull.agakCapek.estimasiMenit)
        assertTrue(nonNull.senggang.estimasiMenit > nonNull.waktuMepet.estimasiMenit)
        assertTrue(nonNull.senggang.estimasiMenit > nonNull.agakCapek.estimasiMenit)
        assertEquals(7, nonNull.rencanaMingguan.size)
        assertEquals("Senin", nonNull.rencanaMingguan.first().hari)
        assertEquals("Upper Push", nonNull.rencanaMingguan.first().fokus)
        assertEquals("Minggu", nonNull.rencanaMingguan.last().hari)
    }

    @Test
    fun wajibIstirahatStrictlyForcesAllThreeModesToRestAndZeroMinForTired() {
        // Simulate contradictory AI output that tried to prescribe heavy Dumbbell/Running during WAJIB_ISTIRAHAT
        val contradictoryPlan = DailyCoachPlan(
            readinessStatus = ReadinessStatus.WAJIB_ISTIRAHAT,
            readinessReason = "Sudah 5 hari berturut-turut latihan berat.",
            senggang = ModeWorkoutProgram(
                judulSesi = "HIIT Sprint & Dumbbell Squat 45 Menit",
                fokusOtot = "Full Body Heavy",
                sportType = SportType.DUMBBELL,
                estimasiMenit = 45,
                pemanasanSingkat = "Jumping jack 5 menit",
                catatanSingkat = "Dorong sampai batas maksimal",
                daftarGerakan = listOf(
                    PlannedExercise("Barbell Squat", "4 set", "10 rep", "90 detik", "Berat"),
                    PlannedExercise("Burpee Sprint", "4 set", "15 rep", "60 detik", "Cepat")
                )
            ),
            waktuMepet = ModeWorkoutProgram(
                judulSesi = "Push-up & Squat Kilat",
                fokusOtot = "Dada & Kaki",
                sportType = SportType.DUMBBELL,
                estimasiMenit = 20,
                pemanasanSingkat = "",
                catatanSingkat = "",
                daftarGerakan = listOf(
                    PlannedExercise("Dumbbell Press", "3 set", "12 rep", "45 detik", "Kuat")
                )
            ),
            agakCapek = ModeWorkoutProgram(
                judulSesi = "Lari Cepat 15 Menit",
                fokusOtot = "Kaki",
                sportType = SportType.RUNNING,
                estimasiMenit = 15,
                pemanasanSingkat = "",
                catatanSingkat = "",
                daftarGerakan = emptyList()
            ),
            rencanaMingguan = emptyList(),
            isAiGenerated = true,
            providerLabel = "Groq AI",
            generatedDateKey = "2026-12-01"
        )

        val enforced = DailyPlanEnforcer.enforceHierarchy(contradictoryPlan, defaultProfile)

        assertEquals(ReadinessStatus.WAJIB_ISTIRAHAT, enforced.readinessStatus)
        assertEquals(SportType.REST, enforced.senggang.sportType)
        assertTrue(enforced.senggang.estimasiMenit in 10..15)
        assertFalse(enforced.senggang.judulSesi.lowercase().contains("hiit"))
        assertFalse(enforced.senggang.judulSesi.lowercase().contains("squat"))
        assertTrue(enforced.senggang.daftarGerakan.none { it.namaGerakan.lowercase().contains("squat") })

        assertEquals(SportType.REST, enforced.waktuMepet.sportType)
        assertTrue(enforced.waktuMepet.estimasiMenit in 3..5)

        assertEquals(SportType.REST, enforced.agakCapek.sportType)
        assertEquals(0, enforced.agakCapek.estimasiMenit)
        assertFalse(enforced.agakCapek.judulSesi.lowercase().contains("lari cepat"))
        assertEquals(7, enforced.rencanaMingguan.size)
    }

    @Test
    fun pemulihanAktifRestrictsAllModesToWalkingOrRestOnly() {
        val rawPlan = DailyCoachPlan(
            readinessStatus = ReadinessStatus.PEMULIHAN_AKTIF,
            readinessReason = "Beban tinggi 2 hari terakhir.",
            senggang = ModeWorkoutProgram(
                judulSesi = "Dumbbell Full Body",
                fokusOtot = "Full Body",
                sportType = SportType.DUMBBELL,
                estimasiMenit = 45,
                pemanasanSingkat = "",
                catatanSingkat = "",
                daftarGerakan = listOf(PlannedExercise("Dumbbell Row", "3 set", "12 rep", "60 detik", "Tarik"))
            ),
            waktuMepet = ModeWorkoutProgram(
                judulSesi = "Badminton Kilat",
                fokusOtot = "Kardio",
                sportType = SportType.BADMINTON,
                estimasiMenit = 30,
                pemanasanSingkat = "",
                catatanSingkat = "",
                daftarGerakan = emptyList()
            ),
            agakCapek = ModeWorkoutProgram(
                judulSesi = "Lari Ringan",
                fokusOtot = "Kaki",
                sportType = SportType.RUNNING,
                estimasiMenit = 25,
                pemanasanSingkat = "",
                catatanSingkat = "",
                daftarGerakan = emptyList()
            ),
            rencanaMingguan = emptyList(),
            isAiGenerated = true,
            providerLabel = "Groq AI",
            generatedDateKey = "2026-12-01"
        )

        val enforced = DailyPlanEnforcer.enforceHierarchy(rawPlan, defaultProfile)

        assertTrue(enforced.senggang.sportType in setOf(SportType.WALKING, SportType.REST))
        assertTrue(enforced.waktuMepet.sportType in setOf(SportType.WALKING, SportType.REST))
        assertTrue(enforced.agakCapek.sportType in setOf(SportType.WALKING, SportType.REST))
        assertTrue(enforced.senggang.estimasiMenit in 20..30)
        assertTrue(enforced.waktuMepet.estimasiMenit in 10..15)
        assertTrue(enforced.agakCapek.estimasiMenit in 8..12)
        assertTrue(enforced.senggang.estimasiMenit >= enforced.waktuMepet.estimasiMenit)
    }

    @Test
    fun cacheKeyIsStableAcrossModeSwitchesAndInvalidatesOnProfileSessionOrEvaluationChange() {
        val baseKey = DailyPlanEnforcer.computeCacheKey(
            dateKey = "2026-12-01",
            sessions = emptyList(),
            athleteProfile = defaultProfile,
            recentEvaluations = emptyList()
        )
        val sameKey = DailyPlanEnforcer.computeCacheKey(
            dateKey = "2026-12-01",
            sessions = emptyList(),
            athleteProfile = defaultProfile,
            recentEvaluations = emptyList()
        )
        assertEquals(baseKey, sameKey)

        val changedProfileKey = DailyPlanEnforcer.computeCacheKey(
            dateKey = "2026-12-01",
            sessions = emptyList(),
            athleteProfile = defaultProfile.copy(weeklyFrequencyDays = 5),
            recentEvaluations = emptyList()
        )
        assertNotEquals(baseKey, changedProfileKey)

        val changedEvalKey = DailyPlanEnforcer.computeCacheKey(
            dateKey = "2026-12-01",
            sessions = emptyList(),
            athleteProfile = defaultProfile,
            recentEvaluations = listOf(
                WorkoutEvaluation(
                    id = "e1",
                    evaluatedAtIso = "2026-12-01T08:00:00Z",
                    evaluatedAtMillis = 1_750_000_000_000L,
                    sessionTitle = "Sesi 1",
                    focusMuscle = "Full Body",
                    sportType = SportType.DUMBBELL,
                    durationMin = 30,
                    modeUsed = TodayStatus.FRESH,
                    rating = RpeFeedbackRating.HAS_PAIN,
                    notes = "Lutut ngilu"
                )
            )
        )
        assertNotEquals(baseKey, changedEvalKey)
    }

    @Test
    fun offlineCoachingEngineUnifiedPlanRespectsPainEvaluationAndFiveDayStreak() {
        val nowMillis = 1_750_000_000_000L
        val painEval = WorkoutEvaluation(
            id = "pain-1",
            evaluatedAtIso = DateTimeHelper.formatNowIso(nowMillis - 12 * 3_600_000L),
            evaluatedAtMillis = nowMillis - 12 * 3_600_000L,
            sessionTitle = "Lower Body",
            focusMuscle = "Kaki",
            sportType = SportType.DUMBBELL,
            durationMin = 30,
            modeUsed = TodayStatus.FRESH,
            rating = RpeFeedbackRating.HAS_PAIN,
            notes = "Lutut kanan nyut-nyutan"
        )

        val painPlan = CoachingEngine.generateUnifiedDailyPlan(
            sessions = emptyList(),
            athleteProfile = defaultProfile,
            recentEvaluations = listOf(painEval),
            nowMillis = nowMillis
        )
        assertEquals(ReadinessStatus.WAJIB_ISTIRAHAT, painPlan.readinessStatus)
        assertEquals(SportType.REST, painPlan.programFor(TodayStatus.FRESH).sportType)
        assertEquals(SportType.REST, painPlan.programFor(TodayStatus.BUSY).sportType)
        assertEquals(0, painPlan.programFor(TodayStatus.TIRED).estimasiMenit)
        assertEquals(7, painPlan.rencanaMingguan.size)

        // 5 consecutive active days -> WAJIB_ISTIRAHAT
        val streakSessions = (1..5).map { dayOffset ->
            WorkoutSession(
                id = "s-$dayOffset",
                sportType = SportType.DUMBBELL,
                source = SessionSource.MANUAL,
                startedAtIso = DateTimeHelper.formatNowIso(nowMillis - dayOffset * 86_400_000L),
                durationMin = 35,
                rpe = 6
            )
        }
        val streakPlan = CoachingEngine.generateUnifiedDailyPlan(
            sessions = streakSessions,
            athleteProfile = defaultProfile,
            recentEvaluations = emptyList(),
            nowMillis = nowMillis
        )
        assertEquals(ReadinessStatus.WAJIB_ISTIRAHAT, streakPlan.readinessStatus)

        // Fresh state with no pain and no fatigue -> SIAP_LATIHAN with structured exercises
        val freshPlan = CoachingEngine.generateUnifiedDailyPlan(
            sessions = emptyList(),
            athleteProfile = defaultProfile,
            recentEvaluations = emptyList(),
            nowMillis = nowMillis
        )
        assertEquals(ReadinessStatus.SIAP_LATIHAN, freshPlan.readinessStatus)
        assertTrue(freshPlan.senggang.estimasiMenit in 30..45)
        assertTrue(freshPlan.waktuMepet.estimasiMenit in 10..15)
        assertTrue(freshPlan.agakCapek.estimasiMenit in 10..15)
        assertTrue(freshPlan.senggang.daftarGerakan.isNotEmpty())
        assertEquals(7, freshPlan.rencanaMingguan.size)
    }

    @Test
    fun temporaryAgendaAutoExpiresPastEndDateAndReducesLoadWhileActive() {
        val today = LocalDate.of(2026, 12, 2) // Wednesday
        val activeProfile = defaultProfile.copy(
            temporaryAgendaNote = "Sedang UAS kampus",
            temporaryAgendaEndDateIso = "2026-12-16"
        )
        assertFalse(activeProfile.hasExpiredTemporaryAgenda(today))
        val active = activeProfile.activeTemporaryAgenda(today)
        assertNotNull(active)
        assertEquals(14, active!!.remainingDays)
        assertTrue(active.toPromptLine().contains("16 Desember 2026 (sisa 14 hari): Sedang UAS kampus"))

        // Past end date -> auto-expired
        val dayAfterEnd = LocalDate.of(2026, 12, 17)
        assertTrue(activeProfile.hasExpiredTemporaryAgenda(dayAfterEnd))
        assertNull(activeProfile.activeTemporaryAgenda(dayAfterEnd))
        val cleared = activeProfile.clearExpiredTemporaryAgenda(dayAfterEnd)
        assertEquals("", cleared.temporaryAgendaNote)
        assertNull(cleared.temporaryAgendaEndDateIso)

        // Active temporary agenda keeps offline session concise & realistic (<= 30 min)
        val wedMillis = today.atTime(9, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val busyPlan = CoachingEngine.generateUnifiedDailyPlan(
            sessions = emptyList(),
            athleteProfile = activeProfile,
            recentEvaluations = emptyList(),
            nowMillis = wedMillis
        )
        assertEquals(ReadinessStatus.SIAP_LATIHAN, busyPlan.readinessStatus)
        assertTrue(busyPlan.senggang.estimasiMenit in 20..30)
        assertTrue(busyPlan.readinessReason.contains("Sedang UAS kampus"))
    }

    @Test
    fun routineOffDaysEnforceRestOrMobilityTodayAndInSevenDayWeeklyPlan() {
        val wednesday = LocalDate.of(2026, 12, 2) // Rabu
        val wedMillis = wednesday.atTime(9, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

        // Case 1: TOTAL_REST on Wednesday forces WAJIB_ISTIRAHAT even if AI proposed SIAP_LATIHAN
        val totalRestProfile = defaultProfile.copy(
            routineOffDays = listOf(IndonesianDayOfWeek.MONDAY, IndonesianDayOfWeek.WEDNESDAY),
            routineOffDayTreatment = RoutineOffDayTreatment.TOTAL_REST
        )
        val aiReadyPlan = DailyCoachPlan(
            readinessStatus = ReadinessStatus.SIAP_LATIHAN,
            readinessReason = "Energi penuh",
            senggang = ModeWorkoutProgram("Dumbbell Heavy", "Full Body", SportType.DUMBBELL, 40, "", "", emptyList()),
            waktuMepet = ModeWorkoutProgram("Dumbbell Quick", "Full Body", SportType.DUMBBELL, 15, "", "", emptyList()),
            agakCapek = ModeWorkoutProgram("Walk Light", "Kardio", SportType.WALKING, 12, "", "", emptyList()),
            rencanaMingguan = emptyList()
        )
        val enforcedRest = DailyPlanEnforcer.enforceHierarchy(aiReadyPlan, totalRestProfile, wednesday)
        assertEquals(ReadinessStatus.WAJIB_ISTIRAHAT, enforcedRest.readinessStatus)
        assertEquals(SportType.REST, enforcedRest.senggang.sportType)
        assertEquals(SportType.REST, enforcedRest.waktuMepet.sportType)
        assertEquals(0, enforcedRest.agakCapek.estimasiMenit)
        assertTrue(enforcedRest.rencanaMingguan.first { it.hari == "Senin" }.fokus.contains("Istirahat Total"))
        assertTrue(enforcedRest.rencanaMingguan.first { it.hari == "Rabu" }.fokus.contains("Istirahat Total"))

        // Offline CoachingEngine must also enforce WAJIB_ISTIRAHAT on Wednesday
        val offlineRest = CoachingEngine.generateUnifiedDailyPlan(
            sessions = emptyList(),
            athleteProfile = totalRestProfile,
            nowMillis = wedMillis
        )
        assertEquals(ReadinessStatus.WAJIB_ISTIRAHAT, offlineRest.readinessStatus)

        // Case 2: LIGHT_MOBILITY on Wednesday caps SIAP_LATIHAN to PEMULIHAN_AKTIF
        val mobilityProfile = totalRestProfile.copy(
            routineOffDayTreatment = RoutineOffDayTreatment.LIGHT_MOBILITY
        )
        val enforcedMobility = DailyPlanEnforcer.enforceHierarchy(aiReadyPlan, mobilityProfile, wednesday)
        assertEquals(ReadinessStatus.PEMULIHAN_AKTIF, enforcedMobility.readinessStatus)
        assertTrue(enforcedMobility.senggang.sportType in setOf(SportType.WALKING, SportType.REST))
        assertTrue(enforcedMobility.rencanaMingguan.first { it.hari == "Rabu" }.fokus.contains("Ringan / Mobilitas"))

        // Cache key changes when routineOffDays changes
        val baseKey = DailyPlanEnforcer.computeCacheKey("2026-12-02", emptyList(), defaultProfile, emptyList())
        val offDayKey = DailyPlanEnforcer.computeCacheKey("2026-12-02", emptyList(), mobilityProfile, emptyList())
        assertNotEquals(baseKey, offDayKey)
    }
}
