package com.kutv.music

import com.kutv.music.application.playback.LyricsRepository
import com.kutv.music.application.playback.PlaybackControllerFacade
import com.kutv.music.application.playback.PlayerPort
import com.kutv.music.application.playback.PlayerPortEvent
import com.kutv.music.application.playback.PlayerPortSnapshot
import com.kutv.music.application.playback.QueueCommands
import com.kutv.music.core.model.PlaybackSource
import com.kutv.music.core.model.Track
import com.kutv.music.direct.KugouCrypto
import com.kutv.music.direct.KugouTrackMapper
import com.kutv.music.player.PlaybackResumeState
import com.kutv.music.player.PlaybackResumeStore
import com.kutv.music.player.PlaybackResumeWriter
import com.kutv.music.player.QueueTrack
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PerformanceHotpathTest {

    @Test
    fun `position polling reads lightweight currentPositionMs without calling snapshot`() = runBlocking {
        val snapshotCalls = AtomicInteger(0)
        val positionCalls = AtomicInteger(0)
        val track = Track(
            id = "track-1",
            title = "Song",
            artists = listOf("Artist"),
            album = "Album",
            artworkUri = "",
            durationMs = 180_000L,
            qualities = listOf("128"),
            source = PlaybackSource.Kugou("track-1", "HASH1"),
        )
        val port = object : PlayerPort {
            override val events: Flow<PlayerPortEvent> = emptyFlow()
            override val snapshot: PlayerPortSnapshot
                get() {
                    snapshotCalls.incrementAndGet()
                    return PlayerPortSnapshot(
                        currentTrack = track,
                        isPlaying = true,
                        playWhenReady = true,
                        positionMs = 12_000L,
                        durationMs = 180_000L,
                        queue = listOf(track),
                        queueIndex = 0,
                    )
                }
            override val currentPositionMs: Long
                get() {
                    val count = positionCalls.incrementAndGet()
                    return 12_000L + count * 100L
                }

            override fun play() = Unit
            override fun pause() = Unit
            override fun seekTo(positionMs: Long) = Unit
            override fun seekToNext() = Unit
            override fun seekToPrevious() = Unit
            override fun setRepeatMode(mode: Int) = Unit
        }
        val commands = object : QueueCommands {
            override fun synchronize(snapshot: PlayerPortSnapshot) = Unit
            override suspend fun playQueue(trackIds: List<String>, startIndex: Int) = Unit
            override suspend fun playNext(trackId: String) = Unit
            override suspend fun select(trackId: String) = Unit
            override suspend fun setQuality(trackIds: List<String>, startIndex: Int, quality: String) = Unit
        }
        val lyrics = object : LyricsRepository {
            override suspend fun lyrics(trackId: String) = emptyList<com.kutv.music.core.model.TimedLyricLine>()
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val facade = PlaybackControllerFacade(
            player = port,
            queueCommands = commands,
            lyricsRepository = lyrics,
            scope = scope,
            positionIntervalMs = 20L,
        )
        val baselineSnapshots = snapshotCalls.get()

        facade.setPositionUpdatesRequested(true)
        delay(120L)
        facade.setPositionUpdatesRequested(false)

        assertTrue("Expected multiple lightweight position reads", positionCalls.get() >= 2)
        assertEquals(
            "Position polling must not rebuild full PlayerPortSnapshot",
            baselineSnapshots,
            snapshotCalls.get(),
        )
        assertTrue(facade.positionMs.value > 12_000L)

        facade.close()
        scope.cancel()
    }

    @Test
    fun `resume writer closeWithoutSaving preserves persisted state`() = runBlocking {
        val clears = AtomicInteger(0)
        val saves = AtomicInteger(0)
        val store = object : PlaybackResumeStore {
            override fun load(): PlaybackResumeState? = null
            override fun save(state: PlaybackResumeState) { saves.incrementAndGet() }
            override fun clear() { clears.incrementAndGet() }
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val writer = PlaybackResumeWriter(store, scope)

        writer.closeWithoutSaving()
        writer.submit(
            PlaybackResumeState(
                queue = listOf(
                    QueueTrack(
                        id = "t",
                        title = "T",
                        artists = emptyList(),
                        artworkUrl = "",
                        source = PlaybackSource.Kugou("t", "H"),
                    ),
                ),
                currentIndex = 0,
                positionMs = 1_000L,
                repeatMode = 0,
                savedAtEpochMs = 1_000L,
            ),
        )
        delay(40L)

        assertEquals(0, saves.get())
        assertEquals(0, clears.get())
        scope.cancel()
    }

    @Test
    fun `cached crypto rsa encryption and hoisted track mapper regex preserve exact behavior`() {
        val firstHex = KugouCrypto.rsaEncryptPkcs1("hello-echo-tv")
        val secondHex = KugouCrypto.rsaEncryptPkcs1("hello-echo-tv")
        assertTrue(firstHex.matches(Regex("^[0-9a-f]+$")))
        assertEquals(firstHex.length, secondHex.length)
        val rawFirst = KugouCrypto.rsaRawEncrypt("123456")
        val rawSecond = KugouCrypto.rsaRawEncrypt("123456")
        assertEquals(rawFirst, rawSecond)
        assertTrue(rawFirst.matches(Regex("^[0-9a-f]+$")))

        val json = JSONObject().apply {
            put("hash", "ABCDEF123456")
            put("album_audio_id", "998877")
            put("songname", "Test Song")
            put("singername", "Singer A、Singer B/Singer C")
            put("lyric_id", "0")
            put("mv_id", "mv:0")
            put("qualities", JSONArray().put("128").put("flac").put("invalid"))
        }
        val mapped = KugouTrackMapper.map(json)
        assertNotNull(mapped)
        mapped!!
        assertEquals(listOf("Singer A", "Singer B", "Singer C"), mapped.artists)
        assertNull((mapped.source as PlaybackSource.Kugou).lyricId)
        assertNull(mapped.mvId)
        assertEquals(listOf("128", "flac"), mapped.qualities)
    }
}
