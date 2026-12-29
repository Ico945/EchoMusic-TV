package com.kutv.music.webdav

import com.kutv.music.core.model.PlaybackSource
import com.kutv.music.core.model.TimedLyricLine
import com.kutv.music.core.model.Track
import com.kutv.music.direct.KugouLyrics
import com.kutv.music.direct.KugouSigner
import jcifs.CIFSContext
import jcifs.config.PropertyConfiguration
import jcifs.context.BaseContext
import jcifs.smb.NtlmPasswordAuthenticator
import jcifs.smb.SmbAuthException
import jcifs.smb.SmbException
import jcifs.smb.SmbFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.Properties

/**
 * SMB2/SMB3 LAN share client built on jcifs-ng.
 * Uses only internal credential-free `kutv-smb://` URIs when exposing stream or
 * cover locations to ExoPlayer and Coil.
 */
class SmbClient {

    private val baseConfiguration: PropertyConfiguration by lazy {
        val props = Properties().apply {
            put("jcifs.smb.client.minVersion", "SMB202")
            put("jcifs.smb.client.maxVersion", "SMB311")
            put("jcifs.smb.client.connTimeout", "8000")
            put("jcifs.smb.client.responseTimeout", "15000")
            put("jcifs.smb.client.soTimeout", "15000")
            put("jcifs.smb.client.dfs.disabled", "true")
            put("jcifs.resolveOrder", "DNS")
        }
        try {
            PropertyConfiguration(props)
        } catch (_: Exception) {
            PropertyConfiguration(Properties())
        }
    }

    fun createContext(account: WebDavAccount): CIFSContext {
        val base = BaseContext(baseConfiguration)
        val user = account.username.trim()
        val pass = account.password
        return if (user.isEmpty() && pass.isEmpty()) {
            base.withAnonymousCredentials()
        } else if ('\\' in user) {
            val domain = user.substringBefore('\\')
            val name = user.substringAfter('\\')
            base.withCredentials(NtlmPasswordAuthenticator(domain, name, pass))
        } else {
            base.withCredentials(NtlmPasswordAuthenticator("", user, pass))
        }
    }

    fun openFile(account: WebDavAccount, remotePath: String, isDir: Boolean = false): Pair<CIFSContext, SmbFile> {
        val context = createContext(account)
        val normalized = normalizeWebDavPath(remotePath)
        val portPart = if (account.smbPort > 0 && account.smbPort != 445) ":${account.smbPort}" else ":${account.smbPort}"
        val host = account.smbHost
        val formattedHost = if (':' in host && !host.startsWith("[")) "[$host]" else host
        val rootUrl = "smb://$formattedHost$portPart/"
        val segments = normalized.split('/').filter { it.isNotEmpty() }
        var current = SmbFile(rootUrl, context)
        for (i in segments.indices) {
            val segment = segments[i]
            val trailingSlash = isDir || i < segments.lastIndex
            val childName = if (trailingSlash) "$segment/" else segment
            current = SmbFile(current, childName)
        }
        return context to current
    }

    suspend fun testConnection(account: WebDavAccount): Result<Unit> = withContext(Dispatchers.IO) {
        val validated = WebDavUrlPolicy.validateBaseUrl(account.baseUrl, DriveProtocol.SMB)
            .getOrElse { return@withContext Result.failure(it) }
        val normalizedAccount = account.copy(baseUrl = validated)
        val targetPath = normalizedAccount.normalizedRootPath
        val (context, file) = try {
            openFile(normalizedAccount, targetPath, isDir = true)
        } catch (error: Exception) {
            return@withContext Result.failure(IOException(error.message?.takeIf(String::isNotBlank) ?: "连接 NAS SMB 失败", error))
        }
        try {
            if (!file.exists()) {
                return@withContext Result.failure(IOException("未找到共享目录：$targetPath"))
            }
            file.listFiles()
            Result.success(Unit)
        } catch (error: SmbAuthException) {
            Result.failure(IOException("SMB 账号或密码不正确，请检查后重试", error))
        } catch (error: SmbException) {
            val hint = if (targetPath == "/") {
                "无法读取 NAS 共享列表，请在「起始目录」中直接填写共享文件夹名（例如 /音乐）"
            } else {
                error.message?.takeIf(String::isNotBlank) ?: "连接 SMB 目录失败"
            }
            Result.failure(IOException(hint, error))
        } catch (error: Exception) {
            Result.failure(IOException(error.message?.takeIf(String::isNotBlank) ?: "连接 NAS SMB 失败", error))
        } finally {
            runCatching { file.close() }
            runCatching { context.close() }
        }
    }

