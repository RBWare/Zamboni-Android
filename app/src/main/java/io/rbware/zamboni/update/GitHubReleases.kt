package io.rbware.zamboni.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/** A published release that can be installed over this app. */
data class AppRelease(
    /** e.g. "3.0.2", from the tag "v3.0.2". */
    val version: String,
    /** Release notes as written on GitHub (Markdown), or empty. */
    val notes: String,
    val pageUrl: String,
    val apkUrl: String,
    /** Bytes, or 0 if GitHub didn't say. */
    val apkSize: Long,
)

/**
 * Reads the newest release from the GitHub releases page of [repo]. Unauthenticated, so
 * GitHub allows 60 requests an hour per IP address; [AppUpdater] checks far less often.
 */
class GitHubReleaseClient(
    private val client: OkHttpClient,
    private val repo: String = REPO,
) {
    /**
     * The latest published release (drafts and pre-releases are never "latest"), or null if
     * the repo has none or it carries no APK.
     */
    suspend fun latest(): AppRelease? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("https://api.github.com/repos/$repo/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .build()
        client.newCall(request).execute().use { response ->
            when {
                response.code == 404 -> null
                !response.isSuccessful -> throw IOException("GitHub answered HTTP ${response.code}")
                else -> json.decodeFromString<GitHubReleaseDto>(response.body.string()).toAppRelease()
            }
        }
    }

    companion object {
        const val REPO = "RBWare/Zamboni-Android"

        val json = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
            explicitNulls = false
        }
    }
}

/** `GET /repos/{owner}/{repo}/releases/latest`. Only the fields the app uses are modeled. */
@Serializable
data class GitHubReleaseDto(
    /** e.g. "v3.0.1". */
    @SerialName("tag_name") val tagName: String,
    val body: String? = null,
    @SerialName("html_url") val htmlUrl: String,
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    val assets: List<GitHubAssetDto> = emptyList(),
)

@Serializable
data class GitHubAssetDto(
    /** e.g. "zamboni-3.0.1.apk". */
    val name: String,
    val size: Long = 0,
    @SerialName("browser_download_url") val downloadUrl: String,
)

/** The release as an [AppRelease], or null if it isn't a usable published release with an APK. */
fun GitHubReleaseDto.toAppRelease(): AppRelease? {
    if (draft || prerelease) return null
    val apk = assets.firstOrNull { it.name.endsWith(".apk", ignoreCase = true) } ?: return null
    val version = tagName.trim().removePrefix("v").removePrefix("V")
    if (parseVersion(version) == null) return null
    return AppRelease(
        version = version,
        notes = body.orEmpty().trim(),
        pageUrl = htmlUrl,
        apkUrl = apk.downloadUrl,
        apkSize = apk.size,
    )
}

/** "3.0.2", "v3.0.2" or "3.0.2-debug" as [3, 0, 2]; null if it doesn't start with a number. */
fun parseVersion(text: String): List<Int>? {
    val core = text.trim().removePrefix("v").removePrefix("V").substringBefore('-').substringBefore('+')
    if (core.isEmpty()) return null
    return core.split('.').map { it.toIntOrNull() ?: return null }
}

/** Whether [candidate] is a later version than [current]. Missing parts count as 0 (3.1 == 3.1.0). */
fun isNewerVersion(candidate: String, current: String): Boolean {
    val a = parseVersion(candidate) ?: return false
    val b = parseVersion(current) ?: return false
    for (i in 0 until maxOf(a.size, b.size)) {
        val x = a.getOrElse(i) { 0 }
        val y = b.getOrElse(i) { 0 }
        if (x != y) return x > y
    }
    return false
}
