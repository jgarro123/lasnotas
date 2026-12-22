package io.github.jgarro123.lasnotas

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.io.IOException
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException

@Composable
fun Barra(
    pagina: Pagina,
    libreta: Libreta,
    exportacion: Exportacion,
    verMedidor: Boolean,
    alternarMedidor: () -> Unit,
    ajustar: () -> Unit,
) {
    BackHandler(enabled = pagina.hoja != null) { libreta.cerrarCuaderno(pagina) }
    Surface(tonalElevation = 3.dp) {
        Column(
            Modifier
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .padding(horizontal = 12.dp),
        ) {
            pagina.hoja?.let { hoja ->
                hoja.error.value?.let { error ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Sin guardar: $error", Modifier.weight(1f), color = MaterialTheme.colorScheme.error)
                        TextButton(hoja::reintentar) { Text("Reintentar") }
                    }
                }
                BarraHoja(hoja.paginaId, pagina, libreta, exportacion, verMedidor, alternarMedidor, ajustar)
            }
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TipoPincel.entries.forEach { tipo ->
                    Opcion(tipo.nombre, pagina.herramienta == Herramienta.LAPIZ && pagina.estuche.esDeFabrica(tipo)) {
                        pagina.estuche = pagina.estuche.elegir(tipo)
                        pagina.herramienta = Herramienta.LAPIZ
                    }
                }
                Opcion("Borrador", pagina.herramienta == Herramienta.BORRADOR) {
                    pagina.herramienta = Herramienta.BORRADOR
                }
                Opcion("Lazo", pagina.herramienta == Herramienta.LAZO) { pagina.herramienta = Herramienta.LAZO }
                Opcion("Imagen y texto", pagina.herramienta == Herramienta.OBJETOS) { pagina.herramienta = Herramienta.OBJETOS }
                key(pagina.revision) { // el historial no es estado de Compose: se relee con cada cambio
                    TextButton(pagina::deshacer, enabled = pagina.puedeDeshacer) { Text("Deshacer") }
                    TextButton(pagina::rehacer, enabled = pagina.puedeRehacer) { Text("Rehacer") }
                }
            }
            when (pagina.herramienta) {
                Herramienta.LAPIZ -> BarraPincel(pagina.estuche) { pagina.estuche = it }
                Herramienta.BORRADOR -> BarraBorrador(pagina)
                Herramienta.LAZO -> BarraLazo(pagina)
                Herramienta.OBJETOS -> BarraObjetos(pagina, libreta)
            }
        }
    }
    if (pagina.hoja != null) Avisos(libreta)
}

/** Dónde estamos: el cuaderno, la página y las opciones menos usadas. */
@Composable
private fun BarraHoja(
    paginaId: String,
    pagina: Pagina,
    libreta: Libreta,
    exportacion: Exportacion,
    verMedidor: Boolean,
    alternarMedidor: () -> Unit,
    ajustar: () -> Unit,
) {
    val biblioteca = libreta.biblioteca ?: return
    val cuaderno = biblioteca.cuadernos[biblioteca.paginas[paginaId]?.cuadernoId] ?: return
    val paginas = remember(biblioteca, cuaderno.id) { biblioteca.paginasDe(cuaderno.id) }
    val i = paginas.indexOfFirst { it.id == paginaId }
    var menu by remember { mutableStateOf(false) }
    var eligiendoHoja by remember { mutableStateOf(false) }
    if (eligiendoHoja) DialogoTipoHoja(paginaId, pagina, libreta) { eligiendoHoja = false }

    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton({ libreta.cerrarCuaderno(pagina) }) { Text("‹ Cuadernos") }
        Text(
            cuaderno.nombre,
            Modifier.weight(1f).padding(horizontal = 8.dp),
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        TextButton({ libreta.irA(paginas[i - 1].id, pagina) }, enabled = i > 0) { Text("Anterior") }
        Text("${i + 1} de ${paginas.size}", style = MaterialTheme.typography.bodyMedium)
        TextButton({ libreta.irA(paginas[i + 1].id, pagina) }, enabled = i < paginas.lastIndex) { Text("Siguiente") }
        TextButton({ libreta.nuevaPagina(cuaderno.id, i + 1, pagina) }) { Text("Nueva página") }
        Box {
            TextButton({ menu = true }) { Text("Más") }
            DropdownMenu(menu, { menu = false }) {
                @Composable
                fun opcion(texto: String, accion: () -> Unit) = DropdownMenuItem({ Text(texto) }, {
                    menu = false
                    accion()
                })
                opcion("Ajustar zoom", ajustar)
                opcion("Tipo de hoja") { eligiendoHoja = true }
                opcion(if (pagina.conDedo) "Dejar de escribir con el dedo" else "Escribir con el dedo") {
                    pagina.conDedo = !pagina.conDedo
                }
                opcion(if (verMedidor) "Ocultar medidor" else "Mostrar medidor", alternarMedidor)
                opcion("Exportar a PDF") { exportacion.elegir(biblioteca, cuaderno.id, pagina.hoja) }
                opcion("Mandar página a la papelera") {
                    val vecina = paginas.getOrNull(i + 1) ?: paginas.getOrNull(i - 1)
                    libreta.borrarPagina(paginaId, vecina?.id, pagina)
                }
            }
        }
    }
}

