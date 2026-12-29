package com.pathtrace.tracker.updater

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.pathtrace.tracker.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

data class ReleaseAsset(
    val name: String,
    val sizeBytes: Long,
    val browserDownloadUrl: String,
    val apiAssetUrl: String
)

data class UpdateInfo(
    val tagName: String,
    val versionName: String,
    val versionCode: Int?,
    val releaseNotes: String,
    val publishedAt: String,
    val asset: ReleaseAsset
)

sealed class UpdateCheckResult {
    data class UpdateAvailable(val info: UpdateInfo) : UpdateCheckResult()
    data class UpToDate(val currentVersion: String) : UpdateCheckResult()
    data class Error(val message: String) : UpdateCheckResult()
}

sealed class DownloadResult {
    data class ReadyToInstall(val apkFile: File) : DownloadResult()
    data class Error(val message: String) : DownloadResult()
}

object AppUpdater {

    private val versionCodeCommentRegex = Regex("""<!--\s*versionCode\s*:\s*(\d+)\s*-->""")

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    internal fun parseVersionCode(releaseBody: String): Int? {
        return versionCodeCommentRegex.find(releaseBody)?.groupValues?.getOrNull(1)?.toIntOrNull()
    }

    internal fun cleanReleaseNotes(releaseBody: String): String {
        return releaseBody.replace(versionCodeCommentRegex, "").trim()
    }

    /**
     * Returns true if the remote release is strictly newer than the installed build.
     * Prefers explicit versionCode comparison when present, otherwise compares SemVer numbers.
     */
    internal fun isNewer(
        installedVersionCode: Int,
        installedVersionName: String,
        remoteVersionCode: Int?,
        remoteVersionName: String
    ): Boolean {
        if (remoteVersionCode != null && remoteVersionCode != installedVersionCode) {
            return remoteVersionCode > installedVersionCode
        }
        return compareSemVer(remoteVersionName, installedVersionName) > 0
    }

    internal fun compareSemVer(a: String, b: String): Int {
        val partsA = a.removePrefix("v").removePrefix("V")
            .split("-", "+").first()
            .split(".")
            .mapNotNull { it.toIntOrNull() }
        val partsB = b.removePrefix("v").removePrefix("V")
            .split("-", "+").first()
            .split(".")
            .mapNotNull { it.toIntOrNull() }

        val maxLen = maxOf(partsA.size, partsB.size)
        for (i in 0 until maxLen) {
            val va = partsA.getOrElse(i) { 0 }
            val vb = partsB.getOrElse(i) { 0 }
            if (va != vb) return va.compareTo(vb)
        }
        return 0
    }

    internal fun pickBestAsset(assets: List<ReleaseAsset>, supportedAbis: Array<String>): ReleaseAsset? {
        val apks = assets.filter { it.name.endsWith(".apk", ignoreCase = true) }
        if (apks.isEmpty()) return null

        for (abi in supportedAbis) {
            val match = apks.firstOrNull { it.name.contains(abi, ignoreCase = true) }
            if (match != null) return match
        }
        return apks.firstOrNull { it.name.contains("universal", ignoreCase = true) } ?: apks.first()
    }

    suspend fun checkForUpdate(
        githubToken: String = "",
        owner: String = BuildConfig.GITHUB_OWNER,
        repo: String = BuildConfig.GITHUB_REPO,
        installedVersionCode: Int = BuildConfig.VERSION_CODE,
        installedVersionName: String = BuildConfig.VERSION_NAME
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        val url = "https://api.github.com/repos/$owner/$repo/releases/latest"
        val requestBuilder = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "PathTrace/$installedVersionName (Android)")
            .header("X-GitHub-Api-Version", "2022-11-28")

        val trimmedToken = githubToken.trim()
        if (trimmedToken.isNotEmpty()) {
            requestBuilder.header("Authorization", "Bearer $trimmedToken")
        }

