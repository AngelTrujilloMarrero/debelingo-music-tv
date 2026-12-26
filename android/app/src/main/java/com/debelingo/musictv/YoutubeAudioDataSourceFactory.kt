package com.debelingo.musictv

import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultHttpDataSource

/**
 * Aplica a las peticiones de ExoPlayer las cabeceras de la última extracción
 * de NewPipe (User-Agent/Referer). YouTube puede rechazar con 403 una URL de
 * audio si se pide con un User-Agent distinto al usado para resolverla.
 */
class YoutubeAudioDataSourceFactory : DataSource.Factory {
    override fun createDataSource(): DataSource =
        DefaultHttpDataSource.Factory()
            .setDefaultRequestProperties(OkHttpDownloader.lastRequestHeaders)
            .createDataSource()
}
