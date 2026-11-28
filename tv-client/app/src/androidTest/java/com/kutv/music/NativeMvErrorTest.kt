package com.kutv.music

import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kutv.music.video.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeMvErrorTest {
    @Test
    fun asynchronousMedia3ErrorHidesSurfaceAndReturnsMusicOwnership() {
        val ownership = PlaybackOwnership()
        var visible = false
        lateinit var controller: MvPlaybackController

        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val player = ExoPlayer.Builder(activity).build()
                val surface = android.view.TextureView(activity)
                activity.setContentView(surface)
                player.setVideoTextureView(surface)
                controller = MvPlaybackController(
                    resolver = MvStreamResolver { _, quality ->
                        Result.success(
                            ResolvedMvStream(
                                "android.resource://${activity.packageName}/raw/missing_mv_fixture",
                                "video/mp4",
                                quality,
                            ),
                        )
                    },
                    player = player,
                    ownership = ownership,
                    onVisibilityChanged = { visible = it },
                )
                assertTrue(runBlocking { controller.open("mv:error", "hd") }.getBoolean("accepted"))
            }

            try {
                assertTrue(waitUntil(scenario) {
                    !controller.isOpen &&
                        !visible &&
                        ownership.value == PlaybackOwner.MUSIC_SERVICE &&
                        controller.snapshot().optString("errorCode") == "MV_PLAYBACK_FAILED"
                })
            } finally {
                scenario.onActivity {
                    controller.destroy()
                }
            }
        }
    }

    private fun <A : androidx.activity.ComponentActivity> waitUntil(
        scenario: ActivityScenario<A>,
        timeoutMs: Long = 5_000L,
        predicate: (A) -> Boolean,
    ): Boolean {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < deadline) {
            var matched = false
            scenario.onActivity { activity -> matched = predicate(activity) }
            if (matched) return true
            Thread.sleep(50L)
        }
        return false
    }

}
