package com.example.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.FileProvider
import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

data class ReleaseInfo(
    val tagName: String,
    val versionName: String,
    val apkDownloadUrl: String,
    val apkSizeBytes: Long
)

sealed interface UpdateCheckResult {
    data class UpToDate(val message: String? = null) : UpdateCheckResult
    data class UpdateAvailable(val release: ReleaseInfo) : UpdateCheckResult
    data class Error(val message: String) : UpdateCheckResult
}

object AppUpdater {
    private const val UPDATES_SUBDIR = "updates"
    private const val UPDATE_APK_NAME = "projectx-update.apk"
    private const val PREFS_NAME = "projectx_updater_prefs"
    private const val KEY_PENDING_VERSION = "pending_version"
    private const val KEY_PENDING_PREV_UPDATE_TIME = "pending_prev_update_time"
    private const val KEY_PENDING_PREV_VERSION_CODE = "pending_prev_version_code"
    private const val KEY_CONFIRMED_VERSION = "confirmed_version"
    private const val KEY_CONFIRMED_UPDATE_TIME = "confirmed_update_time"

    private data class InstalledPackageSnapshot(
        val versionName: String,
        val versionCode: Long,
        val lastUpdateTime: Long
    )

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    internal fun buildReleasesUrl(repoSlug: String = BuildConfig.GITHUB_REPO): String? {
        val cleanRepo = repoSlug.trim()
        if (cleanRepo.isBlank() || !cleanRepo.contains("/")) return null
        return "https://api.github.com/repos/$cleanRepo/releases?per_page=1"
    }

    suspend fun checkForUpdates(
        currentVersion: String = BuildConfig.VERSION_NAME,
        repoSlug: String = BuildConfig.GITHUB_REPO
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        val cleanRepo = repoSlug.trim()
        val url = buildReleasesUrl(cleanRepo)
            ?: return@withContext UpdateCheckResult.Error(
                "No GitHub repository linked to this build — push & build in GitHub Actions to track your repo."
            )

        runCatching {
            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "Project-X-Android")
                .get()
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (response.code == 404) {
                    return@runCatching UpdateCheckResult.Error(
                        "Repository not reachable (404) — ensure $cleanRepo is Public and has a published Release"
                    )
                }
                if (!response.isSuccessful) {
                    return@runCatching UpdateCheckResult.Error(
                        "Update check failed (HTTP ${response.code})"
                    )
                }
                val body = response.body?.string().orEmpty().trim()
                if (body.isBlank()) {
                    return@runCatching UpdateCheckResult.Error("Empty response from GitHub")
                }

                val root: JSONObject = if (body.startsWith("[")) {
                    val releases = JSONArray(body)
                    if (releases.length() == 0) {
                        return@runCatching UpdateCheckResult.UpToDate("No releases published yet")
                    }
                    releases.getJSONObject(0)
                } else {
                    JSONObject(body)
                }

                val tagName = root.optString("tag_name").trim()
                val cleanRemote = normalizeVersion(tagName)
                if (cleanRemote.isBlank()) {
                    return@runCatching UpdateCheckResult.Error("No release tag found")
                }

                if (!isNewerVersion(cleanRemote, normalizeVersion(currentVersion))) {
                    return@runCatching UpdateCheckResult.UpToDate()
                }

                val assets = root.optJSONArray("assets") ?: JSONArray()
                var apkUrl = ""
                var apkSize = 0L
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name")
                    val downloadUrl = asset.optString("browser_download_url")
                    if (name.endsWith(".apk", ignoreCase = true) && downloadUrl.isNotBlank()) {
                        apkUrl = downloadUrl
                        apkSize = asset.optLong("size", 0L)
                        break
                    }
                }

                if (apkUrl.isBlank()) {
                    return@runCatching UpdateCheckResult.Error(
                        "Release $tagName has no APK asset yet"
                    )
                }

