package com.kutv.music.webdav

import com.kutv.music.core.model.PlaybackSource
import com.kutv.music.core.model.TimedLyricLine
import com.kutv.music.core.model.Track
import com.kutv.music.direct.KugouLyrics
import com.kutv.music.direct.KugouSigner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URLDecoder
import java.net.UnknownHostException
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.util.Locale
import javax.net.ssl.SSLException
import javax.xml.parsers.DocumentBuilderFactory

class WebDavClient(
    baseClient: OkHttpClient,
    private val smbClient: SmbClient = SmbClient(),
) {
    private val client: OkHttpClient = baseClient.newBuilder()
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    suspend fun testConnection(account: WebDavAccount): Result<Unit> {
        if (account.protocol == DriveProtocol.SMB) return smbClient.testConnection(account)
        return withContext(Dispatchers.IO) {
            val validated = WebDavUrlPolicy.validateBaseUrl(account.baseUrl, DriveProtocol.WEBDAV)
                .getOrElse { return@withContext Result.failure(it) }
        val normalizedAccount = account.copy(baseUrl = validated)
        val url = normalizedAccount.resolveUrl(normalizedAccount.normalizedRootPath)
        val request = buildPropfindRequest(normalizedAccount, url, depth = "0")
        try {
            client.newCall(request).execute().use { response ->
                when (response.code) {
                    in 200..299 -> Result.success(Unit)
                    401 -> Result.failure(IOException("账号或密码不正确（401）"))
                    403 -> Result.failure(IOException("服务器拒绝访问该目录（403）"))
                    404 -> Result.failure(IOException("未找到指定目录，请检查地址和起始路径（404）"))
                    405 -> Result.failure(IOException("该地址不支持 WebDAV 协议（405）"))
                    else -> Result.failure(IOException("连接失败（HTTP ${response.code}）"))
                }
            }
        } catch (error: Exception) {
            Result.failure(IOException(describeNetworkError(error), error))
        }
        }
    }

    suspend fun listDirectory(
        account: WebDavAccount,
        path: String = account.normalizedRootPath,
    ): Result<WebDavDirectoryListing> {
        if (account.protocol == DriveProtocol.SMB) return smbClient.listDirectory(account, path)
        return withContext(Dispatchers.IO) {
            val validated = WebDavUrlPolicy.validateBaseUrl(account.baseUrl, DriveProtocol.WEBDAV)
                .getOrElse { return@withContext Result.failure(it) }
        val normalizedAccount = account.copy(baseUrl = validated)
        val targetPath = normalizeWebDavPath(path)
        val url = normalizedAccount.resolveUrl(targetPath).let { if (it.endsWith('/')) it else "$it/" }
        val request = buildPropfindRequest(normalizedAccount, url, depth = "1")
        try {
            client.newCall(request).execute().use { response ->
                when {
                    response.code == 401 -> return@withContext Result.failure(IOException("账号或密码不正确（401）"))
                    response.code == 403 -> return@withContext Result.failure(IOException("无权访问该目录（403）"))
                    response.code == 404 -> return@withContext Result.failure(IOException("目录不存在（404）"))
                    !response.isSuccessful -> return@withContext Result.failure(IOException("读取目录失败（HTTP ${response.code}）"))
                }
                val xml = response.body?.string().orEmpty()
                if (xml.isBlank()) {
                    return@withContext Result.success(WebDavDirectoryListing(targetPath, emptyList(), emptyList(), null))
                }
                Result.success(parseMultiStatus(xml, normalizedAccount, targetPath))
            }
        } catch (error: Exception) {
            Result.failure(IOException(describeNetworkError(error), error))
        }
        }
    }

    fun toTracks(account: WebDavAccount, listing: WebDavDirectoryListing): List<Track> {
        if (account.protocol == DriveProtocol.SMB) return smbClient.toTracks(account, listing)
        val coverUrl = listing.folderCoverPath?.let(account::resolveUrl).orEmpty()
        return listing.audioFiles.map { entry ->
            val (artist, title) = WebDavMediaTypes.parseArtistAndTitle(entry.name, account.name.ifBlank { "自定义网盘" })
            val format = WebDavMediaTypes.formatLabel(entry.name)
            val id = "webdav:${account.id}:${KugouSigner.md5(entry.remotePath).take(16)}"
            Track(
                id = id,
                title = title,
                artists = listOf(artist),
                album = listing.path.substringAfterLast('/').ifBlank { account.name },
                artworkUri = entry.coverPath?.let(account::resolveUrl) ?: coverUrl,
                durationMs = 0L,
                qualities = listOf(format),
                source = PlaybackSource.WebDav(
                    accountId = account.id,
                    remotePath = entry.remotePath,
                    lrcPath = entry.lrcPath,
                    format = format,
                ),
            )
        }
    }

    suspend fun fetchLyrics(account: WebDavAccount, lrcPath: String): List<TimedLyricLine> {
        if (account.protocol == DriveProtocol.SMB) return smbClient.fetchLyrics(account, lrcPath)
        return withContext(Dispatchers.IO) {
        val url = account.resolveUrl(lrcPath)
        if (!WebDavUrlPolicy.isAllowedStreamUrl(url)) return@withContext emptyList()
        val request = Request.Builder()
            .url(url)
            .get()
            .apply { account.basicAuthHeader()?.let { header("Authorization", it) } }
            .build()
        runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use emptyList()
                val bytes = readBoundedBytes(response, MAX_LYRIC_BYTES) ?: return@use emptyList()
                if (bytes.isEmpty()) return@use emptyList()
                val utf8 = String(bytes, StandardCharsets.UTF_8)
                val decoded = if ('\uFFFD' in utf8) {
                    runCatching { String(bytes, Charset.forName("GB18030")) }.getOrDefault(utf8)
                } else {
                    utf8
                }
                KugouLyrics.parseTimed(decoded)
            }
        }.getOrDefault(emptyList())
        }
    }

    internal fun parseMultiStatus(
        xml: String,
        account: WebDavAccount,
        currentPath: String,
    ): WebDavDirectoryListing {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            isExpandEntityReferences = false
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            runCatching { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
        }
        val document = factory.newDocumentBuilder().parse(ByteArrayInputStream(xml.toByteArray(StandardCharsets.UTF_8)))
        val responses = document.getElementsByTagNameNS("*", "response")
        val normalizedCurrent = normalizeWebDavPath(currentPath)
        val basePrefix = account.basePathPrefix.trimEnd('/')

        val rawFolders = mutableListOf<WebDavEntry>()
        val rawFiles = mutableListOf<WebDavEntry>()
        val lyricPathsByStem = linkedMapOf<String, String>()
        var folderCoverPath: String? = null

        for (i in 0 until responses.length) {
            val responseEl = responses.item(i) as? Element ?: continue
            val hrefRaw = firstChildText(responseEl, "href") ?: continue
            val decodedPath = extractRemotePath(hrefRaw, basePrefix) ?: continue
            if (decodedPath == normalizedCurrent) continue

            val prop = findFirstElement(responseEl, "prop")
            val resourceType = prop?.let { findFirstElement(it, "resourcetype") }
            val isCollection = resourceType != null && findFirstElement(resourceType, "collection") != null
            val isDir = isCollection || hrefRaw.trim().endsWith('/')
            val displayName = prop?.let { firstChildText(it, "displayname") }
                ?.trim()
                ?.takeIf(String::isNotEmpty)
                ?: decodedPath.substringAfterLast('/')
            if (displayName.isBlank()) continue
            val sizeBytes = prop?.let { firstChildText(it, "getcontentlength")?.trim()?.toLongOrNull() } ?: 0L
            val lastModified = prop?.let { firstChildText(it, "getlastmodified")?.trim() }.orEmpty()

            if (isDir) {
                rawFolders.add(
                    WebDavEntry(
                        name = displayName,
                        remotePath = decodedPath,
                        isDirectory = true,
                        sizeBytes = 0L,
                        lastModified = lastModified,
                    ),
                )
            } else {
                val fileName = decodedPath.substringAfterLast('/').ifBlank { displayName }
                when {
                    WebDavMediaTypes.isLyric(fileName) -> {
                        val stemKey = WebDavMediaTypes.stripExtension(fileName).lowercase(Locale.ROOT)
                        lyricPathsByStem[stemKey] = decodedPath
                    }
                    WebDavMediaTypes.isFolderCover(fileName) && folderCoverPath == null -> {
                        folderCoverPath = decodedPath
                    }
                    WebDavMediaTypes.isAudio(fileName) -> {
                        rawFiles.add(
                            WebDavEntry(
                                name = fileName,
                                remotePath = decodedPath,
                                isDirectory = false,
                                sizeBytes = sizeBytes,
                                lastModified = lastModified,
                            ),
                        )
                    }
                }
            }
        }

        val sortedFolders = rawFolders.distinctBy { it.remotePath }
            .sortedBy { it.name.lowercase(Locale.ROOT) }
        val sortedAudio = rawFiles.distinctBy { it.remotePath }
            .map { entry ->
                val stemKey = WebDavMediaTypes.stripExtension(entry.name).lowercase(Locale.ROOT)
                entry.copy(
                    lrcPath = lyricPathsByStem[stemKey],
                    coverPath = folderCoverPath,
                )
            }
            .sortedBy { it.name.lowercase(Locale.ROOT) }

        return WebDavDirectoryListing(
            path = normalizedCurrent,
            folders = sortedFolders,
            audioFiles = sortedAudio,
            folderCoverPath = folderCoverPath,
        )
    }

    private fun extractRemotePath(hrefRaw: String, basePrefix: String): String? {
        val trimmed = hrefRaw.trim()
        val rawPath = try {
            if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
                URI(trimmed).rawPath.orEmpty()
            } else {
                trimmed.substringBefore('?').substringBefore('#')
            }
        } catch (_: Exception) {
            trimmed.substringBefore('?').substringBefore('#')
        }
        val decoded = decodePath(rawPath)
        val normalized = normalizeWebDavPath(decoded)
        val relative = when {
            basePrefix.isEmpty() -> normalized
            normalized == basePrefix -> "/"
            normalized.startsWith("$basePrefix/") -> normalized.removePrefix(basePrefix)
            else -> normalized
        }
        return normalizeWebDavPath(relative)
    }

    private fun decodePath(rawPath: String): String = runCatching {
        // Preserve literal '+' signs in song filenames (URLDecoder treats '+' as space).
        URLDecoder.decode(rawPath.replace("+", "%2B"), StandardCharsets.UTF_8.name())
    }.getOrDefault(rawPath)

    private fun buildPropfindRequest(account: WebDavAccount, url: String, depth: String): Request {
        val body = PROPFIND_BODY.toRequestBody("application/xml; charset=utf-8".toMediaType())
        return Request.Builder()
            .url(url)
            .method("PROPFIND", body)
            .header("Depth", depth)
            .apply { account.basicAuthHeader()?.let { header("Authorization", it) } }
            .build()
    }

    private fun readBoundedBytes(response: okhttp3.Response, maxBytes: Int): ByteArray? {
        val stream = response.body?.byteStream() ?: return null
        val buffer = ByteArray(4096)
        val out = java.io.ByteArrayOutputStream()
        var total = 0
        while (true) {
            val read = stream.read(buffer)
            if (read == -1) break
            total += read
            if (total > maxBytes) return null
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun firstChildText(parent: Element, localName: String): String? {
        val list = parent.getElementsByTagNameNS("*", localName)
        if (list.length > 0) return list.item(0).textContent
        val fallback = parent.getElementsByTagName(localName)
        return if (fallback.length > 0) fallback.item(0).textContent else null
    }

    private fun findFirstElement(parent: Element, localName: String): Element? {
        val list = parent.getElementsByTagNameNS("*", localName)
        for (i in 0 until list.length) {
            val node = list.item(i)
            if (node.nodeType == Node.ELEMENT_NODE) return node as Element
        }
        val fallback = parent.getElementsByTagName(localName)
        for (i in 0 until fallback.length) {
            val node = fallback.item(i)
            if (node.nodeType == Node.ELEMENT_NODE) return node as Element
        }
        return null
    }

    private fun describeNetworkError(error: Exception): String = when (error) {
        is UnknownHostException -> "无法解析服务器域名，请检查地址与网络"
        is SocketTimeoutException -> "连接超时，请确认服务器已开启且与电视在同一网络"
        is SSLException -> "HTTPS 证书校验失败，请检查服务器证书"
        else -> error.message?.takeIf(String::isNotBlank) ?: "连接网盘服务器失败"
    }

    private companion object {
        const val MAX_LYRIC_BYTES = 512 * 1024
        val PROPFIND_BODY = """
            <?xml version="1.0" encoding="utf-8"?>
            <d:propfind xmlns:d="DAV:">
              <d:prop>
                <d:displayname/>
                <d:resourcetype/>
                <d:getcontentlength/>
                <d:getlastmodified/>
              </d:prop>
            </d:propfind>
        """.trimIndent()
    }
}
