package com.debelingo.musictv

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Canción marcada como «No me gusta» en esta TV. */
data class DislikedSong(
    val videoId: String,
    val title: String,
    val artist: String,
    val uploader: String,
    val videoUrl: String,
    val durationSeconds: Long,
    val publishedAtMillis: Long?,
    val dislikedAt: Long,
) {
    /** Para devolverla a la cola al restaurarla desde «Descartados». */
    fun toTrack(): Track = Track(
        videoId = videoId,
        title = title,
        artist = artist,
        uploader = uploader,
        videoUrl = videoUrl,
        durationSeconds = durationSeconds,
        publishedAtMillis = publishedAtMillis,
    )
}

/**
 * Lista negra local de temas rechazados. Se guarda en SharedPreferences:
 * la TV sigue siendo solo lectura de Firebase y un rechazo no se comparte
 * entre dispositivos. Sin dependencias nuevas (usa `org.json`, del SDK).
 */
class DislikedSongsStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** Los más recientes primero; cualquier entrada corrupta se ignora. */
    fun all(): List<DislikedSong> {
        val raw = prefs.getString(KEY_SONGS, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { i ->
                runCatching {
                    val o = array.getJSONObject(i)
                    DislikedSong(
                        videoId = o.optString(KEY_VIDEO_ID),
                        title = o.optString("title"),
                        artist = o.optString("artist"),
                        uploader = o.optString("uploader"),
                        videoUrl = o.optString("videoUrl"),
                        durationSeconds = o.optLong("durationSeconds"),
                        publishedAtMillis = if (o.isNull("publishedAtMillis")) {
                            null
                        } else {
                            o.getLong("publishedAtMillis")
                        },
                        dislikedAt = o.optLong("dislikedAt"),
                    )
                }.getOrNull()
            }.filter { it.videoId.isNotBlank() }
        }.getOrDefault(emptyList())
    }

    fun ids(): Set<String> = all().map { it.videoId }.toSet()

    fun contains(videoId: String): Boolean = all().any { it.videoId == videoId }

    fun add(song: DislikedSong) {
        save(listOf(song) + all().filterNot { it.videoId == song.videoId })
    }

    fun remove(videoId: String) {
        save(all().filterNot { it.videoId == videoId })
    }

    private fun save(songs: List<DislikedSong>) {
        val array = JSONArray()
        songs.forEach { song ->
            array.put(
                JSONObject()
                    .put(KEY_VIDEO_ID, song.videoId)
                    .put("title", song.title)
                    .put("artist", song.artist)
                    .put("uploader", song.uploader)
                    .put("videoUrl", song.videoUrl)
                    .put("durationSeconds", song.durationSeconds)
                    .put("publishedAtMillis", song.publishedAtMillis ?: JSONObject.NULL)
                    .put("dislikedAt", song.dislikedAt),
            )
        }
        prefs.edit().putString(KEY_SONGS, array.toString()).apply()
    }

    private companion object {
        const val PREFS_NAME = "disliked_songs"
        const val KEY_SONGS = "songs"
        const val KEY_VIDEO_ID = "videoId"
    }
}
