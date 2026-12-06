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
                            )
                        }
                    }
                }
            }

            return artists.sortedBy { it.name.lowercase() }
        }
    }
}
