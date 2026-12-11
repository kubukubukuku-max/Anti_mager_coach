package com.example

import com.example.data.AppBackupCodec
import com.example.data.BackupImportMode
import com.example.data.ReminderSettings
import com.example.model.AthleteGoal
import com.example.model.AthleteProfile
import com.example.model.DumbbellItem
import com.example.model.EquipmentOption
import com.example.model.FitnessLevel
import com.example.model.IndonesianDayOfWeek
import com.example.model.RoutineOffDayTreatment
import com.example.model.RpeFeedbackRating
import com.example.model.SessionSource
import com.example.model.SportType
import com.example.model.TodayStatus
import com.example.model.WorkoutEvaluation
import com.example.model.WorkoutSession
import com.example.ui.theme.AppThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class AppBackupCodecTest {

    @Test
    fun defaultBackupFilenameUsesIsoDateFormat() {
        val fileName = AppBackupCodec.defaultBackupFileName(LocalDate.of(2026, 11, 23))
        assertEquals("anti-mager-backup-2026-11-23.json", fileName)
    }

    @Test
    fun fullBackupRoundTripPreservesSessionsAndPreferencesWithoutApiKeys() {
        val session = WorkoutSession(
            id = "session-1",
            externalId = "hc-123",
            sportType = SportType.DUMBBELL,
            source = SessionSource.MANUAL,
            startedAtIso = "2026-11-22T07:30:00Z",
            durationMin = 25,
            distanceKm = null,
            avgHr = 128,
            rpe = 6,
            notes = "Upper body santai",
            dumbbellItems = listOf(
                DumbbellItem(exerciseName = "Dumbbell Row", weightKg = 6.0, sets = 3, reps = 10)
            )
        )

        val snapshot = AppBackupCodec.createSnapshot(
            sessions = listOf(session),
            themeMode = AppThemeMode.DEEP_NIGHT,
            reminderSettings = ReminderSettings(enabled = true, hour = 18, minute = 15),
            selectedAiProvider = AiProvider.GROQ,
            todayStatus = TodayStatus.BUSY,
            displayName = "Budi",
            appVersion = "1.1.2"
        )

        val json = AppBackupCodec.encodeToJson(snapshot)

        // Ensure no API keys or sensitive credential fields exist in backup JSON
        assertFalse(json.contains("apiKey", ignoreCase = true))
        assertFalse(json.contains("groq_api_key", ignoreCase = true))
        assertFalse(json.contains("gemini_api_key", ignoreCase = true))
        assertFalse(json.contains("gsk_"))

        val decoded = AppBackupCodec.decodeFromJson(json)
        assertTrue(decoded.isSuccess)

        val restored = decoded.getOrThrow()
        assertTrue(restored.hasPreferencesSection)
        assertEquals(1, restored.workoutSessions.size)
        assertEquals("session-1", restored.workoutSessions.first().id)
        assertEquals("Upper body santai", restored.workoutSessions.first().notes)
        assertEquals(1, restored.workoutSessions.first().dumbbellItems.size)
        assertEquals(AppThemeMode.DEEP_NIGHT, restored.preferences.themeMode)
        assertEquals(true, restored.preferences.reminderSettings.enabled)
        assertEquals(18, restored.preferences.reminderSettings.hour)
        assertEquals(15, restored.preferences.reminderSettings.minute)
        assertEquals(AiProvider.GROQ, restored.preferences.selectedAiProvider)
        assertEquals(TodayStatus.BUSY, restored.preferences.todayStatus)
        assertEquals("Budi", restored.profileSummary.displayName)
    }

    @Test
    fun legacyWorkoutArrayJsonStillDecodesCleanly() {
        val legacyJson = """
            [
              {
                "id": "legacy-1",
                "sportType": "RUNNING",
                "source": "MANUAL",
                "startedAtIso": "2026-11-20T06:00:00Z",
                "durationMin": 30,
                "rpe": 5
              }
            ]
        """.trimIndent()

        val result = AppBackupCodec.decodeFromJson(legacyJson)
        assertTrue(result.isSuccess)
        val restored = result.getOrThrow()
        assertFalse(restored.hasPreferencesSection)
        assertEquals(1, restored.workoutSessions.size)
        assertEquals(SportType.RUNNING, restored.workoutSessions.first().sportType)
    }

    @Test
    fun invalidOrCorruptedJsonFailsSafelyWithoutCrashing() {
        assertTrue(AppBackupCodec.decodeFromJson("").isFailure)
        assertTrue(AppBackupCodec.decodeFromJson("{broken json").isFailure)
        assertTrue(AppBackupCodec.decodeFromJson("{\"hello\":\"world\"}").isFailure)
    }

    @Test
    fun backupRoundTripPreservesAthleteProfileAndWorkoutEvaluationsWithoutApiKeys() {
        val profile = AthleteProfile(
            primaryGoal = AthleteGoal.STAMINA_RUNNING,
            fitnessLevel = FitnessLevel.ADVANCED,
            weeklyFrequencyDays = 5,
            availableEquipment = listOf(EquipmentOption.RUNNING_SHOES, EquipmentOption.DUMBBELL),
            bodyConditionNotes = "punggung bawah mudah pegal",
            routineOffDays = listOf(IndonesianDayOfWeek.MONDAY, IndonesianDayOfWeek.THURSDAY),
            routineOffDayTreatment = RoutineOffDayTreatment.LIGHT_MOBILITY,
            temporaryAgendaNote = "Sedang UAS kampus",
            temporaryAgendaEndDateIso = "2026-12-16"
        )
        val evaluation = WorkoutEvaluation(
            id = "eval-101",
            evaluatedAtIso = "2026-11-23T08:00:00Z",
            evaluatedAtMillis = 1_750_000_000_000L,
            sessionTitle = "Zona 2 Easy Run",
            focusMuscle = "Aerobik & Kaki",
            sportType = SportType.RUNNING,
            durationMin = 35,
            modeUsed = TodayStatus.FRESH,
            rating = RpeFeedbackRating.JUST_RIGHT,
            notes = "Napas enak banget"
        )

        val snapshot = AppBackupCodec.createSnapshot(
            sessions = emptyList(),
            themeMode = AppThemeMode.WARM_CREAM,
            reminderSettings = ReminderSettings(enabled = false, hour = 7, minute = 0),
            selectedAiProvider = AiProvider.GROQ,
            todayStatus = TodayStatus.FRESH,
            displayName = "Rina",
            appVersion = "1.4.0",
            athleteProfile = profile,
            workoutEvaluations = listOf(evaluation)
        )

        val json = AppBackupCodec.encodeToJson(snapshot)
        assertFalse(json.contains("apiKey", ignoreCase = true))
        assertFalse(json.contains("gsk_"))
        assertTrue(json.contains("punggung bawah mudah pegal"))
        assertTrue(json.contains("Sedang UAS kampus"))
        assertTrue(json.contains("2026-12-16"))
        assertTrue(json.contains("eval-101"))

        val restored = AppBackupCodec.decodeFromJson(json).getOrThrow()
        assertTrue(restored.hasAthleteProfileSection)
        assertEquals(AthleteGoal.STAMINA_RUNNING, restored.athleteProfile.primaryGoal)
        assertEquals(FitnessLevel.ADVANCED, restored.athleteProfile.fitnessLevel)
        assertEquals(5, restored.athleteProfile.weeklyFrequencyDays)
        assertEquals(
            setOf(EquipmentOption.RUNNING_SHOES, EquipmentOption.DUMBBELL),
            restored.athleteProfile.availableEquipment.toSet()
        )
        assertEquals("punggung bawah mudah pegal", restored.athleteProfile.bodyConditionNotes)
        assertEquals(
            listOf(IndonesianDayOfWeek.MONDAY, IndonesianDayOfWeek.THURSDAY),
            restored.athleteProfile.routineOffDays
        )
        assertEquals(
            RoutineOffDayTreatment.LIGHT_MOBILITY,
            restored.athleteProfile.routineOffDayTreatment
        )
        assertEquals("Sedang UAS kampus", restored.athleteProfile.temporaryAgendaNote)
        assertEquals("2026-12-16", restored.athleteProfile.temporaryAgendaEndDateIso)

        assertEquals(1, restored.workoutEvaluations.size)
        val restoredEval = restored.workoutEvaluations.first()
        assertEquals("eval-101", restoredEval.id)
        assertEquals(RpeFeedbackRating.JUST_RIGHT, restoredEval.rating)
        assertEquals("Napas enak banget", restoredEval.notes)
    }

    @Test
    fun v1BackupWithoutAthleteProfileDecodesSafelyWithDefaultFlagFalse() {
        val v1Json = """
            {
              "schemaVersion": 1,
              "exportedAtIso": "2026-11-23T08:00:00Z",
              "appVersion": "1.2.0",
              "profileSummary": { "displayName": "Andi" },
              "preferences": {
                "themeMode": "LIGHT",
                "reminderEnabled": false,
                "reminderHour": 18,
                "reminderMinute": 0,
                "selectedAiProvider": "GROQ",
                "todayStatus": "FRESH"
              },
              "workoutSessions": []
            }
        """.trimIndent()

        val restored = AppBackupCodec.decodeFromJson(v1Json).getOrThrow()
        assertTrue(restored.hasPreferencesSection)
        assertFalse(restored.hasAthleteProfileSection)
        assertTrue(restored.athleteProfile.routineOffDays.isEmpty())
        assertEquals("", restored.athleteProfile.temporaryAgendaNote)
        assertTrue(restored.workoutEvaluations.isEmpty())
    }

    @Test
    fun mergeSessionsAndEvaluationsDeduplicateByIdAndExternalId() {
        val existingSessions = listOf(
            WorkoutSession(
                id = "s-local-1",
                externalId = "hc-100",
                sportType = SportType.RUNNING,
                source = SessionSource.HEALTH,
                startedAtIso = "2026-12-01T07:00:00Z",
                durationMin = 30,
                rpe = 6
            )
        )
        val incomingSessions = listOf(
            // Duplicate by id
            WorkoutSession(
                id = "s-local-1",
                externalId = null,
                sportType = SportType.RUNNING,
                source = SessionSource.MANUAL,
                startedAtIso = "2026-12-01T07:00:00Z",
                durationMin = 30,
                rpe = 5
            ),
            // Duplicate by externalId even with different local id
            WorkoutSession(
                id = "s-other-id",
                externalId = "hc-100",
                sportType = SportType.RUNNING,
                source = SessionSource.HEALTH,
                startedAtIso = "2026-12-01T07:00:00Z",
                durationMin = 30,
                rpe = 5
            ),
            // genuinely new session
            WorkoutSession(
                id = "s-new-2",
                externalId = "hc-200",
                sportType = SportType.DUMBBELL,
                source = SessionSource.MANUAL,
                startedAtIso = "2026-12-02T07:00:00Z",
                durationMin = 25,
                rpe = 7
            )
        )

        val (mergedSessions, addedCount) = AppBackupCodec.mergeSessions(existingSessions, incomingSessions)
        assertEquals(1, addedCount)
        assertEquals(2, mergedSessions.size)
        assertEquals("s-new-2", mergedSessions.first().id)

        val existingEval = WorkoutEvaluation(
            id = "e-1",
            evaluatedAtIso = "2026-12-01T08:00:00Z",
            evaluatedAtMillis = 1_000L,
            sessionTitle = "Run",
            focusMuscle = "Kaki",
            sportType = SportType.RUNNING,
            durationMin = 30,
            modeUsed = TodayStatus.FRESH,
            rating = RpeFeedbackRating.JUST_RIGHT
        )
        val dupEval = existingEval.copy(rating = RpeFeedbackRating.TOO_HARD)
        val newEval = existingEval.copy(id = "e-2", evaluatedAtMillis = 2_000L, sessionTitle = "Push")

        val mergedEvals = AppBackupCodec.mergeEvaluations(listOf(existingEval), listOf(dupEval, newEval))
        assertEquals(2, mergedEvals.size)
        assertEquals("e-2", mergedEvals.first().id)
        assertEquals(RpeFeedbackRating.JUST_RIGHT, mergedEvals.last().rating)
        assertEquals(BackupImportMode.MERGE.name, "MERGE")
        assertEquals(BackupImportMode.REPLACE.name, "REPLACE")
    }

    @Test
    fun backupRoundTripPreservesCaloriesKcalAndDeclaresEvaluationsSectionWhenEmpty() {
        val sessionWithCalories = WorkoutSession(
            id = "hc-cal-1",
            externalId = "hc-rec-99",
            sportType = SportType.RUNNING,
            source = SessionSource.HEALTH,
            startedAtIso = "2026-12-03T06:00:00Z",
            durationMin = 35,
            distanceKm = 5.2,
            avgHr = 152,
            caloriesKcal = 385,
            rpe = 6
        )
        val snapshot = AppBackupCodec.createSnapshot(
            sessions = listOf(sessionWithCalories),
            themeMode = AppThemeMode.WARM_CREAM,
            reminderSettings = ReminderSettings(),
            selectedAiProvider = AiProvider.GROQ,
            todayStatus = TodayStatus.FRESH,
            workoutEvaluations = emptyList()
        )
        val json = AppBackupCodec.encodeToJson(snapshot)
        assertTrue(json.contains("\"caloriesKcal\""))
        assertTrue(json.contains("\"workoutEvaluations\""))

        val restored = AppBackupCodec.decodeFromJson(json).getOrThrow()
        assertEquals(385, restored.workoutSessions.first().caloriesKcal)
        assertTrue(restored.hasEvaluationsSection)
        assertTrue(restored.workoutEvaluations.isEmpty())

        // Out-of-range calories must be sanitized to null
        val badCalJson = json.replace("385", "-50")
        val badRestored = AppBackupCodec.decodeFromJson(badCalJson).getOrThrow()
        assertEquals(null, badRestored.workoutSessions.first().caloriesKcal)
    }
}
