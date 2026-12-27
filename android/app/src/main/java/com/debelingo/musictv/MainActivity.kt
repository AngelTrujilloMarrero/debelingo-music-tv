@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.debelingo.musictv

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // TV siempre en horizontal; en móvil se respeta la orientación del
        // dispositivo (vertical o horizontal) sin forzar landscape.
        val isTv = packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) ||
            (resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK) ==
                Configuration.UI_MODE_TYPE_TELEVISION
        if (isTv) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        enableEdgeToEdge()
        setContent {
            MusicTvTheme {
                PlayerScreen(onClose = { finishAndRemoveTask() })
            }
        }
    }
}

@Composable
private fun PlayerScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var artists by remember { mutableStateOf(emptyList<Artist>()) }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }

    var queue by remember { mutableStateOf(emptyList<Track>()) }
    var index by remember { mutableStateOf(0) }
    var status by remember { mutableStateOf("Comprobando novedades…") }
    var working by remember { mutableStateOf(true) }
    var isPlaying by remember { mutableStateOf(false) }
    // Modo aleatorio: siguiente canción al azar entre todas las de la cola.
    var aleatorio by remember { mutableStateOf(false) }
    // Minutero: posición actual y duración de la pista en curso.
    var positionMs by remember { mutableStateOf(0L) }
    var durationMs by remember { mutableStateOf(0L) }

    // «No me gusta»: lista negra LOCAL (la TV nunca escribe en Firebase).
    val dislikedStore = remember { DislikedSongsStore(context) }
    var disliked by remember { mutableStateOf(dislikedStore.all()) }
    // Deshacer temporal: se ofrece en el mismo hueco del botón para no perder
    // el foco del mando. Se caduca a los 8 s.
    var undo by remember { mutableStateOf<DislikeUndo?>(null) }
    var screen by remember { mutableStateOf(PlayerScreenKind.Player) }
    val descartadosFocus = remember { FocusRequester() }

    // Auto-actualización (estilo PerenkeGain): GitHub Releases + instalar APK.
    var updateInfo by remember { mutableStateOf<UpdateChecker.UpdateInfo?>(null) }
    var updating by remember { mutableStateOf(false) }
    var updateMessage by remember { mutableStateOf<String?>(null) }

    val player = remember {
        ExoPlayer.Builder(context)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(context)
                    .setDataSourceFactory(YoutubeAudioDataSourceFactory()),
            )
            .build().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                        .setUsage(C.USAGE_MEDIA)
                        .build(),
                    true,
                )
            }
    }

    // Fondo (Opción C): segundo reproductor mudo con un fragmento en bucle.
    val videoPlayer = remember {
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(context)
                    .setDataSourceFactory(YoutubeAudioDataSourceFactory()),
            )
            .build().apply {
                setAudioAttributes(AudioAttributes.DEFAULT, false)
                volume = 0f
                repeatMode = Player.REPEAT_MODE_ONE
                playWhenReady = false
                // Si el respaldo usa un stream muxed, no decodificar su audio.
                trackSelectionParameters = trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                    .build()
            }
    }
    // En móvil, reproducción en servicio en primer plano (con wake/Wi-Fi lock
    // en PlaybackForegroundService) para que el autoavance funcione con la
    // pantalla apagada. En TV no hace falta notificación persistente.
    val foregroundPlayback = remember {
        !context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
    }
    fun startBackgroundPlayback() {
        if (foregroundPlayback) PlaybackForegroundService.start(context)
    }
    fun stopBackgroundPlayback() {
        if (foregroundPlayback) PlaybackForegroundService.stop(context)
    }

    // Evita que un vídeo resuelto tarde pise la pista nueva.
    val backgroundRequest = remember { AtomicInteger(0) }

    // Serializa la carga de audio: cancela la resolución anterior y descarta
    // resultados obsoletos para que dos `setMediaItem` no compitan en ExoPlayer.
    val playRequest = remember { AtomicInteger(0) }
    val playJob = remember { AtomicReference<Job?>(null) }
    // Reintentos acotados por canción si el stream falla (403 / URL caducada).
    val retryCounts = remember { mutableMapOf<String, Int>() }
    var consecutiveErrors by remember { mutableStateOf(0) }
    var resolveFailures by remember { mutableStateOf(0) }

    // Valores actuales para usar dentro de listeners no-composables.
    val queueRef = rememberUpdatedState(queue)
    val indexRef = rememberUpdatedState(index)
    val aleatorioRef = rememberUpdatedState(aleatorio)

    // suspend fun no se puede usar como método local referenciado dentro de listener;
    // la lógica de reproducción se expone con corrutinas.
    // Siguiente índice: secuencial o aleatorio entre todas (`aleatorio`).
    fun nextIndex(current: Int): Int {
        val size = queueRef.value.size
        if (size <= 1) return current
        if (!aleatorioRef.value) return current + 1
        var n = kotlin.random.Random.nextInt(size)
        if (n == ((current % size) + size) % size) n = (n + 1) % size // evitar repetir la actual
        return n
    }

    fun prevIndex(current: Int): Int {
        val size = queueRef.value.size
        if (size <= 1) return current
        return current - 1  // `playIndex` envuelve con modulo; no hay historial de shuffle
    }

    fun playIndex(target: Int) {
        startBackgroundPlayback()
        playJob.get()?.cancel()
        val request = playRequest.incrementAndGet()
        val job = scope.launch {
            val q = queue
            Log.d("MusicTv", "playIndex target=$target size=${q.size} request=$request")
            if (q.isEmpty()) {
                stopBackgroundPlayback()
                return@launch
            }
            val n = ((target % q.size) + q.size) % q.size
            index = n
            val track = q[n]
            positionMs = 0L
            durationMs = (track.durationSeconds.coerceAtLeast(0L)) * 1000L
            // Corta el fondo anterior y marca esta petición como la vigente.
            val videoRequest = backgroundRequest.incrementAndGet()
            videoPlayer.stop()
            videoPlayer.clearMediaItems()
            working = true
            status = "Cargando…"
            val audio = withContext(Dispatchers.IO) {
                runCatching { YtMusic.resolveAudio(track.videoUrl) }
                    .onFailure { Log.e("MusicTv", "No se pudo resolver audio", it) }
                    .getOrNull()
            }
            // Una petición más reciente (botón, autoavance o reintento) dejó
            // obsoleta esta resolución: no tocar el reproductor.
            if (request != playRequest.get() || !isActive) return@launch
            Log.d("MusicTv", "resolved audio=${audio?.take(40)} track=${track.title}")
            if (audio == null) {
                // Sin red, encadenar saltos sin pausa recorrería toda la cola
                // en segundos: acotar fallos y esperar antes del siguiente.
                resolveFailures += 1
                if (resolveFailures >= 5) {
                    working = false
                    status = "Sin conexión. Comprueba la red y pulsa Seguir."
                    stopBackgroundPlayback()
                    return@launch
                }
                delay(1_500L)
                if (request != playRequest.get() || !isActive) return@launch
                if (q.size <= 1) {
                    working = false
                    status = "No se pudo cargar esta canción."
                    stopBackgroundPlayback()
                    return@launch
                }
                playIndex(n + 1)
                return@launch
            }
            resolveFailures = 0
            working = false
            status = "Sonando"
            // Limpia STATE_ENDED y errores previos: sin este stop(), play()
            // puede ser un no-op y dejar la canción en silencio.
            player.stop()
            player.setMediaItem(
                MediaItem.Builder()
                    .setUri(audio)
                    .setMediaId(track.videoId)
                    .build(),
            )
            player.prepare()
            player.play()

            // El fondo se resuelve aparte para no retrasar el audio.
            scope.launch {
                val background = withContext(Dispatchers.IO) {
                    runCatching { YtMusic.resolveBackgroundVideo(track.videoUrl) }
                        .onFailure { Log.e("MusicTv", "No se pudo resolver vídeo de fondo", it) }
                        .getOrNull()
                } ?: return@launch
                if (backgroundRequest.get() != videoRequest) return@launch
                val (startMs, endMs) = backgroundClip(background.durationSeconds)
                val item = MediaItem.Builder()
                    .setUri(background.url)
                    .apply {
                        if (endMs > startMs) {
                            setClippingConfiguration(
                                MediaItem.ClippingConfiguration.Builder()
                                    .setStartPositionMs(startMs)
                                    .setEndPositionMs(endMs)
                                    .build(),
                            )
                        }
                    }
                    .build()
                videoPlayer.setMediaItem(item)
                videoPlayer.prepare()
                if (player.isPlaying) videoPlayer.play()
            }
        }
        playJob.set(job)
    }

    /** Descarta la canción actual, la saca de la cola y pasa a la siguiente. */
    fun dislikeCurrent() {
        val track = queue.getOrNull(index) ?: return
        if (working || dislikedStore.contains(track.videoId)) return

        // Elegir el siguiente sobre la cola YA sin la canción descartada:
        // en secuencial es la que estaba justo detrás; en aleatorio, una
        // cualquier de las restantes (no puede repetir la actual porque ya no está).
        val remaining = queue.filterNot { it.videoId == track.videoId }
        val nextVideoId = if (aleatorio) {
            remaining.randomOrNull()?.videoId
        } else {
            (remaining.getOrNull(index) ?: remaining.firstOrNull())?.videoId
        }

        dislikedStore.add(
            DislikedSong(
                videoId = track.videoId,
                title = track.title,
                artist = track.artist,
                uploader = track.uploader,
                videoUrl = track.videoUrl,
                durationSeconds = track.durationSeconds,
                publishedAtMillis = track.publishedAtMillis,
                dislikedAt = System.currentTimeMillis(),
            ),
        )
        disliked = dislikedStore.all()
        undo = DislikeUndo(track = track, position = index)
        queue = remaining
        player.pause()
        status = "Tema descartado"
        if (nextVideoId == null) {
            player.stop()
            videoPlayer.stop()
            stopBackgroundPlayback()
            working = false
            status = "No quedan canciones. Revisa «Descartados» para recuperarlas."
        } else {
            playIndex(remaining.indexOfFirst { it.videoId == nextVideoId })
        }
    }

    /** Revierte el último descarte y devuelve la canción a su posición. */
    fun undoDislike() {
        val pending = undo ?: return
        dislikedStore.remove(pending.track.videoId)
        disliked = dislikedStore.all()
        val restored = queue.toMutableList()
        restored.add(pending.position.coerceIn(0, restored.size), pending.track)
        queue = restored.toList()
        // Mantener el índice apuntando a lo que suena ahora (puede haber
        // cambiado de tema durante la ventana de deshacer).
        player.currentMediaItem?.mediaId?.let { playingId ->
            val i = queue.indexOfFirst { it.videoId == playingId }
            if (i >= 0) index = i
        }
        undo = null
        status = "Sonando"
    }

    /** Restaura un tema desde la pantalla «Descartados» y lo reinserta por fecha. */
    fun restoreDisliked(videoId: String) {
        val song = disliked.firstOrNull { it.videoId == videoId } ?: return
        dislikedStore.remove(videoId)
        disliked = dislikedStore.all()
        if (queue.any { it.videoId == videoId }) return
        val track = song.toTrack()
        val restored = queue.toMutableList()
        var pos = restored.indexOfFirst {
            (it.publishedAtMillis ?: 0L) < (track.publishedAtMillis ?: 0L)
        }
        if (pos < 0) pos = restored.size
        restored.add(pos, track)
        queue = restored.toList()
        if (pos <= index) index += 1
    }

    LaunchedEffect(undo) {
        if (undo == null) return@LaunchedEffect
        delay(8_000L)
        undo = null
    }

    // Al volver de «Descartados», devolver el foco a su botón.
    LaunchedEffect(screen) {
        if (screen == PlayerScreenKind.Player) runCatching { descartadosFocus.requestFocus() }
    }

    DisposableEffect(Unit) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    val d = player.duration
                    if (d > 0) durationMs = d
                    consecutiveErrors = 0
                    player.currentMediaItem?.mediaId?.let { retryCounts.remove(it) }
                }
                if (playbackState == Player.STATE_ENDED) {
                    // Solo autoavanza si no hay otra carga en vuelo y terminó la
                    // canción seleccionada: evita saltar una pista por un evento
                    // STATE_ENDED obsoleto.
                    if (playJob.get()?.isActive == true) return
                    val endedId = player.currentMediaItem?.mediaId
                    val selectedId = queueRef.value.getOrNull(indexRef.value)?.videoId
                    if (endedId != null && endedId != selectedId) {
                        val i = queueRef.value.indexOfFirst { it.videoId == endedId }
                        if (i >= 0) index = i
                    }
                    playIndex(nextIndex(indexRef.value))
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (playing) videoPlayer.play() else videoPlayer.pause()
                Log.d("MusicTv", "onIsPlayingChanged=$playing")
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                Log.e("MusicTv", "onPlayerError ${error.errorCodeName}: ${error.message}", error)
                // Un 403 o una URL caducada deja el reproductor parado sin
                // autoavance. Reintenta la MISMA canción con una URL fresca y,
                // si persiste, pasa a la siguiente respetando el modo.
                val selectedId = queueRef.value.getOrNull(indexRef.value)?.videoId
                val failedId = player.currentMediaItem?.mediaId ?: selectedId
                if (failedId == null || failedId != selectedId) return
                consecutiveErrors += 1
                if (consecutiveErrors > (queueRef.value.size * 2).coerceAtLeast(2)) {
                    playJob.get()?.cancel()
                    player.stop()
                    videoPlayer.stop()
                    stopBackgroundPlayback()
                    working = false
                    status = "No se pudo reproducir. Comprueba la conexión."
                    return
                }
                if ((retryCounts[failedId] ?: 0) == 0) {
                    retryCounts[failedId] = 1
                    Log.w("MusicTv", "Reintentando audio de $failedId tras ${error.errorCodeName}")
                    playIndex(indexRef.value)
                } else {
                    playIndex(nextIndex(indexRef.value))
                }
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            stopBackgroundPlayback()
            player.release()
            videoPlayer.release()
        }
    }

    // Arranque: leer artistas, hacer el check de novedades y construir la cola.
    // Auto-actualización al arrancar (no bloquea la UI; fallos se ignoran).
    LaunchedEffect(Unit) {
        updateInfo = runCatching { UpdateChecker.fetchLatest() }.getOrNull()
    }

    LaunchedEffect(Unit) {
        loading = true
        val result = withContext(Dispatchers.IO) {
            runCatching { ArtistsRepository.fetchArtists() }
        }
        result.onSuccess {
            artists = it
            loading = false
        }.onFailure {
            loadError = it.message ?: it.javaClass.simpleName
            loading = false
        }
    }

    LaunchedEffect(artists, loading) {
        if (loading || loadError != null) return@LaunchedEffect
        val demoMode = BuildConfig.DEBUG && artists.isEmpty()
        val source = if (demoMode) DemoArtists.list else artists
        if (source.isEmpty()) {
            working = false
            status = "No hay artistas en la base de datos."
            return@LaunchedEffect
        }

        working = true
        status = "Comprobando novedades…"
        val built = withContext(Dispatchers.IO) {
            runCatching { QueueBuilder.build(source, dislikedStore.ids()) }
                .onFailure { Log.e("MusicTv", "Error construyendo cola", it) }
                .getOrDefault(emptyList())
        }
        if (built.isEmpty()) {
            working = false
            status = if (dislikedStore.all().isNotEmpty()) {
                "No quedan canciones. Revisa «Descartados» para recuperarlas."
            } else {
                "No se encontraron canciones."
            }
            return@LaunchedEffect
        }
        queue = built
        status = if (demoMode) "DEMO · Firebase vacío" else "Sonando"
        // La canción más nueva de la lista, primero.
        playIndex(0)
    }

    val current = queue.getOrNull(index)

    // Minutero: refresca la posición mientras suena y al pausar/cambiar de pista.
    LaunchedEffect(current, isPlaying) {
        while (true) {
            val loadedId = player.currentMediaItem?.mediaId
            if (loadedId != null && loadedId == current?.videoId) {
                positionMs = player.currentPosition.coerceAtLeast(0L)
                val d = player.duration
                if (d > 0) durationMs = d
            } else {
                positionMs = 0L
            }
            delay(if (isPlaying) 500L else 1000L)
        }
    }

    Scaffold(containerColor = Color(0xFF0B0B10)) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.Center,
        ) {
            // Móvil (<600 dp) y pantallas bajas (<450 dp, p. ej. móvil en
            // horizontal): más compacto; en TV se conservan los tamaños
            // grandes pensados para el mando.
            val compact = maxWidth < 600.dp
            val short = maxHeight < 450.dp
            val edgePadding = if (compact) 16.dp else 32.dp
            val buttonGap = if (compact) 8.dp else 12.dp
            val sectionGap = when {
                short -> 8.dp
                compact -> 16.dp
                else -> 24.dp
            }
            val buttonPadding = if (compact) {
                PaddingValues(horizontal = 12.dp, vertical = if (short) 4.dp else 8.dp)
            } else {
                ButtonDefaults.ContentPadding
            }
            // Fondo: fragmento en bucle del videoclip, mudo y atenuado.
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        isFocusable = false
                        isFocusableInTouchMode = false
                        descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                        setBackgroundColor(android.graphics.Color.TRANSPARENT)
                        setPlayer(videoPlayer)
                    }
                },
                modifier = Modifier.matchParentSize(),
                onRelease = { view -> view.player = null },
            )
            // Degradado para que el texto siga siendo legible sobre el vídeo.
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color(0x8C0B0B10),
                                Color(0xC40B0B10),
                                Color(0xF00B0B10),
                            ),
                        ),
                    ),
            )
            Column(
                // heightIn(max) ANTES del scroll: limita el contenedor a la
                // altura de la pantalla para que el scroll funcione dentro de
                // los límites y no recorte los botones inferiores al centrar.
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = maxHeight)
                    .verticalScroll(rememberScrollState())
                    .padding(edgePadding),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Banner de auto-actualización (estilo PerenkeGain).
                updateInfo?.takeIf { it.available }?.let { info ->
                    Text(
                        text = "Nueva versión disponible: v${info.latestVersion}",
                        color = Color(0xFFC4B5FD),
                        fontSize = 13.sp,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(buttonGap)) {
                        TvButton(
                            contentPadding = buttonPadding,
                            onClick = {
                                val asset = info.apkAsset
                                if (asset == null) {
                                    // Sin APK adjunto: abrir la página del Release.
                                    info.releaseUrl?.let { url ->
                                        runCatching {
                                            context.startActivity(
                                                Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                            )
                                        }
                                    }
                                } else {
                                    scope.launch {
                                        updating = true
                                        updateMessage = null
                                        val result = UpdateManager.downloadAndInstall(context, asset)
                                        updating = false
                                        updateMessage = when (result) {
                                            UpdateManager.UpdateResult.LaunchedInstaller ->
                                                "Instalador abierto: confirma para actualizar."
                                            UpdateManager.UpdateResult.NeedUnknownSourcesPermission ->
                                                "Permite «apps desconocidas» y vuelve a pulsar Actualizar."
                                            is UpdateManager.UpdateResult.Failed ->
                                                "No se pudo actualizar: ${result.message}"
                                        }
                                    }
                                }
                            },
                            enabled = !updating,
                        ) { Text(if (updating) "Actualizando…" else "Actualizar") }
                    }
                    updateMessage?.let { Text(it, color = Color(0xFF9A9AA8), fontSize = 12.sp) }
                    Spacer(Modifier.height(12.dp))
                }

                when {
                    loading -> CircularProgressIndicator(color = Color(0xFF8B7CFF))

                    loadError != null -> Text(
                        text = "No se pudo leer Firebase: $loadError",
                        color = Color(0xFFFF7A7A),
                        fontSize = 14.sp,
                    )

                    else -> {
                        if (working && current == null) {
                            CircularProgressIndicator(color = Color(0xFF8B7CFF))
                            Spacer(Modifier.height(12.dp))
                        }
                        Text(
                            text = current?.title ?: "—",
                            fontSize = when {
                                short -> 18.sp
                                compact -> 20.sp
                                else -> 24.sp
                            },
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFEDEDF2),
                        )
                        Spacer(Modifier.height(if (short) 2.dp else 4.dp))
                        Text(
                            text = current?.artist ?: "",
                            fontSize = if (compact) 14.sp else 15.sp,
                            color = Color(0xFF9A9AA8),
                        )
                        Spacer(Modifier.height(if (short) 2.dp else 4.dp))
                        if (current?.publishedAtMillis != null) {
                            Text(
                                text = "Publicada: ${formatDate(current.publishedAtMillis!!)}",
                                fontSize = 13.sp,
                                color = Color(0xFFC4B5FD),
                            )
                            Spacer(Modifier.height(if (short) 2.dp else 4.dp))
                        }
                        Text(
                            text = status + if (queue.isNotEmpty()) "  ·  ${index + 1}/${queue.size}" else "",
                            fontSize = 12.sp,
                            color = Color(0xFF9A9AA8),
                        )
                        // Auto-... novedades: cuántas nuevas hay o si no hay.
                        val newCount = artists.sumOf { it.newVideoIds.size }
                        Spacer(Modifier.height(if (short) 2.dp else 4.dp))
                        Text(
                            text = if (newCount > 0) "$newCount nuevas" else "0 nuevas",
                            fontSize = 12.sp,
                            color = if (newCount > 0) Color(0xFFC4B5FD) else Color(0xFF9A9AA8),
                        )
                        if (undo != null) {
                            Spacer(Modifier.height(if (short) 2.dp else 4.dp))
                            Text(
                                text = "Tema descartado · Pulsa «Deshacer» para recuperarlo",
                                fontSize = 12.sp,
                                color = Color(0xFFFBBF24),
                            )
                        }
                        Spacer(Modifier.height(sectionGap))
                        if (current != null) {
                            SongProgress(
                                positionMs = positionMs,
                                durationMs = durationMs,
                                modifier = Modifier
                                    .widthIn(max = 560.dp)
                                    .fillMaxWidth(),
                            )
                            Spacer(Modifier.height(sectionGap))
                        }
                        // FlowRow: en TV caben los 4 en una línea; en móvil
                        // se envuelven sin recortar ningún botón.
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(buttonGap),
                            verticalArrangement = Arrangement.spacedBy(buttonGap),
                        ) {
                            TvButton(
                                contentPadding = buttonPadding,
                                onClick = {
                                    if (isPlaying) {
                                        player.pause()
                                        stopBackgroundPlayback()
                                    } else {
                                        startBackgroundPlayback()
                                        player.play()
                                    }
                                },
                                enabled = current != null && !working,
                            ) { Text(if (isPlaying) "Pausa" else "Seguir") }

                            TvButton(
                                contentPadding = buttonPadding,
                                onClick = { playIndex(prevIndex(indexRef.value)) },
                                enabled = current != null,
                            ) { Text("Anterior") }

                            TvButton(
                                contentPadding = buttonPadding,
                                // No desactivar mientras `working`: en Android TV
                                // perder `enabled` pierde el foco y el botón
                                // parece que "no funciona". Usar `indexRef`
                                // evita leer un `index` obsoleto.
                                onClick = { playIndex(nextIndex(indexRef.value)) },
                                enabled = current != null,
                            ) { Text("Siguiente") }

                            TvButton(
                                contentPadding = buttonPadding,
                                onClick = { aleatorio = !aleatorio },
                                enabled = current != null,
                            ) { Text(if (aleatorio) "Aleatorio ✓" else "Aleatorio") }
                        }

                        Spacer(Modifier.height(if (short) buttonGap else buttonGap + 4.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(buttonGap),
                            verticalArrangement = Arrangement.spacedBy(buttonGap),
                        ) {
                            // «No me gusta» y «Deshacer» comparten hueco: el foco
                            // no salta cuando aparece la opción de deshacer.
                            if (undo != null) {
                                TvButton(
                                    contentPadding = buttonPadding,
                                    onClick = { undoDislike() },
                                ) { Text("Deshacer") }
                            } else {
                                TvButton(
                                    contentPadding = buttonPadding,
                                    onClick = { dislikeCurrent() },
                                    enabled = current != null,
                                ) { Text("No me gusta") }
                            }

                            TvButton(
                                contentPadding = buttonPadding,
                                onClick = { screen = PlayerScreenKind.Descartados },
                                modifier = Modifier.focusRequester(descartadosFocus),
                            ) { Text("Descartados (${disliked.size})") }

                            TvButton(
                                contentPadding = buttonPadding,
                                onClick = {
                                    playJob.get()?.cancel()
                                    player.stop()
                                    videoPlayer.stop()
                                    stopBackgroundPlayback()
                                    onClose()
                                },
                            ) { Text("Salir") }
                        }
                    }
                }
            }
        }

        // Pantalla de gestión de la lista negra, encima del reproductor.
        if (screen == PlayerScreenKind.Descartados) {
            DislikedSongsScreen(
                songs = disliked,
                onRestore = { restoreDisliked(it) },
                onBack = { screen = PlayerScreenKind.Player },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            )
        }
    }
}

