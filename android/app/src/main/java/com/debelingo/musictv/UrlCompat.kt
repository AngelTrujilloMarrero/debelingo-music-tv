package com.debelingo.musictv

import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.Charset

/**
 * Reemplazo compatible con Android 8 de los métodos Java 10
 * `URLEncoder.encode(String, Charset)` / `URLDecoder.decode(String, Charset)`
 * (añadidos en API 33). El resto de la app (y NewPipeExtractor) los llama
 * directamente; un transform de Gradle redirige aquí esas invocaciones.
 */
object UrlCompat {
    @JvmStatic
    fun encode(s: String, charset: Charset): String = URLEncoder.encode(s, charset.name())

    @JvmStatic
    fun decode(s: String, charset: Charset): String = URLDecoder.decode(s, charset.name())
}
