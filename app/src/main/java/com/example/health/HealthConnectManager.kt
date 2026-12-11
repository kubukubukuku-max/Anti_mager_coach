package com.example.health

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.result.contract.ActivityResultContract
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.changes.UpsertionChange
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ChangesTokenRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.example.domain.DateTimeHelper
import com.example.model.SessionSource
import com.example.model.SportType
import com.example.model.WorkoutSession
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

enum class HealthConnectAvailability {
    AVAILABLE,
    UPDATE_REQUIRED,
    UNAVAILABLE
}

data class HealthSyncResult(
    val sessions: List<WorkoutSession>,
    val syncedAtMillis: Long,
    val didFullHistorySync: Boolean,
    val newChangesToken: String?,
    val usedChangesApi: Boolean
)

data class HealthRecoverySummary(
    val todaySteps: Long? = null,
    val avgStepsLast7Days: Long? = null,
    val lastNightSleepMinutes: Int? = null
) {
    val hasAnyMetric: Boolean
        get() = todaySteps != null || avgStepsLast7Days != null || lastNightSleepMinutes != null
}

class HealthConnectManager(private val context: Context) {

    /**
     * Core permissions strictly required to sync workouts from Health Connect.
     */
    val requiredPermissions: Set<String> = setOf(
        HealthPermission.getReadPermission(ExerciseSessionRecord::class),
        HealthPermission.getReadPermission(DistanceRecord::class),
        HealthPermission.getReadPermission(HeartRateRecord::class)
    )

    /**
     * Optional metric permissions that enrich workout records and AI recovery context when granted.
     */
    val optionalMetricPermissions: Set<String> = setOf(
        HealthPermission.getReadPermission(TotalCaloriesBurnedRecord::class),
        HealthPermission.getReadPermission(StepsRecord::class),
        HealthPermission.getReadPermission(SleepSessionRecord::class)
    )

    /**
     * Optional permission for writing completed in-app sessions back to Health Connect.
     */
    val writeExercisePermission: String =
        HealthPermission.getWritePermission(ExerciseSessionRecord::class)

    fun checkAvailability(): HealthConnectAvailability {
        return try {
            when (HealthConnectClient.getSdkStatus(context)) {
                HealthConnectClient.SDK_AVAILABLE -> HealthConnectAvailability.AVAILABLE
                HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> HealthConnectAvailability.UPDATE_REQUIRED
                else -> HealthConnectAvailability.UNAVAILABLE
            }
        } catch (_: Throwable) {
            HealthConnectAvailability.UNAVAILABLE
        }
    }

    fun createPermissionRequestContract(): ActivityResultContract<Set<String>, Set<String>> {
        return PermissionController.createRequestPermissionResultContract()
    }

    fun createInstallOrUpdateIntent(): Intent {
        val uriString = "market://details?id=$PROVIDER_PACKAGE_NAME&url=healthconnect%3A%2F%2Fonboarding"
        return Intent(Intent.ACTION_VIEW).apply {
            setPackage("com.android.vending")
            data = Uri.parse(uriString)
            putExtra("overlay", true)
            putExtra("callerId", context.packageName)
        }
    }