    suspend fun listDirectory(
        account: WebDavAccount,
        path: String = account.normalizedRootPath,
    ): Result<WebDavDirectoryListing> = withContext(Dispatchers.IO) {
        val validated = WebDavUrlPolicy.validateBaseUrl(account.baseUrl, DriveProtocol.SMB)
            .getOrElse { return@withContext Result.failure(it) }
        val normalizedAccount = account.copy(baseUrl = validated)
        val targetPath = normalizeWebDavPath(path)
        val (context, dir) = try {
            openFile(normalizedAccount, targetPath, isDir = true)
        } catch (error: Exception) {
            return@withContext Result.failure(IOException(error.message?.takeIf(String::isNotBlank) ?: "读取 SMB 目录失败", error))
        }
        try {
            val children = dir.listFiles().orEmpty()
            val isServerRoot = targetPath == "/"
            val folders = mutableListOf<WebDavEntry>()
            val audioFiles = mutableListOf<WebDavEntry>()
            val lyricPathsByStem = linkedMapOf<String, String>()
            var folderCoverPath: String? = null

            for (child in children) {
                val rawName = child.name.orEmpty().trimEnd('/')
                if (rawName.isEmpty()) continue
                if (isServerRoot && rawName.endsWith('$')) continue
                if (rawName.startsWith('.') || rawName.equals("@eaDir", true) || rawName.equals("#recycle", true)) {
                    continue
                }
                val childPath = if (targetPath == "/") "/$rawName" else "$targetPath/$rawName"
                val isDir = runCatching { child.isDirectory }.getOrDefault(child.name.orEmpty().endsWith('/'))
                if (isDir) {
                    folders.add(
                        WebDavEntry(
                            name = rawName,
                            remotePath = childPath,
                            isDirectory = true,
                            sizeBytes = 0L,
                        ),
                    )
                } else if (!isServerRoot) {
                    when {
                        WebDavMediaTypes.isLyric(rawName) -> {
                            val stemKey = WebDavMediaTypes.stripExtension(rawName).lowercase(Locale.ROOT)
                            lyricPathsByStem[stemKey] = childPath
                        }
                        WebDavMediaTypes.isFolderCover(rawName) && folderCoverPath == null -> {
                            folderCoverPath = childPath
                        }
                        WebDavMediaTypes.isAudio(rawName) -> {
                            val size = runCatching { child.length() }.getOrDefault(0L)
                            audioFiles.add(
                                WebDavEntry(
                                    name = rawName,
                                    remotePath = childPath,
                                    isDirectory = false,
                                    sizeBytes = size,
                                ),
                            )
                        }
                    }
                }
            }

            val sortedFolders = folders.distinctBy { it.remotePath }
                .sortedBy { it.name.lowercase(Locale.ROOT) }
            val sortedAudio = audioFiles.distinctBy { it.remotePath }
                .map { entry ->
                    val stemKey = WebDavMediaTypes.stripExtension(entry.name).lowercase(Locale.ROOT)
                    entry.copy(
                        lrcPath = lyricPathsByStem[stemKey],
                        coverPath = folderCoverPath,
                    )
                }
                .sortedBy { it.name.lowercase(Locale.ROOT) }

            Result.success(
                WebDavDirectoryListing(
                    path = targetPath,
                    folders = sortedFolders,
                    audioFiles = sortedAudio,
                    folderCoverPath = folderCoverPath,
                ),
            )
        } catch (error: SmbAuthException) {
            Result.failure(IOException("SMB 账号或密码不正确", error))
        } catch (error: Exception) {
            Result.failure(IOException(error.message?.takeIf(String::isNotBlank) ?: "读取 SMB 目录失败", error))
        } finally {
            runCatching { dir.close() }
            runCatching { context.close() }
        }
    }

    fun toTracks(account: WebDavAccount, listing: WebDavDirectoryListing): List<Track> {
        val coverUri = listing.folderCoverPath?.let(account::smbStreamUri).orEmpty()
        return listing.audioFiles.map { entry ->
            val (artist, title) = WebDavMediaTypes.parseArtistAndTitle(
                entry.name,
                account.name.ifBlank { "NAS 音乐" },
            )
            val format = WebDavMediaTypes.formatLabel(entry.name)
            val id = "smb:${account.id}:${KugouSigner.md5(entry.remotePath).take(16)}"
            Track(
                id = id,
                title = title,
                artists = listOf(artist),
                album = listing.path.substringAfterLast('/').ifBlank { account.name },
                artworkUri = entry.coverPath?.let(account::smbStreamUri) ?: coverUri,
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

    suspend fun fetchLyrics(account: WebDavAccount, lrcPath: String): List<TimedLyricLine> = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = readBytesBounded(account, lrcPath, MAX_LYRIC_BYTES) ?: return@runCatching emptyList()
            if (bytes.isEmpty()) return@runCatching emptyList()
            val utf8 = String(bytes, StandardCharsets.UTF_8)
            val decoded = if ('\uFFFD' in utf8) {
                runCatching { String(bytes, Charset.forName("GB18030")) }.getOrDefault(utf8)
            } else {
                utf8
            }
            KugouLyrics.parseTimed(decoded)
        }.getOrDefault(emptyList())
    }

    suspend fun readCoverBytes(account: WebDavAccount, remotePath: String): ByteArray? = withContext(Dispatchers.IO) {
        runCatching { readBytesBounded(account, remotePath, MAX_COVER_BYTES) }.getOrNull()
    }

    private fun readBytesBounded(account: WebDavAccount, remotePath: String, maxBytes: Int): ByteArray? {
        val (context, file) = openFile(account, remotePath, isDir = false)
        try {
            val length = runCatching { file.length() }.getOrDefault(0L)
            if (length > maxBytes) return null
            file.inputStream.use { stream ->
                val buffer = ByteArray(READ_BUFFER_BYTES)
                val out = ByteArrayOutputStream()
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
        } finally {
            runCatching { file.close() }
            runCatching { context.close() }
        }
    }

    private companion object {
        const val MAX_LYRIC_BYTES = 512 * 1024
        const val MAX_COVER_BYTES = 5 * 1024 * 1024
        const val READ_BUFFER_BYTES = 32 * 1024
    }
}
