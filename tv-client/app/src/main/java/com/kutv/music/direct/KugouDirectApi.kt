package com.kutv.music.direct

import com.kutv.music.core.model.TimedLyricLine
import com.kutv.music.core.model.Track
import com.kutv.music.data.DirectLoginRequiredException
import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class KugouPrivilege(
    val playable: Boolean,
    val trial: Boolean,
    val qualities: List<String>,
    val qualityHashes: Map<String, String> = emptyMap(),
)

data class KugouStream(
    val url: String,
    val mimeType: String,
    val quality: String,
)

interface KugouPlaybackGateway {
    suspend fun getPrivilege(hash: String): KugouPrivilege
    suspend fun getSongUrl(hash: String, quality: String): KugouStream
    suspend fun getSongUrl(hash: String, quality: String, albumId: String?): KugouStream =
        getSongUrl(hash, quality)
    suspend fun getCloudSongUrl(hash: String, albumAudioId: String?, name: String?): KugouStream =
        throw UnsupportedOperationException("Cloud song url unsupported")
}

data class KugouHomeFeed(
    val hero: Track?,
    val newSongs: List<Track>,
    val daily: List<Track>,
    val history: List<Track>,
)

interface KugouContentGateway {
    suspend fun home(): KugouHomeFeed
    suspend fun newReleases(): List<Track>
    suspend fun library(): List<Track>
    suspend fun search(query: String): List<Track>
    suspend fun lyrics(trackId: String): List<TimedLyricLine>
}

