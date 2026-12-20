package com.kutv.music.webdav

import android.net.Uri
import coil.ImageLoader
import coil.decode.DataSource
import coil.decode.ImageSource
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.fetch.SourceResult
import coil.request.Options
import okio.Buffer
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/**
 * Loads folder cover art for `kutv-smb://<accountId>/<encodedPath>` URIs via
 * [SmbClient] so Coil renders NAS album covers without exposing credentials.
 */
class SmbArtworkFetcher(
    private val uri: Uri,
    private val options: Options,
    private val accountStore: WebDavAccountStore,
    private val smbClient: SmbClient,
) : Fetcher {
    override suspend fun fetch(): FetchResult? {
        val accountId = uri.host?.takeIf(String::isNotBlank) ?: return null
        val account = accountStore.get(accountId) ?: return null
        val rawPath = uri.encodedPath.orEmpty()
        val remotePath = runCatching {
            URLDecoder.decode(rawPath.replace("+", "%2B"), StandardCharsets.UTF_8.name())
        }.getOrDefault(rawPath)
        val bytes = smbClient.readCoverBytes(account, remotePath) ?: return null
        val mime = when (WebDavMediaTypes.extensionOf(remotePath)) {
            "png" -> "image/png"
            "webp" -> "image/webp"
            else -> "image/jpeg"
        }
        return SourceResult(
            source = ImageSource(Buffer().write(bytes), options.context),
            mimeType = mime,
            dataSource = DataSource.NETWORK,
        )
    }

    class Factory(
        private val accountStore: WebDavAccountStore,
        private val smbClient: SmbClient,
    ) : Fetcher.Factory<Uri> {
        override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? =
            if (data.scheme.equals(WebDavAccount.SMB_STREAM_SCHEME, ignoreCase = true)) {
                SmbArtworkFetcher(data, options, accountStore, smbClient)
            } else {
                null
            }
    }
}
