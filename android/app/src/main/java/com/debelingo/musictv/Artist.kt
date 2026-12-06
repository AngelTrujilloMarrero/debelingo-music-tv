package com.debelingo.musictv

data class Artist(
    val id: String,
    val name: String,
    val browseId: String? = null,
    val url: String? = null,
)
