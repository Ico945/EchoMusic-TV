package com.kutv.music.webdav

import androidx.media3.datasource.DataSpec
import android.net.Uri
import com.kutv.music.application.playback.CompositeLyricsRepository
import com.kutv.music.application.playback.LyricsRepository
import com.kutv.music.core.model.PlaybackSource
import com.kutv.music.core.model.TimedLyricLine
import com.kutv.music.core.model.Track
import com.kutv.music.direct.KugouCredentials
import com.kutv.music.direct.KugouDeviceIdentity
import com.kutv.music.direct.KugouDirectApi
import com.kutv.music.direct.KugouPlaybackGateway
import com.kutv.music.direct.KugouPrivilege
import com.kutv.music.direct.KugouRequest
import com.kutv.music.direct.KugouRequestExecutor
import com.kutv.music.direct.KugouResponse
import com.kutv.music.direct.KugouSignMode
import com.kutv.music.direct.KugouSigner
import com.kutv.music.direct.KugouStream
import com.kutv.music.player.KugouDirectPlaybackResolver
import com.kutv.music.player.PlaybackResolutionException
import com.kutv.music.player.PlaybackResumeCodec
import com.kutv.music.player.PlaybackResumeState
import com.kutv.music.player.QueueTrack
import com.kutv.music.player.isAllowedResolvedPlaybackUri
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets

class CloudAndWebDavTests {

    @Test
    fun `kugou cloud signer matches upstream formula`() {
        val hash = "0123456789abcdef0123456789abcdef"
        val expected = KugouSigner.md5("musicclound${hash}20026${KugouSigner.SIGN_CLOUD_KEY}")
        assertEquals(expected, KugouSigner.signCloudKey(hash, 20026))
    }

    @Test
    fun `kugou direct api requests cloud url with android sign mode`() = runBlocking {
        var captured: KugouRequest? = null
        val api = KugouDirectApi(
            executor = KugouRequestExecutor { req ->
                captured = req
                KugouResponse(
                    200,
                    JSONObject("""{"status":1,"data":{"url":"https://fs.kugou.com/cloud/demo.flac"}}"""),
                )
            },
            credentialProvider = { KugouCredentials("42", "tok") },
            deviceProvider = {
                KugouDeviceIdentity("a".repeat(32), "b".repeat(32), "u", "d")
            },
        )
        val stream = api.getCloudSongUrl("ABCDEF0123456789ABCDEF0123456789", "901", "歌手 - 歌曲.flac")
        assertEquals("cloud", stream.quality)
        assertEquals("audio/flac", stream.mimeType)
        assertEquals("https://fs.kugou.com/cloud/demo.flac", stream.url)
        val req = requireNotNull(captured)
        assertEquals("/bsstrackercdngz/v2/query_musicclound_url", req.path)
        assertEquals(KugouSignMode.ANDROID, req.signMode)
        assertEquals("musicclound", req.query["bucket"])
        assertEquals(20026, req.query["pid"])
        assertEquals(901L, req.query["album_audio_id"])
        assertEquals("abcdef0123456789abcdef0123456789", req.query["hash"])
    }

    @Test
    fun `resolver prefers cloud url and falls back to standard url on failure`() = runBlocking {
        val cloudTrack = QueueTrack(
            id = "cloud:901",
            title = "云盘歌",
            artists = listOf("歌手"),
            artworkUrl = "",
            source = PlaybackSource.Kugou("901", "hash123", isCloud = true, cloudName = "云盘歌.mp3"),
        )
        val cloudOkResolver = KugouDirectPlaybackResolver(
            api = object : KugouPlaybackGateway {
                override suspend fun getPrivilege(hash: String) = error("should not call privilege")
                override suspend fun getSongUrl(hash: String, quality: String) = error("should not call song url")
                override suspend fun getCloudSongUrl(hash: String, albumAudioId: String?, name: String?) =
                    KugouStream("https://fs.kugou.com/cloud/song.mp3", "audio/mpeg", "cloud")
            },
        )
        val resolvedCloud = cloudOkResolver.resolve(cloudTrack)
        assertEquals("cloud", resolvedCloud.quality)
        assertEquals("https://fs.kugou.com/cloud/song.mp3", resolvedCloud.streamUrl)

        val fallbackResolver = KugouDirectPlaybackResolver(
            api = object : KugouPlaybackGateway {
                override suspend fun getPrivilege(hash: String) = KugouPrivilege(true, false, listOf("128"))
                override suspend fun getSongUrl(hash: String, quality: String) =
                    KugouStream("https://fs.kugou.com/std/song.mp3", "audio/mpeg", "128")
                override suspend fun getCloudSongUrl(hash: String, albumAudioId: String?, name: String?) =
                    throw RuntimeException("cloud missing")
            },
        )
        val resolvedFallback = fallbackResolver.resolve(cloudTrack)
        assertEquals("128", resolvedFallback.quality)
        assertEquals("https://fs.kugou.com/std/song.mp3", resolvedFallback.streamUrl)
    }

