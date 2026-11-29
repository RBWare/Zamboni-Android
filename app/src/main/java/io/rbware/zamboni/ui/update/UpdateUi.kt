package io.rbware.zamboni.ui.update

import android.content.ActivityNotFoundException
import android.content.pm.PackageInstaller
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.rbware.zamboni.BuildConfig
import io.rbware.zamboni.R
import io.rbware.zamboni.ZamboniApplication
import io.rbware.zamboni.update.AppUpdater
import io.rbware.zamboni.update.UpdateState
import kotlin.math.roundToInt

/** The app's [AppUpdater]. */
@Composable
fun rememberAppUpdater(): AppUpdater =
    (LocalContext.current.applicationContext as ZamboniApplication).container.appUpdater

/**
 * The update dialog, while [AppUpdater.promptVisible], and the launcher for Android's install
 * confirmation. Host it once, on the main screen.
 */
@Composable
fun UpdatePrompt(updater: AppUpdater = rememberAppUpdater()) {
    val context = LocalContext.current
    val confirmation by updater.pendingConfirmation.collectAsStateWithLifecycle()
    // Collected only while the activity is started, so the confirmation opens while on screen.
    LaunchedEffect(confirmation) {
        val intent = confirmation ?: return@LaunchedEffect
        updater.confirmationStarted()
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            updater.onInstallFailed(PackageInstaller.STATUS_FAILURE, null)
        }
    }

    val visible by updater.promptVisible.collectAsStateWithLifecycle()
    val state by updater.state.collectAsStateWithLifecycle()
    if (!visible) return
    when (val s = state) {
        is UpdateState.Available -> AlertDialog(
            onDismissRequest = updater::dismissPrompt,
            title = { Text(stringResource(R.string.update_available_title)) },
            text = {
                Column {
                    Text(stringResource(R.string.update_available_body, s.release.version, BuildConfig.VERSION_NAME))
                    if (s.release.notes.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        Text(
                            s.release.notes,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState()),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { updater.install(s.release) }) { Text(stringResource(R.string.update_install)) }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { updater.skip(s.release) }) { Text(stringResource(R.string.update_skip)) }
                    TextButton(onClick = updater::dismissPrompt) { Text(stringResource(R.string.update_later)) }
                }
            },
        )
        is UpdateState.Downloading -> ProgressDialog(
            title = stringResource(R.string.update_downloading_title, s.release.version),
            message = s.progress?.let { stringResource(R.string.update_percent, (it * 100).roundToInt()) },
            progress = s.progress,
            onHide = updater::dismissPrompt,
        )
        is UpdateState.Installing -> ProgressDialog(
            title = stringResource(R.string.update_installing_title, s.release.version),
            message = stringResource(R.string.update_installing_body),
            progress = null,
            onHide = updater::dismissPrompt,
        )
        is UpdateState.Failed -> AlertDialog(
            onDismissRequest = updater::dismissPrompt,
            title = { Text(stringResource(R.string.update_failed_title)) },
            text = { Text(failureMessage(s)) },
            confirmButton = {
                TextButton(onClick = { s.release?.let(updater::install) ?: updater.checkNow() }) {
                    Text(stringResource(R.string.update_retry))
                }
            },
            dismissButton = {
                TextButton(onClick = updater::dismissPrompt) { Text(stringResource(R.string.update_close)) }
            },
        )
        UpdateState.Idle, UpdateState.Checking, UpdateState.UpToDate -> Unit
    }
}

@Composable
private fun ProgressDialog(title: String, message: String?, progress: Float?, onHide: () -> Unit) {
    AlertDialog(
        onDismissRequest = onHide,
        title = { Text(title) },
        text = {
            Column {
                if (progress != null) {
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                if (message != null) {
                    Spacer(Modifier.height(12.dp))
                    Text(message, style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = { TextButton(onClick = onHide) { Text(stringResource(R.string.update_hide)) } },
    )
}

/** One line for the About screen's update row. */
@Composable
fun updateStatusText(state: UpdateState): String = when (state) {
    UpdateState.Idle -> stringResource(R.string.update_check)
    UpdateState.Checking -> stringResource(R.string.update_checking)
    UpdateState.UpToDate -> stringResource(R.string.update_up_to_date)
    is UpdateState.Available -> stringResource(R.string.update_available_row, state.release.version)
    is UpdateState.Downloading -> state.progress
        ?.let { stringResource(R.string.update_downloading_row_percent, (it * 100).roundToInt()) }
        ?: stringResource(R.string.update_downloading_row)
    is UpdateState.Installing -> stringResource(R.string.update_installing_row)
    is UpdateState.Failed -> stringResource(R.string.update_failed_row)
}

@Composable
private fun failureMessage(state: UpdateState.Failed): String {
    val reason = when (state.installStatus) {
        PackageInstaller.STATUS_FAILURE_CONFLICT,
        PackageInstaller.STATUS_FAILURE_INCOMPATIBLE,
        -> stringResource(R.string.update_error_signature)
        PackageInstaller.STATUS_FAILURE_STORAGE -> stringResource(R.string.update_error_storage)
        PackageInstaller.STATUS_FAILURE_INVALID -> stringResource(R.string.update_error_invalid)
        PackageInstaller.STATUS_FAILURE_BLOCKED -> stringResource(R.string.update_error_blocked)
        else -> state.detail
    }
    val step = when (state.step) {
        UpdateState.Failed.Step.CHECK -> stringResource(R.string.update_error_check)
        UpdateState.Failed.Step.DOWNLOAD -> stringResource(R.string.update_error_download)
        UpdateState.Failed.Step.INSTALL -> stringResource(R.string.update_error_install)
    }
    return if (reason.isNullOrBlank()) step else "$step\n\n$reason"
}