/** Los mensajes de la libreta, se esté escribiendo o viendo los cuadernos. */
@Composable
fun Avisos(libreta: Libreta) {
    libreta.aviso?.let { texto ->
        AlertDialog(
            onDismissRequest = { libreta.aviso = null },
            text = { Text(texto) },
            confirmButton = { TextButton({ libreta.aviso = null }) { Text("Entendido") } },
        )
    }
    libreta.salidaPendiente?.let { salir ->
        AlertDialog(
            onDismissRequest = { libreta.salidaPendiente = null },
            title = { Text("Lo último no se ha guardado") },
            text = { Text("Quédate en la página y toca Reintentar. Si sales ahora, puedes perder lo último que escribiste.") },
            confirmButton = { TextButton({ libreta.salidaPendiente = null }) { Text("Quedarme") } },
            dismissButton = {
                TextButton({
                    libreta.salidaPendiente = null
                    salir()
                }) { Text("Salir de todos modos") }
            },
        )
    }
}

@Composable
private fun Opcion(texto: String, elegida: Boolean, alTocar: () -> Unit) =
    FilterChip(elegida, alTocar, { Text(texto) })

/** Se consulta una vez por pantalla, no cada vez que se vuelve a los cuadernos. */
@Composable
fun buscarVersionNueva(): Actualizacion? {
    var nueva by remember { mutableStateOf<Actualizacion?>(null) }
    LaunchedEffect(Unit) { nueva = withContext(Dispatchers.IO) { comprobar() } }
    return nueva
}

@Composable
fun AvisoActualizacion(nueva: Actualizacion?) {
    val navegador = LocalUriHandler.current
    nueva?.let {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Hay una versión nueva: ${it.version}")
            Button({ navegador.openUri(it.url) }) { Text("Descargar") }
        }
    }
}

/** Sin internet no se molesta: se volverá a comprobar la próxima vez que se abra la app. */
private fun comprobar(): Actualizacion? = try {
    buscarActualizacion(BuildConfig.VERSION_NAME)
} catch (error: IOException) {
    Log.w("Actualizaciones", "Sin respuesta de GitHub", error)
    null
} catch (error: JSONException) {
    Log.w("Actualizaciones", "Respuesta de GitHub inesperada", error)
    null
}

@Composable
fun PanelMedidor(pagina: Pagina) {
    val vista = LocalView.current
    val contexto = LocalContext.current
    val alcance = rememberCoroutineScope()
    var lectura by remember { mutableStateOf(pagina.medidor.leer()) }
    var hercios by remember { mutableIntStateOf(0) }
    var llenando by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        while (true) {
            lectura = pagina.medidor.leer()
            // Se lee cada vez: la pantalla puede cambiar de frecuencia mientras se escribe.
            hercios = vista.display?.refreshRate?.roundToInt() ?: 0
            delay(500)
        }
    }

    val trazos = key(pagina.revision) { pagina.trazos.size }
    val lineas = listOf(
        "Puntos por segundo: ${lectura.puntosPorSegundo ?: "—"} (al inicio ${lectura.puntosAlInicio ?: "—"})",
        "Retraso estimado: ${lectura.retrasoMs ?: "—"} ms (al inicio ${lectura.retrasoAlInicioMs ?: "—"})",
        "Peores momentos: ${lectura.retrasoPeorMs ?: "—"} ms",
        "Pantalla: $hercios Hz · Trazos: $trazos",
        "Escribiendo: ${lectura.segundosEscribiendo / 60} min ${lectura.segundosEscribiendo % 60} s",
    )

    Surface(
        Modifier.padding(12.dp),
        shape = MaterialTheme.shapes.medium,
        tonalElevation = 3.dp,
        shadowElevation = 3.dp,
    ) {
        Column(Modifier.padding(12.dp)) {
            lineas.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
            Text(
                if (lectura.empeoro) "El lápiz responde peor que al inicio" else "Los trazos de prueba no se guardan",
                style = MaterialTheme.typography.bodySmall,
                color = if (lectura.empeoro) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline,
            )
            Row {
                TextButton(
                    {
                        llenando = true
                        alcance.launch {
                            val hoja = pagina.hoja
                            val pincel = pagina.estuche.actual
                            pagina.agregar(withContext(Dispatchers.Default) { trazosDePrueba().con(pincel) }, hoja)
                            llenando = false
                        }
                    },
                    enabled = !llenando,
                ) { Text("+1000 trazos") }
                TextButton({
                    val equipo = "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}, v${BuildConfig.VERSION_NAME}"
                    contexto.getSystemService(ClipboardManager::class.java)
                        .setPrimaryClip(ClipData.newPlainText("Medidor", (listOf(equipo) + lineas).joinToString("\n")))
                }) { Text("Copiar") }
                TextButton(pagina.medidor::reiniciar) { Text("Reiniciar") }
            }
        }
    }
}
