package com.example.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.AiCoachService
import com.example.AiProvider
import com.example.BuildConfig
import com.example.DailySuggestionsResult
import com.example.ReminderScheduler
import com.example.WeeklyReviewResult
import com.example.data.AppBackupCodec
import com.example.data.AppBackupSnapshot
import com.example.data.FirebaseRepository
import com.example.data.GeminiApiKeyStore
import com.example.data.ReminderSettings
import com.example.data.WorkoutRepository
import com.example.domain.CoachingEngine
import com.example.domain.DateTimeHelper
import com.example.domain.GreetingPeriod
import com.example.health.HealthConnectAvailability
import com.example.health.HealthConnectManager
import com.example.model.ActiveWorkoutState
import com.example.model.DailyRecommendation
import com.example.model.DumbbellItem
import com.example.model.SessionSource
import com.example.model.SportType
import com.example.model.SuggestionOption
import com.example.model.TodayStatus
import com.example.model.WeeklyRhythmSummary
import com.example.model.WorkoutSession
import com.example.ui.theme.AppThemeMode
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

enum class CloudSyncStatus {
    LOADING,
    SYNCED,
    SYNCING,
    ERROR
}

sealed interface WeeklyReviewUiState {
    data object Idle : WeeklyReviewUiState
    data object Loading : WeeklyReviewUiState
    data object MissingApiKey : WeeklyReviewUiState
    data class Success(val reviewText: String) : WeeklyReviewUiState
    data class Error(val message: String) : WeeklyReviewUiState
}

private sealed interface CloudSessionsStreamState {
    data object Loading : CloudSessionsStreamState
    data class Success(val sessions: List<WorkoutSession>) : CloudSessionsStreamState
    data class Error(val message: String) : CloudSessionsStreamState
}

data class CoachUiState(
    val greetingPeriod: GreetingPeriod = DateTimeHelper.getGreetingPeriod(),
    val todayStatus: TodayStatus = TodayStatus.FRESH,
    val allSessions: List<WorkoutSession> = emptyList(),
    val recentSessions: List<WorkoutSession> = emptyList(),
    val weeklyRhythm: WeeklyRhythmSummary = CoachingEngine.computeWeeklyRhythm(emptyList()),
    val recommendation: DailyRecommendation = CoachingEngine.generateDailyRecommendation(
        sessions = emptyList(),
        todayStatus = TodayStatus.FRESH
    ),
    val themeMode: AppThemeMode = AppThemeMode.WARM_CREAM,
    val reminderSettings: ReminderSettings = ReminderSettings(),
    val userDisplayName: String? = null,
    val userEmail: String? = null,
    val isCloudSyncEnabled: Boolean = false,
    val cloudSyncStatus: CloudSyncStatus = CloudSyncStatus.LOADING,
    val cloudErrorMessage: String? = null,
    val isSyncingHealthConnect: Boolean = false,
    val healthConnectStatusMessage: String? = null,
    val lastHealthAutoSyncMillis: Long? = null,
    val snackbarMessage: String? = null,
    val activeWorkout: ActiveWorkoutState? = null,
    val aiProvider: AiProvider = AiProvider.GROQ,
    val activeAiApiKey: String = "",
    val groqModelName: String = AiCoachService.GROQ_MODEL_NAME,
    val isLoadingAiSuggestions: Boolean = false,
    val weeklyReviewState: WeeklyReviewUiState = WeeklyReviewUiState.Idle
) {
    val hasAiApiKey: Boolean
        get() = activeAiApiKey.isNotBlank()
}

