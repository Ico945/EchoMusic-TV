package com.kutv.music.direct

import com.kutv.music.core.model.TimedLyricLine
import java.io.ByteArrayInputStream
import java.util.Base64
import java.util.regex.Pattern
import java.util.zip.InflaterInputStream

object KugouLyrics {
    private val tagPattern = Pattern.compile("\\[([^]]*)]")
    private val krcTimestamp = Pattern.compile("^(\\d+)\\s*,\\s*(\\d+)$")
    private val lrcTimestamp = Pattern.compile("^(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?$")
    private val wordTiming = Pattern.compile("<\\d+,\\d+,\\d+>")

    private val xorKey = byteArrayOf(
        64, 71, 97, 119, 94, 50, 116, 71, 81, 54, 49, 45,
        206.toByte(), 210.toByte(), 110, 105,
    )

    fun parseTimed(text: String): List<TimedLyricLine> {
        val parsed = mutableListOf<TimedLyricLine>()
        // Matchers retain their input; reuse them within one song only. Concurrent
        // requests (including local sidecars) must not share mutable match state.
        val bracket = tagPattern.matcher("")
        val krc = krcTimestamp.matcher("")
        val lrc = lrcTimestamp.matcher("")
        val words = wordTiming.matcher("")
        val tags = ArrayList<String>(2)
        for (rawLine in text.removePrefix("\uFEFF").lineSequence()) {
            if (!bracket.reset(rawLine).find()) continue
            val prefixEnd = if (bracket.start() == 0) bracket.end() else -1
            tags.clear()
            do {
                tags.add(bracket.group(1)!!.trim())
            } while (bracket.find())
            val cleaned = if (prefixEnd > 0 && tags.size == 1) rawLine.substring(prefixEnd)
                else bracket.replaceAll("")
            val content = if ('<' in cleaned && tags.any { ',' in it && krc.reset(it).matches() }) {
                words.reset(cleaned).replaceAll("").trim()
            } else cleaned.trim()
            if (content.isBlank()) continue
            for (tag in tags) {
                if (',' in tag && krc.reset(tag).matches()) {
                    val start = krc.group(1)!!.toLong()
                    val duration = krc.group(2)!!.toLong()
                    parsed += TimedLyricLine(start, start + duration, content)
                    continue
                }
                if (!lrc.reset(tag).matches()) continue
                val fraction = lrc.group(3)?.padEnd(3, '0')?.toLong() ?: 0L
                val start = lrc.group(1)!!.toLong() * 60_000L + lrc.group(2)!!.toLong() * 1_000L + fraction
                parsed += TimedLyricLine(start, 0L, content)
            }
        }
        val sorted = parsed.sortedWith(compareBy<TimedLyricLine> { it.startMs }.thenBy { it.text })
        return sorted.mapIndexed { index, line ->
            if (line.endMs > line.startMs) line else line.copy(
                endMs = sorted.getOrNull(index + 1)?.startMs ?: line.startMs + 3_000L,
            )
        }
    }

    fun decodeKrcBase64(content: String): String {
        val bytes = runCatching { Base64.getMimeDecoder().decode(content) }.getOrElse { return "" }
        if (bytes.size <= 4) return ""
        val payload = ByteArray(bytes.size - 4) { index ->
            (bytes[index + 4].toInt() xor xorKey[index % xorKey.size].toInt()).toByte()
        }
        return runCatching {
            InflaterInputStream(ByteArrayInputStream(payload)).bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.getOrDefault("")
    }
}
