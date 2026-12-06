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
        // Si la web guardó el canal (UC…), nos quedamos con sus resultados.
        // Así un «Daft Punk» cualquiera no se confunde con el canal Topic.
        val fromChannel = channelId
            ?.takeIf { it.isNotBlank() }
            ?.let { id -> items.filter { it.uploaderUrl?.contains(id) == true } }
            .orEmpty()

        return (fromChannel.ifEmpty { items })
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

    /**
     * Canciones de un artista, filtradas por canal si la web guardó `browseId`,
     * deduplicadas por videoId. (La fecha se añade luego en QueueBuilder.)
     */
    fun songsForArtist(artist: Artist, limit: Int = 30): List<SongHit> {
        // Fuente: búsqueda MUSIC_SONGS en YouTube Music filtrada por canal.
        // (SinglesAndEps extrae el shelf «Singles y EPs»; ver docs. La
        // ordenación final por publishDate real la hace QueueBuilder.)
        return searchSongs(
            artistName = artist.name,
            limit = limit,
            channelId = artist.browseId ?: channelIdFromUrl(artist.url),
        )
    }

    fun channelIdFromUrl(url: String?): String? {
        if (url.isNullOrBlank()) return null
        Regex("/channel/(UC[A-Za-z0-9_-]+)").find(url)?.let { return it.groupValues[1] }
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

    fun normalize(value: String): String = value
        .lowercase()
        .replace(Regex("[^a-z0-9áéíóúüñ ]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()
}
