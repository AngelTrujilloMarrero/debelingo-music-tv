package com.debelingo.musictv

import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Fuente «Singles y EPs» de YouTube Music.
 *
 * En `music.youtube.com/channel/{UC…}` hay un shelf titulado «Singles y EPs»
 * cuyas entradas (`MPREb_…`, subtítulo «Single • AAAA») vienen **ordenadas por
 * fecha**. El botón «Más» apunta a `browseId=MPADUC…` +
 * `params=ggMIegYIAhoCAQI%3D`. NewPipe no expone esta pestaña (`tabs` vacío),
 * así que se extrae el `YTMUSIC_INITIAL_DATA` embebido, se decodifica `\xHH`.
 *
 * Por cada single se resuelve su pista principal (`videoId`) desde
 * `music.youtube.com/browse/MPREb_…`. La ordenación final por `publishDate`
 * sigue siendo la de [QueueBuilder]; aquí solo se recoge la lista.
 */
object SinglesAndEps {
    private const val SHELF = "Singles y EPs"
    private val SHELF_ALTS = listOf(SHELF, "Singles & EPs", "Singles and EPs", "Singles")
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    data class Single(val name: String, val browseId: String, val year: Int?)

    fun fetchSingles(artist: Artist, limit: Int = 30): List<Single> {
        val channelId = YtMusic.canonicalChannelId(artist.browseId)
            ?: YtMusic.channelIdFromUrl(artist.url)
            ?: return emptyList()

        // YouTube Music: shelf/sección «Singles y EPs» organizada por novedad.
        // `MPADUC…` es el browseId de esa sección; `MPADUC…?params=ggMIegYIAhoCAQI%3D`
        // es el destino de «Más». También funciona la página `/channel/UC…`.
        val mpad = if (channelId.startsWith("MPAD")) channelId else "MPAD$channelId"
        val urls = listOf(
            "https://music.youtube.com/browse/$mpad?params=ggMIegYIAhoCAQI%3D",
            "https://music.youtube.com/browse/$mpad?hl=es",
            "https://music.youtube.com/channel/$channelId?hl=es",
        )
        for (url in urls) {
            val html = httpGet(url) ?: continue
            val data = extractInitialData(html) ?: continue
            val parsed = parseSingles(data, limit)
            if (parsed.isNotEmpty()) return parsed
        }
        return emptyList()
    }

    /** Convierte la lista «Singles y EPs» en canciones reproducibles (videoId). */
    fun songsForArtist(artist: Artist, limit: Int = 30): List<SongHit> {
        val singles = fetchSingles(artist, limit)
        val hits = singles.mapNotNull { single ->
            val videoId = resolveSingleTrack(single.browseId) ?: return@mapNotNull null
            SongHit(
                title = single.name,
                uploader = artist.name,
                uploaderUrl = artist.url.orEmpty(),
                url = "https://music.youtube.com/watch?v=$videoId",
                durationSeconds = -1,
            )
        }
        return hits.distinctBy { it.url }
    }

    private fun resolveSingleTrack(browseId: String): String? {
        val html = httpGet("https://music.youtube.com/browse/$browseId?hl=es") ?: return null
        // La pista principal suele ser la primera con videoId. `\x22` escapado.
        val decoded = decodeXhh(html)
        Regex("\"videoId\":\"([A-Za-z0-9_-]{11})\"").find(decoded)?.let { return it.groupValues[1] }
        Regex("\"videoId\"\\s*:\\s*\"([A-Za-z0-9_-]{11})\"").find(decoded)?.let { return it.groupValues[1] }
        return null
    }

    /** `initialData.push({path:'/browse',..., data:'...'})`, `\xHH` escapado. */
    fun extractInitialData(html: String): String? {
        // YouTube: initialData.push({path..., data:'...'}) / data:"..." /
        // data:\x27...\x27 / data:\x22...\x22 ANTES de YTMUSIC_INITIAL_DATA.
        val pushIdx = html.lastIndexOf("initialData.push")
        val searchFrom = if (pushIdx >= 0) pushIdx else 0
        for (from in listOf(searchFrom, 0)) {
            extractDataString(html, from)?.let { return it }
        }
        return decodeXhh(html)
    }

