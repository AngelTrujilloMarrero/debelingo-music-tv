package com.debelingo.musictv

import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.StreamInfoItem

data class SongHit(
    val title: String,
    val uploader: String,
    val uploaderUrl: String,
    val url: String,
    val durationSeconds: Long,
)

/** Vídeo de baja resolución para el fondo animado (sin audio). */
data class BackgroundVideo(
    val url: String,
    val durationSeconds: Long,
)

/**
 * Spike: busca canciones en YouTube Music y resuelve la URL de audio.
 *
 * Nota: de momento coge la primera coincidencia de la búsqueda. La selección
 * real de "últimas canciones" por artista (álbumes/singles ordenados por
 * fecha) es el siguiente paso, no parte de este spike.
 */
object YtMusic {

    fun init() {
        NewPipe.init(OkHttpDownloader(), Localization("es", "ES"))
    }

    fun searchSongs(
        artistName: String,
        limit: Int = 10,
        channelId: String? = null,
    ): List<SongHit> {
        val service = ServiceList.YouTube
        val handler = service.searchQHFactory.fromQuery(
            artistName,
            listOf(YoutubeSearchQueryHandlerFactory.MUSIC_SONGS),
            "",
        )
        val extractor = service.getSearchExtractor(handler)
        extractor.fetchPage()

        val items = extractor.initialPage.items.filterIsInstance<StreamInfoItem>()
        val selectedChannelId = canonicalChannelId(channelId)

        // Si la web guardó el canal (UC…), FILTRO ESTRICTO por ese canal.
        // Antes `fromChannel.ifEmpty { items }` caía a resultados sin filtrar →
        // mezclaba artistas homónimos. Con canal seleccionado NO hay fallback a
        // `items`; si no hay coincidencias, ese artista no aporta canciones.
        val fromChannel = if (selectedChannelId == null) {
            items
        } else {
            items.filter { belongsToChannel(it.uploaderUrl.orEmpty(), selectedChannelId) }
        }

        if (android.util.Log.isLoggable("MusicTv", android.util.Log.DEBUG)) {
            android.util.Log.d(
                "MusicTv",
                "searchSongs artist=$artistName channel=$selectedChannelId items=${items.size} kept=${fromChannel.size} " +
                    "uploaderUrls=${items.map { it.uploaderUrl.orEmpty() }.filter { it.isNotBlank() }.take(5)}",
            )
        }

        return fromChannel
            .take(limit)
            .map {
                SongHit(
                    title = it.name,
                    uploader = it.uploaderName,
                    uploaderUrl = it.uploaderUrl.orEmpty(),
                    url = it.url,
                    durationSeconds = it.duration,
                )
            }
    }

    private fun belongsToChannel(uploaderUrl: String, channelId: String): Boolean {
        if (uploaderUrl.isBlank()) return false
        val u = uploaderUrl.trim()
        val id = channelId.trim()
        return u.contains(id) ||
            u.contains("channel/$id", ignoreCase = true) ||
            u.substringAfterLast('/').equals(id, ignoreCase = true)
    }

    /**
     * Canciones de un artista, filtradas por canal si la web guardó `browseId`,
     * deduplicadas por videoId. (La fecha se añade luego en QueueBuilder.)
     */
    fun songsForArtist(artist: Artist, limit: Int = 30): List<SongHit> {
        val channelId = canonicalChannelId(artist.browseId)
            ?: channelIdFromUrl(artist.url)
            ?: channelIdFromUrl(artist.browseId)

        // NOTA Mi Box 1ª gen (2 GB): NO se scrapea «Singles y EPs» en la TV.
        // Ese HTML (~1 MB/artista + parseo + una página por single) causaba
        // presión de memoria/OOM al arrancar («Comprobando novedades…» y peta).
        // Las canciones precomputadas llegan en `artist.songs` (cron diario
        // `new-songs` + backfill local); aquí solo queda el fallback ligero:
        // búsqueda MUSIC_SONGS filtrada estrictamente por canal.
        return searchSongs(
            artistName = artist.name,
            limit = limit,
            channelId = channelId,
        )
    }

    fun channelIdFromUrl(url: String?): String? = canonicalChannelId(url)

    /** `UC…`, `MPADUC…`, `/channel/UC…`, `/browse/MPADUC…`, `MPADUC…?params=…` → `UC…`. */
    fun canonicalChannelId(raw: String?): String? {
        val value = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
        // Canal MPADUC → UC (MPAD + UC + 22). No confundir `MPADUC` con `MPREb_`.
        Regex("MPAD(UC[A-Za-z0-9_-]{22})").find(value)?.let { return it.groupValues[1] }
        Regex("(?:/channel/|/browse/|^)(UC[A-Za-z0-9_-]{22})").find(value)?.let { return it.groupValues[1] }
        // Compatibilidad con IDs no-22 que ya funcionaban.
        Regex("MPAD(UC[A-Za-z0-9_-]+)").find(value)?.let { return it.groupValues[1] }
        Regex("(?:/channel/|/browse/|^)(UC[A-Za-z0-9_-]+)").find(value)?.let { return it.groupValues[1] }
        if (value.startsWith("MPADUC")) return "UC" + value.removePrefix("MPADUC").substringBefore('?')
        return null
    }

    fun resolveAudio(videoUrl: String): String {
        val service = ServiceList.YouTube
        val extractor = service.getStreamExtractor(videoUrl)
        extractor.fetchPage()

        val audio = extractor.audioStreams
        check(audio.isNotEmpty()) { "YouTube no devolvió pistas de audio" }

        val m4a = audio.filter { it.format == MediaFormat.M4A }
        val chosen = (m4a.ifEmpty { audio }).maxByOrNull { it.averageBitrate }
            ?: error("Sin pista de audio utilizable")

        return chosen.url ?: error("La pista de audio no tiene URL")
    }

    /**
     * Vídeo de baja resolución para el fondo en bucle (Opción C).
     * Prefiere video-only MP4 H.264 y la altura más pequeña (144–360p) para
     * que la Mi Box de 2 GB no sufra decodificando el videoclip.
     */
    fun resolveBackgroundVideo(videoUrl: String): BackgroundVideo? {
        val service = ServiceList.YouTube
        val extractor = service.getStreamExtractor(videoUrl)
        extractor.fetchPage()

        val usable = (extractor.videoOnlyStreams + extractor.videoStreams)
            .filter { it.format == MediaFormat.MPEG_4 }
            .filter { !it.url.isNullOrBlank() }
        if (usable.isEmpty()) return null

        // H.264 primero (mejor soporte por hardware en la Mi Box).
        val avc = usable.filter { it.codec?.contains("avc", ignoreCase = true) == true }
        val pool = avc.ifEmpty { usable }
        val chosen = pool.filter { it.height in 1..360 }.minByOrNull { it.height }
            ?: pool.filter { it.height > 0 }.minByOrNull { it.height }
            ?: pool.first()
        val url = chosen.url ?: return null
        val duration = runCatching { extractor.length }.getOrDefault(0L).coerceAtLeast(0L)
        return BackgroundVideo(url, duration)
    }

    fun normalize(value: String): String = value
        .lowercase()
        .replace(Regex("[^a-z0-9áéíóúüñ ]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()
}
