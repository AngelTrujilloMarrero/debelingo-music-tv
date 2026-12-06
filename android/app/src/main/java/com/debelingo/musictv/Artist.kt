package com.debelingo.musictv

data class Artist(
    val id: String,
    val name: String,
    val browseId: String? = null,
    val url: String? = null,
    /** Canciones precomputadas (máx. 10, `songs[0]`=más nueva), p. ej. por GitHub Action. */
    val songs: List<StoredSong> = emptyList(),
    /** videoIds nuevos detectados por el último check; máx. 10. */
    val newVideoIds: List<String> = emptyList(),
)

data class StoredSong(
    val videoId: String,
    val title: String,
    val artist: String? = null,
    val uploader: String? = null,
    val url: String? = null,
    val publishedAtMillis: Long? = null,
    val durationSeconds: Long = -1,
)
