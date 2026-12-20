package com.kutv.music.webdav

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import okhttp3.Call
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException

/**
 * Minimal Media3 HTTP DataSource backed by the shared OkHttpClient so WebDAV
 * streams benefit from [WebDavOriginAuthInterceptor], connection pooling,
 * cross-origin 302 auth stripping, and HTTP Range seeking without pulling in
 * an extra media3-datasource-okhttp dependency.
 */
@UnstableApi
class WebDavOkHttpDataSource(
    private val callFactory: Call.Factory,
    private val userAgent: String = DEFAULT_USER_AGENT,
) : BaseDataSource(/* isNetwork = */ true), HttpDataSource {

    class Factory(
        private val callFactory: Call.Factory,
        private val userAgent: String = DEFAULT_USER_AGENT,
    ) : HttpDataSource.Factory {
        private val defaultRequestProperties = HttpDataSource.RequestProperties()

        override fun createDataSource(): HttpDataSource = WebDavOkHttpDataSource(callFactory, userAgent).also { ds ->
            defaultRequestProperties.snapshot.forEach { (key, value) ->
                ds.setRequestProperty(key, value)
            }
        }

        override fun setDefaultRequestProperties(defaultRequestProperties: MutableMap<String, String>): HttpDataSource.Factory {
            this.defaultRequestProperties.clearAndSet(defaultRequestProperties)
            return this
        }
    }

    private val requestProperties = HttpDataSource.RequestProperties()
    private var dataSpec: DataSpec? = null
    private var response: Response? = null
    private var responseBody: ResponseBody? = null
    private var responseStream: InputStream? = null
    private var opened = false
    private var bytesToRead: Long = C.LENGTH_UNSET.toLong()
    private var bytesRead: Long = 0L

    override fun getUri(): Uri? = response?.request?.url?.toString()?.let(Uri::parse) ?: dataSpec?.uri

    override fun getResponseCode(): Int = response?.code ?: -1

    override fun getResponseHeaders(): MutableMap<String, MutableList<String>> =
        response?.headers?.toMultimap()?.mapValues { it.value.toMutableList() }?.toMutableMap()
            ?: mutableMapOf()

    override fun setRequestProperty(name: String, value: String) {
        requestProperties.set(name, value)
    }

    override fun clearRequestProperty(name: String) {
        requestProperties.remove(name)
    }

    override fun clearAllRequestProperties() {
        requestProperties.clear()
    }

    override fun open(dataSpec: DataSpec): Long {
        this.dataSpec = dataSpec
        bytesRead = 0L
        bytesToRead = C.LENGTH_UNSET.toLong()
        transferInitializing(dataSpec)

        val request = buildRequest(dataSpec)
        val executed = try {
            callFactory.newCall(request).execute()
        } catch (error: IOException) {
            throw HttpDataSource.HttpDataSourceException.createForIOException(
                error,
                dataSpec,
                HttpDataSource.HttpDataSourceException.TYPE_OPEN,
            )
        }
        response = executed
        val body = executed.body
        responseBody = body
        responseStream = body?.byteStream()
        val code = executed.code

        if (!executed.isSuccessful) {
            if (code == 416) {
                val contentLength = parseContentLengthFromRange(executed.header("Content-Range"))
                if (dataSpec.position == contentLength) {
                    opened = true
                    transferStarted(dataSpec)
                    return 0L
                }
                closeConnectionQuietly()
                throw HttpDataSource.InvalidResponseCodeException(
                    code,
                    executed.message,
                    DataSourceException(DataSourceException.POSITION_OUT_OF_RANGE),
                    executed.headers.toMultimap(),
                    dataSpec,
                    ByteArray(0),
                )
            }
            val headers = executed.headers.toMultimap()
            closeConnectionQuietly()
            throw HttpDataSource.InvalidResponseCodeException(
                code,
                executed.message,
                null,
                headers,
                dataSpec,
                ByteArray(0),
            )
        }

        val bytesToSkip = if (code == 200 && dataSpec.position != 0L) dataSpec.position else 0L
        bytesToRead = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
            dataSpec.length
        } else {
            val contentLength = body?.contentLength() ?: C.LENGTH_UNSET.toLong()
            if (contentLength != C.LENGTH_UNSET.toLong()) {
                (contentLength - bytesToSkip).coerceAtLeast(0L)
            } else {
                C.LENGTH_UNSET.toLong()
            }
        }

        opened = true
        transferStarted(dataSpec)
        try {
            skipFully(bytesToSkip, dataSpec)
        } catch (error: IOException) {
            closeConnectionQuietly()
            throw if (error is HttpDataSource.HttpDataSourceException) {
                error
            } else {
                HttpDataSource.HttpDataSourceException.createForIOException(
                    error,
                    dataSpec,
                    HttpDataSource.HttpDataSourceException.TYPE_OPEN,
                )
            }
        }
        return bytesToRead
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        val currentBytesToRead = bytesToRead
        val toRead = if (currentBytesToRead != C.LENGTH_UNSET.toLong()) {
            val remaining = currentBytesToRead - bytesRead
            if (remaining == 0L) return C.RESULT_END_OF_INPUT
            minOf(length.toLong(), remaining).toInt()
        } else {
            length
        }
        return try {
            val stream = responseStream ?: return C.RESULT_END_OF_INPUT
            val read = stream.read(buffer, offset, toRead)
            if (read == -1) return C.RESULT_END_OF_INPUT
            bytesRead += read
            bytesTransferred(read)
            read
        } catch (error: IOException) {
            val spec = checkNotNull(dataSpec)
            throw HttpDataSource.HttpDataSourceException.createForIOException(
                error,
                spec,
                HttpDataSource.HttpDataSourceException.TYPE_READ,
            )
        }
    }

    override fun close() {
        if (opened) {
            opened = false
            transferEnded()
        }
        closeConnectionQuietly()
        dataSpec = null
    }

    private fun buildRequest(dataSpec: DataSpec): Request {
        val builder = Request.Builder().url(dataSpec.uri.toString())
        val mergedHeaders = linkedMapOf<String, String>()
        mergedHeaders.putAll(requestProperties.snapshot)
        mergedHeaders.putAll(dataSpec.httpRequestHeaders)
        mergedHeaders.forEach { (key, value) -> builder.header(key, value) }
        if (mergedHeaders.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
            builder.header("User-Agent", userAgent)
        }
        val rangeHeader = buildRangeHeader(dataSpec.position, dataSpec.length)
        if (rangeHeader != null && mergedHeaders.keys.none { it.equals("Range", ignoreCase = true) }) {
            builder.header("Range", rangeHeader)
        }
        builder.method(dataSpec.httpMethodString, null)
        return builder.build()
    }

    private fun skipFully(bytesToSkip: Long, dataSpec: DataSpec) {
        if (bytesToSkip == 0L) return
        val stream = responseStream ?: throw IOException("Empty response stream")
        val scratch = ByteArray(4096)
        var remaining = bytesToSkip
        while (remaining > 0L) {
            if (Thread.currentThread().isInterrupted) {
                throw InterruptedIOException()
            }
            val read = stream.read(scratch, 0, minOf(remaining, scratch.size.toLong()).toInt())
            if (read == -1) {
                throw HttpDataSource.HttpDataSourceException(
                    dataSpec,
                    DataSourceException.POSITION_OUT_OF_RANGE,
                    HttpDataSource.HttpDataSourceException.TYPE_OPEN,
                )
            }
            remaining -= read
            bytesTransferred(read)
        }
    }

    private fun closeConnectionQuietly() {
        runCatching { responseStream?.close() }
        runCatching { responseBody?.close() }
        runCatching { response?.close() }
        responseStream = null
        responseBody = null
        response = null
    }

    private fun buildRangeHeader(position: Long, length: Long): String? {
        if (position == 0L && length == C.LENGTH_UNSET.toLong()) return null
        val start = position.coerceAtLeast(0L)
        return if (length != C.LENGTH_UNSET.toLong()) {
            val end = start + length - 1L
            "bytes=$start-$end"
        } else {
            "bytes=$start-"
        }
    }

    private fun parseContentLengthFromRange(contentRange: String?): Long {
        if (contentRange.isNullOrBlank()) return C.LENGTH_UNSET.toLong()
        val slash = contentRange.lastIndexOf('/')
        if (slash < 0 || slash == contentRange.lastIndex) return C.LENGTH_UNSET.toLong()
        return contentRange.substring(slash + 1).trim().toLongOrNull() ?: C.LENGTH_UNSET.toLong()
    }

    companion object {
        private const val DEFAULT_USER_AGENT = "EchoMusic-TV/1.0 (Android TV)"
    }
}
