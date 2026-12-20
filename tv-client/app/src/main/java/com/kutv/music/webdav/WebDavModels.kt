package com.kutv.music.webdav

import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Base64

enum class DriveProtocol {
    WEBDAV,
    SMB,
}

data class WebDavAccount(
    val id: String,
    val name: String,
    val baseUrl: String,
    val username: String = "",
    val password: String = "",
    val rootPath: String = "/",
    val protocol: DriveProtocol = DriveProtocol.WEBDAV,
) {
    val normalizedBaseUrl: String
        get() = baseUrl.trim().trimEnd('/')

    val normalizedRootPath: String
        get() = normalizeWebDavPath(rootPath)

    val smbHost: String
        get() = runCatching {
            val raw = if ("://" in normalizedBaseUrl) normalizedBaseUrl else "smb://$normalizedBaseUrl"
            URI(raw).host?.removePrefix("[")?.removeSuffix("]").orEmpty()
        }.getOrDefault("")

    val smbPort: Int
        get() = runCatching {
            val raw = if ("://" in normalizedBaseUrl) normalizedBaseUrl else "smb://$normalizedBaseUrl"
            URI(raw).port.takeIf { it > 0 } ?: 445
        }.getOrDefault(445)

    /** Internal credential-free URI passed to ExoPlayer/Coil for SMB resources. */
    fun smbStreamUri(remotePath: String): String {
        val clean = normalizeWebDavPath(remotePath)
        val encoded = clean.split('/').joinToString("/") { segment ->
            if (segment.isEmpty()) "" else encodePathSegment(segment)
        }
        return "$SMB_STREAM_SCHEME://$id$encoded"
    }

    val originKey: String
        get() {
            val uri = URI(normalizedBaseUrl)
            val scheme = uri.scheme?.lowercase().orEmpty()
            val host = uri.host?.lowercase().orEmpty()
            val port = effectivePort(scheme, uri.port)
            return "$scheme://$host:$port"
        }

    val basePathPrefix: String
        get() = normalizeWebDavPath(URI(normalizedBaseUrl).rawPath.orEmpty())

    fun resolveUrl(remotePath: String): String {
        val base = URI(normalizedBaseUrl)
        val scheme = base.scheme?.lowercase().orEmpty()
        val host = base.host.orEmpty()
        val portPart = if (base.port > 0) ":${base.port}" else ""
        val formattedHost = if (':' in host && !host.startsWith("[")) "[$host]" else host
        val cleanBasePath = normalizeWebDavPath(base.path.orEmpty()).trimEnd('/')
        val cleanRemotePath = normalizeWebDavPath(remotePath)
        val combinedPath = if (cleanBasePath.isEmpty()) {
            cleanRemotePath
        } else if (cleanRemotePath == "/") {
            "$cleanBasePath/"
        } else {
            "$cleanBasePath$cleanRemotePath"
        }
        val encodedPath = combinedPath.split('/').joinToString("/") { segment ->
            if (segment.isEmpty()) "" else encodePathSegment(segment)
        }
        return "$scheme://$formattedHost$portPart$encodedPath"
    }

    fun basicAuthHeader(): String? {
        if (username.isEmpty() && password.isEmpty()) return null
        val encoded = Base64.getEncoder()
            .encodeToString("$username:$password".toByteArray(StandardCharsets.UTF_8))
        return "Basic $encoded"
    }

    fun matchesOriginAndPath(url: String): Boolean {
        if (protocol == DriveProtocol.SMB) return false
        return runCatching {
            val target = URI(url)
            val scheme = target.scheme?.lowercase() ?: return false
            val host = target.host?.lowercase() ?: return false
            val port = effectivePort(scheme, target.port)
            val base = URI(normalizedBaseUrl)
            val baseScheme = base.scheme?.lowercase() ?: return false
            val baseHost = base.host?.lowercase() ?: return false
            val basePort = effectivePort(baseScheme, base.port)
            if (scheme != baseScheme || host != baseHost || port != basePort) return false
            val targetPath = normalizeWebDavPath(target.path.orEmpty())
            val prefix = basePathPrefix
            prefix == "/" || targetPath == prefix.trimEnd('/') || targetPath.startsWith(prefix)
        }.getOrDefault(false)
    }

    override fun toString(): String =
        "WebDavAccount(id=$id, protocol=$protocol, name=$name, baseUrl=$normalizedBaseUrl, username=$username, password=***, rootPath=$normalizedRootPath)"

    companion object {
        const val SMB_STREAM_SCHEME = "kutv-smb"
    }
}

data class WebDavEntry(
    val name: String,
    val remotePath: String,
    val isDirectory: Boolean,
    val sizeBytes: Long = 0L,
    val lastModified: String = "",
    val lrcPath: String? = null,
    val coverPath: String? = null,
)

data class WebDavDirectoryListing(
    val path: String,
    val folders: List<WebDavEntry>,
    val audioFiles: List<WebDavEntry>,
    val folderCoverPath: String? = null,
)

object WebDavMediaTypes {
    val AUDIO_EXTENSIONS = setOf(
        "flac", "mp3", "m4a", "aac", "wav", "ogg", "opus", "wma", "alac", "ape",
    )
    val COVER_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")
    val COVER_BASENAMES = setOf("cover", "folder", "front", "album")

    fun extensionOf(fileName: String): String =
        fileName.substringAfterLast('.', "").lowercase()

    fun isAudio(fileName: String): Boolean = extensionOf(fileName) in AUDIO_EXTENSIONS

