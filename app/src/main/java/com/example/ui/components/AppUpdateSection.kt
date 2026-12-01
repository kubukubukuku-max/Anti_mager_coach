package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Downloading
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Update
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.AppUpdateDialogState
import com.example.AppUpdateManager
import com.example.R
import com.example.UpdateChecker
import com.example.ui.theme.AntiMagerTheme
import java.util.Locale

@Composable
fun AppUpdateCard(
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val extendedColors = AntiMagerTheme.extendedColors
    val context = LocalContext.current

    val currentVersion = remember(context) {
        UpdateChecker.getInstalledVersionName(context)
    }

    val isChecking by AppUpdateManager.isChecking.collectAsStateWithLifecycle()
    val statusFeedback by AppUpdateManager.statusFeedback.collectAsStateWithLifecycle()

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, extendedColors.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .testTag("app_update_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = extendedColors.idealContainer,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SystemUpdate,
                            contentDescription = null,
                            tint = extendedColors.idealAccent,
                            modifier = Modifier.padding(9.dp)
                        )
                    }
                    Column {
                        Text(
                            text = stringResource(R.string.settings_update_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.settings_update_current_version, currentVersion),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("app_current_version_text")
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = extendedColors.warmSandSurface
                ) {
                    Text(
                        text = "v$currentVersion",
                        style = MaterialTheme.typography.labelSmall,
                        color = extendedColors.subtleInk,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            statusFeedback?.let { (isPositive, message) ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isPositive) extendedColors.idealAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("app_update_status_text")
                )
            }

            OutlinedButton(
                onClick = {
                    AppUpdateManager.checkForUpdateManually(
                        context = context,
                        onShowMessage = onShowMessage
                    )
                },
                enabled = !isChecking,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, extendedColors.idealBorder),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = extendedColors.idealAccent
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("check_update_button")
            ) {
                if (isChecking) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = extendedColors.idealAccent
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.update_checking_label),
                        style = MaterialTheme.typography.labelLarge
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Update,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.action_check_update),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}

@Composable
fun InAppUpdateDialogHost(
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val dialogState by AppUpdateManager.dialogState.collectAsStateWithLifecycle()

    when (val state = dialogState) {
        is AppUpdateDialogState.Hidden -> Unit

        is AppUpdateDialogState.Available -> {
            UpdateAvailableDialog(
                latestVersion = state.update.latestVersion,
                notes = state.update.notes,
                onDismiss = { AppUpdateManager.dismissDialog() },
                onUpdateNowClick = {
                    AppUpdateManager.startDownloadAndInstall(
                        context = context,
                        update = state.update,
                        onShowMessage = onShowMessage
                    )
                }
            )
        }

        is AppUpdateDialogState.Downloading -> {
            UpdateDownloadingDialog(
                latestVersion = state.update.latestVersion,
                progressPercent = state.progressPercent,
                downloadedBytes = state.downloadedBytes,
                totalBytes = state.totalBytes,
                onCancel = { AppUpdateManager.cancelDownload() }
            )
        }

        is AppUpdateDialogState.WaitingInstallPermission -> {
            UpdatePermissionDialog(
                latestVersion = state.update.latestVersion,
                onOpenSettingsOrInstall = {
                    AppUpdateManager.launchInstallOrPermissionSettings(
                        context = context,
                        update = state.update,
                        apkFile = state.apkFile,
                        onShowMessage = onShowMessage
                    )
                },
                onDismiss = { AppUpdateManager.dismissDialog() }
            )
        }

        is AppUpdateDialogState.ReadyToInstall -> {
            UpdateReadyToInstallDialog(
                latestVersion = state.update.latestVersion,
                onInstallNow = {
                    AppUpdateManager.launchInstallOrPermissionSettings(
                        context = context,
                        update = state.update,
                        apkFile = state.apkFile,
                        onShowMessage = onShowMessage
                    )
                },
                onDismiss = { AppUpdateManager.dismissDialog() }
            )
        }

        is AppUpdateDialogState.Error -> {
            UpdateErrorDialog(
                message = state.message,
                onRetry = {
                    AppUpdateManager.startDownloadAndInstall(
                        context = context,
                        update = state.update,
                        onShowMessage = onShowMessage
                    )
                },
                onDismiss = { AppUpdateManager.dismissDialog() }
            )
        }
    }
}

@Composable
private fun UpdateAvailableDialog(
    latestVersion: String,
    notes: String,
    onDismiss: () -> Unit,
    onUpdateNowClick: () -> Unit
) {
    val extendedColors = AntiMagerTheme.extendedColors

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(22.dp),
        icon = {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = extendedColors.idealContainer,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.NewReleases,
                    contentDescription = null,
                    tint = extendedColors.idealAccent,
                    modifier = Modifier.padding(11.dp)
                )
            }
        },
        title = {
            Text(
                text = stringResource(R.string.update_dialog_title, latestVersion),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 260.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.update_dialog_notes_header),
                    style = MaterialTheme.typography.labelLarge,
                    color = extendedColors.idealAccent
                )
                Text(
                    text = notes,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("update_dialog_notes_text")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onUpdateNowClick,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = extendedColors.idealAccent,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("download_update_button")
            ) {
                Text(
                    text = stringResource(R.string.action_download_update),
                    style = MaterialTheme.typography.labelLarge
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("dismiss_update_dialog_button")
            ) {
                Text(stringResource(R.string.action_later))
            }
        }
    )
}

