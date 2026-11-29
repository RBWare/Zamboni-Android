package io.rbware.zamboni.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.IntentCompat
import io.rbware.zamboni.ZamboniApplication
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Downloads a release APK straight into a [PackageInstaller] session and commits it. Android
 * then asks the user to confirm (and, the first time, to allow installs from this app); the
 * outcome arrives at [UpdateInstallReceiver]. Android refuses an APK signed with a different
 * key, so only genuine releases can replace the app.
 */
class UpdateInstaller(private val context: Context, client: OkHttpClient) {

    /** The shared client gives up after 20 seconds, too short for an APK on a slow connection. */
    private val downloadClient = client.newBuilder()
        .callTimeout(0, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    /**
     * Downloads [release] and hands it to the system installer. [onProgress] gets 0..1, or null
     * when the size isn't known. [onCommitting] runs once the download is complete, just
     * before the session is committed. Returns once the install is committed, not once it's done.
     */
    suspend fun install(
        release: AppRelease,
        onProgress: (Float?) -> Unit,
        onCommitting: () -> Unit,
    ) = withContext(Dispatchers.IO) {
        val packageInstaller = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setInstallReason(PackageManager.INSTALL_REASON_USER)
            if (release.apkSize > 0) setSize(release.apkSize)
            // Skips the confirmation when Android allows it (this app installed the current version).
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val sessionId = packageInstaller.createSession(params)
        val session = packageInstaller.openSession(sessionId)
        var committed = false
        try {
            val request = Request.Builder().url(release.apkUrl).build()
            downloadClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("Download failed: HTTP ${response.code}")
                val body = response.body
                val total = body.contentLength().takeIf { it > 0 } ?: release.apkSize
                session.openWrite(APK_NAME, 0, if (total > 0) total else -1).use { out ->
                    body.byteStream().use { input ->
                        val buffer = ByteArray(BUFFER_BYTES)
                        var written = 0L
                        while (true) {
                            ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            out.write(buffer, 0, read)
                            written += read
                            onProgress(if (total > 0) (written.toFloat() / total).coerceAtMost(1f) else null)
                        }
                    }
                    session.fsync(out)
                }
            }
            onCommitting()
            session.commit(UpdateInstallReceiver.pendingIntent(context, sessionId).intentSender)
            committed = true
        } finally {
            if (!committed) session.abandon()
            session.close()
        }
    }

    private companion object {
        const val APK_NAME = "base.apk"
        const val BUFFER_BYTES = 64 * 1024
    }
}

/** Receives the installer's status for a committed update and passes it to [AppUpdater]. */
class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val updater = (context.applicationContext as ZamboniApplication).container.appUpdater
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                if (confirm != null) {
                    updater.onConfirmationNeeded(confirm)
                } else {
                    updater.onInstallFailed(status, null)
                }
            }
            // The app is replaced and its process stopped right after this, if not before.
            PackageInstaller.STATUS_SUCCESS -> updater.onInstalled()
            else -> updater.onInstallFailed(status, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE))
        }
    }

    companion object {
        /** Mutable: the installer adds the status extras to it. */
        fun pendingIntent(context: Context, sessionId: Int): PendingIntent {
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val intent = Intent(context, UpdateInstallReceiver::class.java).setPackage(context.packageName)
            return PendingIntent.getBroadcast(context, sessionId, intent, flags)
        }
    }
}
