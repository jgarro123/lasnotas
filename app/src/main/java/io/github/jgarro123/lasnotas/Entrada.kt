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
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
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
import io.github.jgarro123.secuencias.EstadoSecuencias
import io.github.jgarro123.secuencias.Secuencias
import io.github.jgarro123.secuencias.animacionesPermitidas
import io.github.jgarro123.secuencias.recordarSecuencias
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/*
 * Las animaciones del inicio, con los PNG de `assets/secuencias` (ver secuencias/LEEME.md). Se turnan al azar en la
 * franja de arriba. Al abrir la app, la que toque se ve primero en el centro y sube a la franja sin dejar de moverse:
 * es la misma, vista desde dos sitios. Sin esos archivos todo queda como si no existieran.
 * Con una hoja abierta no hay nada de esto: la pantalla de los cuadernos no está compuesta.
 */
private const val FRANJA = "inicio"

/** Lo que tarda en subir, y lo máximo que se queda en el centro antes. En milisegundos. */
private const val SUBIDA = 350
private const val EN_EL_CENTRO = 2_500L

/** Cuánto esperar para subir: que alcance a terminar en su sitio si le queda poco, y sin pasarse del máximo. */
internal fun esperaParaSubir(quedan: Long) = (quedan - SUBIDA).coerceIn(0, EN_EL_CENTRO)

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

/** La franja del inicio. [entrando]: todavía se ve en el centro, y [destino] es el sitio al que tiene que llegar. */
@Stable
internal class Franja(val secuencias: EstadoSecuencias, val entrando: Boolean, private val sitio: MutableState<Offset?>) {
    var destino by sitio
}

/**
 * Null fuera del inicio, y así al volver sale otra. [hayAviso]: algo que se tiene que ver ya; la entrada se quita y
 * no vuelve.
 */
@Composable
internal fun franjaDelInicio(enInicio: Boolean, hayAviso: Boolean): Franja? {
    val contexto = LocalContext.current.applicationContext
    val puede = Arranque.conEntrada && !hayAviso && enInicio && remember { animacionesPermitidas(contexto) }
    val secuencias = if (enInicio) recordarSecuencias(FRANJA, enLoVisible = puede) else null
    val entrando = puede && secuencias != null
    LaunchedEffect(entrando) { if (!entrando) Arranque.terminar() }
    val sitio = remember { mutableStateOf<Offset?>(null) }
    return secuencias?.let { remember(it, entrando) { Franja(it, entrando, sitio) } }
}

/** Mientras se ve la entrada solo guarda el sitio. */
@Composable
internal fun FranjaInicio(franja: Franja) = Secuencias(
    franja.secuencias,
    Modifier.fillMaxWidth().onGloballyPositioned { if (franja.entrando) franja.destino = it.positionInRoot() },
    oculta = { Arranque.conEntrada },
)

/**
 * Se ve en el centro y sube hasta la franja. Debajo ya se están abriendo las notas, así que no hace esperar, y
 * un toque la quita.
 */
@Composable
internal fun EntradaInicio(franja: Franja, fondo: Color) {
    val avance = remember { Animatable(0f) }
    var origen by remember { mutableStateOf(Offset.Zero) }
    LaunchedEffect(Unit) {
        delay(4_000) // pase lo que pase, no se queda delante
        Arranque.terminar()
    }
    LaunchedEffect(franja.secuencias) {
        snapshotFlow { franja.secuencias.lista }.first { it }
        delay(esperaParaSubir(franja.secuencias.quedan))
        avance.animateTo(1f, tween(SUBIDA))
        Arranque.terminar()
    }
    BoxWithConstraints(
        Modifier.fillMaxSize()
            .drawBehind { drawRect(fondo, alpha = 1 - avance.value) }
            .pointerInput(Unit) { detectTapGestures { Arranque.terminar() } },
    ) {
        val margen = Medidas(maxWidth).margen
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = margen)) {
            Secuencias(
                franja.secuencias,
                Modifier.align(Alignment.Center).fillMaxWidth()
                    .onGloballyPositioned { origen = it.positionInRoot() }
                    .graphicsLayer {
                        val destino = franja.destino
                        if (destino == null) alpha = 1 - avance.value // las notas aún se están abriendo
                        else {
                            translationX = (destino.x - origen.x) * avance.value
                            translationY = (destino.y - origen.y) * avance.value
                        }
                    },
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
