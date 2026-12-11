package com.example.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.AppUpdateManager
import com.example.NotificationHelper
import com.example.R
import com.example.UpdateChecker
import com.example.data.ExerciseGuide
import com.example.data.ExerciseGuides
import com.example.domain.DateTimeHelper
import com.example.domain.GreetingPeriod
import com.example.health.HealthSyncScheduler
import com.example.model.ModeWorkoutProgram
import com.example.model.TodayStatus
import com.example.model.WorkoutSession
import com.example.ui.components.ActiveWorkoutScreen
import com.example.ui.components.AthleteProfileSettingsCard
import com.example.ui.components.CloudAccountSyncCard
import com.example.ui.components.CoachBottomNavigationBar
import com.example.ui.components.CoachDashboardTab
import com.example.ui.components.DailyReminderCard
import com.example.ui.components.DashboardScreenHeader
import com.example.ui.components.EmptyHistoryCard
import com.example.ui.components.ExerciseGuideDialog
import com.example.ui.components.ExpandableWeeklyPlanCard
import com.example.ui.components.GeminiAiSettingsCard
import com.example.ui.components.HealthConnectSyncCard
import com.example.ui.components.HistorySessionCard
import com.example.ui.components.InAppUpdateDialogHost
import com.example.ui.components.LocalModeSyncInfoCard
import com.example.ui.components.LogWorkoutSheet
import com.example.ui.components.PostWorkoutRpeDialog
import com.example.ui.components.ReadinessStatusBanner
import com.example.ui.components.RecentEvaluationsCard
import com.example.ui.components.SettingsCategory
import com.example.ui.components.SettingsCategorySegmentedBar
import com.example.ui.components.SettingsDataAndAppSection
import com.example.ui.components.StructuredWorkoutProgramCard
import com.example.ui.components.ThemeSelectorCard
import com.example.ui.components.WeeklyAiReviewDialog
import com.example.ui.components.WeeklyRhythmCard
import com.example.ui.components.toIcon
import com.example.ui.theme.AntiMagerTheme
import kotlinx.coroutines.launch
import java.util.Calendar

