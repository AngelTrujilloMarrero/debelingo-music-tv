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
 * Construye la cola con las canciones de los **últimos 2 años naturales**:
 * desde el 1 de enero del año anterior al actual (p. ej. en 2026, desde
 * 2025-01-01 UTC). Sin tope de total ni reparto proporcional: entran todas
 * las distintas (máx. [PER_ARTIST] por artista) publicadas en YouTube en esa
 * ventana, ordenadas globalmente de más reciente a más vieja.
 *
 * - Recoge canciones recientes por artista (guardadas por el cron o búsqueda
 *   filtrada por canal si hay `browseId`).
 * - Solo cuentan las que tienen fecha de publicación (`publishedAtMillis`)
 *   dentro de la ventana; sin fecha o anteriores quedan fuera.
 * - Dedupe por videoId conservando la más reciente.
 * - Excluye los `videoId` marcados como «No me gusta» en esta TV (lista negra
 *   local), para que no vuelvan a entrar al reconstruir la cola.
 */
object QueueBuilder {
    private const val PER_ARTIST = 10
    private const val ARTIST_CONCURRENCY = 1
    // Un artista lento/colgado no debe bloquear toda la cola (Mi Box 2 GB).
    private const val PER_ARTIST_TIMEOUT_MS = 30_000L

    /** 00:00 UTC del 1 de enero del año anterior al actual. */
    fun windowStartMillis(nowMillis: Long = System.currentTimeMillis()): Long {
        val cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"))
        cal.timeInMillis = nowMillis
        cal.set(java.util.Calendar.YEAR, cal.get(java.util.Calendar.YEAR) - 1)
        cal.set(java.util.Calendar.MONTH, java.util.Calendar.JANUARY)
        cal.set(java.util.Calendar.DAY_OF_MONTH, 1)
        cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
        cal.set(java.util.Calendar.MINUTE, 0)
        cal.set(java.util.Calendar.SECOND, 0)
        cal.set(java.util.Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    suspend fun build(
        artists: List<Artist>,
        excludedVideoIds: Set<String> = emptySet(),
    ): List<Track> = coroutineScope {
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

        // Ventana: últimos 2 años naturales (año actual + anterior completo).
        // Sin fecha de publicación en YouTube no se puede garantizar que esté
        // dentro de la ventana, así que esas canciones quedan fuera.
        val cutoff = windowStartMillis()
        val inWindow = perArtist.flatten()
            .filter { it.publishedAtMillis != null && it.publishedAtMillis!! >= cutoff }
            .sortedByDescending { it.publishedAtMillis ?: 0L }

        // Dedupe por videoId conservando la aparición más reciente.
        val deduped = LinkedHashMap<String, Track>()
        inWindow.forEach { if (it.videoId.isNotBlank()) deduped.putIfAbsent(it.videoId, it) }

        deduped.values.filterNot { it.videoId in excludedVideoIds }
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
