package io.rbware.zamboni

import io.rbware.zamboni.update.GitHubReleaseClient
import io.rbware.zamboni.update.GitHubReleaseDto
import io.rbware.zamboni.update.isNewerVersion
import io.rbware.zamboni.update.parseVersion
import io.rbware.zamboni.update.toAppRelease
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateTest {

    private fun release(): GitHubReleaseDto {
        val text = checkNotNull(javaClass.classLoader?.getResource("github_release_latest.json")).readText()
        return GitHubReleaseClient.json.decodeFromString(text)
    }

    @Test
    fun latestRelease_parsesTagAndApk() {
        val release = checkNotNull(release().toAppRelease())
        assertEquals("3.0.1", release.version)
        assertEquals("https://github.com/RBWare/Zamboni-Android/releases/download/v3.0.1/zamboni-3.0.1.apk", release.apkUrl)
        assertEquals(3962941L, release.apkSize)
        assertEquals("Fix an ANR with previous NAHL update", release.notes)
    }

    @Test
    fun release_withoutApkOrUnpublishedIsIgnored() {
        assertNull(release().copy(assets = emptyList()).toAppRelease())
        assertNull(release().copy(prerelease = true).toAppRelease())
        assertNull(release().copy(draft = true).toAppRelease())
        assertNull(release().copy(tagName = "nightly").toAppRelease())
    }

    @Test
    fun versions_compareNumerically() {
        assertEquals(listOf(3, 0, 2), parseVersion("v3.0.2"))
        assertEquals(listOf(3, 0, 2), parseVersion("3.0.2-debug"))
        assertNull(parseVersion("latest"))

        assertTrue(isNewerVersion("3.0.2", "3.0.1"))
        assertTrue(isNewerVersion("3.0.10", "3.0.9"))
        assertTrue(isNewerVersion("3.1", "3.0.9"))
        assertTrue(isNewerVersion("4.0.0", "3.9.9"))
        assertFalse(isNewerVersion("3.0.1", "3.0.1"))
        assertFalse(isNewerVersion("3.1", "3.1.0"))
        assertFalse(isNewerVersion("3.0.1", "3.0.2"))
        assertFalse(isNewerVersion("garbage", "3.0.1"))
    }
}
