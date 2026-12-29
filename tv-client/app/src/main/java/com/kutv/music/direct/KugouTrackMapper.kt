package com.kutv.music.direct

import com.kutv.music.core.model.PlaybackSource
import com.kutv.music.core.model.Track
import org.json.JSONArray
import org.json.JSONObject

object KugouTrackMapper {
    private val ARTIST_SPLIT_REGEX = Regex("[、,，;；/]")
    private val NUMERIC_SENTINEL_REGEX = Regex("^-?[0-9]+$")
    private val VALID_MV_ID_REGEX = Regex("^[A-Za-z0-9_-]{1,120}$")
    private val SUPPORTED_QUALITIES = setOf("128", "320", "flac", "hires")
    private val DEFAULT_QUALITIES = listOf("128")
    private val UNKNOWN_ARTISTS = listOf("未知歌手")

    private val containers = listOf(
        "songs",
        "song_list",
        "songlist",
        "info",
        "lists",
        "audio_info",
        "list",
        "audios",
        "recommend_song",
    )

    fun map(raw: JSONObject): Track? {
        val audio = raw.optJSONObject("audio_info")
        val base = raw.optJSONObject("base")
        val albumInfo = raw.optJSONObject("album_info")
        val hash = firstString(raw, "hash", "hash_128", "FileHash", "fileHash")
            ?: audio?.let { firstString(it, "hash", "hash_128", "FileHash", "fileHash") }
            ?: return null
        val id = firstString(raw, "album_audio_id", "mixsongid", "MixSongID", "Auditoid", "Audioid", "song_id", "audio_id", "id")
            ?: base?.let { firstString(it, "album_audio_id", "mixsongid", "song_id", "audio_id", "id") }
            ?: audio?.let { firstString(it, "album_audio_id", "mixsongid", "song_id", "audio_id", "id") }
            ?: hash
        val rawTitle = (firstString(raw, "songname", "SongName", "audio_name", "title", "filename", "FileName", "name")
            ?: base?.let { firstString(it, "songname", "audio_name", "title", "filename", "name") })
            .orEmpty()
        val credits = artistCredits(raw, base)
        var artistText = (firstString(raw, "singername", "SingerName", "author_name", "singer")
            ?: base?.let { firstString(it, "singername", "author_name", "singer") }
            ?: credits.keys.joinToString("、"))
            .orEmpty()
        val title = if (artistText.isBlank() && " - " in rawTitle) {
            val (artist, name) = rawTitle.split(" - ", limit = 2)
            artistText = artist.trim()
            name.trim().ifBlank { rawTitle }
        } else rawTitle
        // Trust structured names for groups such as AC/DC. Keep uncredited collaborators
        // when only the lead artist has a structured entry.
        val names = artistText.split(ARTIST_SPLIT_REGEX).map(String::trim).filter(String::isNotBlank)
        val artists = when {
            credits.isEmpty() -> names
            credits.size == 1 && artistText.trim() == credits.keys.first() -> credits.keys.toList()
            names.size > credits.size && names.containsAll(credits.keys) -> names
            else -> credits.keys.toList()
        }.distinct()
        val artistIds = buildMap {
            credits.forEach { (name, id) -> if (id != null) put(name, id) }
            if (credits.isEmpty() && artists.size == 1) {
                val id = artistId(raw) ?: base?.let(::artistId)
                if (id != null) put(artists.single(), id)
            }
        }
        val albumId = firstString(raw, "album_id", "albumid", "AlbumID", "AlbumId")
            ?: base?.let { firstString(it, "album_id", "albumid") }
            ?: albumInfo?.let { firstString(it, "album_id", "albumid") }
        val album = (firstString(raw, "album_name", "album", "AlbumName", "albumname")
            ?: base?.let { firstString(it, "album_name", "album", "albumname") }
            ?: albumInfo?.let { firstString(it, "album_name", "album", "albumname") })
            .orEmpty()
        val durationMs = durationMillis(raw).takeIf { it > 0 }
            ?: audio?.let(::durationMillis)
            ?: 0L
        // EchoMusic's current feeds commonly put artwork in sized/nested fields.
        val image = (firstString(raw, "img", "album_img", "pic", "cover", "album_sizable_cover", "sizable_cover", "Image")
            ?: raw.optJSONObject("trans_param")?.let { firstString(it, "union_cover") }
            ?: raw.optJSONObject("album_info")?.let { firstString(it, "sizable_cover", "cover") }
            ?: raw.optJSONObject("audio_info")?.let { firstString(it, "img") })
            .orEmpty()
            .replace("{size}", "400")
            .let { if (it.startsWith("http://")) "https://${it.removePrefix("http://")}" else it }
        val lyricId = (firstString(raw, "lyric_id", "lyrics_id", "ksc_id")
            ?: audio?.let { firstString(it, "lyric_id", "lyrics_id", "ksc_id") })
            ?.takeIf { value ->
                value.isNotBlank() && (!value.matches(NUMERIC_SENTINEL_REGEX) || value.toBigInteger().signum() > 0)
            }
        val mvId = sequenceOf(raw, audio, base).filterNotNull().flatMap { source ->
            sequenceOf("mv_id", "video_id").mapNotNull { firstString(source, it)?.trim()?.removePrefix("mv:") }
        }
            .firstOrNull { value ->
                value.matches(VALID_MV_ID_REGEX) &&
                    // Zero/negative numeric sentinels mean no video, not MV 0.
                    (!value.matches(NUMERIC_SENTINEL_REGEX) || value.toBigInteger().signum() > 0)
            }
        val qualities = raw.optJSONArray("qualities")?.stringValues()
            ?.filter { it in SUPPORTED_QUALITIES }
            .orEmpty()
            .ifEmpty { DEFAULT_QUALITIES }
        return Track(
            id = id,
            title = title.ifBlank { "未命名歌曲" },
            artists = artists.ifEmpty { UNKNOWN_ARTISTS },
            album = album,
            artworkUri = image,
            durationMs = durationMs,
            qualities = qualities,
            source = PlaybackSource.Kugou(
                trackId = id,
                hash = hash,
                albumId = albumId,
                lyricId = lyricId,
                preferredQuality = "auto",
            ),
            mvId = mvId,
            artistIds = artistIds,
        )
    }

    fun extractTracks(response: JSONObject): List<Track> {
        val candidates = buildList {
            response.optJSONObject("data")?.let { data ->
                containers.forEach { key -> data.optJSONArray(key)?.let(::add) }
                data.optJSONArray("data")?.let(::add)
            }
            containers.forEach { key -> response.optJSONArray(key)?.let(::add) }
            response.optJSONArray("data")?.let(::add)
        }
        for (array in candidates) {
            val tracks = buildList {
                repeat(array.length()) { index ->
                    array.optJSONObject(index)?.let(::map)?.let(::add)
                }
            }
            if (tracks.isNotEmpty()) return tracks
        }
        return emptyList()
    }

    private fun firstString(raw: JSONObject, vararg keys: String): String? {
        for (key in keys) {
            val value = raw.opt(key)
            if (value is String && value.isNotBlank()) return value
            if (value is Number) return value.toString()
        }
        return null
    }

    private fun artistId(item: JSONObject): String? =
        firstString(item, "author_id", "AuthorId", "singer_id", "singerid", "SingerId")
            ?.trim()?.toLongOrNull()?.takeIf { it > 0 }?.toString()

    private fun artistCredits(raw: JSONObject, base: JSONObject?): Map<String, String?> {
        val authors = raw.optJSONArray("authors") ?: raw.optJSONArray("Singers")
            ?: raw.optJSONArray("singers") ?: base?.optJSONArray("authors") ?: return emptyMap()
        return buildMap {
            repeat(authors.length()) { index ->
                val author = authors.optJSONObject(index) ?: return@repeat
                val name = firstString(author, "author_name", "AuthorName", "singername", "name")
                    ?.trim() ?: return@repeat
                val id = artistId(author) ?: author.optLong("id", 0).takeIf { it > 0 }?.toString()
                // Ambiguous credits must not force navigation to an arbitrary namesake.
                put(name, if (containsKey(name) && get(name) != id) null else id)
            }
        }
    }

    private fun durationMillis(raw: JSONObject): Long {
        // Echo's current new-song feed exposes timelength in milliseconds.
        // Preserve legacy flat duration/second semantics; never infer units by magnitude.
        val millis = firstPositiveLong(raw, "durationms", "durationMs", "duration_ms", "timelength", "timelen", "duration_128")
        if (millis > 0) return millis
        val seconds = firstPositiveLong(raw, "time_length", "duration", "Duration", "second")
        return if (seconds <= Long.MAX_VALUE / 1_000L) seconds * 1_000L else 0L
    }

    private fun firstPositiveLong(raw: JSONObject, vararg keys: String): Long {
        for (key in keys) {
            val value = raw.opt(key)
            val parsed = when (value) {
                is Number -> if (value.toDouble().isFinite()) value.toLong() else null
                is String -> value.toLongOrNull()
                else -> null
            }
            if (parsed != null && parsed > 0) return parsed
        }
        return 0L
    }

    private fun JSONArray.stringValues(): List<String> = buildList {
        repeat(length()) { index -> optString(index).takeIf(String::isNotBlank)?.let(::add) }
    }
}