class KugouDirectApi(
    private val executor: KugouRequestExecutor,
    private val credentialProvider: () -> KugouCredentials?,
    private val deviceProvider: (() -> KugouDeviceIdentity)? = null,
    private val ensureDeviceRegistered: (suspend () -> Unit)? = null,
    private val homeShelfTimeoutMs: Long = 8_000L,
    private val sessionManager: KugouSessionManager? = null,
    private val protectedTrackIds: () -> Set<String> = { emptySet() },
    private val maxBindings: Int = MAX_TRACK_BINDINGS,
    private val fallbackTrackLookup: (String) -> Track? = { null },
) : KugouContentGateway, KugouPlaybackGateway {
    init {
        require(homeShelfTimeoutMs in 1..8_000L)
        require(maxBindings > 0)
    }
    private val bindings = LinkedHashMap<String, Track>(256, 0.75f, true)

    private suspend fun <T> withSessionRecovery(block: suspend (KugouCredentials) -> T): T {
        val initial = credentialProvider() ?: throw DirectLoginRequiredException()
        return try {
            block(initial)
        } catch (failure: KugouNetworkException) {
            val sessions = sessionManager
            if (failure.kind != KugouNetworkErrorKind.SESSION_EXPIRED || sessions == null) throw failure
            val refreshed = sessions.recover(initial)
            try {
                block(refreshed)
            } catch (retry: KugouNetworkException) {
                if (retry.kind == KugouNetworkErrorKind.SESSION_EXPIRED) sessions.expireIfCurrent(refreshed)
                throw retry
            }
        }
    }

    override suspend fun home(): KugouHomeFeed = coroutineScope {
        // Public browse endpoints accept the existing identity even without dfid.
        // Registration failure must not suppress real content available upstream.
        // Run independent shelves together, leaving 2s of the Bridge's 10s
        // budget for dispatch/serialization. A slow shelf cannot discard peers.
        suspend fun shelf(load: suspend () -> List<Track>): Result<List<Track>> = try {
            Result.success(withTimeoutOrNull(homeShelfTimeoutMs) { load() }
                ?: throw KugouNetworkException(KugouNetworkErrorKind.TIMEOUT))
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Result.failure(error)
        }
        val newSongsTask = async { shelf { newReleases() } }
        val dailyTask = async {
            shelf {
                if (credentialProvider() != null) {
                    withSessionRecovery { credentials ->
                        val response = executor.execute(
                            KugouRequest(
                                method = "POST",
                                baseUrl = GATEWAY,
                                path = "/everyday_song_recommend",
                                query = mapOf(
                                    "platform" to "ios",
                                    "userid" to credentials.userId,
                                    "token" to credentials.token,
                                ),
                                headers = mapOf("x-router" to "everydayrec.service.kugou.com"),
                                // Must match Echo: no JSON body, including in the signature.
                                body = null,
                                includeCredentials = true,
                            ),
                        )
                        remember(KugouTrackMapper.extractTracks(response.body))
                    }
                } else {
                    val response = executor.execute(
                        KugouRequest(
                            method = "POST",
                            baseUrl = GATEWAY,
                            path = "/everyday_song_recommend",
                            query = mapOf("platform" to "ios"),
                            headers = mapOf("x-router" to "everydayrec.service.kugou.com"),
                            // Must match Echo: no JSON body, including in the signature.
                            body = null,
                            includeCredentials = false,
                        ),
                    )
                    remember(KugouTrackMapper.extractTracks(response.body))
                }
            }
        }
        val historyTask = async {
            if (credentialProvider() == null) Result.success(emptyList()) else shelf { library() }
        }
        val results = listOf(newSongsTask.await(), dailyTask.await(), historyTask.await())
        val (newSongs, daily, history) = results.map { it.getOrDefault(emptyList()) }
        if (newSongs.isEmpty() && daily.isEmpty() && history.isEmpty()) {
            results.firstNotNullOfOrNull { it.exceptionOrNull() }?.let { throw it }
        }
        KugouHomeFeed(
            hero = (daily + newSongs + history).firstOrNull(),
            newSongs = newSongs,
            daily = daily,
            history = history,
        )
    }

    override suspend fun newReleases(): List<Track> {
        // No mandatory registration for this public endpoint; upstream still
        // enforces its own access rules, and playback authorization is unchanged.
        val userId = credentialProvider()?.userId?.toLongOrNull() ?: 0L
        val response = executor.execute(
            KugouRequest(
                method = "POST",
                baseUrl = GATEWAY,
                path = "/musicadservice/container/v1/newsong_publish",
                body = JSONObject()
                    .put("rank_id", 21608)
                    .put("userid", userId)
                    .put("page", 1)
                    .put("pagesize", 30)
                    .put("tags", JSONArray()),
                includeCredentials = userId > 0,
            ),
        )
        return remember(KugouTrackMapper.extractTracks(response.body))
    }

    override suspend fun library(): List<Track> = withSessionRecovery { credentials ->
        ensureDeviceRegistered?.invoke()
        val response = executor.execute(
            KugouRequest(
                method = "POST",
                baseUrl = GATEWAY,
                path = "/playhistory/v1/get_songs",
                query = mapOf(
                    "userid" to credentials.userId,
                    "token" to credentials.token,
                ),
                body = JSONObject()
                    .put("token", credentials.token)
                    .put("userid", credentials.userId.toLongOrNull() ?: 0L)
                    .put("source_classify", "app")
                    .put("to_subdivide_sr", 1),
                includeCredentials = true,
            ),
        )
        remember(KugouTrackMapper.extractTracks(response.body))
    }

    override suspend fun search(query: String): List<Track> {
        ensureDeviceRegistered?.invoke()
        val response = executor.execute(
            KugouRequest(
                method = "GET",
                baseUrl = GATEWAY,
                path = "/v3/search/song",
                query = linkedMapOf(
                    "albumhide" to 0,
                    "iscorrection" to 1,
                    "keyword" to query,
                    "nocollect" to 0,
                    "page" to 1,
                    "pagesize" to 30,
                    "platform" to "AndroidFilter",
                ),
                headers = mapOf("x-router" to "complexsearch.kugou.com"),
                includeCredentials = credentialProvider() != null,
            ),
        )
        return remember(KugouTrackMapper.extractTracks(response.body))
    }

    override suspend fun lyrics(trackId: String): List<TimedLyricLine> {
        val resolvedTrack = resolveTrackForLyrics(trackId) ?: return emptyList()
        val source = resolvedTrack.source as? com.kutv.music.core.model.PlaybackSource.Kugou
            ?: return emptyList()
        val hashCandidates = if (source.hash.isNotBlank()) {
            searchLyricCandidates(hash = source.hash.trim(), keyword = "", durationMs = 0L)
        } else {
            emptyList()
        }
        val candidates = if (hashCandidates.isNotEmpty()) {
            hashCandidates
        } else {
            searchCandidatesByMetadata(resolvedTrack.title, resolvedTrack.artists, resolvedTrack.durationMs)
        }
        if (candidates.isEmpty()) return emptyList()

        val preferredLyricId = source.lyricId?.trim()?.takeIf { it.isNotBlank() && it != "0" }
        return fetchBestLyricsFromCandidates(candidates, preferredLyricId)
    }

    suspend fun searchLyricsByMetadata(
        title: String,
        artists: List<String>,
        durationMs: Long,
    ): List<TimedLyricLine> {
        val candidates = searchCandidatesByMetadata(title, artists, durationMs)
        if (candidates.isEmpty()) return emptyList()
        return fetchBestLyricsFromCandidates(candidates, preferredLyricId = null)
    }

    private suspend fun searchCandidatesByMetadata(
        rawTitle: String,
        rawArtists: List<String>,
        durationMs: Long,
    ): List<JSONObject> {
        val title = rawTitle.trim().takeIf { it.isNotBlank() && it != "未命名歌曲" }.orEmpty()
        val artist = rawArtists.firstOrNull { it.isNotBlank() && it != "未知歌手" }?.trim().orEmpty()
        val keyword = listOf(artist, title).filter(String::isNotBlank).joinToString(" - ")
        if (keyword.isBlank()) return emptyList()
        return searchLyricCandidates(hash = "", keyword = keyword, durationMs = durationMs)
    }

    private suspend fun fetchBestLyricsFromCandidates(
        candidates: List<JSONObject>,
        preferredLyricId: String?,
    ): List<TimedLyricLine> {
        val ordered = if (preferredLyricId == null) {
            candidates
        } else {
            candidates.sortedBy { item -> if (item.optString("id") == preferredLyricId) 0 else 1 }
        }
        var lastDownloadFailure: Exception? = null
        val tried = mutableSetOf<Pair<String, String>>()
        for (candidate in ordered) {
            val id = candidate.optString("id").trim()
            val accessKey = candidate.optString("accesskey").trim()
            if (id.isBlank() || accessKey.isBlank() || !tried.add(id to accessKey)) continue
            if (tried.size > MAX_LYRIC_CANDIDATE_ATTEMPTS) break
            val parsed = try {
                downloadAndParseLyrics(id, accessKey)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                lastDownloadFailure = failure
                emptyList()
            }
            if (parsed.isNotEmpty()) return parsed
        }
        lastDownloadFailure?.let { throw it }
        return emptyList()
    }

    private fun resolveTrackForLyrics(trackId: String): Track? {
        val bound = track(trackId)
        val boundHash = (bound?.source as? com.kutv.music.core.model.PlaybackSource.Kugou)?.hash
        if (bound != null && !boundHash.isNullOrBlank()) return bound
        val fallback = fallbackTrackLookup(trackId)
        val fallbackHash = (fallback?.source as? com.kutv.music.core.model.PlaybackSource.Kugou)?.hash
        return when {
            fallback != null && !fallbackHash.isNullOrBlank() -> fallback
            bound != null -> bound
            else -> fallback
        }
    }

    private suspend fun searchLyricCandidates(
        hash: String,
        keyword: String,
        durationMs: Long,
    ): List<JSONObject> {
        val search = executor.execute(
            KugouRequest.get(
                baseUrl = "https://lyrics.kugou.com",
                path = "/v1/search",
                query = linkedMapOf(
                    "album_audio_id" to 0,
                    // Real concept-app sessions return an empty body for the
                    // standard client pair; keep the lite identity used by QR.
                    "appid" to KugouSigner.APP_ID,
                    "clientver" to KugouSigner.CLIENT_VERSION,
                    "duration" to durationMs.coerceAtLeast(0L),
                    "hash" to hash,
                    "keyword" to keyword,
                    "lrctxt" to 1,
                    "man" to "no",
                ),
                // KuGouMusicApi's `notSign` spelling is not consumed by its
                // transport, so the working EchoMusic request is Android-signed.
                signMode = KugouSignMode.ANDROID,
                clearDefaultParams = true,
            ),
        )
        val searchData = search.body.optJSONObject("data") ?: search.body
        val candidates = searchData.optJSONArray("candidates")
            ?: searchData.optJSONArray("info")
            ?: return emptyList()
        return buildList {
            repeat(candidates.length()) { index ->
                candidates.optJSONObject(index)?.takeIf { item ->
                    item.optString("id").isNotBlank() && item.optString("accesskey").isNotBlank()
                }?.let(::add)
            }
        }
    }

    private suspend fun downloadAndParseLyrics(id: String, accessKey: String): List<TimedLyricLine> {
        val download = executor.execute(
            KugouRequest.get(
                baseUrl = "https://lyrics.kugou.com",
                path = "/download",
                query = linkedMapOf(
                    "ver" to 1,
                    "client" to "android",
                    "id" to id,
                    "accesskey" to accessKey,
                    "fmt" to "lrc",
                    "charset" to "utf8",
                ),
            ),
        )
        val data = download.body.optJSONObject("data") ?: download.body
        val content = data.optString("content")
        if (content.isBlank()) return emptyList()
        val krc = data.optInt("contenttype", 1) == 0
        // The playback facade resumes on Main after the HTTP callback.
        return withContext(Dispatchers.Default) {
            val text = if (krc) {
                KugouLyrics.decodeKrcBase64(content)
            } else {
                runCatching { Base64.getMimeDecoder().decode(content).toString(Charsets.UTF_8) }.getOrDefault("")
            }
            KugouLyrics.parseTimed(text)
        }
    }

    override suspend fun getPrivilege(hash: String): KugouPrivilege = withSessionRecovery { credentials ->
        ensureDeviceRegistered?.invoke()
        val response = executor.execute(
            KugouRequest(
                method = "POST",
                baseUrl = GATEWAY,
                path = "/v2/get_res_privilege/lite",
                query = mapOf(
                    "userid" to credentials.userId,
                    "token" to credentials.token,
                ),
                headers = mapOf("x-router" to "media.store.kugou.com", "content-type" to "application/json"),
                body = JSONObject()
                    .put("appid", KugouSigner.APP_ID)
                    .put("area_code", 1)
                    .put("behavior", "play")
                    .put("clientver", KugouSigner.CLIENT_VERSION)
                    .put("need_hash_offset", 1)
                    .put("relate", 1)
                    .put("support_verify", 1)
                    .put("resource", JSONArray().put(JSONObject().put("type", "audio").put("page_id", 0).put("hash", hash).put("album_id", 0)))
                    .put("qualities", JSONArray(listOf("128", "320", "flac", "high", "super", "multitrack")))
                    .put("userid", credentials.userId.toLongOrNull() ?: 0L)
                    .put("token", credentials.token),
                includeCredentials = true,
            ),
        )
        val data = response.body.optJSONObject("data")
        val arrays = listOfNotNull(data?.optJSONArray("privilege"), data?.optJSONArray("resource"), response.body.optJSONArray("data"))
        val item = arrays.asSequence().flatMap { array ->
            (0 until array.length()).asSequence().mapNotNull(array::optJSONObject)
        }.firstOrNull { it.optString("hash").ifBlank { it.optString("file_hash") }.equals(hash, true) }
            ?: return@withSessionRecovery KugouPrivilege(false, false, emptyList())
        val playable = when (val value = item.opt("playable") ?: item.opt("status") ?: item.opt("is_free")) {
            is Boolean -> value
            is Number -> value.toInt() != 0
            else -> false
        }
        val directQualities = (item.optJSONArray("qualities") ?: item.optJSONArray("quality"))?.let { array ->
            buildList {
                repeat(array.length()) { index ->
                    array.optString(index).let(::normalizePlaybackQuality).takeIf { it in PLAYBACK_QUALITIES }?.let(::add)
                }
            }
        }.orEmpty()
        val qualityHashes = linkedMapOf<String, String>()
        val relateGoods = item.optJSONArray("relate_goods") ?: item.optJSONArray("relateGoods")
        if (relateGoods != null) {
            repeat(relateGoods.length()) { index ->
                val good = relateGoods.optJSONObject(index) ?: return@repeat
                val quality = normalizePlaybackQuality(good.optString("quality"))
                val relatedHash = good.optString("hash")
                if (quality in PLAYBACK_QUALITIES && relatedHash.isNotBlank()) {
                    qualityHashes[quality] = relatedHash
                }
            }
        }
        val qualities = qualityHashes.keys.toList().ifEmpty { directQualities }
        KugouPrivilege(
            playable = playable,
            trial = item.optBoolean("trial") || item.optInt("trial_flag", 0) == 1,
            qualities = qualities,
            qualityHashes = qualityHashes,
        )
    }

    override suspend fun getSongUrl(hash: String, quality: String): KugouStream =
        getSongUrl(hash, quality, null)

    override suspend fun getSongUrl(hash: String, quality: String, albumId: String?): KugouStream = withSessionRecovery { credentials ->
        ensureDeviceRegistered?.invoke()
        val device = deviceProvider?.invoke() ?: throw KugouNetworkException(KugouNetworkErrorKind.DATA)
        val mid = KugouCrypto.deriveMid(device.mid)
        // KuGou signs the exact hash value sent to /v5/url.  The upstream
        // client normalizes it to lowercase before both operations; signing
        // an uppercase catalog hash produces a valid-looking but rejected key.
        val normalizedHash = hash.lowercase()
        val key = KugouSigner.signKey(normalizedHash, mid, credentials.userId)
        val response = executor.execute(
            KugouRequest(
                method = "GET",
                baseUrl = GATEWAY,
                path = "/v5/url",
                query = linkedMapOf(
                    "userid" to credentials.userId,
                    "token" to credentials.token,
                    "album_id" to (albumId?.toLongOrNull() ?: 0L),
                    "area_code" to 1,
                    "hash" to normalizedHash,
                    "ssa_flag" to "is_fromtrack",
                    "version" to 11430,
                    "page_id" to 967177915,
                    "quality" to if (quality == "hires") "high" else quality,
                    "album_audio_id" to 0,
                    "behavior" to "play",
                    "pid" to 411,
                    "cmd" to 26,
                    "pidversion" to 3001,
                    "IsFreePart" to 0,
                    "ppage_id" to "356753938,823673182,967485191",
                    "cdnBackup" to 1,
                    "module" to "",
                    "clientver" to 11430,
                    "key" to key,
                ),
                headers = mapOf("x-router" to "trackercdn.kugou.com"),
                // EchoMusic's current KuGouMusicApi path still signs /v5/url:
                // song_url.js uses `notSign`, while the transport only honors
                // `notSignature`. Real upstream requests without this Android
                // signature are rejected with errcode 20006.
                signMode = KugouSignMode.ANDROID,
                includeCredentials = true,
            ),
        )
        val url = KugouDomainPolicy.normalizeMediaUrl(extractStreamUrl(response.body))
            ?: throw KugouNetworkException(KugouNetworkErrorKind.DATA)
        KugouStream(
            url = url,
            mimeType = if (quality == "flac" || quality == "hires") "audio/flac" else "audio/mpeg",
            quality = quality,
        )
    }

    override suspend fun getCloudSongUrl(
        hash: String,
        albumAudioId: String?,
        name: String?,
    ): KugouStream = withSessionRecovery { credentials ->
        ensureDeviceRegistered?.invoke()
        val normalizedHash = hash.lowercase()
        val key = KugouSigner.signCloudKey(normalizedHash, CLOUD_PID)
        val response = executor.execute(
            KugouRequest(
                method = "GET",
                baseUrl = GATEWAY,
                path = "/bsstrackercdngz/v2/query_musicclound_url",
                query = linkedMapOf(
                    "userid" to credentials.userId,
                    "token" to credentials.token,
                    "hash" to normalizedHash,
                    "ssa_flag" to "is_fromtrack",
                    "version" to "20102",
                    "ssl" to 0,
                    "album_audio_id" to (albumAudioId?.toLongOrNull() ?: 0L),
                    "pid" to CLOUD_PID,
                    "audio_id" to 0,
                    "kv_id" to 2,
                    "key" to key,
                    "bucket" to "musicclound",
                    "name" to name.orEmpty(),
                    "with_res_tag" to 0,
                ),
                signMode = KugouSignMode.ANDROID,
                includeCredentials = true,
            ),
        )
        val url = KugouDomainPolicy.normalizeMediaUrl(extractStreamUrl(response.body))
            ?: throw KugouNetworkException(KugouNetworkErrorKind.DATA)
        val isFlac = url.substringBefore('?').endsWith(".flac", ignoreCase = true) ||
            name.orEmpty().endsWith(".flac", ignoreCase = true)
        KugouStream(
            url = url,
            mimeType = if (isFlac) "audio/flac" else "audio/mpeg",
            quality = "cloud",
        )
    }

    fun track(trackId: String): Track? = synchronized(bindings) { bindings[trackId] }

    fun rememberTracks(tracks: List<Track>): List<Track> = remember(tracks)

    fun clearBindings() = synchronized(bindings) { bindings.clear() }

    private fun remember(tracks: List<Track>): List<Track> = tracks.also { items ->
        val protectedIds = if (items.isNotEmpty()) protectedTrackIds() else emptySet()
        synchronized(bindings) {
            items.forEach { incoming ->
                val existing = bindings[incoming.id]
                bindings[incoming.id] = if (existing == null) incoming else {
                    val incSource = incoming.source
                    val oldSource = existing.source
                    val mergedSource = if (
                        incSource is com.kutv.music.core.model.PlaybackSource.Kugou &&
                        oldSource is com.kutv.music.core.model.PlaybackSource.Kugou
                    ) {
                        incSource.copy(
                            hash = incSource.hash.ifBlank { oldSource.hash },
                            albumId = incSource.albumId?.takeIf(String::isNotBlank) ?: oldSource.albumId,
                            lyricId = incSource.lyricId?.takeIf { it.isNotBlank() && it != "0" } ?: oldSource.lyricId,
                            isCloud = incSource.isCloud || oldSource.isCloud,
                            cloudName = incSource.cloudName ?: oldSource.cloudName,
                        )
                    } else {
                        incSource
                    }
                    val mergedQualities = if (incoming.qualities.size >= existing.qualities.size) {
                        incoming.qualities
                    } else {
                        existing.qualities
                    }
                    incoming.copy(
                        album = incoming.album.ifBlank { existing.album },
                        artworkUri = incoming.artworkUri.ifBlank { existing.artworkUri },
                        durationMs = if (incoming.durationMs > 0L) incoming.durationMs else existing.durationMs,
                        qualities = mergedQualities,
                        source = mergedSource,
                        mvId = incoming.mvId ?: existing.mvId,
                        artistIds = (existing.artistIds + incoming.artistIds).filterKeys { it in incoming.artists },
                    )
                }
            }
            if (bindings.size > maxBindings) {
                val iterator = bindings.entries.iterator()
                while (iterator.hasNext() && bindings.size > maxBindings) {
                    val entry = iterator.next()
                    if (entry.key !in protectedIds) {
                        iterator.remove()
                    }
                }
            }
        }
    }

    private fun extractStreamUrl(body: JSONObject): String {
        extractUrlValue(body.opt("data")).takeIf(String::isNotBlank)?.let { return it }
        return extractUrlValue(body)
    }

    private fun extractUrlValue(value: Any?): String = when (value) {
        // Validate before choosing a candidate. A malformed/untrusted primary
        // must not prevent trying a permitted URL later in the same array or
        // backup field. Never search unrelated response metadata for audio.
        is String -> KugouDomainPolicy.normalizeMediaUrl(value.trim()).orEmpty()
        is JSONObject -> {
            sequenceOf("url", "play_url", "backupUrl", "backup_url")
                .map { key -> extractUrlValue(value.opt(key)) }
                .firstOrNull(String::isNotBlank)
                .orEmpty()
        }
        is JSONArray -> {
            (0 until value.length()).asSequence()
                .map { index -> extractUrlValue(value.opt(index)) }
                .firstOrNull(String::isNotBlank)
                .orEmpty()
        }
        else -> ""
    }

    private companion object {
        const val MAX_TRACK_BINDINGS = 3000
        const val MAX_LYRIC_CANDIDATE_ATTEMPTS = 3
        const val GATEWAY = "https://gateway.kugou.com"
        const val CLOUD_PID = 20026
        // Echo's upstream high means Hi-Res; the frozen TV contract uses hires.
        fun normalizePlaybackQuality(value: String) = if (value == "high") "hires" else value
        val PLAYBACK_QUALITIES = setOf("128", "320", "flac", "hires", "super")
    }
}
