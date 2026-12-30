package com.kutv.music.direct

import org.junit.Assert.assertEquals
import org.junit.Test

class KugouLyricsTest {
    @Test
    fun `preserves LRC literals and sorts multiple timestamps with mixed input`() {
        val lines = KugouLyrics.parseTimed(
            "[ar:fixture]\n[00:03.5][00:01:25]A <0,1,2>\n[ 2200 , 450 ]<0,450,0>B\nno timestamp",
        )
        assertEquals(listOf(1250L, 2200L, 3500L), lines.map { it.startMs })
        assertEquals(listOf("A <0,1,2>", "B", "A <0,1,2>"), lines.map { it.text })
        assertEquals(listOf(2200L, 2650L, 6500L), lines.map { it.endMs })
    }

    @Test
    fun `parses LRC timestamps and fills end times`() {
        val lines = KugouLyrics.parseTimed(
            """
            [00:01.00]First
            [00:03.250]Second
            """.trimIndent(),
        )

        assertEquals(1_000L, lines[0].startMs)
        assertEquals(3_250L, lines[0].endMs)
        assertEquals("Second", lines[1].text)
        assertEquals(6_250L, lines[1].endMs)
    }

    @Test
    fun `parses KRC start duration tags`() {
        val lines = KugouLyrics.parseTimed("[1200,800]Line")
        assertEquals(1_200L, lines.single().startMs)
        assertEquals(2_000L, lines.single().endMs)
    }

    @Test
    fun `strips BOM and KRC inline word timing tags`() {
        val lrc = KugouLyrics.parseTimed("\uFEFF[00:01.00]开场白\n[00:02.00]第二句")
        assertEquals(listOf("开场白", "第二句"), lrc.map { it.text })

        val krc = KugouLyrics.parseTimed("[1000,1500]<0,300,0>你<300,400,0>好<700,800,0>世界")
        assertEquals(listOf("你好世界"), krc.map { it.text })
        assertEquals(1_000L, krc.single().startMs)
        assertEquals(2_500L, krc.single().endMs)
    }

    @Test
    fun `decodes wrapped base64 KRC content with newlines`() {
        val xorKey = byteArrayOf(
            64, 71, 97, 119, 94, 50, 116, 71, 81, 54, 49, 45,
            206.toByte(), 210.toByte(), 110, 105,
        )
        val rawKrc = "[500,900]<0,400,0>测<400,500,0>试"
        val deflater = java.util.zip.Deflater()
        deflater.setInput(rawKrc.toByteArray(Charsets.UTF_8))
        deflater.finish()
        val buf = ByteArray(256)
        val compressedLen = deflater.deflate(buf)
        deflater.end()
        val payload = ByteArray(4 + compressedLen)
        "krc1".toByteArray(Charsets.US_ASCII).copyInto(payload)
        for (i in 0 until compressedLen) {
            payload[4 + i] = (buf[i].toInt() xor xorKey[i % xorKey.size].toInt()).toByte()
        }
        val wrapped = java.util.Base64.getMimeEncoder(16, "\n".toByteArray()).encodeToString(payload)
        val decoded = KugouLyrics.decodeKrcBase64(wrapped)
        assertEquals(listOf("测试"), KugouLyrics.parseTimed(decoded).map { it.text })
    }
}
