package com.example

import androidx.health.connect.client.records.ExerciseSessionRecord
import com.example.domain.DateTimeHelper
import com.example.health.HealthConnectManager
import com.example.health.HealthSyncScheduler
import com.example.model.SportType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthConnectMappingTest {

    @Test
    fun mapExerciseTypeToSportType_mapsCoreWorkoutsAccurately() {
        assertEquals(
            SportType.RUNNING,
            HealthConnectManager.mapExerciseTypeToSportType(ExerciseSessionRecord.EXERCISE_TYPE_RUNNING)
        )
        assertEquals(
            SportType.RUNNING,
            HealthConnectManager.mapExerciseTypeToSportType(ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL)
        )
        assertEquals(
            SportType.BADMINTON,
            HealthConnectManager.mapExerciseTypeToSportType(ExerciseSessionRecord.EXERCISE_TYPE_BADMINTON)
        )
        assertEquals(
            SportType.WALKING,
            HealthConnectManager.mapExerciseTypeToSportType(ExerciseSessionRecord.EXERCISE_TYPE_WALKING)
        )
        assertEquals(
            SportType.DUMBBELL,
            HealthConnectManager.mapExerciseTypeToSportType(ExerciseSessionRecord.EXERCISE_TYPE_WEIGHTLIFTING)
        )
        assertEquals(
            SportType.DUMBBELL,
            HealthConnectManager.mapExerciseTypeToSportType(ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING)
        )
        assertEquals(
            SportType.DUMBBELL,
            HealthConnectManager.mapExerciseTypeToSportType(ExerciseSessionRecord.EXERCISE_TYPE_CALISTHENICS)
        )
        assertEquals(
            SportType.WALKING,
            HealthConnectManager.mapExerciseTypeToSportType(ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT)
        )
    }

    @Test
    fun foregroundAutoSyncThrottleEnforcesFiveMinuteMinimumCooldown() {
        val now = 1_760_000_000_000L
        val fiveMinutesMs = HealthConnectManager.FOREGROUND_AUTO_SYNC_THROTTLE_MS
        assertEquals(5L * 60L * 1000L, fiveMinutesMs)

        assertTrue(HealthConnectManager.shouldRunForegroundAutoSync(null, now))
        assertTrue(HealthConnectManager.shouldRunForegroundAutoSync(0L, now))
        assertFalse(HealthConnectManager.shouldRunForegroundAutoSync(now - 60_000L, now))
        assertFalse(HealthConnectManager.shouldRunForegroundAutoSync(now - (fiveMinutesMs - 1L), now))
        assertTrue(HealthConnectManager.shouldRunForegroundAutoSync(now - fiveMinutesMs, now))
        assertTrue(HealthConnectManager.shouldRunForegroundAutoSync(now - (fiveMinutesMs + 10_000L), now))
    }

    @Test
    fun healthConnectHistoryAndBackgroundConstantsMatchSpec() {
        assertEquals(730L, HealthConnectManager.FULL_HISTORY_LOOKBACK_DAYS)
        assertEquals(6L, HealthSyncScheduler.SYNC_INTERVAL_HOURS)
        assertEquals(
            "android.permission.health.READ_HEALTH_DATA_HISTORY",
            HealthConnectManager.PERMISSION_READ_HEALTH_DATA_HISTORY
        )
        assertEquals(
            "android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND",
            HealthConnectManager.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND
        )
    }

    @Test
    fun formatLastSyncTimestampFormatsTodayAndYesterday() {
        val now = 1_760_000_000_000L
        val todayFormatted = DateTimeHelper.formatLastSyncTimestamp(now, now)
        assertTrue(todayFormatted.startsWith("Hari ini, "))

        val yesterdayFormatted = DateTimeHelper.formatLastSyncTimestamp(now - 86_400_000L, now)
        assertTrue(yesterdayFormatted.startsWith("Kemarin, "))
    }

    @Test
    fun mapSportTypeToExerciseType_mapsAllSupportedSportsForWriteBack() {
        assertEquals(
            ExerciseSessionRecord.EXERCISE_TYPE_RUNNING,
            HealthConnectManager.mapSportTypeToExerciseType(SportType.RUNNING)
        )
        assertEquals(
            ExerciseSessionRecord.EXERCISE_TYPE_BADMINTON,
            HealthConnectManager.mapSportTypeToExerciseType(SportType.BADMINTON)
        )
        assertEquals(
            ExerciseSessionRecord.EXERCISE_TYPE_WALKING,
            HealthConnectManager.mapSportTypeToExerciseType(SportType.WALKING)
        )
        assertEquals(
            ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING,
            HealthConnectManager.mapSportTypeToExerciseType(SportType.DUMBBELL)
        )
        assertEquals(
            ExerciseSessionRecord.EXERCISE_TYPE_STRETCHING,
            HealthConnectManager.mapSportTypeToExerciseType(SportType.REST)
        )
    }

    @Test
    fun isOwnAppOriginDetectsOwnPackageCaseInsensitively() {
        val ownPkg = "com.aistudio.antimager.kqxmpz"
        assertTrue(HealthConnectManager.isOwnAppOrigin(ownPkg, ownPkg))
        assertTrue(HealthConnectManager.isOwnAppOrigin("COM.AISTUDIO.ANTIMAGER.KQXMPZ", ownPkg))
        assertFalse(HealthConnectManager.isOwnAppOrigin("com.strava", ownPkg))
        assertFalse(HealthConnectManager.isOwnAppOrigin(null, ownPkg))
        assertFalse(HealthConnectManager.isOwnAppOrigin("   ", ownPkg))
    }
}