    @Test
    fun `resolver handles webdav account and rejects deleted account`() = runBlocking {
        val store = MemoryWebDavAccountStore(
            listOf(
                WebDavAccount(
                    id = "nas1",
                    name = "家庭 NAS",
                    baseUrl = "http://192.168.1.50:5244/dav",
                    username = "u",
                    password = "p",
                    rootPath = "/Music",
                ),
            ),
        )
        val resolver = KugouDirectPlaybackResolver(
            api = object : KugouPlaybackGateway {
                override suspend fun getPrivilege(hash: String) = error("unused")
                override suspend fun getSongUrl(hash: String, quality: String) = error("unused")
            },
            webDavAccountStore = store,
        )
        val track = QueueTrack(
            id = "webdav:nas1:abc",
            title = "稻香",
            artists = listOf("周杰伦"),
            artworkUrl = "",
            source = PlaybackSource.WebDav("nas1", "/Music/周杰伦 - 稻香.flac", "/Music/周杰伦 - 稻香.lrc", "FLAC"),
        )
        val resolved = resolver.resolve(track)
        assertEquals("FLAC", resolved.quality)
        assertTrue(resolved.streamUrl.startsWith("http://192.168.1.50:5244/dav/Music/"))
        assertTrue(isAllowedResolvedPlaybackUri(resolved))

        store.delete("nas1")
        var failed = false
        try {
            resolver.resolve(track)
        } catch (_: PlaybackResolutionException) {
            failed = true
        }
        assertTrue(failed)
    }

    @Test
    fun `webdav url policy permits https and lan http while blocking public http and userinfo`() {
        assertTrue(WebDavUrlPolicy.validateBaseUrl("https://dav.jianguoyun.com/dav").isSuccess)
        assertTrue(WebDavUrlPolicy.validateBaseUrl("http://192.168.1.10:5244/dav").isSuccess)
        assertTrue(WebDavUrlPolicy.validateBaseUrl("http://10.0.0.5/dav").isSuccess)
        assertTrue(WebDavUrlPolicy.validateBaseUrl("http://172.16.20.1:8080/dav").isSuccess)
        assertTrue(WebDavUrlPolicy.validateBaseUrl("http://127.0.0.1:8080/dav").isSuccess)
        assertTrue(WebDavUrlPolicy.validateBaseUrl("http://nas.local:5005").isSuccess)
        assertTrue(WebDavUrlPolicy.validateBaseUrl("http://openlist:5244/dav").isSuccess)

        assertTrue(WebDavUrlPolicy.validateBaseUrl("http://example.com/dav").isFailure)
        assertTrue(WebDavUrlPolicy.validateBaseUrl("https://user:pass@dav.jianguoyun.com/dav").isFailure)
        assertTrue(WebDavUrlPolicy.validateBaseUrl("ftp://192.168.1.10/music").isFailure)
        assertFalse(WebDavUrlPolicy.isAllowedStreamUrl("http://cdn.public.example.com/song.flac"))
        assertTrue(WebDavUrlPolicy.isAllowedStreamUrl("https://cdn.public.example.com/song.flac"))
    }

