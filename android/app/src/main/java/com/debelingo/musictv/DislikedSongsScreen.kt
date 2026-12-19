package com.debelingo.musictv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Pantalla de gestión de la lista negra local. Solo se alcanza desde el
 * reproductor; el botón «Volver» y BackHandler devuelven a la reproducción.
 */
@Composable
fun DislikedSongsScreen(
    songs: List<DislikedSong>,
    onRestore: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)

    // Al abrir la pantalla, el foco empieza en «Volver» para que el mando
    // tenga un destino claro desde el primer momento.
    val backFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { backFocus.requestFocus() }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF0B0B10))
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Temas descartados (${songs.size})",
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFFEDEDF2),
            )
            TvButton(
                onClick = onBack,
                modifier = Modifier.focusRequester(backFocus),
            ) { Text("Volver") }
        }

        Spacer(Modifier.height(12.dp))
        Text(
            text = "Estos temas no se reproducirán en esta TV. Puedes recuperarlos aquí.",
            fontSize = 13.sp,
            color = Color(0xFF9A9AA8),
        )
        Spacer(Modifier.height(16.dp))

        if (songs.isEmpty()) {
            Text(
                text = "No has descartado ningún tema.",
                fontSize = 15.sp,
                color = Color(0xFFC4B5FD),
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(songs, key = { it.videoId }) { song ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = song.title,
                                fontSize = 16.sp,
                                color = Color(0xFFEDEDF2),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = song.artist,
                                fontSize = 13.sp,
                                color = Color(0xFF9A9AA8),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        TvButton(onClick = { onRestore(song.videoId) }) { Text("Restaurar") }
                    }
                }
            }
        }
    }
}
