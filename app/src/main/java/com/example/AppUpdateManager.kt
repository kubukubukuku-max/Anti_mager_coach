package com.example

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

sealed interface AppUpdateDialogState {
    data object Hidden : AppUpdateDialogState

    data class Available(
        val update: UpdateCheckResult.UpdateAvailable
    ) : AppUpdateDialogState

    data class Downloading(
        val update: UpdateCheckResult.UpdateAvailable,
        val progressPercent: Int?,
        val downloadedBytes: Long,
        val totalBytes: Long
    ) : AppUpdateDialogState

    data class WaitingInstallPermission(
        val update: UpdateCheckResult.UpdateAvailable,
        val apkFile: File
    ) : AppUpdateDialogState

    data class ReadyToInstall(
        val update: UpdateCheckResult.UpdateAvailable,
        val apkFile: File
    ) : AppUpdateDialogState

    data class Error(
        val update: UpdateCheckResult.UpdateAvailable,
        val message: String
    ) : AppUpdateDialogState
}

object AppUpdateManager {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _dialogState = MutableStateFlow<AppUpdateDialogState>(AppUpdateDialogState.Hidden)
    val dialogState: StateFlow<AppUpdateDialogState> = _dialogState.asStateFlow()

    private val _isChecking = MutableStateFlow(false)
    val isChecking: StateFlow<Boolean> = _isChecking.asStateFlow()

    private val _statusFeedback = MutableStateFlow<Pair<Boolean, String>?>(null)
    val statusFeedback: StateFlow<Pair<Boolean, String>?> = _statusFeedback.asStateFlow()

    @Volatile
    private var hasAutoCheckedOnStart = false

    private var downloadJob: Job? = null

    fun checkForUpdateOnAppStart(context: Context) {
        if (hasAutoCheckedOnStart) return
        hasAutoCheckedOnStart = true
        val appContext = context.applicationContext
        scope.launch {
            val result = UpdateChecker.checkLatestRelease(appContext)
            if (result is UpdateCheckResult.UpdateAvailable) {
                _statusFeedback.value = true to "Versi baru v${result.latestVersion} tersedia!"
                if (_dialogState.value is AppUpdateDialogState.Hidden) {
                    _dialogState.value = AppUpdateDialogState.Available(result)
                }
            }
        }
    }

    fun checkForUpdateManually(
        context: Context,
        onShowMessage: (String) -> Unit
    ) {
        if (_isChecking.value || _dialogState.value is AppUpdateDialogState.Downloading) return
        val appContext = context.applicationContext
        _isChecking.value = true
        _statusFeedback.value = null

        scope.launch {
            try {
                when (val result = UpdateChecker.checkLatestRelease(appContext)) {
                    is UpdateCheckResult.UpToDate -> {
                        val msg = appContext.getString(R.string.update_status_up_to_date)
                        _statusFeedback.value = true to msg
                        onShowMessage(msg)
                    }
                    is UpdateCheckResult.UpdateAvailable -> {
                        _statusFeedback.value = true to "Versi baru v${result.latestVersion} tersedia!"
                        _dialogState.value = AppUpdateDialogState.Available(result)
                    }
                    is UpdateCheckResult.Error -> {
                        _statusFeedback.value = false to result.message
                        onShowMessage(result.message)
                    }
                }
            } finally {
                _isChecking.value = false
            }
        }
    }

    fun startDownloadAndInstall(
        context: Context,
        update: UpdateCheckResult.UpdateAvailable,
        onShowMessage: (String) -> Unit
    ) {
        if (_dialogState.value is AppUpdateDialogState.Downloading) return
        val appContext = context.applicationContext

        downloadJob?.cancel()
        _dialogState.value = AppUpdateDialogState.Downloading(
            update = update,
            progressPercent = 0,
            downloadedBytes = 0L,
            totalBytes = -1L
        )

        downloadJob = scope.launch {
            try {
                val downloadResult = UpdateChecker.downloadApkToCache(
                    context = appContext,
                    apkUrl = update.apkUrl,
                    expectedChecksumUrl = update.checksumUrl,
                    expectedApkFileName = update.apkUrl.substringAfterLast('/').substringBefore('?')
                ) { percent, downloadedBytes, totalBytes ->
                    if (_dialogState.value is AppUpdateDialogState.Downloading) {
                        _dialogState.value = AppUpdateDialogState.Downloading(
                            update = update,
                            progressPercent = percent,
                            downloadedBytes = downloadedBytes,
                            totalBytes = totalBytes
                        )
                    }
                }

                downloadResult.fold(
                    onSuccess = { apkFile ->
                        launchInstallOrPermissionSettings(
                            context = appContext,
                            update = update,
                            apkFile = apkFile,
                            onShowMessage = onShowMessage
                        )
                    },
                    onFailure = { error ->
                        val msg = error.message ?: "Gagal mengunduh file APK pembaruan."
                        _dialogState.value = AppUpdateDialogState.Error(update, msg)
                    }
                )
            } catch (_: CancellationException) {
                if (_dialogState.value is AppUpdateDialogState.Downloading) {
                    _dialogState.value = AppUpdateDialogState.Available(update)
                }
            }
        }
    }

    fun launchInstallOrPermissionSettings(
        context: Context,
        update: UpdateCheckResult.UpdateAvailable,
        apkFile: File,
        onShowMessage: (String) -> Unit
    ) {
        val appContext = context.applicationContext
        if (!apkFile.exists() || apkFile.length() <= 0L) {
            _dialogState.value = AppUpdateDialogState.Error(
                update = update,
                message = "File APK pembaruan tidak ditemukan. Silakan unduh ulang."
            )
            return
        }

        if (UpdateChecker.canRequestPackageInstalls(appContext)) {
            _dialogState.value = AppUpdateDialogState.ReadyToInstall(update, apkFile)
            try {
                appContext.startActivity(UpdateChecker.createInstallApkIntent(appContext, apkFile))
            } catch (_: Exception) {
                val msg = "Gagal membuka installer Android. Ketuk Pasang Sekarang untuk mencoba lagi."
                _dialogState.value = AppUpdateDialogState.Error(update, msg)
                onShowMessage(msg)
            }
        } else {
            _dialogState.value = AppUpdateDialogState.WaitingInstallPermission(update, apkFile)
            try {
                appContext.startActivity(UpdateChecker.createUnknownSourcesSettingsIntent(appContext))
            } catch (_: Exception) {
                onShowMessage("Aktifkan izin \"Instal aplikasi tidak dikenal\" untuk Anti-Mager Coach di Pengaturan HP.")
            }
        }
    }

    fun onAppResumed(
        context: Context,
        onShowMessage: (String) -> Unit
    ) {
        val current = _dialogState.value
        if (current is AppUpdateDialogState.WaitingInstallPermission &&
            UpdateChecker.canRequestPackageInstalls(context)
        ) {
            launchInstallOrPermissionSettings(
                context = context,
                update = current.update,
                apkFile = current.apkFile,
                onShowMessage = onShowMessage
            )
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        val current = _dialogState.value
        if (current is AppUpdateDialogState.Downloading) {
            _dialogState.value = AppUpdateDialogState.Hidden
        }
    }

    fun dismissDialog() {
        if (_dialogState.value is AppUpdateDialogState.Downloading) {
            return
        }
        _dialogState.value = AppUpdateDialogState.Hidden
    }
}