@Composable
fun CoachScreen(
    viewModel: CoachViewModel,
    onSignOut: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val extendedColors = AntiMagerTheme.extendedColors
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    val lifecycleOwner = LocalLifecycleOwner.current

    val optionalHealthConnectPermissionLauncher = rememberLauncherForActivityResult(
        contract = viewModel.healthConnectManager.createPermissionRequestContract()
    ) { grantedOptional ->
        viewModel.onOptionalHealthConnectPermissionsResult(grantedOptional)
    }

    val safeLaunchOptionalPermissions: (Set<String>) -> Unit = remember(optionalHealthConnectPermissionLauncher) {
        { optionalPerms ->
            if (optionalPerms.isNotEmpty()) {
                try {
                    optionalHealthConnectPermissionLauncher.launch(optionalPerms)
                } catch (_: Throwable) {
                    // Safely ignore on devices/SDK versions where optional permissions are unsupported
                }
            }
        }
    }

    val writeBackHealthConnectPermissionLauncher = rememberLauncherForActivityResult(
        contract = viewModel.healthConnectManager.createPermissionRequestContract()
    ) { grantedPermissions ->
        viewModel.onHealthConnectWritePermissionResult(grantedPermissions)
    }

    val healthConnectPermissionLauncher = rememberLauncherForActivityResult(
        contract = viewModel.healthConnectManager.createPermissionRequestContract()
    ) { grantedPermissions ->
        HealthSyncScheduler.schedulePeriodicSync(context)
        viewModel.onHealthConnectPermissionsResult(
            grantedPermissions = grantedPermissions,
            onOptionalPermissionsOffer = safeLaunchOptionalPermissions
        )
    }

    // Auto-check GitHub Releases once on app launch (silent unless newer APK release exists)
    LaunchedEffect(Unit) {
        AppUpdateManager.checkForUpdateOnAppStart(context)
    }

    // Auto-sync Google Health Connect & resume in-app APK installation after granting unknown-sources permission
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.triggerAutoHealthConnectSyncOnResume()
                AppUpdateManager.onAppResumed(context) { msg ->
                    coroutineScope.launch {
                        snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    var pendingNotificationAction by remember { mutableStateOf<String?>(null) }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val action = pendingNotificationAction
        pendingNotificationAction = null
        if (granted) {
            when (action) {
                "enable_reminder" -> viewModel.setDailyReminderEnabled(true)
                "test_notification" -> viewModel.triggerTestNotification()
            }
        } else {
            coroutineScope.launch {
                snackbarHostState.showSnackbar(
                    "Izin notifikasi ditolak. Aktifkan izin notifikasi di pengaturan perangkat agar banner pengingat dapat muncul.",
                    duration = SnackbarDuration.Short
                )
            }
        }
    }

    var selectedTab by rememberSaveable { mutableStateOf(CoachDashboardTab.COACH) }
    var selectedSettingsCategory by rememberSaveable { mutableStateOf(SettingsCategory.AI_THEME) }
    var showAllHistorySessions by rememberSaveable { mutableStateOf(false) }

    var showManualLogSheet by remember { mutableStateOf(false) }
    var editingSession by remember { mutableStateOf<WorkoutSession?>(null) }
    var pendingDeleteSession by remember { mutableStateOf<WorkoutSession?>(null) }
    var activeSuggestionGuide by remember { mutableStateOf<ExerciseGuide?>(null) }
    var pendingRpeEvaluationProgram by remember { mutableStateOf<ModeWorkoutProgram?>(null) }
    var showSignOutConfirmDialog by remember { mutableStateOf(false) }

    val themeController = AntiMagerTheme.controller
    val installedVersionName = remember(context) {
        UpdateChecker.getInstalledVersionName(context)
    }
    val hcAvailability = remember(selectedTab, selectedSettingsCategory) {
        viewModel.checkHealthConnectAvailability()
    }

    val todayDayName = remember {
        when (Calendar.getInstance().get(Calendar.DAY_OF_WEEK)) {
            Calendar.MONDAY -> "Senin"
            Calendar.TUESDAY -> "Selasa"
            Calendar.WEDNESDAY -> "Rabu"
            Calendar.THURSDAY -> "Kamis"
            Calendar.FRIDAY -> "Jumat"
            Calendar.SATURDAY -> "Sabtu"
            else -> "Minggu"
        }
    }

    LaunchedEffect(uiState.snackbarMessage) {
        val message = uiState.snackbarMessage
        if (message != null) {
            snackbarHostState.showSnackbar(
                message = message,
                duration = if (
                    message.contains("HTTP ") ||
                    message.contains("[Model terkirim:") ||
                    message.contains("[Model dicoba:")
                ) {
                    SnackbarDuration.Long
                } else {
                    SnackbarDuration.Short
                }
            )
            viewModel.clearSnackbar()
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            bottomBar = {
                CoachBottomNavigationBar(
                    selectedTab = selectedTab,
                    onSelectTab = { selectedTab = it }
                )
            },
            snackbarHost = {
                SnackbarHost(hostState = snackbarHostState) { data ->
                    Snackbar(
                        snackbarData = data,
                        containerColor = MaterialTheme.colorScheme.onBackground,
                        contentColor = MaterialTheme.colorScheme.background,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .imePadding(),
                contentAlignment = Alignment.TopCenter
            ) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 640.dp)
                        .testTag("coach_lazy_column"),
                    contentPadding = PaddingValues(
                        start = 20.dp,
                        end = 20.dp,
                        top = 16.dp,
                        bottom = 28.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    when (selectedTab) {
                        CoachDashboardTab.COACH -> {
                            // 1. Header: Greeting + Health Connect sync pill
                            item(key = "coach_header") {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    CoachHeader(greetingPeriod = uiState.greetingPeriod)
                                    if (uiState.lastHealthAutoSyncMillis != null || uiState.isSyncingHealthConnect) {
                                        val syncStatusText = if (uiState.isSyncingHealthConnect) {
                                            stringResource(R.string.health_auto_sync_in_progress)
                                        } else {
                                            val formatted = DateTimeHelper.formatLastSyncTimestamp(
                                                uiState.lastHealthAutoSyncMillis!!
                                            )
                                            stringResource(R.string.health_last_auto_sync_format, formatted)
                                        }
                                        Box(
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .clip(RoundedCornerShape(999.dp))
                                                .clickable {
                                                    selectedSettingsCategory = SettingsCategory.SYNC
                                                    selectedTab = CoachDashboardTab.SETTINGS
                                                }
                                                .testTag("home_health_auto_sync_status"),
                                            contentAlignment = Alignment.CenterStart
                                        ) {
                                            Surface(
                                                shape = RoundedCornerShape(999.dp),
                                                color = extendedColors.healthContainer,
                                                border = BorderStroke(1.dp, extendedColors.cardBorder)
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    if (uiState.isSyncingHealthConnect) {
                                                        CircularProgressIndicator(
                                                            modifier = Modifier.size(12.dp),
                                                            strokeWidth = 1.8.dp,
                                                            color = extendedColors.healthTint
                                                        )
                                                    } else {
                                                        Icon(
                                                            imageVector = Icons.Rounded.Sync,
                                                            contentDescription = null,
                                                            tint = extendedColors.healthTint,
                                                            modifier = Modifier.size(14.dp)
                                                        )
                                                    }
                                                    Text(
                                                        text = syncStatusText,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            // Cloud Sync error banner only when Firestore reports an error
                            if (uiState.cloudSyncStatus == CloudSyncStatus.ERROR && !uiState.cloudErrorMessage.isNullOrBlank()) {
                                item(key = "cloud_error_banner") {
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = extendedColors.lightContainer,
                                        border = BorderStroke(1.dp, extendedColors.lightBorder),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("cloud_error_banner")
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 14.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                text = uiState.cloudErrorMessage ?: "",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = extendedColors.lightAccent,
                                                modifier = Modifier.weight(1f)
                                            )
                                            TextButton(
                                                onClick = { viewModel.syncCloudNow() },
                                                modifier = Modifier.heightIn(min = 48.dp)
                                            ) {
                                                Text(
                                                    text = "Coba Lagi",
                                                    color = extendedColors.lightAccent
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            // 2. Readiness Status Banner
                            item(key = "readiness_status_banner") {
                                ReadinessStatusBanner(
                                    plan = uiState.dailyCoachPlan,
                                    hasAiApiKey = uiState.hasAiApiKey,
                                    isLoadingAi = uiState.isLoadingAiSuggestions,
                                    onRefreshAi = { viewModel.refreshAiSuggestions(explicitTrigger = true) }
                                )
                            }

                            // 3. Today Status Chips (Senggang & Fit, Agak Capek, Waktu Mepet)
                            item(key = "today_status_chips") {
                                TodayStatusSection(
                                    selectedStatus = uiState.todayStatus,
                                    onSelectStatus = viewModel::selectTodayStatus
                                )
                            }

                            // 4. Structured Workout Program + 7-Day Expandable Weekly Plan
                            item(key = "structured_program_card") {
                                val activeProgram = uiState.dailyCoachPlan.programFor(uiState.todayStatus)
                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    StructuredWorkoutProgramCard(
                                        program = activeProgram,
                                        readinessStatus = uiState.dailyCoachPlan.readinessStatus,
                                        todayStatus = uiState.todayStatus,
                                        onStartWorkoutClick = {
                                            viewModel.startWorkoutFromProgram(
                                                program = activeProgram,
                                                modeUsed = uiState.todayStatus
                                            )
                                        },
                                        onFinishAndEvaluateClick = {
                                            pendingRpeEvaluationProgram = activeProgram
                                        },
                                        onExerciseGuideClick = { name ->
                                            activeSuggestionGuide = ExerciseGuides.findByName(name)
                                        }
                                    )

                                    ExpandableWeeklyPlanCard(
                                        weeklyPlan = uiState.dailyCoachPlan.rencanaMingguan,
                                        todayDayName = todayDayName
                                    )
                                }
                            }

                            // 5. Manual Log quick entry card
                            item(key = "manual_log_card") {
                                ManualLogEntryCard(
                                    onClick = { showManualLogSheet = true }
                                )
                            }
                        }

                        CoachDashboardTab.PROGRESS -> {
                            item(key = "progress_header") {
                                DashboardScreenHeader(
                                    title = "Progres & Riwayat",
                                    subtitle = if (uiState.allSessions.isEmpty()) {
                                        "Catat latihan pertamamu dan pantau ritme mingguan"
                                    } else {
                                        "${uiState.allSessions.size} sesi tersimpan • Streak cerdas ${uiState.weeklyRhythm.smartStreakDays} hari"
                                    },
                                    trailingContent = {
                                        FilledTonalButton(
                                            onClick = { showManualLogSheet = true },
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .testTag("progress_quick_log_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Add,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Catat")
                                        }
                                    }
                                )
                            }

                            item(key = "weekly_rhythm") {
                                WeeklyRhythmCard(
                                    summary = uiState.weeklyRhythm,
                                    cloudSyncStatus = uiState.cloudSyncStatus,
                                    onWeeklyAiReviewClick = { viewModel.requestWeeklyAiReview() }
                                )
                            }

                            if (uiState.recentEvaluations.isNotEmpty()) {
                                item(key = "recent_evaluations") {
                                    RecentEvaluationsCard(evaluations = uiState.recentEvaluations)
                                }
                            }

                            item(key = "history_header") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.Bottom
                                ) {
                                    Text(
                                        text = stringResource(R.string.section_recent_history),
                                        style = MaterialTheme.typography.headlineSmall,
                                        color = MaterialTheme.colorScheme.onBackground
                                    )
                                    if (uiState.allSessions.isNotEmpty()) {
                                        Text(
                                            text = if (showAllHistorySessions || uiState.allSessions.size <= 10) {
                                                "${uiState.allSessions.size} sesi"
                                            } else {
                                                "10 dari ${uiState.allSessions.size} sesi"
                                            },
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }

                            if (uiState.allSessions.isEmpty()) {
                                item(key = "empty_history") {
                                    EmptyHistoryCard()
                                }
                            } else {
                                val displayedSessions = if (showAllHistorySessions) {
                                    uiState.allSessions
                                } else {
                                    uiState.allSessions.take(10)
                                }
                                items(
                                    items = displayedSessions,
                                    key = { it.id }
                                ) { session ->
                                    HistorySessionCard(
                                        session = session,
                                        onEditRequest = { editingSession = session },
                                        onDeleteRequest = { pendingDeleteSession = session }
                                    )
                                }
                                if (uiState.allSessions.size > 10) {
                                    item(key = "toggle_all_history") {
                                        TextButton(
                                            onClick = { showAllHistorySessions = !showAllHistorySessions },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 48.dp)
                                        ) {
                                            Text(
                                                text = if (showAllHistorySessions) {
                                                    "Tampilkan 10 Sesi Terakhir"
                                                } else {
                                                    "Lihat Semua (${uiState.allSessions.size} sesi)"
                                                },
                                                color = extendedColors.idealAccent
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        CoachDashboardTab.PROFILE -> {
                            item(key = "profile_header") {
                                DashboardScreenHeader(
                                    title = "Profil & Jadwal",
                                    subtitle = "Atur target latihan, alat, hari rutin libur/puasa, agenda sementara, dan jam pengingat harian."
                                )
                            }

                            item(key = "athlete_profile_card") {
                                AthleteProfileSettingsCard(
                                    savedProfile = uiState.athleteProfile,
                                    onSaveProfile = { profile -> viewModel.saveAthleteProfile(profile) }
                                )
                            }

                            item(key = "daily_reminder_card") {
                                DailyReminderCard(
                                    reminderSettings = uiState.reminderSettings,
                                    onToggleEnabled = { enabled ->
                                        if (!enabled) {
                                            viewModel.setDailyReminderEnabled(false)
                                        } else if (NotificationHelper.hasNotificationPermission(context)) {
                                            viewModel.setDailyReminderEnabled(true)
                                        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                            pendingNotificationAction = "enable_reminder"
                                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        } else {
                                            viewModel.setDailyReminderEnabled(true)
                                        }
                                    },
                                    onChangeTime = { hour, minute ->
                                        viewModel.setDailyReminderTime(hour, minute)
                                    },
                                    onTestNotification5Seconds = {
                                        if (NotificationHelper.hasNotificationPermission(context)) {
                                            viewModel.triggerTestNotification()
                                        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                            pendingNotificationAction = "test_notification"
                                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        } else {
                                            viewModel.triggerTestNotification()
                                        }
                                    }
                                )
                            }
                        }

                        CoachDashboardTab.SETTINGS -> {
                            item(key = "settings_header") {
                                DashboardScreenHeader(
                                    title = "Pengaturan",
                                    subtitle = "Kelola mesin AI, tema visual, sinkronisasi perangkat, backup JSON, dan pembaruan aplikasi.",
                                    trailingContent = {
                                        Surface(
                                            shape = RoundedCornerShape(999.dp),
                                            color = extendedColors.warmSandSurface,
                                            border = BorderStroke(1.dp, extendedColors.cardBorder)
                                        ) {
                                            Text(
                                                text = "v$installedVersionName",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                            )
                                        }
                                    }
                                )
                            }

                            item(key = "settings_category_bar") {
                                SettingsCategorySegmentedBar(
                                    selectedCategory = selectedSettingsCategory,
                                    onSelectCategory = { selectedSettingsCategory = it }
                                )
                            }

                            when (selectedSettingsCategory) {
                                SettingsCategory.AI_THEME -> {
                                    item(key = "ai_settings_card") {
                                        GeminiAiSettingsCard(
                                            selectedProvider = uiState.aiProvider,
                                            savedApiKey = uiState.activeAiApiKey,
                                            savedGroqModel = uiState.groqModelName,
                                            onSelectProvider = { provider -> viewModel.selectAiProvider(provider) },
                                            onSaveApiKey = { provider, key, groqModel ->
                                                viewModel.saveAiApiKey(provider, key, groqModel)
                                            },
                                            onSaveGroqModel = { model -> viewModel.saveGroqModel(model) }
                                        )
                                    }

                                    item(key = "theme_selector_card") {
                                        ThemeSelectorCard(
                                            currentMode = themeController.themeMode,
                                            onSelectMode = { mode -> themeController.setThemeMode(mode) }
                                        )
                                    }
                                }

                                SettingsCategory.SYNC -> {
                                    item(key = "health_connect_sync_card") {
                                        HealthConnectSyncCard(
                                            availability = hcAvailability,
                                            isSyncing = uiState.isSyncingHealthConnect,
                                            statusMessage = uiState.healthConnectStatusMessage,
                                            lastAutoSyncMillis = uiState.lastHealthAutoSyncMillis,
                                            writeBackEnabled = uiState.healthConnectWriteBackEnabled,
                                            onToggleWriteBack = { enabled ->
                                                viewModel.setHealthConnectWriteBackEnabled(enabled) { writePerms ->
                                                    try {
                                                        writeBackHealthConnectPermissionLauncher.launch(writePerms)
                                                    } catch (_: Throwable) {
                                                        // Ignore if Health Connect permission screen cannot be opened
                                                    }
                                                }
                                            },
                                            onSyncClick = {
                                                viewModel.triggerHealthConnectSync(
                                                    onPermissionsNeeded = { requiredPermissions ->
                                                        healthConnectPermissionLauncher.launch(requiredPermissions)
                                                    },
                                                    onOptionalPermissionsOffer = safeLaunchOptionalPermissions
                                                )
                                            },
                                            onInstallClick = {
                                                try {
                                                    context.startActivity(
                                                        viewModel.healthConnectManager.createInstallOrUpdateIntent()
                                                    )
                                                } catch (_: ActivityNotFoundException) {
                                                    coroutineScope.launch {
                                                        snackbarHostState.showSnackbar(
                                                            "Buka Play Store untuk menginstal Health Connect.",
                                                            duration = SnackbarDuration.Short
                                                        )
                                                    }
                                                }
                                            }
                                        )
                                    }

                                    item(key = "cloud_or_local_sync_card") {
                                        if (uiState.isCloudSyncEnabled) {
                                            CloudAccountSyncCard(
                                                userDisplayName = uiState.userDisplayName,
                                                userEmail = uiState.userEmail,
                                                totalSessionsCount = uiState.allSessions.size,
                                                cloudSyncStatus = uiState.cloudSyncStatus,
                                                onSyncCloudNow = { viewModel.syncCloudNow() },
                                                onSignOutRequest = { showSignOutConfirmDialog = true }
                                            )
                                        } else {
                                            LocalModeSyncInfoCard(totalSessionsCount = uiState.allSessions.size)
                                        }
                                    }
                                }

                                SettingsCategory.DATA_APP -> {
                                    item(key = "data_and_app_section") {
                                        SettingsDataAndAppSection(
                                            totalSessionsCount = uiState.allSessions.size,
                                            isCloudSyncEnabled = uiState.isCloudSyncEnabled,
                                            onBuildBackupJson = { viewModel.buildFullBackupJson() },
                                            onParseBackupJson = { raw -> viewModel.parseBackupJson(raw) },
                                            onRestoreFromBackup = { snapshot, mode, callback ->
                                                viewModel.restoreFromBackup(snapshot, mode, callback)
                                            },
                                            onExportJson = { onReady -> viewModel.exportSessionsJson(onReady) },
                                            onImportJson = { raw, callback -> viewModel.importSessionsJson(raw, callback) },
                                            onClearAll = { viewModel.clearAllSessions() },
                                            onShowMessage = { msg ->
                                                coroutineScope.launch {
                                                    snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

    // Delete Confirmation Dialog
    pendingDeleteSession?.let { sessionToDelete ->
        AlertDialog(
            onDismissRequest = { pendingDeleteSession = null },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(20.dp),
            title = {
                Text(
                    text = stringResource(R.string.delete_dialog_title),
                    style = MaterialTheme.typography.titleLarge
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.delete_dialog_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteSession(sessionToDelete.id)
                        pendingDeleteSession = null
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = extendedColors.dangerTint
                    ),
                    modifier = Modifier.testTag("confirm_delete_session_button")
                ) {
                    Text(stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingDeleteSession = null },
                    modifier = Modifier.testTag("cancel_delete_session_button")
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    // Manual Log Modal Bottom Sheet (Create or Edit WorkoutSession)
    if (showManualLogSheet || editingSession != null) {
        val targetEdit = editingSession
        LogWorkoutSheet(
            initialSession = targetEdit,
            onDismiss = {
                showManualLogSheet = false
                editingSession = null
            },
            onStartWorkout = if (targetEdit == null) {
                { sport, source, targetDuration, distance, avgHr, rpe, notes, items ->
                    showManualLogSheet = false
                    editingSession = null
                    viewModel.startWorkoutFromManual(
                        sportType = sport,
                        source = source,
                        targetDurationMin = targetDuration,
                        distanceKm = distance,
                        avgHr = avgHr,
                        rpe = rpe,
                        notes = notes,
                        dumbbellItems = items
                    )
                }
            } else {
                null
            },
            onSave = { sport, source, duration, distance, avgHr, rpe, notes, items ->
                if (targetEdit != null) {
                    viewModel.updateSession(
                        existing = targetEdit,
                        sportType = sport,
                        durationMin = duration,
                        distanceKm = distance,
                        avgHr = avgHr,
                        rpe = rpe,
                        notes = notes,
                        dumbbellItems = items
                    )
                } else {
                    viewModel.saveManualSession(
                        sportType = sport,
                        source = source,
                        durationMin = duration,
                        distanceKm = distance,
                        avgHr = avgHr,
                        rpe = rpe,
                        notes = notes,
                        dumbbellItems = items
                    )
                }
                showManualLogSheet = false
                editingSession = null
            }
        )
    }

    // Exercise Guide Dialog when tapping exercise chips on suggestion cards
    activeSuggestionGuide?.let { guide ->
        ExerciseGuideDialog(
            guide = guide,
            onDismiss = { activeSuggestionGuide = null }
        )
    }

    // 1-Click Post-Workout RPE Evaluation Dialog
    pendingRpeEvaluationProgram?.let { evalProgram ->
        PostWorkoutRpeDialog(
            program = evalProgram,
            onDismiss = { pendingRpeEvaluationProgram = null },
            onSubmit = { rating, notes ->
                viewModel.submitPostWorkoutEvaluation(
                    program = evalProgram,
                    modeUsed = uiState.todayStatus,
                    rating = rating,
                    notes = notes
                )
                pendingRpeEvaluationProgram = null
            }
        )
    }

    // Sign-out Confirmation Dialog
    if (showSignOutConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showSignOutConfirmDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(stringResource(R.string.sign_out_confirm_title)) },
            text = { Text(stringResource(R.string.sign_out_confirm_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showSignOutConfirmDialog = false
                        onSignOut()
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = extendedColors.dangerTint
                    ),
                    modifier = Modifier.testTag("confirm_sign_out_button")
                ) {
                    Text(stringResource(R.string.action_sign_out))
                }
            },
            dismissButton = {
                TextButton(onClick = { showSignOutConfirmDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    // Weekly AI Review Dialog (7-day coaching summary)
    WeeklyAiReviewDialog(
        state = uiState.weeklyReviewState,
        onDismiss = { viewModel.dismissWeeklyAiReview() },
        onRetry = { viewModel.requestWeeklyAiReview() },
        onOpenSettings = {
            selectedSettingsCategory = SettingsCategory.AI_THEME
            selectedTab = CoachDashboardTab.SETTINGS
        }
    )

    // In-App Auto-Updater Dialog
    InAppUpdateDialogHost(
        onShowMessage = { msg ->
            coroutineScope.launch {
                snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
            }
        }
    )

    // Full-Screen Live Workout Timer overlay
        uiState.activeWorkout?.let { activeSession ->
            ActiveWorkoutScreen(
                state = activeSession,
                onTogglePause = { viewModel.togglePauseActiveWorkout() },
                onPauseForFinish = { viewModel.pauseActiveWorkoutForFinish() },
                onResumeIfNeeded = { viewModel.resumeActiveWorkoutIfPaused() },
                onToggleExerciseCompleted = { index -> viewModel.toggleActiveExerciseCompleted(index) },
                onCancelWorkout = { viewModel.cancelActiveWorkout() },
                onConfirmFinish = { durationMin, rpe, distanceKm, notes ->
                    viewModel.finishActiveWorkout(
                        durationMin = durationMin,
                        rpe = rpe,
                        distanceKm = distanceKm,
                        notes = notes
                    )
                },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
private fun CoachHeader(
    greetingPeriod: GreetingPeriod
) {
    val extendedColors = AntiMagerTheme.extendedColors
    val greetingText = when (greetingPeriod) {
        GreetingPeriod.MORNING -> stringResource(R.string.greeting_morning)
        GreetingPeriod.AFTERNOON -> stringResource(R.string.greeting_afternoon)
        GreetingPeriod.EVENING -> stringResource(R.string.greeting_evening)
        GreetingPeriod.NIGHT -> stringResource(R.string.greeting_night)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp)
    ) {
        Text(
            text = greetingText,
            style = MaterialTheme.typography.labelLarge,
            color = extendedColors.idealAccent
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.displaySmall,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.app_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun TodayStatusSection(
    selectedStatus: TodayStatus,
    onSelectStatus: (TodayStatus) -> Unit
) {
    val extendedColors = AntiMagerTheme.extendedColors

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = stringResource(R.string.section_today_status),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TodayStatus.entries.forEach { status ->
                val isSelected = selectedStatus == status
                val accent = if (status == TodayStatus.TIRED) {
                    extendedColors.lightAccent
                } else {
                    extendedColors.idealAccent
                }
                val bg = when {
                    isSelected -> accent
                    else -> MaterialTheme.colorScheme.surface
                }
                val contentColor = when {
                    isSelected && status == TodayStatus.TIRED -> MaterialTheme.colorScheme.onSecondary
                    isSelected -> MaterialTheme.colorScheme.onPrimary
                    else -> MaterialTheme.colorScheme.onSurface
                }
                val borderColor = if (isSelected) accent else extendedColors.cardBorder

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = bg,
                    border = BorderStroke(1.dp, borderColor),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onSelectStatus(status) }
                        .testTag("status_chip_${status.name.lowercase()}")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = status.toIcon(),
                            contentDescription = null,
                            tint = if (isSelected) contentColor else accent,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = status.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = contentColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ManualLogEntryCard(
    onClick: () -> Unit
) {
    val extendedColors = AntiMagerTheme.extendedColors

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag("manual_log_card_button"),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, extendedColors.idealBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(extendedColors.idealContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.AddCircleOutline,
                    contentDescription = stringResource(R.string.cd_add_manual),
                    tint = extendedColors.idealAccent,
                    modifier = Modifier.size(24.dp)
                )
            }

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.manual_log_button_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.manual_log_button_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = extendedColors.idealAccent,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}
