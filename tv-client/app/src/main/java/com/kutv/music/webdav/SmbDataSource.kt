package com.kutv.music.webdav

import android.content.Context
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import jcifs.CIFSContext
import jcifs.smb.SmbFile
import jcifs.smb.SmbRandomAccessFile
import java.io.IOException
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/**
 * Media3 DataSource for `kutv-smb://<accountId>/<encodedPath>` URIs using
 * SmbRandomAccessFile so FLAC/MP3 files support arbitrary seeking without
 * buffering the whole file in memory.
 */
@UnstableApi
class SmbDataSource(
    private val accountStore: WebDavAccountStore,
    private val smbClient: SmbClient,
) : BaseDataSource(/* isNetwork = */ true) {

    class Factory(
        private val accountStore: WebDavAccountStore,
        private val smbClient: SmbClient,
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource = SmbDataSource(accountStore, smbClient)
    }

    private var activeUri: Uri? = null
    private var context: CIFSContext? = null
    private var smbFile: SmbFile? = null
    private var raf: SmbRandomAccessFile? = null
    private var bytesRemaining: Long = C.LENGTH_UNSET.toLong()
    private var opened = false

    override fun getUri(): Uri? = activeUri

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        val uri = dataSpec.uri
        activeUri = uri
        val accountId = uri.host?.takeIf(String::isNotBlank)
            ?: throw IOException("无效的 SMB 播放地址")
        val account = accountStore.get(accountId)
            ?: throw IOException("该 NAS SMB 配置已删除，请重新添加")
        val rawPath = uri.encodedPath.orEmpty()
        val remotePath = runCatching {
            URLDecoder.decode(rawPath.replace("+", "%2B"), StandardCharsets.UTF_8.name())
        }.getOrDefault(rawPath)

        return try {
            val (ctx, file) = smbClient.openFile(account, remotePath, isDir = false)
            context = ctx
            smbFile = file
            val totalLength = file.length()
            if (dataSpec.position > totalLength) {
                throw IOException("读取位置超出 SMB 文件长度")
            }
            val reader = SmbRandomAccessFile(file, "r")
            raf = reader
            if (dataSpec.position > 0L) {
                reader.seek(dataSpec.position)
            }
            bytesRemaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
                dataSpec.length
            } else {
                (totalLength - dataSpec.position).coerceAtLeast(0L)
            }
            opened = true
            transferStarted(dataSpec)
            bytesRemaining
        } catch (error: IOException) {
            closeResources()
            throw error
        } catch (error: Exception) {
            closeResources()
            throw IOException(error.message ?: "无法读取 NAS SMB 音频文件", error)
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT
        val toRead = if (bytesRemaining != C.LENGTH_UNSET.toLong()) {
            minOf(length.toLong(), bytesRemaining).toInt()
        } else {
            length
        }
        return try {
            val reader = raf ?: return C.RESULT_END_OF_INPUT
            val read = reader.read(buffer, offset, toRead)
            if (read == -1) return C.RESULT_END_OF_INPUT
            if (bytesRemaining != C.LENGTH_UNSET.toLong()) {
                bytesRemaining -= read
            }
            bytesTransferred(read)
            read
        } catch (error: Exception) {
            throw IOException(error.message ?: "SMB 音频读取中断", error)
        }
    }

    override fun close() {
        activeUri = null
        closeResources()
        if (opened) {
            opened = false
            transferEnded()
        }
    }

    private fun closeResources() {
        runCatching { raf?.close() }
        runCatching { smbFile?.close() }
        runCatching { context?.close() }
        raf = null
        smbFile = null
        context = null
    }
}

/**
 * Dispatches `kutv-smb://` URIs to [SmbDataSource] and delegates all HTTP/HTTPS,
 * local file, content, and android.resource URIs to [DefaultDataSource].
 */
@UnstableApi
class MultiSchemeMediaDataSourceFactory(
    private val context: Context,
    private val httpFactory: HttpDataSource.Factory,
    private val smbFactory: SmbDataSource.Factory,
) : DataSource.Factory {
    override fun createDataSource(): DataSource = MultiSchemeMediaDataSource(
        defaultSource = DefaultDataSource.Factory(context, httpFactory).createDataSource(),
        smbSource = smbFactory.createDataSource(),
    )
}

@UnstableApi
private class MultiSchemeMediaDataSource(
    private val defaultSource: DataSource,
    private val smbSource: DataSource,
) : DataSource {
    private var active: DataSource? = null
    private val listeners = mutableListOf<TransferListener>()

    override fun addTransferListener(transferListener: TransferListener) {
        listeners += transferListener
        defaultSource.addTransferListener(transferListener)
        smbSource.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val chosen = if (dataSpec.uri.scheme.equals(WebDavAccount.SMB_STREAM_SCHEME, ignoreCase = true)) {
            smbSource
        } else {
            defaultSource
        }
        active = chosen
        return chosen.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        active?.read(buffer, offset, length) ?: C.RESULT_END_OF_INPUT

    override fun getUri(): Uri? = active?.uri

    override fun getResponseHeaders(): MutableMap<String, MutableList<String>> =
        active?.responseHeaders ?: mutableMapOf()

    override fun close() {
        try {
            active?.close()
        } finally {
            active = null
        }
    }
}
