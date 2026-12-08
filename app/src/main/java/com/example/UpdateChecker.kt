package com.example

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

sealed class UpdateCheckResult {
    data class UpdateAvailable(
        val latestVersion: String,
        val notes: String,
        val apkUrl: String,
        val checksumUrl: String? = null
    ) : UpdateCheckResult()

    data class UpToDate(
        val currentVersion: String
    ) : UpdateCheckResult()

    data class Error(
        val message: String
    ) : UpdateCheckResult()
}

object UpdateChecker {

    const val GITHUB_LATEST_RELEASE_URL =
        "https://api.github.com/repos/kubukubukuku-max/Anti_mager_coach/releases/latest"

    const val UPDATE_APK_FILENAME = "update.apk"
    private const val UPDATE_APK_PART_FILENAME = "update.apk.part"
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 30_000
    private const val MAX_RESPONSE_CHARS = 512 * 1024
    private const val MAX_REDIRECTS = 5
    private const val DOWNLOAD_BUFFER_SIZE = 16 * 1024
    private const val PROGRESS_EMIT_BYTE_STEP = 64 * 1024L

    fun getInstalledVersionName(context: Context): String {
        return try {
            val packageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0)
            }
            packageInfo.versionName?.takeIf { it.isNotBlank() } ?: BuildConfig.VERSION_NAME
        } catch (_: Exception) {
            BuildConfig.VERSION_NAME
        }
    }

    fun getUpdateApkFile(context: Context): File = File(context.cacheDir, UPDATE_APK_FILENAME)

    fun canRequestPackageInstalls(context: Context): Boolean {
        return try {
            context.packageManager.canRequestPackageInstalls()
        } catch (_: Exception) {
            false
        }
    }

    fun createUnknownSourcesSettingsIntent(context: Context): Intent {
        return Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun createInstallApkIntent(context: Context, apkFile: File): Intent {
        val apkUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    suspend fun checkLatestRelease(context: Context): UpdateCheckResult = withContext(Dispatchers.IO) {
        val currentVersion = getInstalledVersionName(context)
        var connection: HttpURLConnection? = null
        try {
            val url = URL(GITHUB_LATEST_RELEASE_URL)
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "Anti-Mager-Coach-Android/$currentVersion")
            }

            when (val statusCode = connection.responseCode) {
                HttpURLConnection.HTTP_OK -> {
                    val responseBody = readBoundedStream(connection)
                    parseReleaseJson(responseBody, currentVersion)
                }
                HttpURLConnection.HTTP_NOT_FOUND -> {
                    UpdateCheckResult.Error("Belum ada rilis di GitHub")
                }
                HttpURLConnection.HTTP_FORBIDDEN, 429 -> {
                    UpdateCheckResult.Error("Batas akses GitHub sementara tercapai. Coba lagi beberapa menit lagi.")
                }
                else -> {
                    UpdateCheckResult.Error("Gagal memeriksa pembaruan (kode $statusCode). Coba lagi nanti.")
                }
            }
        } catch (_: Exception) {
            UpdateCheckResult.Error("Gagal terhubung ke GitHub. Periksa koneksi internetmu lalu coba lagi.")
        } finally {
            connection?.disconnect()
        }
    }

    suspend fun downloadApkToCache(
        context: Context,
        apkUrl: String,
        expectedChecksumUrl: String? = null,
        expectedApkFileName: String? = null,
        onProgress: (percent: Int?, downloadedBytes: Long, totalBytes: Long) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        val cleanUrl = apkUrl.trim()
        if (!isTrustedGitHubUrl(cleanUrl)) {
            return@withContext Result.failure(
                IllegalArgumentException("Tautan file APK tidak berasal dari domain GitHub resmi.")
            )
        }

        val targetFile = getUpdateApkFile(context)
        val partFile = File(context.cacheDir, UPDATE_APK_PART_FILENAME)
        runCatching { partFile.delete() }
        runCatching { targetFile.delete() }

        var connection: HttpURLConnection? = null
        try {
            val userAgent = "Anti-Mager-Coach-Android/${getInstalledVersionName(context)}"
            connection = openFollowingHttpsRedirects(cleanUrl, userAgent)

            val responseCode = connection.responseCode
            if (responseCode !in 200..299) {
                return@withContext Result.failure(
                    IllegalStateException("Gagal mengunduh APK (HTTP $responseCode).")
                )
            }

            val totalBytes = connection.contentLengthLong.takeIf { it > 0L }
                ?: connection.getHeaderField("Content-Length")?.toLongOrNull()?.takeIf { it > 0L }
                ?: -1L

            var downloadedBytes = 0L
            var lastEmittedPercent = -1
            var lastEmittedBytes = 0L

            onProgress(if (totalBytes > 0L) 0 else null, 0L, totalBytes)

            BufferedInputStream(connection.inputStream, DOWNLOAD_BUFFER_SIZE).use { input ->
                FileOutputStream(partFile).use { output ->
                    val buffer = ByteArray(DOWNLOAD_BUFFER_SIZE)
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloadedBytes += read

                        if (totalBytes > 0L) {
                            val percent = ((downloadedBytes * 100L) / totalBytes)
                                .toInt()
                                .coerceIn(0, 100)
                            if (percent != lastEmittedPercent) {
                                lastEmittedPercent = percent
                                onProgress(percent, downloadedBytes, totalBytes)
                            }
                        } else if (downloadedBytes - lastEmittedBytes >= PROGRESS_EMIT_BYTE_STEP) {
                            lastEmittedBytes = downloadedBytes
                            onProgress(null, downloadedBytes, totalBytes)
                        }
                    }
                    output.flush()
                }
            }

            if (!partFile.exists() || partFile.length() <= 0L) {
                return@withContext Result.failure(
                    IllegalStateException("File APK yang diunduh kosong.")
                )
            }

            if (!partFile.renameTo(targetFile)) {
                partFile.copyTo(targetFile, overwrite = true)
                partFile.delete()
            }

            if (!expectedChecksumUrl.isNullOrBlank()) {
                val checksumText = fetchChecksumText(expectedChecksumUrl.trim(), userAgent)
                val verification = verifyDownloadedApkChecksum(
                    apkFile = targetFile,
                    checksumText = checksumText,
                    expectedFileName = expectedApkFileName
                )
                if (verification.isFailure) {
                    runCatching { targetFile.delete() }
                    return@withContext verification
                }
            }

            onProgress(100, downloadedBytes, if (totalBytes > 0L) totalBytes else downloadedBytes)
            Result.success(targetFile)
        } catch (ce: CancellationException) {
            runCatching { partFile.delete() }
            throw ce
        } catch (e: Exception) {
            runCatching { partFile.delete() }
            Result.failure(
                IllegalStateException(
                    e.message?.takeIf { it.isNotBlank() }
                        ?: "Gagal mengunduh pembaruan. Periksa koneksi internetmu.",
                    e
                )
            )
        } finally {
            connection?.disconnect()
        }
    }

    private fun openFollowingHttpsRedirects(
        initialUrl: String,
        userAgent: String
    ): HttpURLConnection {
        var currentUrl = initialUrl
        for (hop in 0..MAX_REDIRECTS) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Accept", "application/vnd.android.package-archive, application/octet-stream, */*")
                setRequestProperty("User-Agent", userAgent)
            }

            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_MOVED_PERM ||
                code == HttpURLConnection.HTTP_MOVED_TEMP ||
                code == HttpURLConnection.HTTP_SEE_OTHER ||
                code == 307 ||
                code == 308
            ) {
                val location = conn.getHeaderField("Location")?.trim().orEmpty()
                conn.disconnect()
                if (location.isEmpty()) {
                    throw IllegalStateException("Redirect unduhan APK tidak memiliki lokasi tujuan.")
                }
                val resolvedUrl = URI(currentUrl).resolve(location).toString()
                if (!isTrustedApkDownloadRedirectUrl(resolvedUrl)) {
                    throw IllegalStateException("Redirect unduhan APK mengarah ke URL tidak tepercaya.")
                }
                currentUrl = resolvedUrl
            } else {
                return conn
            }
        }
        throw IllegalStateException("Terlalu banyak pengalihan (redirect) saat mengunduh APK.")
    }

    internal data class ReleaseAsset(
        val name: String,
        val downloadUrl: String
    )

    internal fun parseReleaseJson(rawJson: String, currentVersion: String): UpdateCheckResult {
        return try {
            val json = JSONObject(rawJson)
            val rawTag = if (json.isNull("tag_name")) "" else json.optString("tag_name", "")
            val rawBody = if (json.isNull("body")) "" else json.optString("body", "")
            val htmlUrl = if (json.isNull("html_url")) "" else json.optString("html_url", "")

            val assetList = mutableListOf<ReleaseAsset>()
            val assets = json.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = if (asset.isNull("name")) "" else asset.optString("name", "")
                    val downloadUrl = if (asset.isNull("browser_download_url")) {
                        ""
                    } else {
                        asset.optString("browser_download_url", "")
                    }
                    assetList.add(ReleaseAsset(name = name, downloadUrl = downloadUrl))
                }
            }

            evaluateRelease(
                rawTag = rawTag,
                rawBody = rawBody,
                assets = assetList,
                htmlUrl = htmlUrl,
                currentVersion = currentVersion
            )
        } catch (_: Exception) {
            UpdateCheckResult.Error("Gagal membaca informasi pembaruan dari GitHub.")
        }
    }

    internal fun evaluateRelease(
        rawTag: String,
        rawBody: String,
        assets: List<ReleaseAsset>,
        @Suppress("UNUSED_PARAMETER") htmlUrl: String = "",
        currentVersion: String
    ): UpdateCheckResult {
        val trimmedTag = rawTag.trim()
        if (trimmedTag.isEmpty()) {
            return UpdateCheckResult.Error("Data rilis GitHub tidak memiliki nomor versi.")
        }

        val latestVersion = normalizeVersion(trimmedTag)
        val normalizedCurrent = normalizeVersion(currentVersion)

        if (!isNewerVersion(latest = latestVersion, current = normalizedCurrent)) {
            return UpdateCheckResult.UpToDate(currentVersion = normalizedCurrent)
        }

        val notes = rawBody
            .trim()
            .ifEmpty { "Peningkatan stabilitas, performa, dan perbaikan ringan pada Anti-Mager Coach." }

        val apkAsset = assets.firstOrNull { asset ->
            val url = asset.downloadUrl.trim()
            val isApk = asset.name.endsWith(".apk", ignoreCase = true) ||
                url.endsWith(".apk", ignoreCase = true)
            isApk && isTrustedGitHubUrl(url)
        } ?: return UpdateCheckResult.Error(
            "Versi $latestVersion tersedia, tetapi file APK (.apk) belum dilampirkan di rilis GitHub."
        )
        val apkDownloadUrl = apkAsset.downloadUrl.trim()

        val checksumDownloadUrl = assets.firstOrNull { asset ->
            val url = asset.downloadUrl.trim()
            val lowerName = asset.name.trim().lowercase()
            val isChecksum = lowerName == "checksums.txt" ||
                lowerName.endsWith(".sha256") ||
                lowerName.endsWith("checksums.txt")
            isChecksum && isTrustedGitHubUrl(url)
        }?.downloadUrl?.trim()

        return UpdateCheckResult.UpdateAvailable(
            latestVersion = latestVersion,
            notes = notes,
            apkUrl = apkDownloadUrl,
            checksumUrl = checksumDownloadUrl
        )
    }

    internal fun normalizeVersion(raw: String): String {
        val trimmed = raw.trim()
        return if (trimmed.startsWith("v", ignoreCase = true)) {
            trimmed.substring(1).trim()
        } else {
            trimmed
        }
    }

    /**
     * Compares dot-separated semantic versions numerically (e.g., "1.10" > "1.2", "1.1" > "1.0").
     */
    internal fun isNewerVersion(latest: String, current: String): Boolean {
        val latestParts = parseVersionNumbers(latest)
        val currentParts = parseVersionNumbers(current)
        if (latestParts.isEmpty() || currentParts.isEmpty()) {
            return latest != current && latest.isNotEmpty()
        }
        val maxLen = maxOf(latestParts.size, currentParts.size)
        for (i in 0 until maxLen) {
            val l = latestParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (l != c) return l > c
        }
        return false
    }

    internal fun isTrustedGitHubUrl(rawUrl: String): Boolean {
        if (rawUrl.isBlank()) return false
        return try {
            val uri = URI(rawUrl)
            val scheme = uri.scheme?.lowercase() ?: return false
            val host = uri.host?.lowercase() ?: return false
            scheme == "https" && (
                host == "github.com" ||
                    host.endsWith(".github.com") ||
                    host == "githubusercontent.com" ||
                    host.endsWith(".githubusercontent.com")
                )
        } catch (_: Exception) {
            false
        }
    }

    internal fun isTrustedApkDownloadRedirectUrl(rawUrl: String): Boolean {
        if (isTrustedGitHubUrl(rawUrl)) return true
        return try {
            val uri = URI(rawUrl)
            val scheme = uri.scheme?.lowercase() ?: return false
            val host = uri.host?.lowercase() ?: return false
            scheme == "https" && (
                host == "s3.amazonaws.com" ||
                    host.endsWith(".s3.amazonaws.com")
                )
        } catch (_: Exception) {
            false
        }
    }

    internal fun parseSha256FromChecksumText(
        text: String,
        expectedFileName: String? = null
    ): String? {
        val hexRegex = Regex("^([a-fA-F0-9]{64})(?:\\s+\\*?(.+))?$")
        val entries = text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .mapNotNull { line ->
                val match = hexRegex.matchEntire(line) ?: return@mapNotNull null
                val hash = match.groupValues[1].lowercase()
                val fileName = match.groupValues[2].trim().substringAfterLast('/')
                hash to fileName
            }
            .toList()
        if (entries.isEmpty()) return null
        val cleanExpected = expectedFileName?.trim()?.substringAfterLast('/')?.takeIf { it.isNotEmpty() }
        if (cleanExpected != null) {
            val matched = entries.firstOrNull { (_, file) ->
                file.equals(cleanExpected, ignoreCase = true)
            }
            if (matched != null) return matched.first
        }
        return entries.first().first
    }

    internal fun computeFileSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        BufferedInputStream(FileInputStream(file), DOWNLOAD_BUFFER_SIZE).use { input ->
            val buffer = ByteArray(DOWNLOAD_BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    internal fun verifyDownloadedApkChecksum(
        apkFile: File,
        checksumText: String?,
        expectedFileName: String? = null
    ): Result<File> {
        if (checksumText.isNullOrBlank()) {
            return Result.failure(
                IllegalStateException("Gagal mengunduh berkas checksum SHA-256 untuk memverifikasi APK.")
            )
        }
        val expectedHash = parseSha256FromChecksumText(checksumText, expectedFileName)
            ?: return Result.failure(
                IllegalStateException("Format checksum SHA-256 di rilis GitHub tidak valid.")
            )
        val actualHash = computeFileSha256(apkFile)
        return if (actualHash.equals(expectedHash, ignoreCase = true)) {
            Result.success(apkFile)
        } else {
            Result.failure(
                IllegalStateException(
                    "Verifikasi integritas APK gagal (SHA-256 tidak cocok). Unduhan dibatalkan demi keamanan."
                )
            )
        }
    }

    private fun fetchChecksumText(checksumUrl: String, userAgent: String): String? {
        if (!isTrustedGitHubUrl(checksumUrl)) return null
        var conn: HttpURLConnection? = null
        return try {
            conn = openFollowingHttpsRedirects(checksumUrl, userAgent)
            if (conn.responseCode in 200..299) {
                readBoundedStream(conn)
            } else {
                null
            }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun parseVersionNumbers(version: String): List<Int> {
        val core = normalizeVersion(version).substringBefore('-').substringBefore('+')
        return core.split('.').mapNotNull { part ->
            part.trim().toIntOrNull()
        }
    }

    private fun readBoundedStream(connection: HttpURLConnection): String {
        val sb = StringBuilder()
        BufferedReader(InputStreamReader(connection.inputStream, Charsets.UTF_8)).use { reader ->
            val buffer = CharArray(4096)
            var totalRead = 0
            while (true) {
                val read = reader.read(buffer)
                if (read == -1) break
                totalRead += read
                if (totalRead > MAX_RESPONSE_CHARS) break
                sb.append(buffer, 0, read)
            }
        }
        return sb.toString()
    }
}
