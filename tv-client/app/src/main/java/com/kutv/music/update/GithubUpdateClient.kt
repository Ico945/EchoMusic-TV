package com.kutv.music.update

import java.io.File
import java.io.IOException
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject

data class GithubReleaseInfo(
    val tagName: String,
    val title: String,
    val notes: String,
    val assetName: String,
    val downloadUrl: String,
    val assetSizeBytes: Long,
    val expectedSha256: String?,
    val publishedAt: String,
)

class GithubUpdateClient(
    private val apiBaseUrl: String = DEFAULT_API_BASE,
    private val webBaseUrl: String = DEFAULT_WEB_BASE,
    private val client: OkHttpClient = defaultClient,
    private val enforceHostPolicy: Boolean = true,
) {
    suspend fun fetchLatestRelease(currentVersionName: String): GithubReleaseInfo {
        val apiUrl = "${apiBaseUrl.trimEnd('/')}/repos/${GithubUpdatePolicy.REPO_OWNER}/${GithubUpdatePolicy.REPO_NAME}/releases/latest"
        val apiRequest = Request.Builder()
            .url(apiUrl)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "EchoMusic-TV/$currentVersionName")
            .get()
            .build()

        val apiResult = runCatching {
            client.newCall(apiRequest).awaitResponse().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("GitHub API HTTP ${response.code}")
                }
                val body = response.body?.string().orEmpty()
                parseReleaseJson(JSONObject(body))
            }
        }
        apiResult.onSuccess { return it }
        val apiFailure = apiResult.exceptionOrNull()
        if (apiFailure is CancellationException) throw apiFailure

        return fetchLatestReleaseViaRedirect(currentVersionName)
    }

    private suspend fun fetchLatestReleaseViaRedirect(currentVersionName: String): GithubReleaseInfo {
        val latestWebUrl = "${webBaseUrl.trimEnd('/')}/${GithubUpdatePolicy.REPO_OWNER}/${GithubUpdatePolicy.REPO_NAME}/releases/latest"
        val request = Request.Builder()
            .url(latestWebUrl)
            .header("User-Agent", "EchoMusic-TV/$currentVersionName")
            .get()
            .build()

        return noRedirectClient.newCall(request).awaitResponse().use { response ->
            val location = response.header("Location")
                ?: throw IOException("GitHub release redirect missing Location (HTTP ${response.code})")
            val resolved = URI(latestWebUrl).resolve(location).toString()
            if (enforceHostPolicy && !GithubUpdatePolicy.isAllowedUrl(resolved)) {
                throw SecurityException("Disallowed redirect host: $resolved")
            }
            val tag = resolved.substringAfterLast("/releases/tag/", "").substringBefore('?').substringBefore('#').trim()
            if (tag.isBlank()) {
                throw IOException("Unable to parse release tag from $resolved")
            }
            val assetName = "EchoMusic-TV-$tag-release.apk"
            val downloadUrl = "${webBaseUrl.trimEnd('/')}/${GithubUpdatePolicy.REPO_OWNER}/${GithubUpdatePolicy.REPO_NAME}/releases/download/$tag/$assetName"
            if (enforceHostPolicy && !GithubUpdatePolicy.isAllowedUrl(downloadUrl)) {
                throw SecurityException("Disallowed download URL: $downloadUrl")
            }
            GithubReleaseInfo(
                tagName = tag,
                title = "EchoMusic TV $tag",
                notes = "",
                assetName = assetName,
                downloadUrl = downloadUrl,
                assetSizeBytes = -1L,
                expectedSha256 = null,
                publishedAt = "",
            )
        }
    }

    suspend fun downloadApk(
        release: GithubReleaseInfo,
        targetFile: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): File {
        targetFile.parentFile?.mkdirs()
        val tempFile = File(targetFile.parentFile, "${targetFile.name}.tmp")
        tempFile.delete()
        try {
            val response = executeFollowingAllowedRedirects(release.downloadUrl)
            response.use { res ->
                if (!res.isSuccessful) {
                    throw IOException("安装包下载失败 (HTTP ${res.code})")
                }
                val body = res.body ?: throw IOException("安装包响应为空")
                val contentLength = body.contentLength().takeIf { it > 0L }
                    ?: release.assetSizeBytes.takeIf { it > 0L }
                    ?: -1L
                val digest = MessageDigest.getInstance("SHA-256")
                var downloaded = 0L
                var lastEmitTimeMs = 0L
                val buffer = ByteArray(16 * 1024)

                body.byteStream().use { input ->
                    tempFile.outputStream().use { output ->
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            if (read == 0) continue
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastEmitTimeMs >= PROGRESS_INTERVAL_MS || (contentLength > 0L && downloaded >= contentLength)) {
                                lastEmitTimeMs = now
                                onProgress(downloaded, contentLength)
                            }
                        }
                        output.flush()
                    }
                }
                if (downloaded <= 0L) {
                    throw IOException("下载的安装包为空")
                }
                if (contentLength > 0L && downloaded != contentLength) {
                    throw IOException("安装包下载不完整 ($downloaded / $contentLength)")
                }
                if (!hasApkZipHeader(tempFile)) {
                    throw IllegalStateException("下载的文件不是有效的 APK 安装包")
                }
                val expectedSha = release.expectedSha256?.uppercase()
                if (expectedSha != null) {
                    val actualSha = digest.digest().joinToString("") { "%02X".format(it) }
                    if (actualSha != expectedSha) {
                        throw IllegalStateException("安装包完整性校验失败，请重试")
                    }
                }
            }
            if (targetFile.exists()) {
                targetFile.delete()
            }
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }
            return targetFile
        } catch (t: Throwable) {
            tempFile.delete()
            throw t
        }
    }

    private suspend fun executeFollowingAllowedRedirects(initialUrl: String): Response {
        var currentUrl = initialUrl
        repeat(MAX_REDIRECTS + 1) { hop ->
            if (enforceHostPolicy && !GithubUpdatePolicy.isAllowedUrl(currentUrl)) {
                throw SecurityException("Disallowed download URL: $currentUrl")
            }
            val req = Request.Builder()
                .url(currentUrl)
                .header("Accept", "application/octet-stream")
                .header("User-Agent", "EchoMusic-TV-Updater")
                .get()
                .build()
            val response = noRedirectClient.newCall(req).awaitResponse()
            if (response.code in 300..399) {
                val location = response.header("Location")
                response.close()
                if (location.isNullOrBlank()) {
                    throw IOException("跳转地址缺失 (HTTP ${response.code})")
                }
                if (hop >= MAX_REDIRECTS) {
                    throw IOException("下载重定向次数过多")
                }
                currentUrl = URI(currentUrl).resolve(location).toString()
            } else {
                return response
            }
        }
        throw IOException("下载重定向次数过多")
    }

    private fun parseReleaseJson(json: JSONObject): GithubReleaseInfo {
        val tagName = json.optString("tag_name").trim()
        if (tagName.isBlank()) throw IOException("Release tag_name is blank")
        val title = json.optString("name").trim().ifBlank { "EchoMusic TV $tagName" }
        val notes = json.optString("body").trim()
        val publishedAt = json.optString("published_at").trim()
        val assets = json.optJSONArray("assets") ?: JSONArray()
        val selectedAsset = selectApkAsset(assets)
            ?: throw IOException("最新 Release 未附带 APK 安装包")
        val assetName = selectedAsset.optString("name").trim().ifBlank { GithubUpdatePolicy.safeApkFileName(tagName) }
        val downloadUrl = selectedAsset.optString("browser_download_url").trim()
        if (downloadUrl.isBlank()) {
            throw IOException("APK 下载地址为空")
        }
        if (enforceHostPolicy && !GithubUpdatePolicy.isAllowedUrl(downloadUrl)) {
            throw SecurityException("Disallowed download URL: $downloadUrl")
        }
        val size = selectedAsset.optLong("size", -1L)
        val digest = selectedAsset.optString("digest").takeIf(String::isNotBlank)
        val expectedSha = GithubUpdatePolicy.extractSha256(digest, notes)
        return GithubReleaseInfo(
            tagName = tagName,
            title = title,
            notes = notes,
            assetName = assetName,
            downloadUrl = downloadUrl,
            assetSizeBytes = size,
            expectedSha256 = expectedSha,
            publishedAt = publishedAt,
        )
    }

    private fun selectApkAsset(assets: JSONArray): JSONObject? {
        var fallbackApk: JSONObject? = null
        for (i in 0 until assets.length()) {
            val item = assets.optJSONObject(i) ?: continue
            val name = item.optString("name").trim()
            if (!name.endsWith(".apk", ignoreCase = true)) continue
            if (name.endsWith("-release.apk", ignoreCase = true)) return item
            if (fallbackApk == null) fallbackApk = item
        }
        return fallbackApk
    }

    private fun hasApkZipHeader(file: File): Boolean {
        if (!file.isFile || file.length() < 4L) return false
        val header = ByteArray(2)
        val read = file.inputStream().use { it.read(header) }
        return read == 2 && header[0] == 'P'.code.toByte() && header[1] == 'K'.code.toByte()
    }

    private suspend fun Call.awaitResponse(): Response = suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                if (continuation.isActive) {
                    continuation.resume(response)
                } else {
                    response.close()
                }
            }
        })
    }

    private companion object {
        const val DEFAULT_API_BASE = "https://api.github.com"
        const val DEFAULT_WEB_BASE = "https://github.com"
        const val MAX_REDIRECTS = 5
        const val PROGRESS_INTERVAL_MS = 120L

        val defaultClient: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()

        val noRedirectClient: OkHttpClient = defaultClient.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }
}
