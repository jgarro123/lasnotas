package io.github.jgarro123.lasnotas

import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.jgarro123.lasnotas.almacen.Biblioteca
import io.github.jgarro123.lasnotas.almacen.Papel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext

/** Las mismas medidas y el mismo orden del editor. No se agrega la hoja de estreno. */
internal fun Biblioteca.tiraDestino(inicio: String, soloMover: Boolean): Tira {
    val primera = requireNotNull(disponible(inicio))
    val hojas = if (soloMover) listOf(primera) else paginasDe(primera.cuadernoId)
    return Tira(primera.cuadernoId, hojas.map {
        FichaTira(it.id, it.ancho, it.alto, if (it.fondo == null) papelDe(it).colorHoja else Papel.BLANCO, it.margen)
    })
}

/** Se conserva el editor de origen detrás. El segundo lienzo solo admite propuestas de enlace. */
@Composable
internal fun CuadernoDestino(
    mando: Mando, visor: Pagina, inicio: String, origen: String, ajuste: AjusteEnlace, marca: Recuadro?,
    ocultar: Extremo?, soloMover: Boolean = false, volver: () -> Unit, cancelar: () -> Unit,
    confirmar: (PropuestaEnlace, Boolean) -> Unit,
) {
    val libreta = mando.libreta
    val red = mando.pagina.conexiones
    val b = red.biblioteca
    val carga = remember(visor) { libreta.cargaParaEnlazar(visor) }
    var error by remember(visor) { mutableStateOf(false) }
    var ajustes by remember(visor) { mutableStateOf(false) }
    LaunchedEffect(visor) {
        if (visor.hoja != null) return@LaunchedEffect
        try {
            val (hoja, tira) = withContext(Disco.hilo.asCoroutineDispatcher()) {
                libreta.leerParaEnlazar(inicio) to b.tiraDestino(inicio, soloMover)
            }
            visor.origenExcluido = origen
            visor.ocultarVuelta = ocultar
            visor.conexiones = red
            visor.ajustes = Ajustes(enlace = ajuste, botonNoBorra = true, dosDedos = AccionToque.NADA, tresDedos = AccionToque.NADA)
            visor.herramienta = Herramienta.ENLACE
            visor.mostrar(hoja, tira)
            if (marca != null) {
                val marco = hoja.zona.meter(marca)
                visor.propuestaEnlace = PropuestaEnlace(inicio, marco, ajuste)
                visor.senalar(marco.limites(), centrarX = true)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            error = true
        }
    }
    DisposableEffect(carga) {
        onDispose { carga.ver(emptyList()) }
    }
    Dialog(onDismissRequest = volver, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding()) {
                val id = visor.hoja?.paginaId
                val actual = visor.ajustes.enlace
                val prohibida = id == origen
                Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    BotonIcono(Iconos.Atras, "Volver a elegir") { volver() }
                    Column(Modifier.weight(1f)) {
                        Text(b.nombrePagina(id ?: inicio), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                        Text(when {
                            prohibida -> "Es la página de origen. Desliza a otra."
                            visor.conDedo -> "Marca con el dedo. Usa dos para navegar."
                            soloMover -> "Mueve la marca con el lápiz."
                            else -> "Desliza con el dedo y marca con el lápiz."
                        }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (id != null) {
                        BotonIcono(Iconos.Dedo, if (visor.conDedo) "Navegar con el dedo" else "Marcar con el dedo",
                            tinta = if (visor.conDedo) ESMERALDA else MaterialTheme.colorScheme.onSurface) { visor.conDedo = !visor.conDedo }
                        if (!soloMover || actual.icono) BotonIcono(Iconos.Tuerca, "Configurar la marca de vuelta") { ajustes = !ajustes }
                    }
                    TextButton(cancelar) { Text("Cancelar") }
                }
                if (ajustes) {
                    fun cambiar(nuevo: AjusteEnlace) {
                        visor.ajustes = visor.ajustes.copy(enlace = nuevo)
                        visor.actualizarPropuesta(nuevo)
                    }
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        if (!soloMover) ModosEnlace(actual.icono) { cambiar(actual.copy(icono = it)) }
                        TextButton({ ajustes = false }) { Text("Cerrar ajustes") }
                    }
                    if (actual.icono) Row(Modifier.padding(horizontal = 16.dp)) {
                        TamanoIcono(actual.lado, { cambiar(actual.copy(lado = it)) })
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    when {
                        error -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("No se pudo abrir esta página.")
                            Button(volver) { Text("Volver") }
                        }
                        id == null -> CircularProgressIndicator()
                        else -> LienzoDestino(visor, carga, soloMover, libreta, confirmar)
                    }
                }
            }
        }
    }
}

@Composable
private fun LienzoDestino(
    visor: Pagina, carga: CargaHojas, soloMover: Boolean, libreta: Libreta, confirmar: (PropuestaEnlace, Boolean) -> Unit,
) {
    val alConfirmar by rememberUpdatedState(confirmar)
    AndroidView(modifier = Modifier.fillMaxSize(), factory = { contexto ->
        val lienzo = LienzoView(contexto, visor)
        val botones = ComposeView(contexto).apply {
            setContent {
                TemaNotas {
                    val punto = visor.propuestaEnlace
                    if (punto != null && punto.paginaId == visor.hoja?.paginaId) {
                        ConfirmarMarca(visor, confirmar = { alConfirmar(punto, false) },
                            ir = if (soloMover) null else ({ alConfirmar(punto, true) }), activo = !libreta.ocupada)
                    }
                }
            }
        }
        val opciones = VistaOpciones(contexto, lienzo, botones).apply { cerca = true }
        lienzo.alVer = carga::ver
        lienzo.alTocar = { opciones.tocando = true }
        lienzo.alSoltar = { opciones.tocando = false }
        lienzo.alMoverMarco = opciones::seguir
        FrameLayout(contexto).apply {
            addView(lienzo, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(opciones, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        }
    })
}
