package com.kutv.music.player

import com.kutv.music.core.model.PlaybackSource
import com.kutv.music.direct.KugouDomainPolicy
import com.kutv.music.direct.KugouNetworkErrorKind
import com.kutv.music.direct.KugouNetworkException
import com.kutv.music.direct.KugouPlaybackGateway
import com.kutv.music.direct.KugouPrivilege
import com.kutv.music.direct.KugouStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

class KugouDirectPlaybackResolver(
    private val api: KugouPlaybackGateway,
    private val preferredQuality: () -> String = { "128" },
) : QueueTrackResolver {
    override suspend fun resolve(track: QueueTrack): ResolvedQueueTrack = when (val source = track.source) {
        is PlaybackSource.Local -> ResolvedQueueTrack(track, source.uri, "LOCAL")
        is PlaybackSource.Kugou -> resolveKugou(track, source)
    }

    private suspend fun resolveKugou(
        track: QueueTrack,
        source: PlaybackSource.Kugou,
    ): ResolvedQueueTrack {
        val privilege = withTransientRetry { api.getPrivilege(source.hash) }
        if (!privilege.playable) throw PlaybackResolutionException("当前歌曲不可播放")
        val granted = privilege.qualities.ifEmpty { listOf("128") }.toSet()
        val order = listOf("hires", "flac", "320", "128")
        val rawPreference = if (source.preferredQuality == "auto") preferredQuality() else source.preferredQuality
        val preference = when (rawPreference.lowercase()) {
            "high", "super" -> "hires"
            else -> rawPreference.lowercase()
        }
        val preferredIndex = order.indexOf(preference).takeIf { it >= 0 } ?: order.lastIndex
        val candidates = order.drop(preferredIndex).filter(granted::contains)
            .ifEmpty { order.filter(granted::contains) }
        val exposedQualities = order.asReversed().filter(granted::contains)
        var attemptedBase128 = false
        for (quality in candidates) {
            val playbackHash = privilege.qualityHashes[quality] ?: source.hash
            if (quality == "128" && playbackHash.equals(source.hash, ignoreCase = true)) {
                attemptedBase128 = true
            }
            val stream = tryUrl(playbackHash, quality, source.albumId) ?: continue
            return ResolvedQueueTrack(
                track.copy(qualities = exposedQualities),
                stream.url, quality,
                availableQualities = exposedQualities,
            )
        }
        if (!attemptedBase128) {
            tryUrl(source.hash, "128", source.albumId)?.let { fallbackStream ->
                return ResolvedQueueTrack(
                    track.copy(qualities = exposedQualities),
                    fallbackStream.url, "128",
                    availableQualities = exposedQualities,
                )
            }
        }
        throw PlaybackResolutionException("没有可用的播放地址")
    }

    private suspend fun tryUrl(hash: String, quality: String, albumId: String?): KugouStream? {
        val stream = try {
            withTransientRetry { api.getSongUrl(hash, quality, albumId) }
        } catch (cancelled: CancellationException) {
            // A track switch/service shutdown is not a quality failure.
            // Stop immediately instead of issuing lower-quality requests.
            throw cancelled
        } catch (_: Exception) {
            return null
        }
        val expectedMime = if (quality == "flac" || quality == "hires") "audio/flac" else "audio/mpeg"
        return stream.takeIf { it.mimeType == expectedMime && KugouDomainPolicy.isAllowedMediaUrl(it.url) }
    }

    private suspend inline fun <T> withTransientRetry(block: () -> T): T = try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: KugouNetworkException) {
        if (error.kind != KugouNetworkErrorKind.NETWORK && error.kind != KugouNetworkErrorKind.TIMEOUT) {
            throw error
        }
        delay(TRANSIENT_RETRY_DELAY_MS)
        block()
    }

    private companion object {
        const val TRANSIENT_RETRY_DELAY_MS = 250L
    }
}