    private fun getClientOrNull(): HealthConnectClient? {
        return try {
            if (checkAvailability() == HealthConnectAvailability.AVAILABLE) {
                HealthConnectClient.getOrCreate(context)
            } else {
                null
            }
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Checks whether the core Health Connect permissions have been granted.
     */
    suspend fun hasAllPermissions(): Boolean {
        val client = getClientOrNull() ?: return false
        return try {
            val granted = client.permissionController.getGrantedPermissions()
            granted.containsAll(requiredPermissions)
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Safely checks which optional history & background permissions are supported by this device's
     * Health Connect SDK/provider version without crashing on older Android versions.
     */
    fun getSupportedOptionalAdvancedPermissions(): Set<String> {
        val client = getClientOrNull() ?: return emptySet()
        val supported = mutableSetOf<String>()
        try {
            if (client.features.getFeatureStatus(HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_HISTORY) ==
                HealthConnectFeatures.FEATURE_STATUS_AVAILABLE
            ) {
                supported.add(PERMISSION_READ_HEALTH_DATA_HISTORY)
            }
        } catch (_: Throwable) {
            // Device or Health Connect provider does not support history feature flag
        }
        try {
            if (client.features.getFeatureStatus(HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_IN_BACKGROUND) ==
                HealthConnectFeatures.FEATURE_STATUS_AVAILABLE
            ) {
                supported.add(PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND)
            }
        } catch (_: Throwable) {
            // Device or Health Connect provider does not support background read feature flag
        }
        return supported
    }

    /**
     * Returns missing optional history/background/calorie permissions to offer safely AFTER
     * core permissions have been granted (so basic sync is never blocked if unsupported).
     */
    suspend fun getMissingOptionalPermissions(): Set<String> {
        val client = getClientOrNull() ?: return emptySet()
        return try {
            val granted = client.permissionController.getGrantedPermissions()
            val candidateOptional = optionalMetricPermissions + getSupportedOptionalAdvancedPermissions()
            candidateOptional.filterNot { it in granted }.toSet()
        } catch (_: Throwable) {
            emptySet()
        }
    }

    suspend fun hasBackgroundReadPermission(): Boolean {
        val client = getClientOrNull() ?: return false
        return try {
            val granted = client.permissionController.getGrantedPermissions()
            PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND in granted
        } catch (_: Throwable) {
            false
        }
    }

    suspend fun hasHistoryReadPermission(): Boolean {
        val client = getClientOrNull() ?: return false
        return try {
            val granted = client.permissionController.getGrantedPermissions()
            PERMISSION_READ_HEALTH_DATA_HISTORY in granted
        } catch (_: Throwable) {
            false
        }
    }

    suspend fun hasWriteExercisePermission(): Boolean {
        val client = getClientOrNull() ?: return false
        return try {
            val granted = client.permissionController.getGrantedPermissions()
            writeExercisePermission in granted
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Reads optional daily steps (today + 7-day average) and recent sleep duration from
     * Health Connect when granted, returning null fields safely otherwise.
     */
    suspend fun readRecoverySummary(
        nowInstant: Instant = Instant.now(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): HealthRecoverySummary {
        val client = getClientOrNull() ?: return HealthRecoverySummary()
        val granted = runCatching {
            client.permissionController.getGrantedPermissions()
        }.getOrDefault(emptySet())

        val todayStart = nowInstant.atZone(zoneId).toLocalDate().atStartOfDay(zoneId).toInstant()
        val sevenDaysStart = todayStart.minus(6, ChronoUnit.DAYS)

        var todaySteps: Long? = null
        var avgSteps7d: Long? = null
        if (HealthPermission.getReadPermission(StepsRecord::class) in granted) {
            todaySteps = runCatching {
                val agg = client.aggregate(
                    AggregateRequest(
                        metrics = setOf(StepsRecord.COUNT_TOTAL),
                        timeRangeFilter = TimeRangeFilter.between(todayStart, nowInstant)
                    )
                )
                agg[StepsRecord.COUNT_TOTAL]?.takeIf { it > 0L }
            }.getOrNull()

            avgSteps7d = runCatching {
                val agg = client.aggregate(
                    AggregateRequest(
                        metrics = setOf(StepsRecord.COUNT_TOTAL),
                        timeRangeFilter = TimeRangeFilter.between(sevenDaysStart, nowInstant)
                    )
                )
                agg[StepsRecord.COUNT_TOTAL]
                    ?.let { it / 7L }
                    ?.takeIf { it > 0L }
            }.getOrNull()
        }

        var lastNightSleepMinutes: Int? = null
        if (HealthPermission.getReadPermission(SleepSessionRecord::class) in granted) {
            val sleepWindowStart = todayStart.minus(6, ChronoUnit.HOURS)
            lastNightSleepMinutes = runCatching {
                val agg = client.aggregate(
                    AggregateRequest(
                        metrics = setOf(SleepSessionRecord.SLEEP_DURATION_TOTAL),
                        timeRangeFilter = TimeRangeFilter.between(sleepWindowStart, nowInstant)
                    )
                )
                agg[SleepSessionRecord.SLEEP_DURATION_TOTAL]
                    ?.toMinutes()
                    ?.toInt()
                    ?.takeIf { it in 15..1440 }
            }.getOrNull()
        }

        return HealthRecoverySummary(
            todaySteps = todaySteps,
            avgStepsLast7Days = avgSteps7d,
            lastNightSleepMinutes = lastNightSleepMinutes
        )
    }

    /**
     * Writes an in-app completed [WorkoutSession] into Health Connect when write permission is granted,
     * returning the inserted Health Connect record ID (or `null` if skipped/failed).
     */
    suspend fun writeExerciseSession(session: WorkoutSession): String? {
        if (session.source == SessionSource.HEALTH) return null
        val client = getClientOrNull() ?: return null
        if (!hasWriteExercisePermission()) return null

        return runCatching {
            val startMillis = DateTimeHelper.parseIsoToMillis(session.startedAtIso)
                ?: System.currentTimeMillis()
            val startInstant = Instant.ofEpochMilli(startMillis)
            val safeDurationMin = session.durationMin.coerceIn(1, 1440)
            val endInstant = startInstant.plus(safeDurationMin.toLong(), ChronoUnit.MINUTES)
            val zoneId = ZoneId.systemDefault()
            val startOffset = zoneId.rules.getOffset(startInstant)
            val endOffset = zoneId.rules.getOffset(endInstant)

            val record = ExerciseSessionRecord(
                startTime = startInstant,
                startZoneOffset = startOffset,
                endTime = endInstant,
                endZoneOffset = endOffset,
                metadata = Metadata.manualEntry(),
                exerciseType = mapSportTypeToExerciseType(session.sportType),
                title = "Anti-Mager: ${session.sportType.displayName}",
                notes = session.notes
            )
            val response = client.insertRecords(listOf(record))
            response.recordIdsList.firstOrNull()?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    /**
     * Pulls either the full Health Connect workout history (up to 730 days / 2 years on first sync,
     * falling back safely to 30 days if the device enforces history-read permission) OR incremental
     * changes since the previous sync (using Health Connect `getChanges` token when valid, with a
     * timestamp range fallback).
     */
    suspend fun syncWorkoutsIncrementalOrFull(
        lastSyncMillis: Long?,
        fullHistoryCompleted: Boolean,
        changesToken: String?,
        forceFullHistory: Boolean = false
    ): Result<HealthSyncResult> {
        val client = getClientOrNull()
            ?: return Result.failure(
                IllegalStateException("Health Connect tidak tersedia di perangkat ini.")
            )

        return try {
            val nowInstant = Instant.now()
            val nowMillis = nowInstant.toEpochMilli()
            val historyGranted = hasHistoryReadPermission()

            // First sync or full 2-year history not yet completed (or user upgraded history permission)
            val shouldPullFullHistory = forceFullHistory ||
                lastSyncMillis == null ||
                (!fullHistoryCompleted && historyGranted)

            if (!shouldPullFullHistory && !changesToken.isNullOrBlank()) {
                val changesOutcome = readIncrementalViaChangesToken(client, changesToken)
                if (changesOutcome != null) {
                    val mapped = changesOutcome.records.mapNotNull { record ->
                        mapRecordToSession(client, record)
                    }
                    return Result.success(
                        HealthSyncResult(
                            sessions = mapped,
                            syncedAtMillis = nowMillis,
                            didFullHistorySync = fullHistoryCompleted,
                            newChangesToken = changesOutcome.nextToken,
                            usedChangesApi = true
                        )
                    )
                }
            }

            val (records, completedFull2YearPull) = if (shouldPullFullHistory) {
                readAllExerciseRecordsWithSafeHistoryFallback(client, nowInstant)
            } else {
                val sinceMillis = (lastSyncMillis ?: nowMillis) - TimeUnitHoursToMillis(INCREMENTAL_OVERLAP_HOURS)
                val startInstant = Instant.ofEpochMilli(sinceMillis.coerceAtLeast(0L))
                val incrementalRecords = readExerciseRecordsPaginated(client, startInstant, nowInstant)
                incrementalRecords to fullHistoryCompleted
            }

            val mappedSessions = records.mapNotNull { record ->
                mapRecordToSession(client, record)
            }

            val freshToken = runCatching {
                client.getChangesToken(
                    ChangesTokenRequest(recordTypes = setOf(ExerciseSessionRecord::class))
                )
            }.getOrNull()

            Result.success(
                HealthSyncResult(
                    sessions = mappedSessions,
                    syncedAtMillis = nowMillis,
                    didFullHistorySync = completedFull2YearPull,
                    newChangesToken = freshToken,
                    usedChangesApi = false
                )
            )
        } catch (e: SecurityException) {
            Result.failure(
                SecurityException("Izin Health Connect belum diberikan.", e)
            )
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException(
                    "Gagal menyinkronkan data Health Connect: ${e.localizedMessage ?: "Kesalahan tidak diketahui"}",
                    e
                )
            )
        }
    }

    /**
     * Backward-compatible convenience entry point that runs full/incremental sync.
     */
    suspend fun syncLast14DaysWorkouts(): Result<List<WorkoutSession>> {
        return syncWorkoutsIncrementalOrFull(
            lastSyncMillis = null,
            fullHistoryCompleted = false,
            changesToken = null
        ).map { it.sessions }
    }

    private data class ChangesReadOutcome(
        val records: List<ExerciseSessionRecord>,
        val nextToken: String
    )

    private suspend fun readIncrementalViaChangesToken(
        client: HealthConnectClient,
        initialToken: String
    ): ChangesReadOutcome? {
        return try {
            var currentToken = initialToken
            val collected = mutableListOf<ExerciseSessionRecord>()
            var pages = 0
            do {
                val response = client.getChanges(currentToken)
                if (response.changesTokenExpired) {
                    return null
                }
                response.changes.forEach { change ->
                    if (change is UpsertionChange) {
                        val exercise = change.record as? ExerciseSessionRecord
                        if (exercise != null) {
                            collected.add(exercise)
                        }
                    }
                }
                currentToken = response.nextChangesToken
                pages++
            } while (response.hasMore && pages < MAX_PAGINATION_PAGES)
            ChangesReadOutcome(records = collected, nextToken = currentToken)
        } catch (_: Throwable) {
            null
        }
    }

    private suspend fun readAllExerciseRecordsWithSafeHistoryFallback(
        client: HealthConnectClient,
        endTime: Instant
    ): Pair<List<ExerciseSessionRecord>, Boolean> {
        val twoYearsAgo = endTime.minus(FULL_HISTORY_LOOKBACK_DAYS, ChronoUnit.DAYS)
        return try {
            val records = readExerciseRecordsPaginated(client, twoYearsAgo, endTime)
            val historyGranted = hasHistoryReadPermission()
            records to (historyGranted || records.any { it.startTime.isBefore(endTime.minus(31, ChronoUnit.DAYS)) })
        } catch (_: SecurityException) {
            // Android Health Connect restricts >30 days when READ_HEALTH_DATA_HISTORY is not granted.
            // Fall back smoothly to the last 30 days so sync always succeeds.
            val thirtyDaysAgo = endTime.minus(STANDARD_HISTORY_FALLBACK_DAYS, ChronoUnit.DAYS)
            val recentRecords = readExerciseRecordsPaginated(client, thirtyDaysAgo, endTime)
            recentRecords to false
        }
    }

    private suspend fun readExerciseRecordsPaginated(
        client: HealthConnectClient,
        startTime: Instant,
        endTime: Instant
    ): List<ExerciseSessionRecord> {
        val allRecords = mutableListOf<ExerciseSessionRecord>()
        var pageToken: String? = null
        var pageCount = 0
        do {
            val response = client.readRecords(
                ReadRecordsRequest(
                    recordType = ExerciseSessionRecord::class,
                    timeRangeFilter = TimeRangeFilter.between(startTime, endTime),
                    pageToken = pageToken
                )
            )
            allRecords.addAll(response.records)
            pageToken = response.pageToken
            pageCount++
        } while (!pageToken.isNullOrBlank() && pageCount < MAX_PAGINATION_PAGES)
        return allRecords
    }

    private suspend fun mapRecordToSession(
        client: HealthConnectClient,
        record: ExerciseSessionRecord
    ): WorkoutSession? {
        if (isOwnAppOrigin(record.metadata.dataOrigin.packageName, context.packageName)) {
            return null
        }
        val sportType = mapExerciseTypeToSportType(record.exerciseType) ?: return null
        val durationMin = Duration.between(record.startTime, record.endTime)
            .toMinutes()
            .toInt()
            .coerceIn(1, 1440)

        val distanceKm = readDistanceKmForSession(client, record.startTime, record.endTime)
        val avgHr = readAvgHeartRateForSession(client, record.startTime, record.endTime)
        val caloriesKcal = readCaloriesForSession(client, record.startTime, record.endTime)

        val externalId = record.metadata.id.takeIf { it.isNotBlank() }
            ?: "hc_${record.startTime.toEpochMilli()}_${record.exerciseType}"

        val startedAtIso = record.startTime
            .atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)

        val notes = listOfNotNull(
            record.title?.trim()?.takeIf { it.isNotEmpty() },
            record.notes?.trim()?.takeIf { it.isNotEmpty() }
        ).distinct().joinToString(" — ").takeIf { it.isNotEmpty() }

        return WorkoutSession(
            id = "hc_$externalId",
            externalId = externalId,
            sportType = sportType,
            source = SessionSource.HEALTH,
            startedAtIso = startedAtIso,
            durationMin = durationMin,
            distanceKm = distanceKm,
            avgHr = avgHr,
            caloriesKcal = caloriesKcal,
            rpe = DEFAULT_SYNCED_RPE,
            notes = notes
        )
    }

    private suspend fun readDistanceKmForSession(
        client: HealthConnectClient,
        startTime: Instant,
        endTime: Instant
    ): Double? {
        return runCatching {
            val aggregate = client.aggregate(
                AggregateRequest(
                    metrics = setOf(DistanceRecord.DISTANCE_TOTAL),
                    timeRangeFilter = TimeRangeFilter.between(startTime, endTime)
                )
            )
            aggregate[DistanceRecord.DISTANCE_TOTAL]
                ?.inKilometers
                ?.takeIf { it > 0.05 }
        }.getOrNull()
    }

    private suspend fun readAvgHeartRateForSession(
        client: HealthConnectClient,
        startTime: Instant,
        endTime: Instant
    ): Int? {
        return runCatching {
            val aggregate = client.aggregate(
                AggregateRequest(
                    metrics = setOf(HeartRateRecord.BPM_AVG),
                    timeRangeFilter = TimeRangeFilter.between(startTime, endTime)
                )
            )
            aggregate[HeartRateRecord.BPM_AVG]
                ?.toInt()
                ?.takeIf { it in 35..230 }
        }.getOrNull()
    }

    private suspend fun readCaloriesForSession(
        client: HealthConnectClient,
        startTime: Instant,
        endTime: Instant
    ): Int? {
        return runCatching {
            val aggregate = client.aggregate(
                AggregateRequest(
                    metrics = setOf(TotalCaloriesBurnedRecord.ENERGY_TOTAL),
                    timeRangeFilter = TimeRangeFilter.between(startTime, endTime)
                )
            )
            aggregate[TotalCaloriesBurnedRecord.ENERGY_TOTAL]
                ?.inKilocalories
                ?.toInt()
                ?.takeIf { it in 5..10_000 }
        }.getOrNull()
    }

    private fun TimeUnitHoursToMillis(hours: Long): Long = hours * 60L * 60L * 1000L

    companion object {
        const val PROVIDER_PACKAGE_NAME = "com.google.android.apps.healthdata"
        const val DEFAULT_SYNCED_RPE = 5

        const val PERMISSION_READ_HEALTH_DATA_HISTORY =
            "android.permission.health.READ_HEALTH_DATA_HISTORY"
        const val PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND =
            "android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND"

        const val FULL_HISTORY_LOOKBACK_DAYS = 730L
        const val STANDARD_HISTORY_FALLBACK_DAYS = 30L
        const val INCREMENTAL_OVERLAP_HOURS = 24L
        const val FOREGROUND_AUTO_SYNC_THROTTLE_MS = 5L * 60L * 1000L
        private const val MAX_PAGINATION_PAGES = 40

        /**
         * Returns true when a Health Connect record originated from this app itself so it is not re-imported as duplicate.
         */
        fun isOwnAppOrigin(originPackageName: String?, appPackageName: String): Boolean {
            return !originPackageName.isNullOrBlank() &&
                originPackageName.equals(appPackageName, ignoreCase = true)
        }

        /**
         * Determines whether foreground ON_RESUME auto-sync should execute based on the 5-minute throttle.
         */
        fun shouldRunForegroundAutoSync(
            lastSyncMillis: Long?,
            nowMillis: Long = System.currentTimeMillis(),
            throttleMs: Long = FOREGROUND_AUTO_SYNC_THROTTLE_MS
        ): Boolean {
            if (lastSyncMillis == null || lastSyncMillis <= 0L) return true
            val elapsed = nowMillis - lastSyncMillis
            return elapsed >= throttleMs || elapsed < 0L
        }

        fun mapExerciseTypeToSportType(exerciseType: Int): SportType? {
            return when (exerciseType) {
                ExerciseSessionRecord.EXERCISE_TYPE_RUNNING,
                ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL -> SportType.RUNNING

                ExerciseSessionRecord.EXERCISE_TYPE_BADMINTON -> SportType.BADMINTON

                ExerciseSessionRecord.EXERCISE_TYPE_WALKING,
                ExerciseSessionRecord.EXERCISE_TYPE_HIKING -> SportType.WALKING

                ExerciseSessionRecord.EXERCISE_TYPE_WEIGHTLIFTING,
                ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING,
                ExerciseSessionRecord.EXERCISE_TYPE_CALISTHENICS,
                ExerciseSessionRecord.EXERCISE_TYPE_HIGH_INTENSITY_INTERVAL_TRAINING,
                ExerciseSessionRecord.EXERCISE_TYPE_BOOT_CAMP -> SportType.DUMBBELL

                ExerciseSessionRecord.EXERCISE_TYPE_GUIDED_BREATHING,
                ExerciseSessionRecord.EXERCISE_TYPE_STRETCHING,
                ExerciseSessionRecord.EXERCISE_TYPE_YOGA -> SportType.REST

                else -> SportType.WALKING
            }
        }

        fun mapSportTypeToExerciseType(sportType: SportType): Int {
            return when (sportType) {
                SportType.RUNNING -> ExerciseSessionRecord.EXERCISE_TYPE_RUNNING
                SportType.BADMINTON -> ExerciseSessionRecord.EXERCISE_TYPE_BADMINTON
                SportType.WALKING -> ExerciseSessionRecord.EXERCISE_TYPE_WALKING
                SportType.DUMBBELL -> ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING
                SportType.REST -> ExerciseSessionRecord.EXERCISE_TYPE_STRETCHING
            }
        }
    }
}
