package io.github.jgarro123.lasnotas

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import io.github.jgarro123.secuencias.EspacioSecuencias
import io.github.jgarro123.secuencias.Secuencia
import io.github.jgarro123.secuencias.Secuencias
import io.github.jgarro123.secuencias.animacionesPermitidas
import io.github.jgarro123.secuencias.existeSecuencia
import io.github.jgarro123.secuencias.existenSecuencias
import kotlinx.coroutines.delay

/*
 * Las dos animaciones del inicio, con los PNG de `assets/secuencias` (ver secuencias/LEEME.md): «entrada», una
 * vez al abrir la app, e «inicio», las que se turnan en la franja de arriba. Sin esos archivos todo queda como si no existieran.
 * Con una hoja abierta no hay nada de esto: la pantalla de los cuadernos no está compuesta.
 */
private const val ENTRADA = "entrada"
private const val FRANJA = "inicio"

/** Si toca la entrada: solo cuando la app arranca desde cero. */
internal object Arranque {
    private var primera = true
    var conEntrada by mutableStateOf(false)
        private set

    /** @param limpio Android no está recuperando la pantalla, ni la abre otra app. */
    fun alCrear(limpio: Boolean) {
        conEntrada = primera && limpio
        primera = false
    }

    fun terminar() {
        conEntrada = false
    }
}

/** La entrada en curso, y dónde está la franja a la que tiene que llegar. */
@Stable
internal class Entrada {
    var destino by mutableStateOf<Offset?>(null)
}

/** Null si no toca. [hayAviso]: algo que se tiene que ver ya; la entrada se quita y no vuelve. */
@Composable
internal fun entradaDelInicio(hayAviso: Boolean): Entrada? {
    val contexto = LocalContext.current.applicationContext
    val entrada = remember { Entrada() }
    val puede = Arranque.conEntrada && !hayAviso && remember { animacionesPermitidas(contexto) && existeSecuencia(contexto, ENTRADA) }
    LaunchedEffect(puede) { if (!puede) Arranque.terminar() }
    return entrada.takeIf { puede }
}

@Composable
internal fun hayFranja(): Boolean {
    val contexto = LocalContext.current.applicationContext
    return remember { existenSecuencias(contexto, FRANJA) }
}

/** Mientras se ve la entrada solo guarda el sitio. */
@Composable
internal fun FranjaInicio(entrada: Entrada?) {
    if (entrada == null) Secuencias(FRANJA, Modifier.fillMaxWidth())
    else EspacioSecuencias(FRANJA, Modifier.fillMaxWidth().onGloballyPositioned { entrada.destino = it.positionInRoot() })
}

/**
 * Se ve en el centro y sube hasta la franja. Debajo ya se están abriendo las notas, así que no hace esperar, y
 * un toque la quita.
 */
@Composable
internal fun EntradaInicio(entrada: Entrada, fondo: Color) {
    val avance = remember { Animatable(0f) }
    var vista by remember { mutableStateOf(false) }
    var origen by remember { mutableStateOf(Offset.Zero) }
    LaunchedEffect(Unit) {
        delay(4_000) // pase lo que pase, no se queda delante
        Arranque.terminar()
    }
    LaunchedEffect(vista) {
        if (vista) {
            avance.animateTo(1f, tween(350))
            Arranque.terminar()
        }
    }
    BoxWithConstraints(
        Modifier.fillMaxSize()
            .drawBehind { drawRect(fondo, alpha = 1 - avance.value) }
            .pointerInput(Unit) { detectTapGestures { Arranque.terminar() } },
    ) {
        val margen = Medidas(maxWidth).margen
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = margen)) {
            Secuencia(
                ENTRADA,
                Modifier.align(Alignment.Center).fillMaxWidth()
                    .onGloballyPositioned { origen = it.positionInRoot() }
                    .graphicsLayer {
                        val destino = entrada.destino
                        if (destino == null) alpha = 1 - avance.value // las notas aún se están abriendo
                        else {
                            translationX = (destino.x - origen.x) * avance.value
                            translationY = (destino.y - origen.y) * avance.value
                        }
                    },
                alTerminar = { vista = true },
            )
            // Para el lector de pantalla no existe: ya puede leer lo de debajo.
            Text(
                "Toca para saltarla",
                Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp).graphicsLayer { alpha = 1 - avance.value }.clearAndSetSemantics {},
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
