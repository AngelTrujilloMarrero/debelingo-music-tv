package com.debelingo.musictv

/** Una canción ya resuelta a su entrada de cola, con fecha de publicación. */
data class Track(
    val videoId: String,
    val title: String,
    val artist: String,
    val uploader: String,
    val videoUrl: String,
    val durationSeconds: Long,
    /** `publishDate` (ISO-8601) en ms UTC; null si YouTube no lo expone. */
    val publishedAtMillis: Long?,
)
