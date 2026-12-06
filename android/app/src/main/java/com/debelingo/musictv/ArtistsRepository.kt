package com.debelingo.musictv

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Lee la lista de artistas directamente de la Realtime Database por REST.
 * La TV no necesita Firebase SDK ni google-services.json: el nodo es público
 * de solo lectura.
 */
object ArtistsRepository {
    private const val DATABASE_URL =
        "https://musicarecienteverbena-default-rtdb.europe-west1.firebasedatabase.app"

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    fun fetchArtists(): List<Artist> {
        val request = Request.Builder()
            .url("$DATABASE_URL/artists.json")
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                error("Firebase respondió HTTP ${response.code}")
            }

            val body = response.body?.string().orEmpty()
            if (body.isBlank() || body == "null") return emptyList()

            val root = JSONObject(body)
            val artists = mutableListOf<Artist>()
            val keys = root.keys()

            while (keys.hasNext()) {
                val id = keys.next()
                when (val value = root.get(id)) {
                    is String -> if (value.isNotBlank()) {
                        artists += Artist(id = id, name = value.trim())
                    }

                    is JSONObject -> {
                        val name = value.optString("name")
                            .ifBlank { value.optString("artist") }
                            .trim()

                        if (name.isNotEmpty()) {
                            artists += Artist(
                                id = id,
                                name = name,
                                browseId = value.optString("browseId")
                                    .ifBlank { value.optString("channelId") }
                                    .takeIf { it.isNotBlank() },
                                url = value.optString("url").takeIf { it.isNotBlank() },
                                songs = parseSongs(value.optJSONArray("songs"), name),
                                newVideoIds = parseStringList(value.optJSONArray("newVideoIds"), 10),
                            )
                        }
                    }
                }
            }

            return artists.sortedBy { it.name.lowercase() }
        }
    }

    private fun parseStringList(arr: org.json.JSONArray?, max: Int): List<String> {
        if (arr == null) return emptyList()
        val out = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val v = arr.optString(i).takeIf { it.isNotBlank() } ?: continue
            out += v
            if (out.size >= max) break
        }
        return out
    }

    private fun parseSongs(arr: org.json.JSONArray?, artistName: String): List<StoredSong> {
        if (arr == null) return emptyList()
        val out = mutableListOf<StoredSong>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val videoId = o.optString("videoId").ifBlank { o.optString("id") }.trim()
            val title = o.optString("title").ifBlank { o.optString("name") }.trim()
            if (videoId.isBlank() || title.isBlank()) continue
            out += StoredSong(
                videoId = videoId,
                title = title,
                artist = o.optString("artist").ifBlank { artistName },
                uploader = o.optString("uploader").takeIf { it.isNotBlank() },
                url = o.optString("url").takeIf { it.isNotBlank() }
                    ?: "https://music.youtube.com/watch?v=$videoId",
                publishedAtMillis = if (o.has("publishedAtMillis") && !o.isNull("publishedAtMillis")) o.optLong("publishedAtMillis") else null,
                durationSeconds = o.optLong("durationSeconds", -1),
            )
            if (out.size >= 10) break
        }
        return out
    }
}