    @Test
    fun `webdav propfind parses folders audio sidecar lrc cover and blocks xxe`() = runBlocking {
        val server = MockWebServer()
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <D:multistatus xmlns:D="DAV:">
              <D:response>
                <D:href>/dav/Music/</D:href>
                <D:propstat><D:prop><D:resourcetype><D:collection/></D:resourcetype></D:prop></D:propstat>
              </D:response>
              <D:response>
                <D:href>/dav/Music/%E5%8D%8E%E8%AF%AD/</D:href>
                <D:propstat><D:prop><D:resourcetype><D:collection/></D:resourcetype></D:prop></D:propstat>
              </D:response>
              <D:response>
                <D:href>/dav/Music/%E5%91%A8%E6%9D%B0%E4%BC%A6%20-%20%E6%99%B4%E5%A4%A9.flac</D:href>
                <D:propstat><D:prop><D:getcontentlength>32000000</D:getcontentlength></D:prop></D:propstat>
              </D:response>
              <D:response>
                <D:href>/dav/Music/%E5%91%A8%E6%9D%B0%E4%BC%A6%20-%20%E6%99%B4%E5%A4%A9.lrc</D:href>
                <D:propstat><D:prop><D:getcontentlength>1024</D:getcontentlength></D:prop></D:propstat>
              </D:response>
              <D:response>
                <D:href>/dav/Music/cover.jpg</D:href>
                <D:propstat><D:prop><D:getcontentlength>12000</D:getcontentlength></D:prop></D:propstat>
              </D:response>
              <D:response>
                <D:href>/dav/Music/notes.txt</D:href>
                <D:propstat><D:prop><D:getcontentlength>100</D:getcontentlength></D:prop></D:propstat>
              </D:response>
            </D:multistatus>
        """.trimIndent()
        server.enqueue(MockResponse().setResponseCode(207).setBody(xml))
        server.start()
        try {
            val account = WebDavAccount("a1", "NAS", server.url("/dav").toString().trimEnd('/'), "user", "super-secret-pwd", "/Music")
            val client = WebDavClient(OkHttpClient())
            val listing = client.listDirectory(account, "/Music").getOrThrow()
            assertEquals(listOf("华语"), listing.folders.map { it.name })
            assertEquals(1, listing.audioFiles.size)
            assertEquals("/Music/周杰伦 - 晴天.flac", listing.audioFiles[0].remotePath)
            assertEquals("/Music/周杰伦 - 晴天.lrc", listing.audioFiles[0].lrcPath)
            assertEquals("/Music/cover.jpg", listing.folderCoverPath)

            val track = client.toTracks(account, listing).single()
            assertEquals("晴天", track.title)
            assertEquals(listOf("周杰伦"), track.artists)
            assertEquals(listOf("FLAC"), track.qualities)
            assertTrue(track.artworkUri.endsWith("/dav/Music/cover.jpg"))
            assertFalse(account.toString().contains("super-secret-pwd"))

            val req = server.takeRequest()
            assertEquals("PROPFIND", req.method)
            assertEquals("1", req.getHeader("Depth"))
            assertNotNull(req.getHeader("Authorization"))

            val xxe = """<!DOCTYPE foo [<!ENTITY xxe SYSTEM "file:///etc/passwd">]><D:multistatus xmlns:D="DAV:"><D:response><D:href>&xxe;</D:href></D:response></D:multistatus>"""
            server.enqueue(MockResponse().setResponseCode(207).setBody(xxe))
            assertTrue(client.listDirectory(account, "/Music").isFailure)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `webdav auth interceptor strips basic auth on cross origin redirect`() {
        val cdn = MockWebServer()
        cdn.enqueue(MockResponse().setResponseCode(200).setBody("audio-bytes"))
        cdn.start()

        val alist = MockWebServer()
        alist.enqueue(
            MockResponse()
                .setResponseCode(302)
                .addHeader("Location", cdn.url("/signed/song.flac").toString()),
        )
        alist.start()

        try {
            val account = WebDavAccount("alist", "AList", alist.url("/dav").toString().trimEnd('/'), "admin", "secret123")
            val client = OkHttpClient.Builder()
                .addNetworkInterceptor(WebDavOriginAuthInterceptor { listOf(account) })
                .build()

            client.newCall(Request.Builder().url(account.resolveUrl("/song.flac")).build()).execute().use { res ->
                assertEquals(200, res.code)
                assertEquals("audio-bytes", res.body?.string())
            }
            val alistReq = alist.takeRequest()
            assertNotNull(alistReq.getHeader("Authorization"))
            val cdnReq = cdn.takeRequest()
            assertNull("Authorization must NEVER leak to redirected CDN", cdnReq.getHeader("Authorization"))
        } finally {
            alist.shutdown()
            cdn.shutdown()
        }
    }

    @Test
    fun `webdav lyrics support gbk fallback and composite repository falls back to kugou`() = runBlocking {
        val server = MockWebServer()
        val lrcBytes = "[00:01.00]测试中文歌词\n".toByteArray(Charset.forName("GB18030"))
        server.enqueue(MockResponse().setResponseCode(200).setBody(okio.Buffer().write(lrcBytes)))
        server.start()
        try {
            val account = WebDavAccount("a1", "NAS", server.url("/dav").toString().trimEnd('/'))
            val client = WebDavClient(OkHttpClient())
            val lines = client.fetchLyrics(account, "/song.lrc")
            assertEquals(1, lines.size)
            assertEquals("测试中文歌词", lines[0].text)

            val store = MemoryWebDavAccountStore(listOf(account))
            val trackWithoutLrc = Track(
                id = "webdav:a1:1",
                title = "晴天",
                artists = listOf("周杰伦"),
                album = "叶惠美",
                artworkUri = "",
                durationMs = 269_000L,
                qualities = listOf("FLAC"),
                source = PlaybackSource.WebDav("a1", "/no-lrc.flac", lrcPath = null, format = "FLAC"),
            )
            val composite = CompositeLyricsRepository(
                fallback = LyricsRepository { error("should not delegate") },
                trackLookup = { trackWithoutLrc },
                webDavAccountStore = store,
                webDavClient = client,
                metadataLyricsSearch = { title, artists, _ ->
                    listOf(TimedLyricLine(0L, 1_000L, "${artists.first()} - $title"))
                },
            )
            assertEquals("周杰伦 - 晴天", composite.lyrics(trackWithoutLrc.id).single().text)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `playback resume codec roundtrips cloud and webdav sources without secrets`() {
        val state = PlaybackResumeState(
            queue = listOf(
                QueueTrack(
                    id = "cloud:901",
                    title = "云盘歌",
                    artists = listOf("歌手"),
                    artworkUrl = "",
                    source = PlaybackSource.Kugou("901", "HASH1", isCloud = true, cloudName = "云盘歌.mp3"),
                ),
                QueueTrack(
                    id = "webdav:nas1:abc",
                    title = "网盘歌",
                    artists = listOf("歌手乙"),
                    artworkUrl = "",
                    source = PlaybackSource.WebDav("nas1", "/Music/b.flac", "/Music/b.lrc", "FLAC"),
                ),
            ),
            currentIndex = 1,
            positionMs = 12_345L,
            repeatMode = 0,
            savedAtEpochMs = 1_700_000_000L,
        )
        val encoded = PlaybackResumeCodec.encode(state)
        assertFalse(encoded.contains("Authorization"))
        assertFalse(encoded.contains("password"))
        val decoded = requireNotNull(PlaybackResumeCodec.decode(encoded))
        assertEquals(state, decoded)
    }

    @Test
    fun `pairing server enforces token validates connection and saves account`() = runBlocking {
        val davServer = MockWebServer()
        davServer.enqueue(MockResponse().setResponseCode(207).setBody("<D:multistatus xmlns:D=\"DAV:\"/>"))
        davServer.start()

        val store = MemoryWebDavAccountStore()
        var savedAccount: WebDavAccount? = null
        val pairing = WebDavPairingServer(
            webDavClient = WebDavClient(OkHttpClient()),
            accountStore = store,
            onSaved = { savedAccount = it },
            hostOverride = "127.0.0.1",
        )
        val pairUrl = pairing.start().getOrThrow()
        val token = pairUrl.substringAfter("token=")
        val base = pairUrl.substringBefore("/pair")
        try {
            val badConn = URL("$base/pair?token=wrong").openConnection() as HttpURLConnection
            assertEquals(403, badConn.responseCode)

            val getConn = URL(pairUrl).openConnection() as HttpURLConnection
            assertEquals(200, getConn.responseCode)
            val html = getConn.inputStream.bufferedReader(StandardCharsets.UTF_8).readText()
            assertTrue(html.contains("添加自定义网盘"))

            val postConn = URL("$base/api/save?token=$token").openConnection() as HttpURLConnection
            postConn.requestMethod = "POST"
            postConn.doOutput = true
            postConn.setRequestProperty("Content-Type", "application/json")
            OutputStreamWriter(postConn.outputStream, StandardCharsets.UTF_8).use { writer ->
                writer.write(
                    JSONObject()
                        .put("name", "测试网盘")
                        .put("baseUrl", davServer.url("/dav").toString().trimEnd('/'))
                        .put("username", "u")
                        .put("password", "p")
                        .put("rootPath", "/")
                        .toString(),
                )
            }
            assertEquals(200, postConn.responseCode)
            assertEquals(1, store.list().size)
            assertEquals("测试网盘", savedAccount?.name)
        } finally {
            pairing.close()
            davServer.shutdown()
        }
    }

    @Test
    fun `smb url policy and resolver enforce lan-only and credential-free uri`() = runBlocking {
        assertEquals("smb://192.168.66.227:445", WebDavUrlPolicy.validateBaseUrl("192.168.66.227", DriveProtocol.SMB).getOrThrow())
        assertEquals("smb://192.168.66.227:445", WebDavUrlPolicy.validateBaseUrl("192.168.66.227:445", DriveProtocol.SMB).getOrThrow())
        assertEquals("smb://192.168.66.227:445", WebDavUrlPolicy.validateBaseUrl("smb://192.168.66.227", DriveProtocol.SMB).getOrThrow())
        assertTrue(WebDavUrlPolicy.validateBaseUrl("8.8.8.8:445", DriveProtocol.SMB).isFailure)
        assertTrue(WebDavUrlPolicy.validateBaseUrl("smb://user:pass@192.168.66.227", DriveProtocol.SMB).isFailure)

        val account = WebDavAccount(
            id = "nas-home",
            name = "家庭 NAS",
            baseUrl = "smb://192.168.66.227:445",
            username = "nasuser",
            password = "secret-value",
            rootPath = "/音乐",
            protocol = DriveProtocol.SMB,
        )
        val uri = account.smbStreamUri("/音乐/周杰伦 - 晴天.flac")
        assertTrue(uri.startsWith("kutv-smb://nas-home/"))
        assertFalse(uri.contains("secret-value"))
        assertFalse(uri.contains("192.168.66.227"))
        assertTrue(WebDavUrlPolicy.isAllowedStreamUrl(uri))

        val store = MemoryWebDavAccountStore(listOf(account))
        val resolver = KugouDirectPlaybackResolver(
            api = object : KugouPlaybackGateway {
                override suspend fun getPrivilege(hash: String) = error("unused")
                override suspend fun getSongUrl(hash: String, quality: String) = error("unused")
            },
            webDavAccountStore = store,
        )
        val resolved = resolver.resolve(
            QueueTrack(
                id = "smb:nas-home:1",
                title = "晴天",
                artists = listOf("周杰伦"),
                artworkUrl = "",
                source = PlaybackSource.WebDav("nas-home", "/音乐/周杰伦 - 晴天.flac", format = "FLAC"),
            ),
        )
        assertEquals(uri, resolved.streamUrl)
        assertTrue(isAllowedResolvedPlaybackUri(resolved))
    }

    @Test
    fun `pairing server rejects public smb host via protocol field`() {
        val store = MemoryWebDavAccountStore()
        val pairing = WebDavPairingServer(
            webDavClient = WebDavClient(OkHttpClient()),
            accountStore = store,
            onSaved = {},
            hostOverride = "127.0.0.1",
        )
        val pairUrl = pairing.start().getOrThrow()
        val token = pairUrl.substringAfter("token=")
        val base = pairUrl.substringBefore("/pair")
        try {
            val postConn = URL("$base/api/save?token=$token").openConnection() as HttpURLConnection
            postConn.requestMethod = "POST"
            postConn.doOutput = true
            postConn.setRequestProperty("Content-Type", "application/json")
            OutputStreamWriter(postConn.outputStream, StandardCharsets.UTF_8).use { writer ->
                writer.write(
                    JSONObject()
                        .put("protocol", "SMB")
                        .put("name", "公网测试")
                        .put("baseUrl", "8.8.8.8:445")
                        .toString(),
                )
            }
            assertEquals(400, postConn.responseCode)
            assertTrue(store.list().isEmpty())
        } finally {
            pairing.close()
        }
    }

    @Test
    fun `cloud track parser reads timelen and author_name from live schema`() = runBlocking {
        val rawCloud = JSONObject(
            """{"status":1,"error_code":0,"data":{"list":[{"album_audio_id":0,"audio_id":0,"kv_id":777,"author_name":"李志","name":"翁庆年的六英镑","hash":"HASH_CLOUD_LIVE","timelen":256000}]}}""",
        )
        val remembered = mutableListOf<Track>()
        val api = com.kutv.music.direct.content.KugouLibraryApi(
            executor = KugouRequestExecutor { KugouResponse(200, JSONObject("""{"status":1,"data":{}}""")) },
            rawExecutor = com.kutv.music.direct.KugouRawRequestExecutor {
                com.kutv.music.direct.KugouRawResponse(200, rawCloud.toString(), bodyBytes = rawCloud.toString().toByteArray())
            },
            credentialsProvider = { KugouCredentials("42", "tok") },
            deviceProvider = { KugouDeviceIdentity("a".repeat(32), "b".repeat(32), "u", "d") },
        )
        val domain = com.kutv.music.data.content.KugouLibraryDomain(
            api = api,
            rememberTracks = { tracks -> remembered.addAll(tracks); tracks },
            trackLookup = { null },
            sharePresentation = com.kutv.music.application.content.SharePresentationUseCase(
                com.kutv.music.application.auth.QrImageRenderer { "data:image/png;base64,TEST" },
            ),
        )
        val page = domain.librarySection(com.kutv.music.core.model.LibrarySection.CLOUD, null).getOrThrow()
        assertEquals(listOf("cloud:777"), page.items.map { it.id })
        val bound = remembered.first { it.id == "cloud:777" }
        assertEquals(256_000L, bound.durationMs)
        assertEquals(listOf("李志"), bound.artists)
        assertEquals("翁庆年的六英镑", bound.title)
    }

    @Test
    fun `webdav lyric fallback cleans track index infers artist from path and skips placeholder`() = runBlocking {
        assertEquals("凡高先生", WebDavMediaTypes.cleanSearchTitle("02. 凡高先生"))
        assertEquals("晴天", WebDavMediaTypes.cleanSearchTitle("01 - 晴天"))
        assertEquals("2002年的第一场雪", WebDavMediaTypes.cleanSearchTitle("2002年的第一场雪"))
        assertEquals(
            "李志",
            WebDavMediaTypes.inferArtistHintFromPath(
                "/Nas file-473094819/音乐/李志/专辑系列/02梵高先生.wav/凡高先生.wav",
            ),
        )
        assertTrue(WebDavMediaTypes.isDrivePlaceholderArtist("NAS", "NAS"))
        assertTrue(WebDavMediaTypes.isDrivePlaceholderArtist("家庭音乐盘", "家庭音乐盘"))
        assertFalse(WebDavMediaTypes.isDrivePlaceholderArtist("李志", "NAS"))

        val account = WebDavAccount("nas1", "NAS", "smb://192.168.66.227:445", protocol = DriveProtocol.SMB)
        val store = MemoryWebDavAccountStore(listOf(account))
        val track = Track(
            id = "smb:nas1:1",
            title = "02. 凡高先生",
            artists = listOf("NAS"),
            album = "02梵高先生.wav",
            artworkUri = "",
            durationMs = 249_000L,
            qualities = listOf("WAV"),
            source = PlaybackSource.WebDav(
                accountId = "nas1",
                remotePath = "/Nas file-473094819/音乐/李志/专辑系列/02梵高先生.wav/02. 凡高先生.wav",
                lrcPath = null,
                format = "WAV",
            ),
        )
        val calls = mutableListOf<Pair<String, List<String>>>()
        val composite = CompositeLyricsRepository(
            fallback = LyricsRepository { error("unused") },
            trackLookup = { track },
            webDavAccountStore = store,
            webDavClient = WebDavClient(OkHttpClient()),
            metadataLyricsSearch = { title, artists, _ ->
                calls.add(title to artists)
                if (artists.isEmpty()) listOf(TimedLyricLine(0L, 2_000L, "命中纯歌名")) else emptyList()
            },
        )
        val lines = composite.lyrics(track.id)
        assertEquals(listOf("凡高先生" to listOf("李志"), "凡高先生" to emptyList()), calls)
        assertEquals("命中纯歌名", lines.single().text)
    }
}