    private fun extractDataString(html: String, from: Int): String? {
        var dataIdx = html.indexOf("data:", from)
        while (dataIdx >= 0) {
            var p = dataIdx + 5
            while (p < html.length && html[p].isWhitespace()) p++
            var startKey: String? = null
            var endKey: String? = null
            when {
                html.startsWith("\\x27", p) -> { startKey = "\\x27"; endKey = "\\x27" }
                html.startsWith("\\x22", p) -> { startKey = "\\x22"; endKey = "\\x22" }
                p < html.length && html[p] == '\'' -> { startKey = "'"; endKey = "'" }
                p < html.length && html[p] == '"' -> { startKey = "\""; endKey = "\"" }
            }
            if (startKey != null && endKey != null) {
                val start = p + startKey!!.length
                val end = html.indexOf(endKey!!, start)
                if (end >= 0) return decodeXhh(html.substring(start, end))
            }
            dataIdx = html.indexOf("data:", dataIdx + 5)
        }
        return null
    }

    /** `\xHH` escapado. */
    private fun decodeXhh(s: String): String =
        Regex("\\\\x([0-9A-Fa-f]{2})").replace(s) { m ->
            m.groupValues[1].toInt(16).toChar().toString()
        }

    /** Extrae las entradas `MPREb_…` del shelf «Singles y EPs», en orden. */
    fun parseSingles(data: String, limit: Int): List<Single> {
        val shelfStart = SHELF_ALTS
            .map { data.indexOf("\"$it\"") }
            .filter { it >= 0 }
            .minOrNull() ?: return emptyList()
        val regionEnd = (shelfStart + 200_000).coerceAtMost(data.length)
        val region = data.substring(shelfStart, regionEnd)

        val out = mutableListOf<Single>()
        val seen = mutableSetOf<String>()
        // Cada tarjeta es un musicTwoRowItemRenderer.
        val blocks = region.split("\"musicTwoRowItemRenderer\"")
        // "title":{"runs":[{"text":"NAME"...
        val titleRe = Regex("\"title\":\\{\"runs\":\\[\\{\"text\":\"([^\"]*)\"")
        val titleReSpaced = Regex("\"title\":\\{\\s*\"runs\":\\[\\{\\s*\"text\":\"([^\"]*)\"")
        val idRe = Regex("\"browseEndpoint\":\\{\\s*\"browseId\":\"(MPREb_[A-Za-z0-9_-]+)\"")
        val yearRe = Regex("\"subtitle\":\\{[\\s\\S]*?(\\d{4})")
        for (i in 1 until blocks.size) {
            val block = blocks[i]
            val id = idRe.find(block)?.groupValues?.get(1) ?: continue
            if (id == "MPAD" || id in seen) continue
            val name = (titleReSpaced.find(block) ?: titleRe.find(block))
                ?.groupValues?.get(1)?.let { unescapeJson(it) }?.ifBlank { null } ?: continue
            if (name == "Más") continue
            seen += id
            val year = yearRe.find(block)?.groupValues?.get(1)?.toIntOrNull()
            out += Single(name = name, browseId = id, year = year)
            if (out.size >= limit) break
        }
        // Algunas páginas (`MPADUC`, `/channel`) usan musicResponsiveListItemRenderer.
        if (out.size < limit) {
            val blocks2 = region.split("\"musicResponsiveListItemRenderer\"")
            for (i in 1 until blocks2.size) {
                val block = blocks2[i]
                val id = idRe.find(block)?.groupValues?.get(1) ?: continue
                if (id == "MPAD" || id in seen) continue
                val name = Regex("\"text\":\"([^\"]+)\"")
                    .find(block)?.groupValues?.get(1)?.let { unescapeJson(it) }?.ifBlank { null } ?: continue
                if (name == "Más") continue
                seen += id
                val year = yearRe.find(block)?.groupValues?.get(1)?.toIntOrNull()
                out += Single(name = name, browseId = id, year = year)
                if (out.size >= limit) break
            }
        }
        return out
    }

    private fun unescapeJson(s: String): String =
        s.replace("\\\"", "\"").replace("\\\\", "\\").replace("\\/", "/")

    private fun httpGet(url: String): String? = runCatching {
        val req = Request.Builder().url(url)
            .header(
                "User-Agent",
                "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36",
            )
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@runCatching null
            resp.body?.string()
        }
    }.getOrNull()
}
