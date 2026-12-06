package com.debelingo.musictv

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Construye la cola de [TOTAL] canciones.
 *
 * - Recoge canciones recientes por artista (filtradas por canal si hay `browseId`).
 * - Lee la fecha exacta (`publishDate`) por canción vía innertube.
 * - Reparte [TOTAL] proporcionalmente entre artistas: `base = TOTAL/N`,
 *   `resto = TOTAL % N`; los `resto` artistas más nuevos reciben +1.
 *   Si N > TOTAL, se quedan los TOTAL artistas más nuevos.
 * - Dedupe por videoId.
 * - Ordena la cola final por fecha descendente → la canción más nueva primero.
 */
object QueueBuilder {
    const val TOTAL = 100
    private const val PER_ARTIST = 10
    private const val ARTIST_CONCURRENCY = 1
    // Un artista lento/colgado no debe bloquear toda la cola (Mi Box 2 GB).
    private const val PER_ARTIST_TIMEOUT_MS = 30_000L

    suspend fun build(artists: List<Artist>, total: Int = TOTAL): List<Track> = coroutineScope {
        if (artists.isEmpty()) return@coroutineScope emptyList()

        // Topo de concurrencia. `Semaphore(1)` = artistas secuenciales en
        // Mi Box 1ª gen / 2 GB (antes `Semaphore(4)` causaba presión de memoria).
        // Canciones secuenciales por artista (`artistTracks`); `PER_ARTIST=10`.
        val limiter = Semaphore(ARTIST_CONCURRENCY)
        val perArtist = artists
            .map { artist ->
                async(Dispatchers.IO) {
                    limiter.withPermit {
                        // Cualquier fallo de UN artista (red, parseo, OOM recuperable)
                        // lo descarta y sigue con el resto: nunca tumba la cola.
                        withTimeoutOrNull(PER_ARTIST_TIMEOUT_MS) {
                            runCatching { artistTracks(artist) }
                                .onFailure { Log.e("MusicTv", "artistTracks ${artist.name}", it) }
                                .getOrDefault(emptyList())
                        } ?: emptyList()
                    }
                }
            }
            .awaitAll()

        val available = perArtist
            .filter { it.isNotEmpty() }
            .sortedByDescending { it.first().publishedAtMillis ?: 0L }

        val m = if (available.size > total) total else available.size
        if (m == 0) return@coroutineScope emptyList()

        val selectedArtists = available.take(m)
        val base = total / m
        val rest = total % m

        val selected = mutableListOf<Track>()
        selectedArtists.forEachIndexed { index, tracks ->
            val quota = base + (if (index < rest) 1 else 0)
            selected += tracks.take(quota)
        }

        // Dedupe por videoId conservando el orden.
        val deduped = LinkedHashMap<String, Track>()
        selected.forEach { if (it.videoId.isNotBlank()) deduped.putIfAbsent(it.videoId, it) }

        // Orden global por novedad (más reciente primero).
        deduped.values.sortedByDescending { it.publishedAtMillis ?: 0L }
    }

    private suspend fun artistTracks(artist: Artist): List<Track> {
        // Songs precomputadas (GitHub Action diario, máx. PER_ARTIST). `songs[0]`
        // = más nueva del artista. Si no hay, se cae al scrape actual.
        if (artist.songs.isNotEmpty()) {
            return artist.songs
                .sortedByDescending { it.publishedAtMillis ?: 0L }
                .take(PER_ARTIST)
                .map { song ->
                    Track(
                        videoId = song.videoId,
                        title = song.title,
                        artist = artist.name,
                        uploader = song.uploader ?: song.artist ?: artist.name,
                        videoUrl = song.url ?: "https://music.youtube.com/watch?v=${song.videoId}",
                        durationSeconds = song.durationSeconds,
                        publishedAtMillis = song.publishedAtMillis,
                    )
                }
        }

        val hits = runCatching { YtMusic.songsForArtist(artist, limit = PER_ARTIST) }
            .getOrElse { emptyList() }

        val unique = hits.distinctBy { Innertube.videoId(it.url) ?: it.url }

        // Secuencial (no lanzar una corrutina por canción) para no reventar
        // la memoria en dispositivos de 2 GB (Mi Box 1ª gen) ni saturar red.
        val tracks = unique.map { hit ->
            val videoId = Innertube.videoId(hit.url)
            Track(
                videoId = videoId ?: hit.url,
                title = hit.title,
                artist = artist.name,
                uploader = hit.uploader,
                videoUrl = hit.url,
                durationSeconds = hit.durationSeconds,
                publishedAtMillis = videoId?.let { Innertube.publishDateMillis(it) },
            )
        }

        return tracks.sortedByDescending { it.publishedAtMillis ?: 0L }
    }
}
