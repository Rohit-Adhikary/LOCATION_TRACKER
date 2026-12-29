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
    private val tagFromLocationRegex = Regex("""/releases/tag/([^/?#]+)""")

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private val noRedirectClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    internal fun parseVersionCode(releaseBody: String): Int? {
        return versionCodeCommentRegex.find(releaseBody)?.groupValues?.getOrNull(1)?.toIntOrNull()
    }

    internal fun cleanReleaseNotes(releaseBody: String): String {
        return releaseBody.replace(versionCodeCommentRegex, "").trim()
    }

    internal fun parseTagFromLocationHeader(location: String?): String? {
        if (location.isNullOrBlank()) return null
        return tagFromLocationRegex.find(location)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
    }

    internal fun parseVersionManifest(jsonString: String, supportedAbis: Array<String>): UpdateInfo? {
        val json = JSONObject(jsonString)
        val tagName = json.optString("tagName").ifBlank { return null }
        val versionName = json.optString("versionName").ifBlank {
            tagName.removePrefix("v").removePrefix("V")
        }
        val versionCode = if (json.has("versionCode") && !json.isNull("versionCode")) {
            json.optInt("versionCode")
        } else {
            null
        }
        val releaseNotes = json.optString("releaseNotes")
        val publishedAt = json.optString("publishedAt")
        val assetsJson = json.optJSONArray("assets") ?: JSONArray()
        val assets = buildList {
            for (i in 0 until assetsJson.length()) {
                val obj = assetsJson.getJSONObject(i)
                add(
                    ReleaseAsset(
                        name = obj.optString("name"),
                        sizeBytes = obj.optLong("sizeBytes", obj.optLong("size", 0L)),
                        browserDownloadUrl = obj.optString("browserDownloadUrl"),
                        apiAssetUrl = obj.optString("apiAssetUrl")
                    )
                )
            }
        }
        val asset = pickBestAsset(assets, supportedAbis) ?: return null
        return UpdateInfo(
            tagName = tagName,
            versionName = versionName,
            versionCode = versionCode,
            releaseNotes = releaseNotes,
            publishedAt = publishedAt,
            asset = asset
        )
    }

    /**
     * Builds deterministic direct GitHub Release asset list from a release tag so we can
     * update even without hitting rate-limited api.github.com endpoints.
     */
    internal fun buildFallbackAssets(owner: String, repo: String, tagName: String): List<ReleaseAsset> {
        val base = "https://github.com/$owner/$repo/releases/download/$tagName"
        return listOf(
            ReleaseAsset("PathTrace-arm64-v8a.apk", 0L, "$base/PathTrace-arm64-v8a.apk", ""),
            ReleaseAsset("PathTrace-armeabi-v7a.apk", 0L, "$base/PathTrace-armeabi-v7a.apk", ""),
            ReleaseAsset("PathTrace-universal.apk", 0L, "$base/PathTrace-universal.apk", "")
        )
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
        val trimmedToken = githubToken.trim()

        // If user configured a token (e.g., private repo), use authenticated GitHub API first
        if (trimmedToken.isNotEmpty()) {
            return@withContext checkViaGitHubApi(
                owner = owner,
                repo = repo,
                githubToken = trimmedToken,
                installedVersionCode = installedVersionCode,
                installedVersionName = installedVersionName
            )
        }

        // Strategy 1 (preferred for public repos): Static version.json on GitHub Releases CDN.
        // Avoids api.github.com's 60 req/hr unauthenticated IP rate limit on shared ISP/mobile IPs.
        val manifestResult = checkViaVersionManifest(
            owner = owner,
            repo = repo,
            installedVersionCode = installedVersionCode,
            installedVersionName = installedVersionName
        )
        if (manifestResult != null) return@withContext manifestResult

        // Strategy 2 (also rate-limit free): Read HTTP 302 Location header from /releases/latest.
        val redirectResult = checkViaReleaseRedirect(
            owner = owner,
            repo = repo,
            installedVersionCode = installedVersionCode,
            installedVersionName = installedVersionName
        )
        if (redirectResult != null) return@withContext redirectResult

        // Strategy 3: Last-resort fallback to api.github.com
        checkViaGitHubApi(
            owner = owner,
            repo = repo,
            githubToken = "",
            installedVersionCode = installedVersionCode,
            installedVersionName = installedVersionName
        )
    }

    private fun checkViaVersionManifest(
        owner: String,
        repo: String,
        installedVersionCode: Int,
        installedVersionName: String
    ): UpdateCheckResult? {
        val url = "https://github.com/$owner/$repo/releases/latest/download/version.json"
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "PathTrace/$installedVersionName (Android)")
            .header("Cache-Control", "no-cache")
            .build()

        return runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val body = response.body?.string().orEmpty()
                val info = parseVersionManifest(body, Build.SUPPORTED_ABIS) ?: return null
                if (isNewer(installedVersionCode, installedVersionName, info.versionCode, info.versionName)) {
                    UpdateCheckResult.UpdateAvailable(info)
                } else {
                    UpdateCheckResult.UpToDate(installedVersionName)
                }
            }
        }.getOrNull()
    }

    private fun checkViaReleaseRedirect(
        owner: String,
        repo: String,
        installedVersionCode: Int,
        installedVersionName: String
    ): UpdateCheckResult? {
        val url = "https://github.com/$owner/$repo/releases/latest"
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "PathTrace/$installedVersionName (Android)")
            .build()

        return runCatching {
            noRedirectClient.newCall(request).execute().use { response ->
                if (response.code !in 300..399) return null
                val tagName = parseTagFromLocationHeader(response.header("Location")) ?: return null
                val remoteVersionName = tagName.removePrefix("v").removePrefix("V")
                val chosenAsset = pickBestAsset(
                    buildFallbackAssets(owner, repo, tagName),
                    Build.SUPPORTED_ABIS
                ) ?: return null

                if (isNewer(installedVersionCode, installedVersionName, null, remoteVersionName)) {
                    UpdateCheckResult.UpdateAvailable(
                        UpdateInfo(
                            tagName = tagName,
                            versionName = remoteVersionName,
                            versionCode = null,
                            releaseNotes = "Latest release from GitHub ($tagName).",
                            publishedAt = "",
                            asset = chosenAsset
                        )
                    )
                } else {
                    UpdateCheckResult.UpToDate(installedVersionName)
                }
            }
        }.getOrNull()
    }

    private fun checkViaGitHubApi(
        owner: String,
        repo: String,
        githubToken: String,
        installedVersionCode: Int,
        installedVersionName: String
    ): UpdateCheckResult {
        val url = "https://api.github.com/repos/$owner/$repo/releases/latest"
        val requestBuilder = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "PathTrace/$installedVersionName (Android)")
            .header("X-GitHub-Api-Version", "2022-11-28")

        if (githubToken.isNotEmpty()) {
            requestBuilder.header("Authorization", "Bearer $githubToken")
        }

        return try {
            client.newCall(requestBuilder.build()).execute().use { response ->
                when (response.code) {
                    404 -> return UpdateCheckResult.Error(
                        "No published release found yet. If the GitHub repo is Private, make it Public or add a read-only GitHub token in Settings."
                    )
                    401 -> return UpdateCheckResult.Error(
                        "GitHub token is invalid or expired. Update it in Settings."
                    )
                    403 -> return UpdateCheckResult.Error(
                        "GitHub API rate limit reached on this network. Please retry in a moment or add a token in Settings."
                    )
                }
                if (!response.isSuccessful) {
                    return UpdateCheckResult.Error("GitHub returned HTTP ${response.code}")
                }

                val body = response.body?.string().orEmpty()
                val json = JSONObject(body)
                val tagName = json.optString("tag_name").ifBlank {
                    return UpdateCheckResult.Error("Latest release is missing a tag name.")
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
                    ?: return UpdateCheckResult.Error("Latest release has no APK file attached.")

                if (isNewer(installedVersionCode, installedVersionName, remoteVersionCode, remoteVersionName)) {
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