/** Minutero: barra de progreso + tiempo transcurrido y lo que queda. */
@Composable
private fun SongProgress(
    positionMs: Long,
    durationMs: Long,
    modifier: Modifier = Modifier,
) {
    val total = durationMs.coerceAtLeast(0L)
    val position = if (total > 0) positionMs.coerceIn(0L, total) else 0L
    val fraction = if (total > 0) (position.toFloat() / total).coerceIn(0f, 1f) else 0f
    val remaining = (total - position).coerceAtLeast(0L)

    Column(modifier) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(Color(0xFF2A2A3A)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .fillMaxHeight()
                    .background(Color(0xFF8B7CFF)),
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = formatClock(position),
                fontSize = 12.sp,
                color = Color(0xFFC4B5FD),
            )
            Text(
                text = if (total > 0) "quedan ${formatClock(remaining)}" else "duración desconocida",
                fontSize = 12.sp,
                color = Color(0xFF9A9AA8),
            )
        }
    }
}

/** Fragmento de 15 s para el bucle; si el vídeo es corto, se repite entero. */
private fun backgroundClip(durationSeconds: Long): Pair<Long, Long> {
    val durationMs = durationSeconds * 1000L
    if (durationMs <= 0L) return 0L to 0L
    val clipMs = 15_000L
    if (durationMs <= clipMs + 5_000L) return 0L to durationMs
    val startMs = minOf(20_000L, durationMs / 4)
    return startMs to minOf(startMs + clipMs, durationMs)
}

private fun formatDate(millis: Long): String {
    val fmt = java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale("es", "ES"))
    return fmt.format(java.util.Date(millis))
}

private fun formatClock(ms: Long): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0)
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        String.format(java.util.Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(java.util.Locale.US, "%d:%02d", minutes, seconds)
    }
}

private enum class PlayerScreenKind { Player, Descartados }

/** Descarte pendiente de deshacer; se guarda su posición para reinsertarlo. */
private data class DislikeUndo(val track: Track, val position: Int)

@Suppress("unused")
private fun formatDuration(seconds: Long): String {
    if (seconds <= 0) return "desconocida"
    val minutes = seconds / 60
    val rest = seconds % 60
    return "$minutes:${rest.toString().padStart(2, '0')}"
}
