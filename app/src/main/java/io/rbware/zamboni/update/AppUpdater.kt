package io.rbware.zamboni.update

import android.content.Intent
import android.content.pm.PackageInstaller
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant

/** Where the updater is. Every state past [Checking] concerns one [AppRelease]. */
sealed interface UpdateState {
    /** Not checked since the app started. */
    data object Idle : UpdateState

    data object Checking : UpdateState

    data object UpToDate : UpdateState

    data class Available(val release: AppRelease) : UpdateState

    /** @param progress 0..1, or null when the size isn't known. */
    data class Downloading(val release: AppRelease, val progress: Float?) : UpdateState

    /** Handed to Android; waiting on the user's confirmation or the install itself. */
    data class Installing(val release: AppRelease) : UpdateState

    /** @param installStatus the [PackageInstaller] status, for an install failure. */
    data class Failed(
        val release: AppRelease?,
        val step: Step,
        val detail: String?,
        val installStatus: Int? = null,
    ) : UpdateState {
        enum class Step { CHECK, DOWNLOAD, INSTALL }
    }
}

/**
 * Keeps the app up to date from its GitHub releases page.
 *
 * [checkAutomatically] runs when the app comes to the foreground, at most every
 * [AUTO_CHECK_INTERVAL], and raises the update prompt for a newer release unless the user
 * skipped that version. [checkNow] is the manual check in About and always asks GitHub.
 *
 * Off in debug builds: they have their own package name, so a release APK would install as a
 * second app instead of updating this one.
 */
class AppUpdater(
    private val releases: GitHubReleaseClient,
    private val installer: UpdateInstaller,
    private val store: DataStore<Preferences>,
    private val scope: CoroutineScope,
    private val currentVersion: String,
    val isEnabled: Boolean,
    private val now: () -> Instant = Instant::now,
) {
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    private val _promptVisible = MutableStateFlow(false)

    /** Whether the update dialog is showing. */
    val promptVisible: StateFlow<Boolean> = _promptVisible.asStateFlow()

    private val _pendingConfirmation = MutableStateFlow<Intent?>(null)

    /**
     * Android's install confirmation screen, waiting to be started. The activity starts it
     * while it is on screen (a background start could be blocked) and then calls
     * [confirmationStarted].
     */
    val pendingConfirmation: StateFlow<Intent?> = _pendingConfirmation.asStateFlow()

    private var job: Job? = null

    private val busy: Boolean
        get() = job?.isActive == true || _state.value is UpdateState.Installing

    fun checkAutomatically() {
        if (!isEnabled || busy) return
        job = scope.launch {
            val prefs = store.data.first()
            val lastCheck = prefs[LAST_CHECK]?.let(Instant::ofEpochMilli)
            if (lastCheck != null && Duration.between(lastCheck, now()) < AUTO_CHECK_INTERVAL) return@launch
            val release = check() ?: return@launch
            if (prefs[SKIPPED_VERSION] != release.version) _promptVisible.value = true
        }
    }

    fun checkNow() {
        if (!isEnabled || busy) return
        job = scope.launch { check() }
    }

    /** The newer release, if there is one. Also sets [state]. */
    private suspend fun check(): AppRelease? {
        _state.value = UpdateState.Checking
        return try {
            val latest = releases.latest()
            store.edit { it[LAST_CHECK] = now().toEpochMilli() }
            val newer = latest?.takeIf { isNewerVersion(it.version, currentVersion) }
            _state.value = newer?.let { UpdateState.Available(it) } ?: UpdateState.UpToDate
            newer
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Update check failed: $e")
            _state.value = UpdateState.Failed(null, UpdateState.Failed.Step.CHECK, e.message)
            null
        }
    }

    /** Downloads and installs [release], showing progress in the prompt. */
    fun install(release: AppRelease) {
        if (!isEnabled || busy) return
        _promptVisible.value = true
        job = scope.launch {
            _state.value = UpdateState.Downloading(release, 0f)
            try {
                installer.install(
                    release,
                    onProgress = { _state.value = UpdateState.Downloading(release, it) },
                    // Set before the commit, so the installer's answer can't arrive first and be overwritten.
                    onCommitting = { _state.value = UpdateState.Installing(release) },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Update download failed: $e")
                _state.value = UpdateState.Failed(release, UpdateState.Failed.Step.DOWNLOAD, e.message)
            }
        }
    }

    fun showPrompt() {
        _promptVisible.value = true
    }

    /** Closes the prompt. A download in progress carries on. */
    fun dismissPrompt() {
        _promptVisible.value = false
    }

    /** Closes the prompt and stops prompting for [release]; About still offers it. */
    fun skip(release: AppRelease) {
        _promptVisible.value = false
        scope.launch { store.edit { it[SKIPPED_VERSION] = release.version } }
    }

    fun onConfirmationNeeded(intent: Intent) {
        _pendingConfirmation.value = intent
    }

    fun confirmationStarted() {
        _pendingConfirmation.value = null
    }

    fun onInstalled() {
        _promptVisible.value = false
        _state.value = UpdateState.UpToDate
    }

    /** [status] is a [PackageInstaller] status code. */
    fun onInstallFailed(status: Int, message: String?) {
        _pendingConfirmation.value = null
        val release = releaseOf(_state.value)
        _state.value = when {
            // The user said no on the confirmation screen: offer the update again.
            status == PackageInstaller.STATUS_FAILURE_ABORTED && release != null -> UpdateState.Available(release)
            else -> {
                Log.w(TAG, "Update install failed: status $status, $message")
                UpdateState.Failed(release, UpdateState.Failed.Step.INSTALL, message, status)
            }
        }
    }

    private fun releaseOf(state: UpdateState): AppRelease? = when (state) {
        is UpdateState.Available -> state.release
        is UpdateState.Downloading -> state.release
        is UpdateState.Installing -> state.release
        is UpdateState.Failed -> state.release
        UpdateState.Idle, UpdateState.Checking, UpdateState.UpToDate -> null
    }

    companion object {
        private const val TAG = "AppUpdater"
        val AUTO_CHECK_INTERVAL: Duration = Duration.ofHours(6)
        private val LAST_CHECK = longPreferencesKey("last_check")
        private val SKIPPED_VERSION = stringPreferencesKey("skipped_version")
    }
}
