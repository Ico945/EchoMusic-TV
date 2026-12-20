package com.kutv.music.application.playback

import com.kutv.music.core.model.PlaybackSource
import com.kutv.music.core.model.TimedLyricLine
import com.kutv.music.core.model.Track
import com.kutv.music.data.MusicRepository
import com.kutv.music.webdav.WebDavAccountStore
import com.kutv.music.webdav.WebDavClient
import com.kutv.music.webdav.WebDavMediaTypes

fun interface LyricsRepository {
    suspend fun lyrics(trackId: String): List<TimedLyricLine>
}

class MusicRepositoryLyricsRepository(
    private val repository: MusicRepository,
) : LyricsRepository {
    override suspend fun lyrics(trackId: String): List<TimedLyricLine> =
        repository.lyrics(trackId).getOrThrow()
}

/**
 * Resolves sidecar .lrc lyrics for WebDAV/SMB tracks first, then falls back to
 * KuGou metadata keyword search (skipping placeholder drive names, inferring an
 * artist hint from parent folders, and finally trying the cleaned title alone).
 * All other sources delegate to [fallback].
 */
class CompositeLyricsRepository(
    private val fallback: LyricsRepository,
    private val trackLookup: (String) -> Track?,
    private val webDavAccountStore: WebDavAccountStore,
    private val webDavClient: WebDavClient,
    private val metadataLyricsSearch: suspend (title: String, artists: List<String>, durationMs: Long) -> List<TimedLyricLine>,
) : LyricsRepository {
    override suspend fun lyrics(trackId: String): List<TimedLyricLine> {
        val track = trackLookup(trackId)
        val webDav = track?.source as? PlaybackSource.WebDav
            ?: return fallback.lyrics(trackId)
        val account = webDavAccountStore.get(webDav.accountId)
        val lrcPath = webDav.lrcPath
        if (!lrcPath.isNullOrBlank() && account != null) {
            val sidecar = webDavClient.fetchLyrics(account, lrcPath)
            if (sidecar.isNotEmpty()) return sidecar
        }
        val cleanedTitle = WebDavMediaTypes.cleanSearchTitle(track.title)
        if (cleanedTitle.isBlank()) return emptyList()
        val accountName = account?.name.orEmpty()
        val realArtist = track.artists.firstOrNull { candidate ->
            !WebDavMediaTypes.isDrivePlaceholderArtist(candidate, accountName)
        }?.trim()
        val attempts = buildList {
            if (!realArtist.isNullOrBlank()) {
                add(cleanedTitle to listOf(realArtist))
            } else {
                val inferred = WebDavMediaTypes.inferArtistHintFromPath(
                    remotePath = webDav.remotePath,
                    rootPath = account?.normalizedRootPath ?: "/",
                )
                if (!inferred.isNullOrBlank()) {
                    add(cleanedTitle to listOf(inferred))
                }
            }
            add(cleanedTitle to emptyList())
        }.distinct()

        for ((title, artists) in attempts) {
            val matched = runCatching {
                metadataLyricsSearch(title, artists, track.durationMs)
            }.getOrDefault(emptyList())
            if (matched.isNotEmpty()) return matched
        }
        return emptyList()
    }
}