@Composable
private fun UpdateDownloadingDialog(
    latestVersion: String,
    progressPercent: Int?,
    downloadedBytes: Long,
    totalBytes: Long,
    onCancel: () -> Unit
) {
    val extendedColors = AntiMagerTheme.extendedColors

    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false
        ),
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(22.dp),
        icon = {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = extendedColors.idealContainer,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Downloading,
                    contentDescription = null,
                    tint = extendedColors.idealAccent,
                    modifier = Modifier.padding(11.dp)
                )
            }
        },
        title = {
            Text(
                text = stringResource(R.string.update_downloading_title, latestVersion),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (progressPercent != null) {
                            stringResource(R.string.update_downloading_percent, progressPercent)
                        } else {
                            stringResource(R.string.update_downloading_indeterminate)
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = extendedColors.idealAccent,
                        modifier = Modifier.testTag("update_download_percent_text")
                    )

                    if (downloadedBytes > 0L) {
                        val sizeText = if (totalBytes > 0L) {
                            "${formatMegabytes(downloadedBytes)} / ${formatMegabytes(totalBytes)}"
                        } else {
                            formatMegabytes(downloadedBytes)
                        }
                        Text(
                            text = sizeText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (progressPercent != null) {
                    LinearProgressIndicator(
                        progress = { (progressPercent.coerceIn(0, 100)) / 100f },
                        color = extendedColors.idealAccent,
                        trackColor = extendedColors.idealContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .testTag("update_download_progress_bar")
                    )
                } else {
                    LinearProgressIndicator(
                        color = extendedColors.idealAccent,
                        trackColor = extendedColors.idealContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .testTag("update_download_progress_bar")
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onCancel,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("cancel_update_download_button")
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
private fun UpdatePermissionDialog(
    latestVersion: String,
    onOpenSettingsOrInstall: () -> Unit,
    onDismiss: () -> Unit
) {
    val extendedColors = AntiMagerTheme.extendedColors

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(22.dp),
        icon = {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = extendedColors.lightContainer,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.AdminPanelSettings,
                    contentDescription = null,
                    tint = extendedColors.lightAccent,
                    modifier = Modifier.padding(11.dp)
                )
            }
        },
        title = {
            Text(
                text = stringResource(R.string.update_permission_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            Text(
                text = stringResource(R.string.update_permission_body, latestVersion),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("update_permission_body_text")
            )
        },
        confirmButton = {
            Button(
                onClick = onOpenSettingsOrInstall,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = extendedColors.idealAccent,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("open_install_permission_button")
            ) {
                Text(
                    text = stringResource(R.string.action_open_install_permission),
                    style = MaterialTheme.typography.labelLarge
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.cd_close))
            }
        }
    )
}

@Composable
private fun UpdateReadyToInstallDialog(
    latestVersion: String,
    onInstallNow: () -> Unit,
    onDismiss: () -> Unit
) {
    val extendedColors = AntiMagerTheme.extendedColors

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(22.dp),
        icon = {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = extendedColors.idealContainer,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.InstallMobile,
                    contentDescription = null,
                    tint = extendedColors.idealAccent,
                    modifier = Modifier.padding(11.dp)
                )
            }
        },
        title = {
            Text(
                text = stringResource(R.string.update_ready_title, latestVersion),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            Text(
                text = stringResource(R.string.update_ready_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        confirmButton = {
            Button(
                onClick = onInstallNow,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = extendedColors.idealAccent,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("install_downloaded_apk_button")
            ) {
                Text(
                    text = stringResource(R.string.action_install_now),
                    style = MaterialTheme.typography.labelLarge
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.cd_close))
            }
        }
    )
}

@Composable
private fun UpdateErrorDialog(
    message: String,
    onRetry: () -> Unit,
    onDismiss: () -> Unit
) {
    val extendedColors = AntiMagerTheme.extendedColors

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(22.dp),
        icon = {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = extendedColors.lightContainer,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = extendedColors.dangerTint,
                    modifier = Modifier.padding(11.dp)
                )
            }
        },
        title = {
            Text(
                text = stringResource(R.string.update_error_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("update_error_message_text")
            )
        },
        confirmButton = {
            Button(
                onClick = onRetry,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = extendedColors.idealAccent,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("retry_update_download_button")
            ) {
                Text(
                    text = stringResource(R.string.action_retry),
                    style = MaterialTheme.typography.labelLarge
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.cd_close))
            }
        }
    )
}

private fun formatMegabytes(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return String.format(Locale.US, "%.1f MB", mb)
}
