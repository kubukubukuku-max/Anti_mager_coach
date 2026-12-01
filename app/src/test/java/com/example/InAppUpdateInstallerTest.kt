package com.example

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class InAppUpdateInstallerTest {

    @Test
    fun getUpdateApkFile_usesInternalCacheUpdateApk() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = UpdateChecker.getUpdateApkFile(context)
        assertEquals(File(context.cacheDir, "update.apk").absolutePath, file.absolutePath)
    }

    @Test
    fun createUnknownSourcesSettingsIntent_targetsAppPackage() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val intent = UpdateChecker.createUnknownSourcesSettingsIntent(context)
        assertEquals(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, intent.action)
        assertEquals("package:${context.packageName}", intent.dataString)
        assertTrue((intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0)
    }

    @Test
    fun createInstallApkIntent_usesFileProviderAndApkMimeType() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val apkFile = UpdateChecker.getUpdateApkFile(context)
        apkFile.parentFile?.mkdirs()
        apkFile.writeBytes(byteArrayOf(0x50, 0x4B, 0x03, 0x04))
        try {
            val intent = UpdateChecker.createInstallApkIntent(context, apkFile)
            assertEquals(Intent.ACTION_VIEW, intent.action)
            assertEquals("application/vnd.android.package-archive", intent.type)
            assertNotNull(intent.data)
            assertEquals("content", intent.data?.scheme)
            assertEquals("${context.packageName}.fileprovider", intent.data?.authority)
            assertTrue((intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)
            assertTrue((intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0)
        } finally {
            apkFile.delete()
        }
    }

    @Test
    fun downloadApkToCache_rejectsUntrustedDomain() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val result = UpdateChecker.downloadApkToCache(
            context = context,
            apkUrl = "https://evil.example.com/update.apk",
            onProgress = { _, _, _ -> }
        )
        assertTrue(result.isFailure)
    }
}