class CoachViewModel(
    private val currentUserId: String?,
    private val userDisplayName: String?,
    private val userEmail: String?,
    private val localRepository: WorkoutRepository,
    private val firebaseRepository: FirebaseRepository?,
    val healthConnectManager: HealthConnectManager,
    private val reminderScheduler: ReminderScheduler,
    private val geminiApiKeyStore: GeminiApiKeyStore
) : ViewModel() {

    private val isCloudMode: Boolean = firebaseRepository != null && !currentUserId.isNullOrBlank()

    private val selectedStatus = MutableStateFlow(TodayStatus.FRESH)
    private val isSyncingCloud = MutableStateFlow(false)
    private val isSyncingHealthConnect = MutableStateFlow(false)
    private val healthConnectStatusMessage = MutableStateFlow<String?>(null)
    private val snackbarMessage = MutableStateFlow<String?>(null)
    private val activeWorkout = MutableStateFlow<ActiveWorkoutState?>(null)
    private val selectedAiProvider = MutableStateFlow(geminiApiKeyStore.getSelectedProvider())
    private val activeAiApiKey = MutableStateFlow(geminiApiKeyStore.getApiKey(selectedAiProvider.value))
    private val groqModelName = MutableStateFlow(geminiApiKeyStore.getGroqModel())
    private val aiRecommendationsCache = MutableStateFlow<Map<TodayStatus, DailyRecommendation>>(emptyMap())
    private val isLoadingAiSuggestions = MutableStateFlow(false)
    private val weeklyReviewState = MutableStateFlow<WeeklyReviewUiState>(WeeklyReviewUiState.Idle)

    // In Cloud Mode: observes Firestore with two-tier Flow error handling.
    // In Local Mode (when google-services.json is absent): observes DataStore sessions directly.
    private val cloudSessionsState: StateFlow<CloudSessionsStreamState> =
        if (firebaseRepository != null && !currentUserId.isNullOrBlank()) {
            firebaseRepository.observeWorkoutSessions(currentUserId)
                .map<List<WorkoutSession>, CloudSessionsStreamState> { sessions ->
                    CloudSessionsStreamState.Success(sessions)
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val rootError = firestoreError ?: error
                    Log.w(TAG, "Error observing cloud workouts", rootError)
                    emit(
                        CloudSessionsStreamState.Error(
                            rootError.localizedMessage
                                ?: "Gagal memuat data cloud. Periksa koneksi internetmu."
                        )
                    )
                }
                .stateIn(
                    scope = viewModelScope,
                    started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                    initialValue = CloudSessionsStreamState.Loading
                )
        } else {
            localRepository.sessionsFlow
                .map<List<WorkoutSession>, CloudSessionsStreamState> { sessions ->
                    CloudSessionsStreamState.Success(sessions)
                }
                .catch { error ->
                    if (error is CancellationException) throw error
                    Log.w(TAG, "Error observing local workouts", error)
                    emit(CloudSessionsStreamState.Success(emptyList()))
                }
                .stateIn(
                    scope = viewModelScope,
                    started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                    initialValue = CloudSessionsStreamState.Success(emptyList())
                )
        }

    private val baseFlow = combine(
        cloudSessionsState,
        selectedStatus,
        localRepository.themeModeFlow
    ) { streamState, status, themeMode ->
        Triple(streamState, status, themeMode)
    }

    private data class SyncUiFlags(
        val isCloudSyncing: Boolean,
        val isHealthSyncing: Boolean,
        val healthStatusMessage: String?,
        val lastHealthAutoSyncMillis: Long?
    )

    private val syncFlagsFlow = combine(
        isSyncingCloud,
        isSyncingHealthConnect,
        healthConnectStatusMessage,
        localRepository.lastHealthSyncMillisFlow
    ) { cloudSyncing, hcSyncing, hcMessage, lastHcSyncMillis ->
        SyncUiFlags(cloudSyncing, hcSyncing, hcMessage, lastHcSyncMillis)
    }

    private data class AiUiSnapshot(
        val provider: AiProvider,
        val apiKey: String,
        val groqModel: String,
        val cachedMap: Map<TodayStatus, DailyRecommendation>,
        val isLoadingSuggestions: Boolean,
        val weeklyReview: WeeklyReviewUiState
    )

    private val aiConfigFlow = combine(
        selectedAiProvider,
        activeAiApiKey,
        groqModelName
    ) { provider, key, model ->
        Triple(provider, key, model)
    }

    private val aiStateFlow = combine(
        aiConfigFlow,
        aiRecommendationsCache,
        isLoadingAiSuggestions,
        weeklyReviewState
    ) { (provider, key, model), cache, loadingAi, review ->
        AiUiSnapshot(provider, key, model, cache, loadingAi, review)
    }

    private val overlayFlow = combine(
        snackbarMessage,
        activeWorkout,
        aiStateFlow
    ) { message, liveWorkout, aiSnapshot ->
        Triple(message, liveWorkout, aiSnapshot)
    }

    val uiState: StateFlow<CoachUiState> = combine(
        baseFlow,
        localRepository.reminderSettingsFlow,
        syncFlagsFlow,
        overlayFlow
    ) { (streamState, status, themeMode), reminderSettings, syncFlags, (message, liveWorkout, aiSnapshot) ->
        val nowMillis = System.currentTimeMillis()
        val sessions = when (streamState) {
            is CloudSessionsStreamState.Success -> streamState.sessions
            else -> emptyList()
        }
        val cloudStatus = when {
            syncFlags.isCloudSyncing -> CloudSyncStatus.SYNCING
            streamState is CloudSessionsStreamState.Loading -> CloudSyncStatus.LOADING
            streamState is CloudSessionsStreamState.Error -> CloudSyncStatus.ERROR
            else -> CloudSyncStatus.SYNCED
        }
        val cloudError = (streamState as? CloudSessionsStreamState.Error)?.message

        val localRec = CoachingEngine.generateDailyRecommendation(sessions, status, nowMillis)
        val effectiveRecommendation = if (aiSnapshot.apiKey.isNotBlank()) {
            aiSnapshot.cachedMap[status] ?: localRec
        } else {
            localRec
        }

        CoachUiState(
            greetingPeriod = DateTimeHelper.getGreetingPeriod(nowMillis),
            todayStatus = status,
            allSessions = sessions,
            recentSessions = sessions.take(5),
            weeklyRhythm = CoachingEngine.computeWeeklyRhythm(sessions, nowMillis),
            recommendation = effectiveRecommendation,
            themeMode = themeMode,
            reminderSettings = reminderSettings,
            userDisplayName = userDisplayName,
            userEmail = userEmail,
            isCloudSyncEnabled = isCloudMode,
            cloudSyncStatus = cloudStatus,
            cloudErrorMessage = cloudError,
            isSyncingHealthConnect = syncFlags.isHealthSyncing,
            healthConnectStatusMessage = syncFlags.healthStatusMessage,
            lastHealthAutoSyncMillis = syncFlags.lastHealthAutoSyncMillis,
            snackbarMessage = message,
            activeWorkout = liveWorkout,
            aiProvider = aiSnapshot.provider,
            activeAiApiKey = aiSnapshot.apiKey,
            groqModelName = aiSnapshot.groqModel,
            isLoadingAiSuggestions = aiSnapshot.isLoadingSuggestions,
            weeklyReviewState = aiSnapshot.weeklyReview
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = CoachUiState(
            userDisplayName = userDisplayName,
            userEmail = userEmail,
            isCloudSyncEnabled = isCloudMode,
            cloudSyncStatus = if (isCloudMode) CloudSyncStatus.LOADING else CloudSyncStatus.SYNCED,
            aiProvider = selectedAiProvider.value,
            activeAiApiKey = activeAiApiKey.value,
            groqModelName = groqModelName.value
        )
    )

    init {
        if (isCloudMode) {
            initializeCloudAccountAndMigrate()
            observeCloudThemePreference()
        }
    }

    private fun initializeCloudAccountAndMigrate() {
        val repo = firebaseRepository ?: return
        val uid = currentUserId?.takeIf { it.isNotBlank() } ?: return
        viewModelScope.launch {
            val currentLocalTheme = localRepository.themeModeFlow.first()
            repo.ensureUserProfile(
                userId = uid,
                displayName = userDisplayName,
                email = userEmail,
                fallbackThemeMode = currentLocalTheme
            )

            // Automatically migrate any legacy local-only workouts recorded prior to cloud sign-in
            val legacyLocalSessions = localRepository.sessionsFlow.first()
            if (legacyLocalSessions.isNotEmpty()) {
                isSyncingCloud.value = true
                val existingCloud = uiState.value.allSessions
                val migrationResult = repo.upsertSyncedSessions(
                    userId = uid,
                    incomingSessions = legacyLocalSessions,
                    existingSessions = existingCloud
                )
                migrationResult.onSuccess { uploadedCount ->
                    localRepository.clearAllSessions()
                    if (uploadedCount > 0) {
                        snackbarMessage.value =
                            "$uploadedCount catatan latihan lokal berhasil disinkronkan ke cloud!"
                    }
                }
                isSyncingCloud.value = false
            }
        }
    }

    private fun observeCloudThemePreference() {
        val repo = firebaseRepository ?: return
        val uid = currentUserId?.takeIf { it.isNotBlank() } ?: return
        viewModelScope.launch {
            repo.observeUserThemeMode(uid)
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    Log.w(TAG, "Error observing cloud theme preference", firestoreError ?: error)
                }
                .collect { cloudTheme ->
                    if (cloudTheme != null) {
                        val currentLocal = localRepository.themeModeFlow.first()
                        if (currentLocal != cloudTheme) {
                            localRepository.setThemeMode(cloudTheme)
                        }
                    }
                }
        }
    }

    fun selectTodayStatus(status: TodayStatus) {
        selectedStatus.value = status
        // Auto-fetch AI suggestion once per status if API Key is configured and not yet cached
        if (activeAiApiKey.value.isNotBlank() && aiRecommendationsCache.value[status] == null) {
            refreshAiSuggestions(targetStatus = status, explicitTrigger = false)
        }
    }

    fun selectAiProvider(provider: AiProvider) {
        if (selectedAiProvider.value == provider) return
        geminiApiKeyStore.saveSelectedProvider(provider)
        selectedAiProvider.value = provider
        val storedKey = geminiApiKeyStore.getApiKey(provider)
        activeAiApiKey.value = storedKey
        aiRecommendationsCache.value = emptyMap()
        if (storedKey.isNotBlank()) {
            snackbarMessage.value = "Penyedia AI dialihkan ke ${provider.displayName} ✨"
            refreshAiSuggestions(targetStatus = selectedStatus.value, explicitTrigger = false)
        } else {
            snackbarMessage.value = "Penyedia AI: ${provider.displayName}. Masukkan API Key untuk mengaktifkan."
        }
    }

    fun saveGroqModel(rawModel: String) {
        val savedModel = geminiApiKeyStore.saveGroqModel(rawModel)
        groqModelName.value = savedModel
        aiRecommendationsCache.value = emptyMap()
        snackbarMessage.value = "Model Groq aktif disetel ke $savedModel"
        if (selectedAiProvider.value == AiProvider.GROQ && activeAiApiKey.value.isNotBlank()) {
            refreshAiSuggestions(targetStatus = selectedStatus.value, explicitTrigger = false)
        }
    }

    fun saveAiApiKey(provider: AiProvider, rawKey: String, rawGroqModel: String? = null) {
        val cleaned = rawKey.trim()
        val effectiveProvider = if (cleaned.isNotEmpty()) {
            AiCoachService.resolveEffectiveProvider(provider, cleaned)
        } else {
            provider
        }
        geminiApiKeyStore.saveSelectedProvider(effectiveProvider)
        geminiApiKeyStore.saveApiKey(effectiveProvider, cleaned)
        selectedAiProvider.value = effectiveProvider
        activeAiApiKey.value = cleaned
        if (rawGroqModel != null && effectiveProvider == AiProvider.GROQ) {
            val savedModel = geminiApiKeyStore.saveGroqModel(rawGroqModel)
            groqModelName.value = savedModel
        }
        aiRecommendationsCache.value = emptyMap()
        if (cleaned.isNotEmpty()) {
            val autoRoutedNote = if (effectiveProvider != provider) {
                " (otomatis terdeteksi sebagai Groq)"
            } else {
                ""
            }
            val modelSuffix = if (effectiveProvider == AiProvider.GROQ) {
                " • Model: ${groqModelName.value}"
            } else {
                ""
            }
            snackbarMessage.value = "API Key ${effectiveProvider.displayName} tersimpan$autoRoutedNote$modelSuffix — AI Aktif ✨"
            refreshAiSuggestions(targetStatus = selectedStatus.value, explicitTrigger = false)
        } else {
            snackbarMessage.value = "API Key ${effectiveProvider.displayName} dihapus — kembali ke Mode Offline (Aturan Lokal)."
        }
    }

    private fun handleAutoUpdatedGroqModel(newModel: String) {
        val persisted = geminiApiKeyStore.saveGroqModel(newModel)
        groqModelName.value = persisted
    }

    fun refreshAiSuggestions(
        targetStatus: TodayStatus = selectedStatus.value,
        explicitTrigger: Boolean = true
    ) {
        val key = activeAiApiKey.value.trim()
        val provider = AiCoachService.resolveEffectiveProvider(selectedAiProvider.value, key)
        if (key.isEmpty()) {
            if (explicitTrigger) {
                snackbarMessage.value = "Isi API Key ${provider.displayName} di Pengaturan terlebih dahulu."
            }
            return
        }
        val activeGroqModel = groqModelName.value
        viewModelScope.launch {
            isLoadingAiSuggestions.value = true
            try {
                when (
                    val result = AiCoachService.generateDailySuggestionsDetailed(
                        provider = provider,
                        apiKey = key,
                        sessions = uiState.value.allSessions,
                        energyState = targetStatus,
                        groqModel = activeGroqModel,
                        onGroqModelAutoUpdated = { updated -> handleAutoUpdatedGroqModel(updated) }
                    )
                ) {
                    is DailySuggestionsResult.Success -> {
                        aiRecommendationsCache.value =
                            aiRecommendationsCache.value + (targetStatus to result.recommendation)
                    }
                    is DailySuggestionsResult.FallbackToLocal -> {
                        // Tampilkan pesan error singkat dari server di UI sebelum/saat fallback ke CoachingEngine lokal
                        if (result.friendlyMessage.isNotBlank()) {
                            snackbarMessage.value = result.friendlyMessage
                        }
                    }
                }
            } finally {
                isLoadingAiSuggestions.value = false
            }
        }
    }

    fun requestWeeklyAiReview() {
        val key = activeAiApiKey.value.trim()
        val provider = AiCoachService.resolveEffectiveProvider(selectedAiProvider.value, key)
        if (key.isEmpty()) {
            weeklyReviewState.value = WeeklyReviewUiState.MissingApiKey
            return
        }
        if (provider != selectedAiProvider.value) {
            selectedAiProvider.value = provider
            geminiApiKeyStore.saveSelectedProvider(provider)
        }
        val activeGroqModel = groqModelName.value
        viewModelScope.launch {
            weeklyReviewState.value = WeeklyReviewUiState.Loading
            when (
                val result = AiCoachService.generateWeeklyReview(
                    provider = provider,
                    apiKey = key,
                    sessions = uiState.value.allSessions,
                    groqModel = activeGroqModel,
                    onGroqModelAutoUpdated = { updated -> handleAutoUpdatedGroqModel(updated) }
                )
            ) {
                is WeeklyReviewResult.Success -> {
                    weeklyReviewState.value = WeeklyReviewUiState.Success(result.reviewText)
                }
                is WeeklyReviewResult.Error -> {
                    weeklyReviewState.value = WeeklyReviewUiState.Error(result.message)
                }
            }
        }
    }

    fun dismissWeeklyAiReview() {
        weeklyReviewState.value = WeeklyReviewUiState.Idle
    }

    fun setThemeMode(mode: AppThemeMode) {
        viewModelScope.launch {
            localRepository.setThemeMode(mode)
            val repo = firebaseRepository
            val uid = currentUserId
            if (repo != null && !uid.isNullOrBlank()) {
                repo.updateThemeMode(
                    userId = uid,
                    mode = mode,
                    displayName = userDisplayName,
                    email = userEmail
                )
            }
        }
    }

    fun setDailyReminderEnabled(enabled: Boolean) {
        viewModelScope.launch {
            val current = uiState.value.reminderSettings
            val updated = current.copy(enabled = enabled)
            localRepository.saveReminderSettings(updated)
            if (enabled) {
                reminderScheduler.scheduleDailyReminder(updated.hour, updated.minute)
                val formatted = formatTime(updated.hour, updated.minute)
                snackbarMessage.value = "Pengingat harian aktif setiap pukul $formatted."
            } else {
                reminderScheduler.cancelDailyReminder()
                snackbarMessage.value = "Pengingat harian dimatikan."
            }
        }
    }

    fun setDailyReminderTime(hour: Int, minute: Int) {
        viewModelScope.launch {
            val current = uiState.value.reminderSettings
            val updated = current.copy(
                hour = hour.coerceIn(0, 23),
                minute = minute.coerceIn(0, 59)
            )
            localRepository.saveReminderSettings(updated)
            val formatted = formatTime(updated.hour, updated.minute)
            if (updated.enabled) {
                reminderScheduler.scheduleDailyReminder(updated.hour, updated.minute)
                snackbarMessage.value = "Jadwal pengingat harian diperbarui ke pukul $formatted."
            } else {
                snackbarMessage.value = "Jam pengingat diatur ke $formatted (aktifkan switch untuk menjadwalkan)."
            }
        }
    }

    fun triggerTestNotification() {
        reminderScheduler.triggerTestNotificationIn5Seconds()
    }

    private fun formatTime(hour: Int, minute: Int): String {
        return "%02d:%02d".format(hour.coerceIn(0, 23), minute.coerceIn(0, 59))
    }

    fun syncCloudNow() {
        val repo = firebaseRepository
        val uid = currentUserId
        if (repo == null || uid.isNullOrBlank()) {
            snackbarMessage.value = "Aplikasi berjalan dalam Mode Lokal. Data tersimpan aman di perangkat ini."
            return
        }
        viewModelScope.launch {
            isSyncingCloud.value = true
            val result = repo.forceRefreshFromServer(uid)
            result.fold(
                onSuccess = { count ->
                    snackbarMessage.value =
                        "Sinkronisasi cloud berhasil ($count sesi tersimpan di akunmu)."
                },
                onFailure = { err ->
                    snackbarMessage.value =
                        err.localizedMessage ?: "Gagal terhubung ke server cloud. Coba lagi saat online."
                }
            )
            isSyncingCloud.value = false
        }
    }

    private var offeredOptionalHealthPermissionsInSession = false

    fun checkHealthConnectAvailability(): HealthConnectAvailability {
        return healthConnectManager.checkAvailability()
    }

    /**
     * Dipanggil otomatis pada Lifecycle.Event.ON_RESUME.
     * Menerapkan jeda pintar (throttle 5 menit) agar hemat baterai dan hanya berjalan
     * diam-diam bila izin dasar Health Connect sudah diberikan.
     */
    fun triggerAutoHealthConnectSyncOnResume(nowMillis: Long = System.currentTimeMillis()) {
        if (isSyncingHealthConnect.value) return
        viewModelScope.launch {
            if (healthConnectManager.checkAvailability() != HealthConnectAvailability.AVAILABLE) {
                return@launch
            }
            if (!healthConnectManager.hasAllPermissions()) {
                return@launch
            }
            val metadata = localRepository.getHealthSyncMetadata()
            if (!HealthConnectManager.shouldRunForegroundAutoSync(metadata.lastSyncMillis, nowMillis)) {
                return@launch
            }
            performHealthConnectSync(isAutomatic = true, forceFullHistory = false)
        }
    }

    fun triggerHealthConnectSync(
        onPermissionsNeeded: (Set<String>) -> Unit,
        onOptionalPermissionsOffer: (Set<String>) -> Unit = {}
    ) {
        viewModelScope.launch {
            when (healthConnectManager.checkAvailability()) {
                HealthConnectAvailability.UNAVAILABLE -> {
                    val msg = "Health Connect tidak tersedia di perangkat ini."
                    healthConnectStatusMessage.value = msg
                    snackbarMessage.value = msg
                    return@launch
                }
                HealthConnectAvailability.UPDATE_REQUIRED -> {
                    val msg = "Perlu instalasi atau pembaruan aplikasi Health Connect di Play Store."
                    healthConnectStatusMessage.value = msg
                    snackbarMessage.value = msg
                    return@launch
                }
                HealthConnectAvailability.AVAILABLE -> Unit
            }

            if (healthConnectManager.hasAllPermissions()) {
                performHealthConnectSync(isAutomatic = false, forceFullHistory = false)
                offerOptionalHealthPermissionsOnceSafely(onOptionalPermissionsOffer)
            } else {
                // Minta izin dasar Health Connect terlebih dahulu
                onPermissionsNeeded(healthConnectManager.requiredPermissions)
            }
        }
    }

    fun onHealthConnectPermissionsResult(
        grantedPermissions: Set<String>,
        onOptionalPermissionsOffer: (Set<String>) -> Unit = {}
    ) {
        viewModelScope.launch {
            val coreGranted = grantedPermissions.containsAll(healthConnectManager.requiredPermissions) ||
                healthConnectManager.hasAllPermissions()
            if (coreGranted) {
                val historyNewlyGranted =
                    HealthConnectManager.PERMISSION_READ_HEALTH_DATA_HISTORY in grantedPermissions
                performHealthConnectSync(
                    isAutomatic = false,
                    forceFullHistory = historyNewlyGranted
                )
                offerOptionalHealthPermissionsOnceSafely(onOptionalPermissionsOffer)
            } else {
                val msg = "Izin Health Connect belum lengkap. Izinkan baca Olahraga, Jarak, dan Detak Jantung untuk sync."
                healthConnectStatusMessage.value = msg
                snackbarMessage.value = msg
            }
        }
    }

    fun onOptionalHealthConnectPermissionsResult(grantedPermissions: Set<String>) {
        viewModelScope.launch {
            if (!healthConnectManager.hasAllPermissions()) return@launch
            val historyGranted =
                HealthConnectManager.PERMISSION_READ_HEALTH_DATA_HISTORY in grantedPermissions
            val backgroundGranted =
                HealthConnectManager.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND in grantedPermissions
            if (historyGranted) {
                performHealthConnectSync(isAutomatic = false, forceFullHistory = true)
            } else if (backgroundGranted) {
                snackbarMessage.value = "Sinkronisasi latar belakang Health Connect (tiap 6 jam) aktif!"
            }
        }
    }

    private suspend fun offerOptionalHealthPermissionsOnceSafely(
        onOptionalPermissionsOffer: (Set<String>) -> Unit
    ) {
        if (offeredOptionalHealthPermissionsInSession) return
        val missingOptional = try {
            healthConnectManager.getMissingOptionalPermissions()
        } catch (_: Throwable) {
            emptySet()
        }
        if (missingOptional.isNotEmpty()) {
            offeredOptionalHealthPermissionsInSession = true
            onOptionalPermissionsOffer(missingOptional)
        }
    }

    private fun performHealthConnectSync(
        isAutomatic: Boolean,
        forceFullHistory: Boolean
    ) {
        if (isSyncingHealthConnect.value) return
        viewModelScope.launch {
            isSyncingHealthConnect.value = true
            if (!isAutomatic) {
                healthConnectStatusMessage.value = "Menarik riwayat latihan dari Health Connect..."
            }
            val metadata = localRepository.getHealthSyncMetadata()
            val syncResult = healthConnectManager.syncWorkoutsIncrementalOrFull(
                lastSyncMillis = metadata.lastSyncMillis,
                fullHistoryCompleted = metadata.fullHistoryCompleted,
                changesToken = metadata.changesToken,
                forceFullHistory = forceFullHistory
            )
            syncResult.fold(
                onSuccess = { outcome ->
                    val syncedSessions = outcome.sessions
                    val localNewCount = localRepository.upsertSyncedSessions(syncedSessions)
                    localRepository.updateHealthSyncMetadata(
                        lastSyncMillis = outcome.syncedAtMillis,
                        fullHistoryCompleted = outcome.didFullHistorySync,
                        changesToken = outcome.newChangesToken
                    )

                    val repo = firebaseRepository
                    val uid = currentUserId
                    if (repo != null && !uid.isNullOrBlank()) {
                        val upsertResult = repo.upsertSyncedSessions(
                            userId = uid,
                            incomingSessions = syncedSessions,
                            existingSessions = uiState.value.allSessions
                        )
                        upsertResult.fold(
                            onSuccess = { cloudNewCount ->
                                val effectiveNew = maxOf(localNewCount, cloudNewCount)
                                if (effectiveNew > 0) {
                                    aiRecommendationsCache.value = emptyMap()
                                }
                                val msg = when {
                                    effectiveNew > 0 ->
                                        "Berhasil sync $effectiveNew sesi baru dari Health Connect!"
                                    syncedSessions.isEmpty() ->
                                        "Terhubung! Tidak ada sesi olahraga baru di Health Connect."
                                    else ->
                                        "Riwayat sudah terbaru (${syncedSessions.size} sesi diperiksa, tanpa duplikat)."
                                }
                                healthConnectStatusMessage.value = msg
                                if (!isAutomatic || effectiveNew > 0) {
                                    snackbarMessage.value = msg
                                }
                            },
                            onFailure = { err ->
                                val msg = err.localizedMessage
                                    ?: "Tersimpan di perangkat, tetapi gagal mengunggah ke cloud."
                                healthConnectStatusMessage.value = msg
                                if (!isAutomatic) snackbarMessage.value = msg
                            }
                        )
                    } else {
                        if (localNewCount > 0) {
                            aiRecommendationsCache.value = emptyMap()
                        }
                        val msg = when {
                            localNewCount > 0 ->
                                if (isAutomatic) {
                                    "Sinkron otomatis Health Connect: +$localNewCount sesi baru tersimpan!"
                                } else {
                                    "Berhasil sync $localNewCount sesi baru dari Health Connect ke perangkat!"
                                }
                            syncedSessions.isEmpty() ->
                                "Terhubung! Tidak ada sesi olahraga baru di Health Connect."
                            else ->
                                "Data sudah terbaru (${syncedSessions.size} sesi diperiksa, tanpa duplikat)."
                        }
                        healthConnectStatusMessage.value = msg
                        if (!isAutomatic || localNewCount > 0) {
                            snackbarMessage.value = msg
                        }
                    }
                },
                onFailure = { err ->
                    val msg = err.message ?: "Gagal menyinkronkan data Health Connect."
                    healthConnectStatusMessage.value = msg
                    if (!isAutomatic) {
                        snackbarMessage.value = msg
                    }
                }
            )
            isSyncingHealthConnect.value = false
        }
    }

    fun completeSuggestion(option: SuggestionOption, isIdeal: Boolean) {
        viewModelScope.launch {
            val session = WorkoutSession(
                id = UUID.randomUUID().toString(),
                externalId = null,
                sportType = option.sportType,
                source = SessionSource.MANUAL,
                startedAtIso = DateTimeHelper.formatNowIso(),
                durationMin = option.estimatedDurationMin.coerceIn(1, 1440),
                distanceKm = null,
                avgHr = null,
                rpe = option.defaultRpe.coerceIn(1, 10),
                notes = "${option.badge}: ${option.title}",
                dumbbellItems = option.suggestedDumbbellItems
            )
            val repo = firebaseRepository
            val uid = currentUserId
            if (repo != null && !uid.isNullOrBlank()) {
                repo.createWorkoutSession(uid, session).fold(
                    onSuccess = {
                        snackbarMessage.value = if (isIdeal) {
                            "Mantap! Sesi ${option.sportType.displayName} tersimpan ke cloud!"
                        } else {
                            "Keren banget! Anti-mager berhasil — langkah ringan hari ini tersimpan ke cloud."
                        }
                    },
                    onFailure = {
                        snackbarMessage.value = "Gagal menyimpan sesi ke cloud. Coba lagi sebentar lagi."
                    }
                )
            } else {
                localRepository.addSession(session)
                snackbarMessage.value = if (isIdeal) {
                    "Mantap! Sesi ${option.sportType.displayName} tersimpan!"
                } else {
                    "Keren banget! Anti-mager berhasil — langkah ringan hari ini tercatat."
                }
            }
        }
    }

    fun startWorkoutFromSuggestion(
        option: SuggestionOption,
        isIdeal: Boolean,
        nowEpochMs: Long = System.currentTimeMillis()
    ) {
        activeWorkout.value = ActiveWorkoutState(
            title = option.title,
            sportType = option.sportType,
            source = SessionSource.MANUAL,
            targetDurationMin = option.estimatedDurationMin.takeIf { it > 0 },
            targetDurationLabel = option.durationLabel,
            isFromIdealSuggestion = isIdeal,
            defaultRpe = option.defaultRpe.coerceIn(1, 10),
            initialNotes = "${option.badge}: ${option.title}",
            dumbbellItems = option.suggestedDumbbellItems,
            startedAtEpochMs = nowEpochMs
        )
    }

    fun startWorkoutFromManual(
        sportType: SportType,
        source: SessionSource,
        targetDurationMin: Int?,
        distanceKm: Double?,
        avgHr: Int?,
        rpe: Int,
        notes: String?,
        dumbbellItems: List<DumbbellItem>,
        nowEpochMs: Long = System.currentTimeMillis()
    ) {
        val cleanItems = if (sportType == SportType.DUMBBELL) dumbbellItems.take(30) else emptyList()
        val sessionTitle = when {
            sportType == SportType.DUMBBELL && cleanItems.isNotEmpty() ->
                "Latihan ${sportType.displayName} (${cleanItems.size} Gerakan)"
            else -> "Sesi ${sportType.displayName}"
        }
        activeWorkout.value = ActiveWorkoutState(
            title = sessionTitle,
            sportType = sportType,
            source = source,
            targetDurationMin = targetDurationMin?.takeIf { it > 0 },
            targetDurationLabel = targetDurationMin?.takeIf { it > 0 }?.let { "$it mnt" },
            isFromIdealSuggestion = null,
            defaultRpe = rpe.coerceIn(1, 10),
            initialDistanceKm = distanceKm?.takeIf { it > 0.0 },
            initialAvgHr = avgHr?.takeIf { it in 30..240 },
            initialNotes = notes?.trim()?.takeIf { it.isNotEmpty() },
            dumbbellItems = cleanItems,
            startedAtEpochMs = nowEpochMs
        )
    }

    fun togglePauseActiveWorkout(nowEpochMs: Long = System.currentTimeMillis()) {
        val current = activeWorkout.value ?: return
        activeWorkout.value = current.togglePause(nowEpochMs)
    }

    fun pauseActiveWorkoutForFinish(nowEpochMs: Long = System.currentTimeMillis()) {
        val current = activeWorkout.value ?: return
        activeWorkout.value = current.pause(nowEpochMs)
    }

    fun resumeActiveWorkoutIfPaused(nowEpochMs: Long = System.currentTimeMillis()) {
        val current = activeWorkout.value ?: return
        activeWorkout.value = current.resume(nowEpochMs)
    }

    fun toggleActiveExerciseCompleted(index: Int) {
        val current = activeWorkout.value ?: return
        activeWorkout.value = current.toggleExerciseCompleted(index)
    }

    fun cancelActiveWorkout() {
        activeWorkout.value = null
    }

    fun finishActiveWorkout(
        durationMin: Int,
        rpe: Int,
        distanceKm: Double?,
        notes: String?
    ) {
        val current = activeWorkout.value ?: return
        val safeDuration = durationMin.coerceIn(1, 1440)
        val session = WorkoutSession(
            id = UUID.randomUUID().toString(),
            externalId = null,
            sportType = current.sportType,
            source = current.source,
            startedAtIso = DateTimeHelper.formatNowIso(current.startedAtEpochMs),
            durationMin = safeDuration,
            distanceKm = distanceKm?.takeIf { it > 0.0 && it <= 500.0 },
            avgHr = current.initialAvgHr?.takeIf { it in 30..240 },
            rpe = rpe.coerceIn(1, 10),
            notes = notes?.trim()?.take(500)?.takeIf { it.isNotEmpty() },
            dumbbellItems = if (current.sportType == SportType.DUMBBELL) {
                current.dumbbellItems.take(30)
            } else {
                emptyList()
            }
        )
        activeWorkout.value = null
        viewModelScope.launch {
            val repo = firebaseRepository
            val uid = currentUserId
            if (repo != null && !uid.isNullOrBlank()) {
                repo.createWorkoutSession(uid, session).fold(
                    onSuccess = {
                        snackbarMessage.value = when (current.isFromIdealSuggestion) {
                            true -> "Mantap! Sesi ${current.sportType.displayName} ($safeDuration mnt) tercatat real-time ke cloud!"
                            false -> "Keren banget! Langkah anti-mager ($safeDuration mnt) tersimpan ke cloud!"
                            null -> "Hebat! Sesi ${current.sportType.displayName} ($safeDuration mnt) berhasil disimpan!"
                        }
                    },
                    onFailure = {
                        snackbarMessage.value = "Gagal menyimpan sesi ke cloud. Silakan coba lagi sebentar lagi."
                    }
                )
            } else {
                localRepository.addSession(session)
                snackbarMessage.value = when (current.isFromIdealSuggestion) {
                    true -> "Mantap! Sesi ${current.sportType.displayName} ($safeDuration mnt) tercatat real-time!"
                    false -> "Keren banget! Langkah anti-mager ($safeDuration mnt) tersimpan!"
                    null -> "Hebat! Sesi ${current.sportType.displayName} ($safeDuration mnt) berhasil disimpan!"
                }
            }
        }
    }

    fun saveManualSession(
        sportType: SportType,
        source: SessionSource,
        durationMin: Int,
        distanceKm: Double?,
        avgHr: Int?,
        rpe: Int,
        notes: String?,
        dumbbellItems: List<DumbbellItem>
    ) {
        viewModelScope.launch {
            val session = WorkoutSession(
                id = UUID.randomUUID().toString(),
                externalId = null,
                sportType = sportType,
                source = source,
                startedAtIso = DateTimeHelper.formatNowIso(),
                durationMin = durationMin.coerceIn(1, 1440),
                distanceKm = distanceKm?.takeIf { it > 0.0 && it <= 500.0 },
                avgHr = avgHr?.takeIf { it in 30..240 },
                rpe = rpe.coerceIn(1, 10),
                notes = notes?.trim()?.take(500)?.takeIf { it.isNotEmpty() },
                dumbbellItems = if (sportType == SportType.DUMBBELL) {
                    dumbbellItems.take(30)
                } else {
                    emptyList()
                }
            )
            val repo = firebaseRepository
            val uid = currentUserId
            if (repo != null && !uid.isNullOrBlank()) {
                repo.createWorkoutSession(uid, session).fold(
                    onSuccess = {
                        snackbarMessage.value =
                            "Sesi ${sportType.displayName} (${session.durationMin} menit) tersimpan di cloud!"
                    },
                    onFailure = {
                        snackbarMessage.value = "Gagal menyimpan latihan ke cloud. Silakan coba lagi."
                    }
                )
            } else {
                localRepository.addSession(session)
                snackbarMessage.value =
                    "Sesi ${sportType.displayName} (${session.durationMin} menit) berhasil disimpan!"
            }
        }
    }

    fun updateSession(
        existing: WorkoutSession,
        sportType: SportType,
        durationMin: Int,
        distanceKm: Double?,
        avgHr: Int?,
        rpe: Int,
        notes: String?,
        dumbbellItems: List<DumbbellItem>
    ) {
        viewModelScope.launch {
            val updated = existing.copy(
                sportType = sportType,
                durationMin = durationMin.coerceIn(1, 1440),
                distanceKm = distanceKm?.takeIf { it > 0.0 && it <= 500.0 },
                avgHr = avgHr?.takeIf { it in 30..240 },
                rpe = rpe.coerceIn(1, 10),
                notes = notes?.trim()?.take(500)?.takeIf { it.isNotEmpty() },
                dumbbellItems = if (sportType == SportType.DUMBBELL) {
                    dumbbellItems.take(30)
                } else {
                    emptyList()
                }
            )
            val repo = firebaseRepository
            val uid = currentUserId
            if (repo != null && !uid.isNullOrBlank()) {
                repo.updateWorkoutSession(uid, updated).fold(
                    onSuccess = {
                        snackbarMessage.value =
                            "Perubahan sesi ${sportType.displayName} berhasil disimpan ke cloud."
                    },
                    onFailure = {
                        snackbarMessage.value = "Gagal memperbarui sesi di cloud. Silakan coba lagi."
                    }
                )
            } else {
                localRepository.updateSession(updated)
                snackbarMessage.value =
                    "Perubahan sesi ${sportType.displayName} berhasil disimpan."
            }
        }
    }

    fun deleteSession(sessionId: String) {
        viewModelScope.launch {
            val repo = firebaseRepository
            val uid = currentUserId
            if (repo != null && !uid.isNullOrBlank()) {
                repo.deleteWorkoutSession(uid, sessionId).fold(
                    onSuccess = {
                        snackbarMessage.value = "Catatan sesi berhasil dihapus dari cloud."
                    },
                    onFailure = {
                        snackbarMessage.value = "Gagal menghapus catatan sesi. Silakan coba lagi."
                    }
                )
            } else {
                localRepository.deleteSession(sessionId)
                snackbarMessage.value = "Catatan sesi berhasil dihapus."
            }
        }
    }

    fun importSessionsJson(rawJson: String, onResult: (Boolean, String) -> Unit) {
        viewModelScope.launch {
            val parsed = localRepository.parseSessionsJson(rawJson)
            parsed.fold(
                onSuccess = { importedList ->
                    val repo = firebaseRepository
                    val uid = currentUserId
                    if (repo != null && !uid.isNullOrBlank()) {
                        val upsertResult = repo.upsertSyncedSessions(
                            userId = uid,
                            incomingSessions = importedList,
                            existingSessions = uiState.value.allSessions
                        )
                        upsertResult.fold(
                            onSuccess = { count ->
                                val msg = if (count > 0) {
                                    "Berhasil mengimpor $count sesi latihan baru ke cloud."
                                } else {
                                    "Tidak ada sesi baru ditambahkan (semua data sudah ada di cloud)."
                                }
                                snackbarMessage.value = msg
                                onResult(true, msg)
                            },
                            onFailure = { err ->
                                onResult(
                                    false,
                                    err.localizedMessage ?: "Gagal mengunggah data JSON ke cloud."
                                )
                            }
                        )
                    } else {
                        val count = localRepository.upsertSyncedSessions(importedList)
                        val msg = if (count > 0) {
                            "Berhasil mengimpor $count sesi latihan baru ke perangkat."
                        } else {
                            "Tidak ada sesi baru ditambahkan (semua data sudah ada)."
                        }
                        snackbarMessage.value = msg
                        onResult(true, msg)
                    }
                },
                onFailure = { error ->
                    onResult(false, error.message ?: "Gagal mengimpor JSON.")
                }
            )
        }
    }

    fun exportSessionsJson(onExportReady: (String) -> Unit) {
        viewModelScope.launch {
            val json = buildFullBackupJson()
            onExportReady(json)
        }
    }

    /**
     * Menghasilkan JSON backup lengkap (riwayat latihan, ringkasan profil/streak, dan preferensi)
     * tanpa menyertakan API Key AI demi keamanan.
     */
    fun buildFullBackupJson(): String {
        val state = uiState.value
        val snapshot = AppBackupCodec.createSnapshot(
            sessions = state.allSessions,
            themeMode = state.themeMode,
            reminderSettings = state.reminderSettings,
            selectedAiProvider = state.aiProvider,
            todayStatus = state.todayStatus,
            displayName = userDisplayName,
            appVersion = BuildConfig.VERSION_NAME
        )
        return AppBackupCodec.encodeToJson(snapshot)
    }

    fun parseBackupJson(rawJson: String): Result<AppBackupSnapshot> {
        return AppBackupCodec.decodeFromJson(rawJson)
    }

    /**
     * Menimpa data lama dengan isi [snapshot] backup yang sudah divalidasi, memulihkan
     * preferensi (tema, pengingat harian, pilihan penyedia AI tanpa menyentuh API Key),
     * dan langsung menyegarkan UI.
     */
    fun restoreFromBackup(
        snapshot: AppBackupSnapshot,
        onComplete: (Boolean, String) -> Unit
    ) {
        viewModelScope.launch {
            try {
                val repo = firebaseRepository
                val uid = currentUserId
                if (repo != null && !uid.isNullOrBlank()) {
                    val clearResult = repo.clearAllWorkoutSessions(uid)
                    if (clearResult.isFailure) {
                        val msg = clearResult.exceptionOrNull()?.localizedMessage
                            ?: "Gagal mengganti riwayat latihan di cloud."
                        snackbarMessage.value = msg
                        onComplete(false, msg)
                        return@launch
                    }
                    if (snapshot.workoutSessions.isNotEmpty()) {
                        val uploadResult = repo.upsertSyncedSessions(
                            userId = uid,
                            incomingSessions = snapshot.workoutSessions,
                            existingSessions = emptyList()
                        )
                        if (uploadResult.isFailure) {
                            val msg = uploadResult.exceptionOrNull()?.localizedMessage
                                ?: "Gagal mengunggah data pemulihan ke cloud."
                            snackbarMessage.value = msg
                            onComplete(false, msg)
                            return@launch
                        }
                    }
                    localRepository.clearAllSessions()
                } else {
                    localRepository.replaceAllSessions(snapshot.workoutSessions)
                }

                if (snapshot.hasPreferencesSection) {
                    val prefs = snapshot.preferences
                    localRepository.setThemeMode(prefs.themeMode)
                    if (repo != null && !uid.isNullOrBlank()) {
                        repo.updateThemeMode(
                            userId = uid,
                            mode = prefs.themeMode,
                            displayName = userDisplayName,
                            email = userEmail
                        )
                    }

                    localRepository.saveReminderSettings(prefs.reminderSettings)
                    if (prefs.reminderSettings.enabled) {
                        reminderScheduler.scheduleDailyReminder(
                            prefs.reminderSettings.hour,
                            prefs.reminderSettings.minute
                        )
                    } else {
                        reminderScheduler.cancelDailyReminder()
                    }

                    // Pulihkan pilihan penyedia AI tanpa mengubah atau menghapus API Key tersimpan
                    geminiApiKeyStore.saveSelectedProvider(prefs.selectedAiProvider)
                    val resolvedProvider = geminiApiKeyStore.getSelectedProvider()
                    selectedAiProvider.value = resolvedProvider
                    activeAiApiKey.value = geminiApiKeyStore.getApiKey(resolvedProvider)
                    selectedStatus.value = prefs.todayStatus
                }

                // Segarkan rekomendasi & ritme mingguan dari data yang baru dipulihkan
                aiRecommendationsCache.value = emptyMap()
                val msg = "Data berhasil dipulihkan (${snapshot.workoutSessions.size} sesi latihan)!"
                snackbarMessage.value = msg
                onComplete(true, msg)
            } catch (e: Exception) {
                val msg = "Gagal memulihkan backup: ${e.message?.take(80) ?: "kesalahan tidak diketahui"}."
                snackbarMessage.value = msg
                onComplete(false, msg)
            }
        }
    }

    fun clearAllSessions() {
        viewModelScope.launch {
            val repo = firebaseRepository
            val uid = currentUserId
            if (repo != null && !uid.isNullOrBlank()) {
                repo.clearAllWorkoutSessions(uid).fold(
                    onSuccess = {
                        localRepository.clearAllSessions()
                        snackbarMessage.value = "Semua riwayat latihan di cloud telah dibersihkan."
                    },
                    onFailure = {
                        snackbarMessage.value = "Gagal membersihkan riwayat cloud. Silakan coba lagi."
                    }
                )
            } else {
                localRepository.clearAllSessions()
                snackbarMessage.value = "Semua riwayat latihan lokal telah dibersihkan."
            }
        }
    }

    fun clearSnackbar() {
        snackbarMessage.value = null
    }

    private companion object {
        const val TAG = "CoachViewModel"
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