                UpdateCheckResult.UpdateAvailable(
                    ReleaseInfo(
                        tagName = tagName,
                        versionName = cleanRemote,
                        apkDownloadUrl = apkUrl,
                        apkSizeBytes = apkSize
                    )
                )
            }
        }.getOrElse { err ->
            UpdateCheckResult.Error(err.message ?: "Could not check for updates")
        }
    }

    suspend fun downloadApk(
        context: Context,
        release: ReleaseInfo,
        onProgress: (Float) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val updatesDir = File(context.cacheDir, UPDATES_SUBDIR).apply { mkdirs() }
            val targetFile = File(updatesDir, UPDATE_APK_NAME)
            val tempFile = File(updatesDir, "$UPDATE_APK_NAME.tmp")
            if (tempFile.exists()) tempFile.delete()

            val installedVersion = getInstalledVersion(context)
            val request = Request.Builder()
                .url(release.apkDownloadUrl)
                .header("Accept", "application/octet-stream")
                .header("User-Agent", "Project-X-Android/$installedVersion")
                .get()
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    error("APK download failed (HTTP ${response.code})")
                }
                val body = response.body ?: error("Empty APK response")
                val totalBytes = body.contentLength().takeIf { it > 0L } ?: release.apkSizeBytes

                body.byteStream().use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var downloaded = 0L
                        var lastReportedPct = -1
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            if (totalBytes > 0L) {
                                val fraction = (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                                val pct = (fraction * 100f).toInt()
                                if (pct != lastReportedPct) {
                                    lastReportedPct = pct
                                    withContext(Dispatchers.Main) {
                                        onProgress(fraction)
                                    }
                                }
                            }
                        }
                        output.flush()
                    }
                }
            }

            if (targetFile.exists()) targetFile.delete()
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }
            withContext(Dispatchers.Main) {
                onProgress(1f)
            }
            targetFile
        }
    }

    fun getInstalledVersion(context: Context): String {
        val snapshot = readInstalledPackage(context)
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        val pendingVersion = prefs.getString(KEY_PENDING_VERSION, null)?.let(::normalizeVersion)?.takeIf { it.isNotBlank() }
        val pendingPrevUpdateTime = prefs.getLong(KEY_PENDING_PREV_UPDATE_TIME, -1L)
        val pendingPrevVersionCode = prefs.getLong(KEY_PENDING_PREV_VERSION_CODE, -1L)

        var confirmedVersion = prefs.getString(KEY_CONFIRMED_VERSION, null)?.let(::normalizeVersion)?.takeIf { it.isNotBlank() }
        val confirmedUpdateTime = prefs.getLong(KEY_CONFIRMED_UPDATE_TIME, -1L)

        val pendingWasInstalled = pendingVersion != null && (
            (snapshot.lastUpdateTime > 0L && pendingPrevUpdateTime >= 0L && snapshot.lastUpdateTime > pendingPrevUpdateTime) ||
                (pendingPrevVersionCode >= 0L && snapshot.versionCode > pendingPrevVersionCode)
            )

        if (pendingWasInstalled && pendingVersion != null) {
            val promoted = resolveEffectiveVersion(snapshot.versionName, pendingVersion)
            prefs.edit()
                .remove(KEY_PENDING_VERSION)
                .remove(KEY_PENDING_PREV_UPDATE_TIME)
                .remove(KEY_PENDING_PREV_VERSION_CODE)
                .putString(KEY_CONFIRMED_VERSION, promoted)
                .putLong(KEY_CONFIRMED_UPDATE_TIME, snapshot.lastUpdateTime)
                .apply()
            confirmedVersion = promoted
        } else if (confirmedUpdateTime > 0L && snapshot.lastUpdateTime > confirmedUpdateTime) {
            // An external install happened after the previous in-app update; prefer the new package's version.
            prefs.edit()
                .remove(KEY_CONFIRMED_VERSION)
                .remove(KEY_CONFIRMED_UPDATE_TIME)
                .apply()
            confirmedVersion = null
        }

        if (confirmedVersion != null && !isNewerVersion(confirmedVersion, snapshot.versionName)) {
            prefs.edit()
                .remove(KEY_CONFIRMED_VERSION)
                .remove(KEY_CONFIRMED_UPDATE_TIME)
                .apply()
            confirmedVersion = null
        }

        return resolveEffectiveVersion(snapshot.versionName, confirmedVersion)
    }

    internal fun recordPendingUpdate(context: Context, releaseVersion: String) {
        val cleanVersion = normalizeVersion(releaseVersion)
        if (cleanVersion.isBlank()) return
        val snapshot = readInstalledPackage(context)
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PENDING_VERSION, cleanVersion)
            .putLong(KEY_PENDING_PREV_UPDATE_TIME, snapshot.lastUpdateTime)
            .putLong(KEY_PENDING_PREV_VERSION_CODE, snapshot.versionCode)
            .commit()
    }

    private fun readInstalledPackage(context: Context): InstalledPackageSnapshot {
        val fallbackVersion = normalizeVersion(BuildConfig.VERSION_NAME).ifBlank { "1.0.1" }
        return runCatching {
            val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0)
            }
            val pkgVersion = pkgInfo.versionName
                ?.let(::normalizeVersion)
                ?.takeIf { it.isNotBlank() }
                ?: fallbackVersion
            InstalledPackageSnapshot(
                versionName = pkgVersion,
                versionCode = pkgInfo.longVersionCode,
                lastUpdateTime = pkgInfo.lastUpdateTime
            )
        }.getOrElse {
            InstalledPackageSnapshot(
                versionName = fallbackVersion,
                versionCode = BuildConfig.VERSION_CODE.toLong(),
                lastUpdateTime = 0L
            )
        }
    }

    fun installUpdate(
        context: Context,
        apkFile: File,
        release: ReleaseInfo? = null
    ): Result<Unit> = runCatching {
        require(apkFile.exists() && apkFile.length() > 0L) { "Update APK file not found" }
        if (release != null) {
            recordPendingUpdate(context, release.versionName)
        }
        val authority = "${context.packageName}.fileprovider"
        val contentUri = FileProvider.getUriForFile(context, authority, apkFile)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(contentUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    internal fun resolveEffectiveVersion(packageVersion: String, recordedVersion: String?): String {
        val cleanPkg = normalizeVersion(packageVersion)
        val cleanRecorded = recordedVersion?.let(::normalizeVersion)?.takeIf { it.isNotBlank() }
            ?: return cleanPkg
        if (cleanPkg.isBlank()) return cleanRecorded
        return if (isNewerVersion(cleanRecorded, cleanPkg)) cleanRecorded else cleanPkg
    }

    internal fun normalizeVersion(raw: String): String {
        return raw.trim().removePrefix("v").removePrefix("V")
    }

    internal fun isNewerVersion(remote: String, current: String): Boolean {
        val remoteParts = normalizeVersion(remote)
            .split(".", "-", "_")
            .mapNotNull { it.toIntOrNull() }
        val currentParts = normalizeVersion(current)
            .split(".", "-", "_")
            .mapNotNull { it.toIntOrNull() }
        if (remoteParts.isEmpty()) return false
        val maxLen = maxOf(remoteParts.size, currentParts.size)
        for (i in 0 until maxLen) {
            val r = remoteParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (r > c) return true
            if (r < c) return false
        }
        return false
    }
}
