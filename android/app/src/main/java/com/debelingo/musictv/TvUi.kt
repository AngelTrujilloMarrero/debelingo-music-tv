package com.debelingo.musictv

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color

/** Botón Android TV: cambia de color cuando tiene el foco (para saber dónde estás). */
@Composable
fun TvButton(
    onClick: () -> Unit,
    enabled: Boolean = true,
    modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val normal = Color(0xFF8B7CFF)      // primary
    val focusBg = Color(0xFFFFD54F)     // acento al estar marcado
    val focusFg = Color(0xFF0B0B10)
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.onFocusChanged { focused = it.isFocused },
        contentPadding = contentPadding,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (focused) focusBg else normal,
            contentColor = if (focused) focusFg else Color.White,
            disabledContainerColor = Color(0xFF3A3A48),
            disabledContentColor = Color(0xFF9A9AA8),
        ),
        content = content,
    )
}

@Composable
fun MusicTvTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Color(0xFF8B7CFF),
            onPrimary = Color.White,
            background = Color(0xFF0B0B10),
            surface = Color(0xFF15151D),
            onSurface = Color(0xFFEDEDF2),
        ),
        content = content,
    )
}
