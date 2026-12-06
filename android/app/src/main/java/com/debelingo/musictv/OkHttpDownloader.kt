package com.debelingo.musictv

import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response

/** Implementación mínima del Downloader de NewPipe sobre OkHttp. */
class OkHttpDownloader(
    private val client: OkHttpClient = OkHttpClient(),
) : Downloader() {

    override fun execute(request: Request): Response {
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