    fun isLyric(fileName: String): Boolean = extensionOf(fileName) == "lrc"

    fun isFolderCover(fileName: String): Boolean {
        val ext = extensionOf(fileName)
        if (ext !in COVER_EXTENSIONS) return false
        val stem = fileName.substringBeforeLast('.', "").lowercase()
        return stem in COVER_BASENAMES
    }

    fun formatLabel(fileName: String): String = extensionOf(fileName).uppercase().ifBlank { "WEBDAV" }

    fun stripExtension(fileName: String): String {
        val dot = fileName.lastIndexOf('.')
        return if (dot > 0) fileName.substring(0, dot) else fileName
    }

    fun parseArtistAndTitle(fileName: String, fallbackArtist: String): Pair<String, String> {
        val stem = stripExtension(fileName).trim()
        return if (" - " in stem) {
            val parts = stem.split(" - ", limit = 2)
            val artist = parts[0].trim().ifBlank { fallbackArtist }
            val title = parts[1].trim().ifBlank { stem }
            artist to title
        } else {
            fallbackArtist to stem.ifBlank { fileName }
        }
    }

    private val LEADING_TRACK_INDEX_REGEX = Regex("""^\d{1,2}(?:[.\-_、\s]+)""")
    private val PLACEHOLDER_ARTISTS = setOf(
        "nas", "我的网盘", "自定义网盘", "家庭 nas", "nas 音乐", "未知歌手", "酷狗云盘",
    )
    private val GENERIC_FOLDER_NAMES = setOf(
        "music", "audio", "songs", "song", "album", "albums", "flac", "wav", "mp3", "share", "shares",
        "音乐", "专辑", "专辑系列", "单曲", "华语", "欧美", "日韩", "粤语", "无损", "歌单", "下载", "收藏",
    )

    /** Strips leading 1-2 digit track numbers (e.g. "01. ", "02 - ") while preserving years like "2002年...". */
    fun cleanSearchTitle(rawTitle: String): String {
        val trimmed = rawTitle.trim()
        val stripped = LEADING_TRACK_INDEX_REGEX.replaceFirst(trimmed, "").trim()
        return stripped.ifBlank { trimmed }
    }

    fun isDrivePlaceholderArtist(artist: String, accountName: String): Boolean {
        val normalized = artist.trim().lowercase()
        if (normalized.isEmpty()) return true
        if (accountName.isNotBlank() && normalized == accountName.trim().lowercase()) return true
        return normalized in PLACEHOLDER_ARTISTS
    }

    /** Walks 1..3 parent folders upward to infer an artist name when the filename lacks "Artist - Title". */
    fun inferArtistHintFromPath(remotePath: String, rootPath: String = "/"): String? {
        val cleanPath = normalizeWebDavPath(remotePath)
        val cleanRoot = normalizeWebDavPath(rootPath).trimEnd('/').ifEmpty { "/" }
        val segments = cleanPath.split('/').filter { it.isNotEmpty() }
        if (segments.size < 2) return null
        val rootSegments = cleanRoot.split('/').filter { it.isNotEmpty() }.size
        val parentIndex = segments.lastIndex - 1
        var inspected = 0
        for (index in parentIndex downTo rootSegments) {
            if (inspected >= 3) break
            inspected++
            val segment = segments[index].trim()
            val lower = segment.lowercase()
            if (segment.isEmpty()) continue
            if (extensionOf(segment) in AUDIO_EXTENSIONS) continue
            if (lower in GENERIC_FOLDER_NAMES) continue
            if (lower.startsWith("nas") && (lower.length == 3 || lower[3] == ' ' || lower[3] == '-' || lower[3] == '_')) continue
            if (segment.all { it.isDigit() || it == '-' || it == '_' || it == '.' }) continue
            if (LEADING_TRACK_INDEX_REGEX.containsMatchIn(segment)) continue
            return segment
        }
        return null
    }
}

internal fun normalizeWebDavPath(raw: String): String {
    val trimmed = raw.trim().replace('\\', '/')
    if (trimmed.isEmpty() || trimmed == "/") return "/"
    val collapsed = trimmed.split('/')
        .filter { it.isNotEmpty() && it != "." }
        .fold(mutableListOf<String>()) { acc, segment ->
            if (segment == "..") {
                if (acc.isNotEmpty()) acc.removeAt(acc.lastIndex)
            } else {
                acc.add(segment)
            }
            acc
        }
    return if (collapsed.isEmpty()) "/" else "/" + collapsed.joinToString("/")
}

internal fun parentWebDavPath(path: String, rootPath: String = "/"): String? {
    val normalized = normalizeWebDavPath(path).trimEnd('/').ifEmpty { "/" }
    val normalizedRoot = normalizeWebDavPath(rootPath).trimEnd('/').ifEmpty { "/" }
    if (normalized == "/" || normalized == normalizedRoot) return null
    val slash = normalized.lastIndexOf('/')
    val parent = if (slash <= 0) "/" else normalized.substring(0, slash)
    return if (normalizedRoot != "/" && !parent.startsWith(normalizedRoot)) normalizedRoot else parent
}

private fun effectivePort(scheme: String, port: Int): Int = when {
    port > 0 -> port
    scheme == "https" -> 443
    scheme == "http" -> 80
    else -> -1
}

private fun encodePathSegment(segment: String): String =
    URLEncoder.encode(segment, StandardCharsets.UTF_8.name())
        .replace("+", "%20")
        .replace("%21", "!")
        .replace("%27", "'")
        .replace("%28", "(")
        .replace("%29", ")")
        .replace("%7E", "~")
