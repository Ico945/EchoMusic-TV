package com.kutv.music.ui

import com.kutv.music.core.model.TimedLyricLine

enum class TopDestination(val label: String) {
    HOME("推荐"),
    DISCOVER("发现"),
    LIBRARY("我的"),
    NOW_PLAYING("正在播放"),
    SEARCH("搜索"),
    SETTINGS("设置");

    companion object {
        val tabs = listOf(HOME, DISCOVER, LIBRARY)
    }
}

enum class PlayerViewMode(val label: String) {
    COVER("封面"),
    LYRICS("歌词"),
    QUEUE("队列"),
}

/** Lyrics are sorted by start time. For simultaneous lines keep the last match. */
fun activeLyricIndex(lines: List<TimedLyricLine>, positionMs: Long): Int {
    var low = 0
    var high = lines.size
    while (low < high) {
        val mid = (low + high) ushr 1
        if (lines[mid].startMs <= positionMs) low = mid + 1 else high = mid
    }
    return low - 1
}

/** Don't replace a real one-line lyric with the instrumental layout. */
internal fun instrumentalCaption(lines: List<TimedLyricLine>): String? {
    if (lines.isEmpty()) return "暂无同步歌词"
    val text = lines.singleOrNull()?.text?.trim() ?: return null
    return when (text.trimEnd('。', '！', '!').replace(" ", "").replace(',', '，')) {
        "纯音乐", "纯音乐，请欣赏", "纯音乐请欣赏", "暂无歌词", "暂无同步歌词" -> text
        else -> null
    }
}

internal fun seekPreview(position: Long, duration: Long, direction: Int, streak: Int): Long? {
    if (duration <= 0L) return null
    val step = when {
        streak >= 7 -> 30_000L
        streak >= 3 -> 20_000L
        else -> 10_000L
    }
    return (position + direction * step).coerceIn(0L, duration)
}

enum class ConnectionAction {
    RETRY,
    EDIT_URL,
    USE_EXPERIENCE,
}

sealed interface ConnectionState {
    data object Idle : ConnectionState
    data class Editing(val url: String, val validationError: String? = null) : ConnectionState
    data object Checking : ConnectionState
    data class QrReady(
        val transactionId: String,
        val qrUrl: String,
        val expiresIn: Int,
        val scanned: Boolean = false,
    ) : ConnectionState
    data class Error(
        val message: String,
        val actions: List<ConnectionAction> = listOf(
            ConnectionAction.RETRY,
            ConnectionAction.EDIT_URL,
            ConnectionAction.USE_EXPERIENCE,
        ),
    ) : ConnectionState
}
