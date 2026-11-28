package com.kutv.music.security

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SensitiveValueRedactorTest {
    @Test
    fun `removes tokens qr keys and stream urls`() {
        val raw = "token=secret qrcode=abc https://trackercdn.kugou.com/file.mp3"
        val redacted = SensitiveValueRedactor.redact(raw)
        assertFalse(redacted.contains("secret"))
        assertFalse(redacted.contains("qrcode=abc"))
        assertFalse(redacted.contains("file.mp3"))
    }

    @Test
    fun `redacts query-shaped credentials and hashes`() {
        val raw = "https://gateway.kugou.com/x?token=TOKEN123&vip_token=VIP9&hash=0123456789abcdef0123456789abcdef&userid=42"
        val redacted = SensitiveValueRedactor.redact(raw)
        assertFalse(redacted.contains("TOKEN123"))
        assertFalse(redacted.contains("VIP9"))
        assertFalse(redacted.contains("0123456789abcdef"))
        assertTrue(redacted.contains("token=[REDACTED]"))
        assertTrue(redacted.contains("hash=[REDACTED]"))
    }

    @Test
    fun `leaves ordinary text untouched`() {
        val raw = "播放队列就绪，共 12 首歌曲"
        assertTrue(SensitiveValueRedactor.redact(raw).contains("播放队列就绪"))
    }

    @Test
    fun `removes media urls on any host`() {
        val raw = "stream https://cdn.example.com/song.flac ready"
        val redacted = SensitiveValueRedactor.redact(raw)
        assertFalse(redacted.contains("song.flac"))
        assertTrue(redacted.contains("[REDACTED]"))
    }
}