        try {
            client.newCall(requestBuilder.build()).execute().use { response ->
                when (response.code) {
                    404 -> return@withContext UpdateCheckResult.Error(
                        "No published release found yet. If the GitHub repo is Private, make it Public or add a read-only GitHub token in Settings."
                    )
                    401 -> return@withContext UpdateCheckResult.Error(
                        "GitHub token is invalid or expired. Update it in Settings."
                    )
                    403 -> return@withContext UpdateCheckResult.Error(
                        "GitHub access denied or rate limit reached. Try again later or add a token."
                    )
                }
                if (!response.isSuccessful) {
                    return@withContext UpdateCheckResult.Error("GitHub returned HTTP ${response.code}")
                }

                val body = response.body?.string().orEmpty()
                val json = JSONObject(body)
                val tagName = json.optString("tag_name").ifBlank {
                    return@withContext UpdateCheckResult.Error("Latest release is missing a tag name.")
                }
                val remoteVersionName = tagName.removePrefix("v").removePrefix("V")
                val rawBody = json.optString("body")
                val remoteVersionCode = parseVersionCode(rawBody)
                val publishedAt = json.optString("published_at")

                val assetsJson = json.optJSONArray("assets") ?: JSONArray()
                val assets = buildList {
                    for (i in 0 until assetsJson.length()) {
                        val obj = assetsJson.getJSONObject(i)
                        add(
                            ReleaseAsset(
                                name = obj.optString("name"),
                                sizeBytes = obj.optLong("size", 0L),
                                browserDownloadUrl = obj.optString("browser_download_url"),
                                apiAssetUrl = obj.optString("url")
                            )
                        )
                    }
                }

                val chosenAsset = pickBestAsset(assets, Build.SUPPORTED_ABIS)
                    ?: return@withContext UpdateCheckResult.Error("Latest release has no APK file attached.")

                return@withContext if (isNewer(installedVersionCode, installedVersionName, remoteVersionCode, remoteVersionName)) {
                    UpdateCheckResult.UpdateAvailable(
                        UpdateInfo(
                            tagName = tagName,
                            versionName = remoteVersionName,
                            versionCode = remoteVersionCode,
                            releaseNotes = cleanReleaseNotes(rawBody),
                            publishedAt = publishedAt,
                            asset = chosenAsset
                        )
                    )
                } else {
                    UpdateCheckResult.UpToDate(installedVersionName)
                }
            }
        } catch (e: IOException) {
            UpdateCheckResult.Error("Network error checking GitHub: ${e.localizedMessage ?: "offline"}")
        } catch (e: Exception) {
            UpdateCheckResult.Error("Update check failed: ${e.localizedMessage ?: "unexpected error"}")
        }
    }

    suspend fun downloadApk(
        context: Context,
        release: UpdateInfo,
        githubToken: String = "",
        onProgress: (Float) -> Unit
    ): DownloadResult = withContext(Dispatchers.IO) {
        val trimmedToken = githubToken.trim()
        val requestUrl = if (trimmedToken.isNotEmpty() && release.asset.apiAssetUrl.isNotBlank()) {
            release.asset.apiAssetUrl
        } else {
            release.asset.browserDownloadUrl
        }

        val requestBuilder = Request.Builder()
            .url(requestUrl)
            .header("User-Agent", "PathTrace/${BuildConfig.VERSION_NAME} (Android)")
            .header(
                "Accept",
                if (trimmedToken.isNotEmpty()) "application/octet-stream" else "*/*"
            )
        if (trimmedToken.isNotEmpty()) {
            requestBuilder.header("Authorization", "Bearer $trimmedToken")
        }

        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        // Clean up any previous cached update APKs
        updatesDir.listFiles()?.forEach { it.delete() }
        val targetFile = File(updatesDir, "pathtrace-${release.versionName}.apk")

        try {
            client.newCall(requestBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext DownloadResult.Error("Download failed (HTTP ${response.code}).")
                }
                val body = response.body ?: return@withContext DownloadResult.Error("Empty download response.")
                val totalBytes = if (body.contentLength() > 0L) body.contentLength() else release.asset.sizeBytes

                body.byteStream().use { input ->
                    targetFile.outputStream().use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var bytesRead = 0L
                        var lastReported = -1
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            bytesRead += read
                            if (totalBytes > 0L) {
                                val pct = ((bytesRead * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                if (pct != lastReported) {
                                    lastReported = pct
                                    onProgress(pct / 100f)
                                }
                            }
                        }
                        output.flush()
                    }
                }
            }

            // Sanity check APK header (ZIP magic bytes: 'P', 'K')
            if (targetFile.length() < 100_000L || !hasZipMagicBytes(targetFile)) {
                targetFile.delete()
                return@withContext DownloadResult.Error("Downloaded file is not a valid APK.")
            }

            onProgress(1f)
            DownloadResult.ReadyToInstall(targetFile)
        } catch (e: IOException) {
            targetFile.delete()
            DownloadResult.Error("Download error: ${e.localizedMessage ?: "network interrupted"}")
        } catch (e: Exception) {
            targetFile.delete()
            DownloadResult.Error("Download failed: ${e.localizedMessage ?: "unexpected error"}")
        }
    }

    private fun hasZipMagicBytes(file: File): Boolean {
        return runCatching {
            file.inputStream().use { input ->
                val header = ByteArray(2)
                input.read(header) == 2 && header[0] == 0x50.toByte() && header[1] == 0x4B.toByte()
            }
        }.getOrDefault(false)
    }

    fun canInstallPackages(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun openInstallUnknownAppsSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    fun launchInstaller(context: Context, apkFile: File) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
