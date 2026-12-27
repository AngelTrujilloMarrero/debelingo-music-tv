package com.debelingo.musictv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ButtonDefaults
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

    BoxWithConstraints(modifier = modifier) {
        val compact = maxWidth < 600.dp
        val edgePadding = if (compact) 16.dp else 32.dp
        val buttonPadding = if (compact) {
            PaddingValues(horizontal = 12.dp, vertical = 8.dp)
        } else {
            ButtonDefaults.ContentPadding
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF0B0B10))
                .padding(edgePadding),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Temas descartados (${songs.size})",
                    fontSize = if (compact) 18.sp else 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFFEDEDF2),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                TvButton(
                    contentPadding = buttonPadding,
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
                            TvButton(
                                contentPadding = buttonPadding,
                                onClick = { onRestore(song.videoId) },
                            ) { Text("Restaurar") }
                        }
                    }
                }
            }
        }
    }
}
