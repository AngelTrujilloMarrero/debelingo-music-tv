package com.debelingo.musictv

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.time.Instant
import java.time.OffsetDateTime
import java.util.concurrent.TimeUnit

/**
 * Endpoint interno de YouTube (innertube) usado solo para leer la fecha de
 * publicación (`publishDate`) de una canción. No requiere backend ni clave
 * de Google Cloud: la clave integrada es la que usa el propio cliente web.
 */
object Innertube {
    private const val API_KEY = "AIzaSyAO_FJ2SlqU8Q4STEHLGCilw_Y9_11qcW8"
    private const val PLAYER_URL = "https://www.youtube.com/youtubei/v1/player?key=$API_KEY"
    private val JSON = "application/json".toMediaType()

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    fun publishDateMillis(videoId: String): Long? {
        if (videoId.isBlank()) return null
        val body = JSONObject()
            .put(
                "context",
                JSONObject().put(
                    "client",
                    JSONObject()
                        .put("clientName", "WEB")
                        .put("clientVersion", "2.20240101.00.00")
                        .put("hl", "es")
                        .put("gl", "ES"),
                ),
            )
            .put("videoId", videoId)
            .toString()

        val request = Request.Builder()
            .url(PLAYER_URL)
            .post(body.toRequestBody(JSON))
            .header("Content-Type", "application/json")
            .build()

        return runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@runCatching null
                val json = JSONObject(response.body?.string().orEmpty())
                val micro = json
                    .optJSONObject("microformat")
                    ?.optJSONObject("playerMicroformatRenderer")
                    ?: return@runCatching null
                val raw = micro.optString("publishDate")
                    .ifBlank { micro.optString("uploadDate") }
                    .ifBlank { return@runCatching null }
                parseIso(raw)
            }
        }.getOrNull()
    }

    fun parseIso(raw: String): Long? = runCatching {
        OffsetDateTime.parse(raw).toInstant().toEpochMilli()
    }.getOrNull() ?: runCatching { Instant.parse(raw).toEpochMilli() }.getOrNull()

    fun videoId(videoUrl: String): String? {
        Regex("[?&]v=([A-Za-z0-9_-]{11})").find(videoUrl)?.let { return it.groupValues[1] }
        Regex("/(?:watch|embed)/([A-Za-z0-9_-]{11})").find(videoUrl)?.let { return it.groupValues[1] }
        return null
    }
}
