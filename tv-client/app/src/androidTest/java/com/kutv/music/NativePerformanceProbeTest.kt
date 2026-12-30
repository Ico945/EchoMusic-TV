package com.kutv.music

import android.app.Instrumentation
import android.os.Bundle
import android.os.Debug
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.FrameMetrics
import android.view.KeyEvent
import android.view.Window
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.kutv.music.application.playback.PlayerSnapshot
import com.kutv.music.core.model.PlaybackSource
import com.kutv.music.core.model.TimedLyricLine
import com.kutv.music.core.model.Track
import com.kutv.music.direct.KugouLyrics
import com.kutv.music.player.*
import com.kutv.music.ui.*
import com.kutv.music.ui.theme.LiquidGlassTheme
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/** Opt in with -e measureNative true. Synthetic inputs, no account, service or network required. */
@UnstableApi
class NativePerformanceProbeTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Before fun optIn() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("measureNative") == "true")
    }

    private fun report(text: String) {
        instrumentation.sendStatus(0, Bundle().apply {
            putString(Instrumentation.REPORT_KEY_STREAMRESULT, "\nPROBE $text\n")
        })
    }

    private fun stats(ns: List<Long>): String {
        val sorted = ns.sorted()
        fun us(percent: Int) = sorted[(sorted.size - 1) * percent / 100] / 1000
        return "n=${ns.size} p50us=${us(50)} p90us=${us(90)} p95us=${us(95)}"
    }

    @Test fun queueEvents() = runBlocking {
        val queue = List(500) { i ->
            QueueTrack("id-$i", "曲目 $i", listOf("演唱者"), "", "专辑",
                PlaybackSource.Kugou("id-$i", "fixture", preferredQuality = "128"),
                durationMs = 180_000, qualities = listOf("128", "320", "flac"))
        }
        withContext(Dispatchers.Main.immediate) {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
            val raw = ExoPlayer.Builder(instrumentation.targetContext).build()
            val coordinator = PlaybackQueueCoordinator(object : QueueTrackResolver {
                override suspend fun resolve(track: QueueTrack): ResolvedQueueTrack = awaitCancellation()
            }, Media3QueuePlayer(raw), scope)
            // One physical item, no prepare or audio. A volume event forces a synchronous state read.
            raw.setMediaItem(queue.last().toSessionMediaItem().buildUpon().setUri("file:///unused").build())
            coordinator.submitAndPlay(queue, queue.lastIndex)
            val session = LogicalQueueSessionPlayer(raw, coordinator, scope)
            var events = 0
            try {
                session.addListener(object : Player.Listener {
                    override fun onVolumeChanged(volume: Float) { events++ }
                })
                assertEquals(queue.size, session.mediaItemCount)
                assertEquals(queue.lastIndex, session.currentMediaItemIndex)
                val elapsed = mutableListOf<Long>()
                repeat(72) { n ->
                    val start = Debug.threadCpuTimeNanos()
                    session.volume = if (n % 2 == 0) 0f else 0.1f
                    val spent = Debug.threadCpuTimeNanos() - start
                    if (n >= 12) elapsed.add(spent)
                    if (n % 6 == 5) yield()
                }
                assertEquals(72, events)
                report("queue500 cpu " + stats(elapsed))
            } finally {
                session.release()
                scope.cancel()
            }
        }
    }

    @Test fun parseLyrics() {
        val text = List(200) { "[${it * 2000},2000]<0,1000,0>测试<1000,1000,0>第 $it 行" }.joinToString("\n")
        val elapsed = mutableListOf<Long>()
        repeat(40) { n ->
            val start = Debug.threadCpuTimeNanos()
            val lines = KugouLyrics.parseTimed(text)
            val spent = Debug.threadCpuTimeNanos() - start
            assertEquals(200, lines.size)
            if (n >= 10) elapsed.add(spent)
        }
        report("parse200 cpu " + stats(elapsed))
    }

    @Test fun browseAndCoveredWindow() {
        val tracks = List(500) { i ->
            Track("id-$i", "曲目 $i", listOf("演唱者"), "", "", 180_000, emptyList(), PlaybackSource.Local(""))
        }
        val player = PlayerSnapshot(currentTrack = tracks[0], isPlaying = true, durationMs = 180_000,
            lyrics = List(120) { TimedLyricLine(it * 1500L, it * 1500L + 1499L, "测试第 $it 行") })
        val covered = mutableStateOf(false)
        val selected = AtomicInteger(-1)
        val frames = mutableListOf<Long>()
        val thread = HandlerThread("probe-frames").apply { start() }
        val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            synchronized(frames) { frames.add(metrics.getMetric(FrameMetrics.TOTAL_DURATION)) }
        }
        fun drain() = synchronized(frames) { frames.toList().also { frames.clear() } }
        try {
            ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
                lateinit var activity: ComponentActivity
                scenario.onActivity {
                    activity = it
                    activity.window.addOnFrameMetricsAvailableListener(listener, Handler(thread.looper))
                    activity.setContent {
                        LiquidGlassTheme {
                            CompositionLocalProvider(LocalSongActions provides remember {
                                SongActions(emptySet(), {}, {}, {})
                            }) {
                                AppShell(remember { ShellFocus() }, TopDestination.HOME, TopDestination.HOME,
                                    {}, tracks[0], true, 0, 180_000, covered.value, "登录", {}, {}, {}, {}, {}) {
                                    SongList("歌单", tracks) { item, _ -> selected.set(tracks.indexOf(item)) }
                                }
                                if (covered.value) NowPlayingScreen(
                                    player, tracks[0], {}, {}, {}, {}, {}, {}, { false }, false, {},
                                )
                            }
                        }
                    }
                }
                val dispatch = mutableListOf<Long>()
                fun press(key: Int) {
                    val start = SystemClock.elapsedRealtimeNanos()
                    instrumentation.runOnMainSync {
                        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
                        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
                    }
                    dispatch.add(SystemClock.elapsedRealtimeNanos() - start)
                }
                SystemClock.sleep(1600)
                repeat(8) { press(KeyEvent.KEYCODE_DPAD_DOWN); SystemClock.sleep(140) }
                drain()
                dispatch.clear()
                val start = SystemClock.uptimeMillis()
                repeat(60) { n ->
                    press(if (n % 30 < 20) KeyEvent.KEYCODE_DPAD_DOWN else KeyEvent.KEYCODE_DPAD_UP)
                    SystemClock.sleep((start + (n + 1) * 95 - SystemClock.uptimeMillis()).coerceAtLeast(0))
                }
                SystemClock.sleep(320)
                val sample = drain()
                report("keyDispatch " + stats(dispatch))
                press(KeyEvent.KEYCODE_DPAD_CENTER)
                assertEquals(27, selected.get())
                assertTrue(sample.isNotEmpty())
                report("list60 end=${selected.get()} " + stats(sample) +
                    " over33ms=${sample.count { it > 33_333_333 }} over50ms=${sample.count { it > 50_000_000 }}")
                instrumentation.runOnMainSync { covered.value = true }
                SystemClock.sleep(1300)
                drain()
                SystemClock.sleep(2000)
                report("coveredActivity frames2s=${drain().size}")
                scenario.onActivity { it.window.removeOnFrameMetricsAvailableListener(listener) }
            }
        } finally {
            thread.quitSafely()
        }
    }
}
