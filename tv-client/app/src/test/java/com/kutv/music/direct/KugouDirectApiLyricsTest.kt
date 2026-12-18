package com.kutv.music.direct

import java.util.Base64
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KugouDirectApiLyricsTest {
    @Test
    fun `lyrics uses signed concept search and top level candidates`() = runBlocking {
        val requests = mutableListOf<KugouRequest>()
        val lrc = "[00:01.00]First line\n[00:03.00]Second line"
        val api = KugouDirectApi(
            executor = KugouRequestExecutor { request ->
                requests += request
                val body = when (request.path) {
                    "/v3/search/song" -> JSONObject(
                        """{"data":{"songs":[{"album_audio_id":"audio-1","hash":"ABCDEF","songname":"Song"}]}}""",
                    )
                    "/v1/search" -> JSONObject(
                        """{"status":1,"candidates":[{"id":"lyric-1","accesskey":"access-1"}]}""",
                    )
                    "/download" -> JSONObject()
                        .put("status", 1)
                        .put("contenttype", 1)
                        .put("content", Base64.getEncoder().encodeToString(lrc.toByteArray()))
                    else -> error("Unexpected path ${request.path}")
                }
                KugouResponse(200, body)
            },
            credentialProvider = { KugouCredentials(userId = "42", token = "token") },
        )

        val track = api.search("Song").single()
        val lines = api.lyrics(track.id)

        assertEquals(listOf("First line", "Second line"), lines.map { it.text })
        val searchRequest = requests.single { it.path == "/v1/search" }
        assertEquals(KugouSigner.APP_ID, searchRequest.query["appid"])
        assertEquals(KugouSigner.CLIENT_VERSION, searchRequest.query["clientver"])
        assertEquals(KugouSignMode.ANDROID, searchRequest.signMode)
        assertTrue(searchRequest.clearDefaultParams)
    }

    @Test
    fun `lyrics falls back to valid candidate when lyricId is zero or mismatched and tries next candidate`() = runBlocking {
        val lrc = "[00:01.00]Recovered line"
        val downloadedIds = mutableListOf<String>()
        val api = KugouDirectApi(
            executor = KugouRequestExecutor { request ->
                val body = when (request.path) {
                    "/v1/search" -> JSONObject(
                        """{"status":1,"candidates":[{"id":"empty-1","accesskey":"k1"},{"id":"good-2","accesskey":"k2"}]}""",
                    )
                    "/download" -> {
                        val id = request.query["id"].toString()
                        downloadedIds += id
                        if (id == "good-2") {
                            JSONObject()
                                .put("status", 1)
                                .put("contenttype", 1)
                                .put("content", Base64.getMimeEncoder(12, "\n".toByteArray()).encodeToString(lrc.toByteArray()))
                        } else {
                            JSONObject().put("status", 1).put("contenttype", 1).put("content", "")
                        }
                    }
                    else -> error("Unexpected path ${request.path}")
                }
                KugouResponse(200, body)
            },
            credentialProvider = { KugouCredentials(userId = "42", token = "token") },
        )
        val track = com.kutv.music.core.model.Track(
            id = "t-stale-id",
            title = "Song",
            artists = listOf("Artist"),
            album = "",
            artworkUri = "",
            durationMs = 180_000L,
            qualities = listOf("128"),
            source = com.kutv.music.core.model.PlaybackSource.Kugou("t-stale-id", "HASH1", lyricId = "0"),
        )
        api.rememberTracks(listOf(track))

        val lines = api.lyrics(track.id)

        assertEquals(listOf("Recovered line"), lines.map { it.text })
        assertEquals(listOf("empty-1", "good-2"), downloadedIds)
    }

    @Test
    fun `lyrics falls back to keyword search when hash search returns empty`() = runBlocking {
        val requests = mutableListOf<KugouRequest>()
        val lrc = "[00:02.00]Keyword match"
        val api = KugouDirectApi(
            executor = KugouRequestExecutor { request ->
                requests += request
                val body = when (request.path) {
                    "/v1/search" -> {
                        if (request.query["hash"].toString().isNotBlank()) {
                            JSONObject("""{"status":1,"candidates":[]}""")
                        } else {
                            JSONObject("""{"status":1,"candidates":[{"id":"kw-1","accesskey":"k1"}]}""")
                        }
                    }
                    "/download" -> JSONObject()
                        .put("status", 1)
                        .put("contenttype", 1)
                        .put("content", Base64.getEncoder().encodeToString(lrc.toByteArray()))
                    else -> error("Unexpected path ${request.path}")
                }
                KugouResponse(200, body)
            },
            credentialProvider = { KugouCredentials(userId = "42", token = "token") },
        )
        val queueTrack = com.kutv.music.core.model.Track(
            id = "t-evicted",
            title = "夜曲",
            artists = listOf("周杰伦"),
            album = "十一月的萧邦",
            artworkUri = "",
            durationMs = 226_000L,
            qualities = listOf("320"),
            source = com.kutv.music.core.model.PlaybackSource.Kugou("t-evicted", "HIRES_HASH"),
        )
        // Not registered in bindings; supplied via fallbackTrackLookup like PlaybackQueueRuntime.
        val apiWithFallback = KugouDirectApi(
            executor = KugouRequestExecutor { request ->
                requests += request
                val body = when (request.path) {
                    "/v1/search" -> {
                        if (request.query["hash"].toString().isNotBlank()) {
                            JSONObject("""{"status":1,"candidates":[]}""")
                        } else {
                            JSONObject("""{"status":1,"candidates":[{"id":"kw-1","accesskey":"k1"}]}""")
                        }
                    }
                    "/download" -> JSONObject()
                        .put("status", 1)
                        .put("contenttype", 1)
                        .put("content", Base64.getEncoder().encodeToString(lrc.toByteArray()))
                    else -> error("Unexpected path ${request.path}")
                }
                KugouResponse(200, body)
            },
            credentialProvider = { KugouCredentials(userId = "42", token = "token") },
            fallbackTrackLookup = { id -> if (id == queueTrack.id) queueTrack else null },
        )

        assertTrue(api.lyrics(queueTrack.id).isEmpty())
        val lines = apiWithFallback.lyrics(queueTrack.id)

        assertEquals(listOf("Keyword match"), lines.map { it.text })
        val keywordSearch = requests.last { it.path == "/v1/search" }
        assertEquals("周杰伦 - 夜曲", keywordSearch.query["keyword"])
        assertEquals(226_000L, keywordSearch.query["duration"])
    }

    @Test
    fun `rememberTracks preserves valid hash and richer qualities when projection track arrives`() {
        val api = KugouDirectApi(
            executor = KugouRequestExecutor { error("should not execute") },
            credentialProvider = { null },
        )
        val full = com.kutv.music.core.model.Track(
            id = "t1",
            title = "Song",
            artists = listOf("Artist"),
            album = "Album",
            artworkUri = "https://img.example/a.jpg",
            durationMs = 180_000L,
            qualities = listOf("128", "320", "flac"),
            source = com.kutv.music.core.model.PlaybackSource.Kugou("t1", "REAL_HASH", albumId = "123", lyricId = "456"),
        )
        val blankProjection = full.copy(
            qualities = listOf("128"),
            source = com.kutv.music.core.model.PlaybackSource.Kugou("t1", "", albumId = null, lyricId = "0"),
        )
        api.rememberTracks(listOf(full))
        api.rememberTracks(listOf(blankProjection))

        val stored = api.track("t1")!!
        val storedSource = stored.source as com.kutv.music.core.model.PlaybackSource.Kugou
        assertEquals("REAL_HASH", storedSource.hash)
        assertEquals("123", storedSource.albumId)
        assertEquals("456", storedSource.lyricId)
        assertEquals(listOf("128", "320", "flac"), stored.qualities)
    }

    @Test
    fun `lyrics propagates network exception so facade can retry and expose failure`() = runBlocking {
        val api = KugouDirectApi(
            executor = KugouRequestExecutor {
                throw KugouNetworkException(KugouNetworkErrorKind.TIMEOUT)
            },
            credentialProvider = { KugouCredentials(userId = "42", token = "token") },
        )
        val track = com.kutv.music.core.model.Track(
            id = "t-timeout",
            title = "Song",
            artists = listOf("Artist"),
            album = "",
            artworkUri = "",
            durationMs = 180_000L,
            qualities = listOf("128"),
            source = com.kutv.music.core.model.PlaybackSource.Kugou("t-timeout", "HASH_TIMEOUT"),
        )
        api.rememberTracks(listOf(track))

        var failed = false
        try {
            api.lyrics(track.id)
        } catch (e: KugouNetworkException) {
            failed = e.kind == KugouNetworkErrorKind.TIMEOUT
        }
        assertTrue(failed)
    }

    @Test
    fun `mapper ignores zero lyric_id sentinel`() {
        val track = KugouTrackMapper.map(
            JSONObject("""{"album_audio_id":"a1","hash":"ABCDEF","songname":"Song","lyric_id":0}"""),
        )!!
        val source = track.source as com.kutv.music.core.model.PlaybackSource.Kugou
        assertEquals(null, source.lyricId)
    }
}
