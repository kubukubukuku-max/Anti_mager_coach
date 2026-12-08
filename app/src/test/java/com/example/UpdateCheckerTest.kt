package com.example

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class UpdateCheckerTest {

    @Test
    fun latestReleaseEndpoint_pointsToAntiMagerCoachRepo() {
        assertEquals(
            "https://api.github.com/repos/kubukubukuku-max/Anti_mager_coach/releases/latest",
            UpdateChecker.GITHUB_LATEST_RELEASE_URL
        )
    }

    @Test
    fun normalizeVersion_stripsLeadingVPrefix() {
        assertEquals("1.1.0", UpdateChecker.normalizeVersion("v1.1.0"))
        assertEquals("2.0.3", UpdateChecker.normalizeVersion("V2.0.3"))
        assertEquals("1.0", UpdateChecker.normalizeVersion("1.0"))
    }

    @Test
    fun isNewerVersion_comparesNumericSegmentsAccurately() {
        assertTrue(UpdateChecker.isNewerVersion("1.1.0", "1.0"))
        assertTrue(UpdateChecker.isNewerVersion("1.10", "1.2"))
        assertTrue(UpdateChecker.isNewerVersion("2.0", "1.9.9"))
        assertTrue(UpdateChecker.isNewerVersion("1.1.1", "1.1.0"))

        assertFalse(UpdateChecker.isNewerVersion("1.1.0", "1.1.0"))
        assertFalse(UpdateChecker.isNewerVersion("1.0.0", "1.0"))
        assertFalse(UpdateChecker.isNewerVersion("1.2", "1.10"))
    }

    @Test
    fun evaluateRelease_detectsUpdateAndExtractsApkUrl() {
        val assets = listOf(
            UpdateChecker.ReleaseAsset(
                name = "checksums.txt",
                downloadUrl = "https://github.com/kubukubukuku-max/Anti_mager_coach/releases/download/v1.2.0/checksums.txt"
            ),
            UpdateChecker.ReleaseAsset(
                name = "app-debug.apk",
                downloadUrl = "https://github.com/kubukubukuku-max/Anti_mager_coach/releases/download/v1.2.0/app-debug.apk"
            )
        )

        val result = UpdateChecker.evaluateRelease(
            rawTag = "v1.2.0",
            rawBody = "- Tambah Live Workout Timer\n- Perbaikan notifikasi",
            assets = assets,
            htmlUrl = "https://github.com/kubukubukuku-max/Anti_mager_coach/releases/tag/v1.2.0",
            currentVersion = "1.1.0"
        )
        assertTrue(result is UpdateCheckResult.UpdateAvailable)
        val available = result as UpdateCheckResult.UpdateAvailable
        assertEquals("1.2.0", available.latestVersion)
        assertTrue(available.notes.contains("Live Workout Timer"))
        assertEquals(
            "https://github.com/kubukubukuku-max/Anti_mager_coach/releases/download/v1.2.0/app-debug.apk",
            available.apkUrl
        )
        assertEquals(
            "https://github.com/kubukubukuku-max/Anti_mager_coach/releases/download/v1.2.0/checksums.txt",
            available.checksumUrl
        )
    }

    @Test
    fun evaluateRelease_returnsUpToDateWhenVersionMatches() {
        val result = UpdateChecker.evaluateRelease(
            rawTag = "v1.1.0",
            rawBody = "Rilis v1.1.0",
            assets = emptyList(),
            htmlUrl = "https://github.com/kubukubukuku-max/Anti_mager_coach/releases/tag/v1.1.0",
            currentVersion = "1.1.0"
        )
        assertTrue(result is UpdateCheckResult.UpToDate)
        assertEquals("1.1.0", (result as UpdateCheckResult.UpToDate).currentVersion)
    }

    @Test
    fun isTrustedGitHubUrl_allowsOnlyHttpsGitHubHosts() {
        assertTrue(
            UpdateChecker.isTrustedGitHubUrl(
                "https://github.com/kubukubukuku-max/Anti_mager_coach/releases/download/v1.1.0/app-debug.apk"
            )
        )
        assertTrue(
            UpdateChecker.isTrustedGitHubUrl(
                "https://objects.githubusercontent.com/github-production-release-asset/app.apk"
            )
        )
        assertFalse(UpdateChecker.isTrustedGitHubUrl("http://github.com/test.apk"))
        assertFalse(UpdateChecker.isTrustedGitHubUrl("https://evil.example.com/app.apk"))
        assertFalse(UpdateChecker.isTrustedGitHubUrl("javascript:alert(1)"))
    }

    @Test
    fun evaluateRelease_returnsErrorWhenNoApkAssetAttached() {
        val result = UpdateChecker.evaluateRelease(
            rawTag = "v1.4.1",
            rawBody = "Rilis baru tanpa APK",
            assets = listOf(
                UpdateChecker.ReleaseAsset(
                    name = "source.zip",
                    downloadUrl = "https://github.com/kubukubukuku-max/Anti_mager_coach/archive/refs/tags/v1.4.1.zip"
                )
            ),
            htmlUrl = "https://github.com/kubukubukuku-max/Anti_mager_coach/releases/tag/v1.4.1",
            currentVersion = "1.4.0"
        )
        assertTrue(result is UpdateCheckResult.Error)
    }

    @Test
    fun parseSha256FromChecksumText_matchesExpectedFileOrSingleEntry() {
        val sample = """
            # SHA256 checksums
            e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855  other-file.zip
            2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824 *app-release.apk
        """.trimIndent()

        assertEquals(
            "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824",
            UpdateChecker.parseSha256FromChecksumText(sample, "app-release.apk")
        )
        assertNull(UpdateChecker.parseSha256FromChecksumText("not-a-valid-checksum", "app-release.apk"))
    }

    @Test
    fun verifyDownloadedApkChecksum_succeedsOnMatchAndFailsOnMismatch() {
        val tempFile = File.createTempFile("apk-checksum-test", ".apk")
        try {
            tempFile.writeText("hello", Charsets.UTF_8)
            val expectedSha256 = "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824"

            val validResult = UpdateChecker.verifyDownloadedApkChecksum(
                apkFile = tempFile,
                checksumText = "$expectedSha256  app-release.apk",
                expectedFileName = "app-release.apk"
            )
            assertTrue(validResult.isSuccess)

            val mismatchResult = UpdateChecker.verifyDownloadedApkChecksum(
                apkFile = tempFile,
                checksumText = "0000000000000000000000000000000000000000000000000000000000000000  app-release.apk",
                expectedFileName = "app-release.apk"
            )
            assertTrue(mismatchResult.isFailure)
            assertTrue(mismatchResult.exceptionOrNull()?.message?.contains("SHA-256") == true)
        } finally {
            tempFile.delete()
        }
    }
}
