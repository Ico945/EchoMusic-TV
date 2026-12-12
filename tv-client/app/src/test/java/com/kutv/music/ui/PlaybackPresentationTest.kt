package com.kutv.music.ui

import com.kutv.music.core.model.TimedLyricLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaybackPresentationTest {
    @Test fun onlyKnownInstrumentalMessagesReplaceTimedLyrics() {
        val line = TimedLyricLine(0, 3000, "纯音乐，请欣赏")
        assertEquals("暂无同步歌词", instrumentalCaption(emptyList()))
        assertEquals(line.text, instrumentalCaption(listOf(line)))
        assertNull(instrumentalCaption(listOf(line.copy(text = "纯音乐响起的那一天"))))
        assertNull(instrumentalCaption(listOf(line, line.copy(startMs = 3000, text = "第二句"))))
    }

    @Test fun previewAcceleratesWithinTrackBoundsAndIgnoresUnknownDuration() {
        assertNull(seekPreview(10_000, 0, 1, 0))
        assertEquals(0L, seekPreview(5_000, 60_000, -1, 0))
        assertEquals(15_000L, seekPreview(5_000, 60_000, 1, 0))
        assertEquals(25_000L, seekPreview(5_000, 60_000, 1, 3))
        assertEquals(35_000L, seekPreview(5_000, 60_000, 1, 7))
        assertEquals(60_000L, seekPreview(55_000, 60_000, 1, 7))
    }
}
