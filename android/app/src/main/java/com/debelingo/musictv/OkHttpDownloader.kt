package com.debelingo.musictv

import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response

/** Implementación mínima del Downloader de NewPipe sobre OkHttp. */
class OkHttpDownloader(
    // Timeouts explícitos: sin ellos una petición colgada bloqueaba el arranque.
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
        .writeTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
        .callTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
        .build(),
) : Downloader() {

    companion object {
        /** Cabeceras de la última petición a YouTube; se reutilizan al pedir
         *  el stream de audio desde ExoPlayer para no provocar 403 por UA distinto. */
        @Volatile
        var lastRequestHeaders: Map<String, String> = emptyMap()
            private set
    }

    override fun execute(request: Request): Response {
        val playbackHeaders = listOf("User-Agent", "Referer")
            .mapNotNull { name -> request.headers()[name]?.firstOrNull()?.let { name to it } }
            .toMap()
        if (playbackHeaders.isNotEmpty()) lastRequestHeaders = playbackHeaders
        val method = request.httpMethod()
        val contentType = request.headers()["Content-Type"]
            ?.firstOrNull()
            ?.toMediaTypeOrNull()

        val body = if (method == "GET" || method == "HEAD") {
            null
        } else {
            (request.dataToSend() ?: ByteArray(0)).toRequestBody(contentType)
        }

        val builder = okhttp3.Request.Builder()
            .url(request.url())
            .method(method, body)

        request.headers().forEach { (name, values) ->
            values.forEach { value -> builder.addHeader(name, value) }
        }

        client.newCall(builder.build()).execute().use { response ->
            return Response(
                response.code,
                response.message,
                response.headers.toMultimap(),
                response.body?.string() ?: "",
                request.url(),
            )
        }
    }
}
