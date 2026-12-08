package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.local.WorkoutDatabase
import com.example.data.local.WorkoutEntityMapper
import com.example.data.local.WorkoutEvaluationDao
import com.example.data.local.WorkoutEvaluationMapper
import com.example.data.local.WorkoutSessionDao
import com.example.domain.DateTimeHelper
import com.example.model.AthleteProfile
import com.example.model.CachedDailyCoachPlan
import com.example.model.WorkoutEvaluation
import com.example.model.WorkoutSession
import com.example.ui.theme.AppThemeMode
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val Context.workoutDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "anti_mager_coach_prefs"
)

data class ReminderSettings(
    val enabled: Boolean = false,
    val hour: Int = 7,
    val minute: Int = 30
)

data class HealthSyncMetadata(
    val lastSyncMillis: Long? = null,
    val fullHistoryCompleted: Boolean = false,
    val changesToken: String? = null
)

class WorkoutRepository(
    private val context: Context,
    private val workoutDao: WorkoutSessionDao = WorkoutDatabase.getInstance(context).workoutSessionDao(),
    private val evaluationDao: WorkoutEvaluationDao = WorkoutDatabase.getInstance(context).workoutEvaluationDao()
) {

    private val legacySessionsJsonKey = stringPreferencesKey("workout_sessions_json")
    private val migratedToRoomKey = booleanPreferencesKey("migrated_sessions_to_room_v1")
    private val themeModeKey = stringPreferencesKey("app_theme_mode")
    private val reminderEnabledKey = booleanPreferencesKey("daily_reminder_enabled")
    private val reminderHourKey = intPreferencesKey("daily_reminder_hour")
    private val reminderMinuteKey = intPreferencesKey("daily_reminder_minute")
    private val lastHealthSyncMillisKey = longPreferencesKey("health_last_auto_sync_millis")
    private val healthFullHistorySyncedKey = booleanPreferencesKey("health_full_history_synced_v1")
    private val healthChangesTokenKey = stringPreferencesKey("health_changes_token_v1")
    private val healthWriteBackEnabledKey = booleanPreferencesKey("health_connect_write_back_enabled_v1")
    private val athleteProfileJsonKey = stringPreferencesKey("athlete_profile_json_v1")
    private val cachedDailyPlanJsonKey = stringPreferencesKey("cached_daily_coach_plan_json_v1")

    private val migrationMutex = Mutex()
    @Volatile
    private var migrationChecked = false

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val sessionListType = Types.newParameterizedType(
        List::class.java,
        WorkoutSession::class.java
    )
    private val sessionListAdapter = moshi.adapter<List<WorkoutSession>>(sessionListType)
        .indent("  ")
    private val athleteProfileAdapter = moshi.adapter(AthleteProfile::class.java)
    private val cachedDailyPlanAdapter = moshi.adapter(CachedDailyCoachPlan::class.java)

    private val safePreferencesFlow: Flow<Preferences> = context.workoutDataStore.data
        .catch { emit(emptyPreferences()) }

    val themeModeFlow: Flow<AppThemeMode> = safePreferencesFlow
        .map { preferences ->
            AppThemeMode.fromStorageKey(preferences[themeModeKey])
        }

    val reminderSettingsFlow: Flow<ReminderSettings> = safePreferencesFlow
        .map { preferences ->
            ReminderSettings(
                enabled = preferences[reminderEnabledKey] ?: false,
                hour = (preferences[reminderHourKey] ?: 7).coerceIn(0, 23),
                minute = (preferences[reminderMinuteKey] ?: 30).coerceIn(0, 59)
            )
        }

    val lastHealthSyncMillisFlow: Flow<Long?> = safePreferencesFlow
        .map { preferences ->
            preferences[lastHealthSyncMillisKey]?.takeIf { it > 0L }
        }

    val healthConnectWriteBackEnabledFlow: Flow<Boolean> = safePreferencesFlow
        .map { preferences ->
            preferences[healthWriteBackEnabledKey] ?: false
        }

    suspend fun setHealthConnectWriteBackEnabled(enabled: Boolean) {
        context.workoutDataStore.edit { prefs ->
            prefs[healthWriteBackEnabledKey] = enabled
        }
    }

    val athleteProfileFlow: Flow<AthleteProfile> = safePreferencesFlow
        .map { preferences ->
            val raw = preferences[athleteProfileJsonKey]
            if (raw.isNullOrBlank()) {
                AthleteProfile()
            } else {
                try {
                    athleteProfileAdapter.fromJson(raw)?.normalized() ?: AthleteProfile()
                } catch (_: Exception) {
                    AthleteProfile()
                }
            }
        }

    val recentEvaluationsFlow: Flow<List<WorkoutEvaluation>> =
        evaluationDao.observeRecentEvaluations(limit = 5).map { list ->
            list.map { WorkoutEvaluationMapper.toDomain(it) }
        }

    suspend fun getAthleteProfileOnce(): AthleteProfile = athleteProfileFlow.first()

    suspend fun saveAthleteProfile(profile: AthleteProfile) {
        val clean = profile.normalized()
        context.workoutDataStore.edit { prefs ->
            prefs[athleteProfileJsonKey] = athleteProfileAdapter.toJson(clean)
        }
    }

    suspend fun getCachedDailyCoachPlan(): CachedDailyCoachPlan? {
        val raw = safePreferencesFlow.first()[cachedDailyPlanJsonKey] ?: return null
        return try {
            cachedDailyPlanAdapter.fromJson(raw)
        } catch (_: Exception) {
            null
        }
    }

    suspend fun saveCachedDailyCoachPlan(cached: CachedDailyCoachPlan) {
        context.workoutDataStore.edit { prefs ->
            prefs[cachedDailyPlanJsonKey] = cachedDailyPlanAdapter.toJson(cached)
        }
    }

    suspend fun clearCachedDailyCoachPlan() {
        context.workoutDataStore.edit { prefs ->
            prefs.remove(cachedDailyPlanJsonKey)
        }
    }

    suspend fun addWorkoutEvaluation(evaluation: WorkoutEvaluation) {
        evaluationDao.upsertEvaluation(WorkoutEvaluationMapper.toEntity(evaluation))
    }

    suspend fun getRecentEvaluationsOnce(limit: Int = 5): List<WorkoutEvaluation> {
        return evaluationDao.getRecentEvaluationsOnce(limit).map {
            WorkoutEvaluationMapper.toDomain(it)
        }
    }

    suspend fun getAllEvaluationsOnce(): List<WorkoutEvaluation> {
        return evaluationDao.getAllEvaluationsOnce().map {
            WorkoutEvaluationMapper.toDomain(it)
        }
    }

    suspend fun replaceAllEvaluations(evaluations: List<WorkoutEvaluation>) {
        evaluationDao.deleteAll()
        if (evaluations.isEmpty()) return
        evaluationDao.upsertAll(
            evaluations.distinctBy { it.id }.map { WorkoutEvaluationMapper.toEntity(it) }
        )
    }

    suspend fun mergeEvaluations(incoming: List<WorkoutEvaluation>): Int {
        if (incoming.isEmpty()) return 0
        val existingIds = evaluationDao.getAllEvaluationsOnce().map { it.id }.toSet()
        val newOnes = incoming
            .distinctBy { it.id }
            .filter { it.id !in existingIds }
        if (newOnes.isEmpty()) return 0
        evaluationDao.upsertAll(newOnes.map { WorkoutEvaluationMapper.toEntity(it) })
        return newOnes.size
    }

    suspend fun getHealthSyncMetadata(): HealthSyncMetadata {
        val prefs = safePreferencesFlow.first()
        return HealthSyncMetadata(
            lastSyncMillis = prefs[lastHealthSyncMillisKey]?.takeIf { it > 0L },
            fullHistoryCompleted = prefs[healthFullHistorySyncedKey] ?: false,
            changesToken = prefs[healthChangesTokenKey]?.takeIf { it.isNotBlank() }
        )
    }

    suspend fun updateHealthSyncMetadata(
        lastSyncMillis: Long,
        fullHistoryCompleted: Boolean? = null,
        changesToken: String? = null
    ) {
        context.workoutDataStore.edit { prefs ->
            prefs[lastHealthSyncMillisKey] = lastSyncMillis
            if (fullHistoryCompleted != null) {
                prefs[healthFullHistorySyncedKey] = fullHistoryCompleted
            }
            if (changesToken != null) {
                if (changesToken.isBlank()) {
                    prefs.remove(healthChangesTokenKey)
                } else {
                    prefs[healthChangesTokenKey] = changesToken
                }
            }
        }
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.workoutDataStore.edit { prefs ->
            prefs[themeModeKey] = mode.storageKey
        }
    }

    suspend fun saveReminderSettings(settings: ReminderSettings) {
        context.workoutDataStore.edit { prefs ->
            prefs[reminderEnabledKey] = settings.enabled
            prefs[reminderHourKey] = settings.hour.coerceIn(0, 23)
            prefs[reminderMinuteKey] = settings.minute.coerceIn(0, 59)
        }
    }

    /**
     * One-time seamless migration of legacy DataStore workout sessions into Room so users
     * upgrading from v1.1.x keep all their existing sessions without losing a single record.
     */
    private suspend fun ensureMigratedFromLegacyDataStore() {
        if (migrationChecked) return
        migrationMutex.withLock {
            if (migrationChecked) return
            try {
                val prefs = safePreferencesFlow.first()
                val alreadyMigrated = prefs[migratedToRoomKey] ?: false
                if (!alreadyMigrated) {
                    val legacyRaw = prefs[legacySessionsJsonKey]
                    val legacySessions = parseSessionsSafely(legacyRaw)
                    if (legacySessions.isNotEmpty()) {
                        for (session in legacySessions) {
                            val entity = WorkoutEntityMapper.toEntity(session)
                            val existingByHc = entity.healthConnectId?.let {
                                workoutDao.findByHealthConnectId(it)
                            }
                            if (existingByHc == null) {
                                workoutDao.insertIgnore(entity)
                            }
                        }
                    }
                    context.workoutDataStore.edit { editPrefs ->
                        editPrefs[migratedToRoomKey] = true
                    }
                }
            } catch (_: Exception) {
                // Non-fatal: Room remains usable even if legacy DataStore cannot be read
            } finally {
                migrationChecked = true
            }
        }
    }

    /**
     * Emits all locally stored Room sessions sorted newest-first.
     * Starts strictly empty on fresh install (never inserts dummy data).
     */
    val sessionsFlow: Flow<List<WorkoutSession>> = flow {
        ensureMigratedFromLegacyDataStore()
        emitAll(
            workoutDao.observeAllSessions().map { entities ->
                entities.map { WorkoutEntityMapper.toDomain(it) }
            }
        )
    }

    suspend fun getAllSessionsOnce(): List<WorkoutSession> {
        ensureMigratedFromLegacyDataStore()
        return workoutDao.getAllSessionsOnce().map { WorkoutEntityMapper.toDomain(it) }
    }

    suspend fun addSession(session: WorkoutSession) {
        ensureMigratedFromLegacyDataStore()
        val entity = WorkoutEntityMapper.toEntity(session)
        val existingByHc = entity.healthConnectId?.let { workoutDao.findByHealthConnectId(it) }
        if (existingByHc != null) {
            workoutDao.upsertSession(entity.copy(id = existingByHc.id))
        } else {
            workoutDao.upsertSession(entity)
        }
    }

    suspend fun updateSession(updated: WorkoutSession) {
        ensureMigratedFromLegacyDataStore()
        workoutDao.upsertSession(WorkoutEntityMapper.toEntity(updated))
    }

    suspend fun deleteSession(sessionId: String) {
        ensureMigratedFromLegacyDataStore()
        workoutDao.deleteById(sessionId)
    }

    /**
     * Inserts newly synced sessions and updates existing ones matched by unique `healthConnectId`
     * (`externalId`) or `id`, preserving user-edited RPE/notes if already present.
     * Returns count of newly inserted sessions.
     */
    suspend fun upsertSyncedSessions(syncedSessions: List<WorkoutSession>): Int {
        if (syncedSessions.isEmpty()) return 0
        ensureMigratedFromLegacyDataStore()
        var newInsertedCount = 0

        for (incoming in syncedSessions) {
            val hcId = incoming.externalId?.trim()?.takeIf { it.isNotEmpty() }
            val existingEntity = (hcId?.let { workoutDao.findByHealthConnectId(it) })
                ?: workoutDao.findById(incoming.id)

            if (existingEntity != null) {
                val merged = existingEntity.copy(
                    healthConnectId = existingEntity.healthConnectId ?: hcId,
                    durationMin = incoming.durationMin.coerceIn(1, 1440),
                    distanceKm = incoming.distanceKm ?: existingEntity.distanceKm,
                    avgHr = incoming.avgHr ?: existingEntity.avgHr,
                    caloriesKcal = incoming.caloriesKcal ?: existingEntity.caloriesKcal,
                    notes = existingEntity.notes ?: incoming.notes
                )
                workoutDao.upsertSession(merged)
            } else {
                val insertedRowId = workoutDao.insertIgnore(WorkoutEntityMapper.toEntity(incoming))
                if (insertedRowId != -1L) {
                    newInsertedCount++
                }
            }
        }

        return newInsertedCount
    }

    suspend fun clearAllSessions() {
        ensureMigratedFromLegacyDataStore()
        workoutDao.deleteAll()
    }

    suspend fun mergeImportedSessions(incomingSessions: List<WorkoutSession>): Int {
        if (incomingSessions.isEmpty()) return 0
        ensureMigratedFromLegacyDataStore()
        var addedCount = 0
        for (item in incomingSessions) {
            val hcId = item.externalId?.trim()?.takeIf { it.isNotEmpty() }
            val existsByHc = hcId != null && workoutDao.findByHealthConnectId(hcId) != null
            val existsById = workoutDao.findById(item.id) != null
            if (!existsByHc && !existsById && item.durationMin > 0) {
                val inserted = workoutDao.insertIgnore(WorkoutEntityMapper.toEntity(item))
                if (inserted != -1L) {
                    addedCount++
                }
            }
        }
        return addedCount
    }

    suspend fun replaceAllSessions(sessions: List<WorkoutSession>) {
        ensureMigratedFromLegacyDataStore()
        workoutDao.deleteAll()
        if (sessions.isEmpty()) return

        val seenHcIds = mutableSetOf<String>()
        val dedupedEntities = sessions
            .distinctBy { it.id }
            .sortedByDescending { DateTimeHelper.parseIsoToMillis(it.startedAtIso) ?: 0L }
            .mapNotNull { session ->
                val entity = WorkoutEntityMapper.toEntity(session)
                val hcId = entity.healthConnectId
                if (hcId != null && !seenHcIds.add(hcId)) {
                    null
                } else {
                    entity
                }
            }
        workoutDao.upsertAll(dedupedEntities)
    }

    suspend fun exportSessionsJson(): String {
        val current = getAllSessionsOnce()
        return sessionListAdapter.toJson(current)
    }

    fun serializeSessionsJson(sessions: List<WorkoutSession>): String {
        return sessionListAdapter.toJson(sessions)
    }

    fun parseSessionsJson(rawJson: String): Result<List<WorkoutSession>> {
        return try {
            val trimmed = rawJson.trim()
            if (trimmed.isEmpty()) {
                return Result.failure(IllegalArgumentException("JSON masih kosong."))
            }
            val parsed = sessionListAdapter.fromJson(trimmed)
                ?: return Result.failure(IllegalArgumentException("Format JSON tidak valid."))
            val sanitized = parsed
                .filter { it.durationMin > 0 }
                .map { item ->
                    item.copy(
                        rpe = item.rpe.coerceIn(1, 10),
                        durationMin = item.durationMin.coerceIn(1, 1440)
                    )
                }
            Result.success(sanitized)
        } catch (_: Exception) {
            Result.failure(
                IllegalArgumentException(
                    "Gagal membaca JSON. Pastikan format array WorkoutSession sudah benar."
                )
            )
        }
    }

    /**
     * Imports a JSON array of [WorkoutSession] and merges with existing sessions,
     * skipping duplicates by `id` or non-blank `externalId` (`healthConnectId`).
     */
    suspend fun importSessionsFromJson(rawJson: String): Result<Int> {
        return try {
            val parsed = parseSessionsJson(rawJson).getOrElse { return Result.failure(it) }
            ensureMigratedFromLegacyDataStore()
            var addedCount = 0
            for (item in parsed) {
                val hcId = item.externalId?.trim()?.takeIf { it.isNotEmpty() }
                val existsByHc = hcId != null && workoutDao.findByHealthConnectId(hcId) != null
                val existsById = workoutDao.findById(item.id) != null
                if (!existsByHc && !existsById && item.durationMin > 0) {
                    val inserted = workoutDao.insertIgnore(WorkoutEntityMapper.toEntity(item))
                    if (inserted != -1L) {
                        addedCount++
                    }
                }
            }
            Result.success(addedCount)
        } catch (_: Exception) {
            Result.failure(
                IllegalArgumentException(
                    "Gagal membaca JSON. Pastikan format array WorkoutSession sudah benar."
                )
            )
        }
    }

    private fun parseSessionsSafely(rawJson: String?): List<WorkoutSession> {
        if (rawJson.isNullOrBlank()) return emptyList()
        return try {
            sessionListAdapter.fromJson(rawJson)
                ?.sortedByDescending { DateTimeHelper.parseIsoToMillis(it.startedAtIso) ?: 0L }
                ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }
}
