package io.github.jgarro123.lasnotas

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val ESMERALDA = Color(0xFF048464)

/** Solo para lo que viene de MI lector. */
val VINO = Color(0xFF4C042C)

/** Lo que se ve alrededor de la hoja: un gris neutro, que no compite con lo escrito. */
fun colorMesa(oscuro: Boolean) = if (oscuro) 0xFF222222.toInt() else 0xFFECECEC.toInt()

private val claros = Color.White.let { fondo ->
    lightColorScheme(
        primary = Color.Black, onPrimary = fondo,
        primaryContainer = Color(0xFFEFEFEF), onPrimaryContainer = Color.Black,
        secondary = Color(0xFF5F5F5F), onSecondary = fondo,
        secondaryContainer = Color(0xFFE8E8E8), onSecondaryContainer = Color.Black,
        tertiary = ESMERALDA, onTertiary = fondo,
        background = fondo, onBackground = Color.Black, surface = fondo, onSurface = Color.Black,
        surfaceVariant = Color(0xFFEFEFEF), onSurfaceVariant = Color(0xFF5F5F5F), surfaceTint = fondo,
        surfaceContainerLowest = fondo, surfaceContainerLow = fondo, surfaceContainer = fondo,
        surfaceContainerHigh = fondo, surfaceContainerHighest = Color(0xFFEFEFEF),
        outline = Color(0xFF757575), outlineVariant = Color(0xFFD9D9D9),
    )
}

private val oscuros = Color(0xFF141414).let { fondo ->
    darkColorScheme(
        primary = Color.White, onPrimary = Color.Black,
        primaryContainer = Color(0xFF2B2B2B), onPrimaryContainer = Color.White,
        secondary = Color(0xFFB5B5B5), onSecondary = Color.Black,
        secondaryContainer = Color(0xFF333333), onSecondaryContainer = Color.White,
        tertiary = ESMERALDA, onTertiary = Color.White,
        background = fondo, onBackground = Color.White, surface = fondo, onSurface = Color.White,
        surfaceVariant = Color(0xFF2B2B2B), onSurfaceVariant = Color(0xFFB5B5B5), surfaceTint = fondo,
        surfaceContainerLowest = fondo, surfaceContainerLow = fondo, surfaceContainer = fondo,
        surfaceContainerHigh = fondo, surfaceContainerHighest = Color(0xFF2B2B2B),
        outline = Color(0xFF9A9A9A), outlineVariant = Color(0xFF3B3B3B),
    )
}

/** Los colores de toda la app: blanco y negro. El color lo ponen las carpetas y la tinta. */
@Composable
fun TemaNotas(contenido: @Composable () -> Unit) = MaterialTheme(if (isSystemInDarkTheme()) oscuros else claros, content = contenido)
