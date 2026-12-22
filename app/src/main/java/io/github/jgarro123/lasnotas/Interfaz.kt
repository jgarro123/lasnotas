package io.github.jgarro123.lasnotas

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import android.util.Log
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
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
import androidx.compose.ui.unit.dp
import java.io.IOException
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException

@Composable
fun Barra(pagina: Pagina, verMedidor: Boolean, alternarMedidor: () -> Unit, ajustar: () -> Unit) {
    Surface(tonalElevation = 3.dp) {
        Column(
            Modifier
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .padding(horizontal = 12.dp),
        ) {
            AvisoActualizacion()
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TipoPincel.entries.forEach { tipo ->
                    Opcion(tipo.nombre, pagina.herramienta == Herramienta.LAPIZ && pagina.estuche.elegido == tipo) {
                        pagina.estuche = pagina.estuche.elegir(tipo)
                        pagina.herramienta = Herramienta.LAPIZ
                    }
                }
                Opcion("Borrador", pagina.herramienta == Herramienta.BORRADOR) {
                    pagina.herramienta = Herramienta.BORRADOR
                }
                key(pagina.revision) { // el historial no es estado de Compose: se relee con cada cambio
                    TextButton(pagina::deshacer, enabled = pagina.puedeDeshacer) { Text("Deshacer") }
                    TextButton(pagina::rehacer, enabled = pagina.puedeRehacer) { Text("Rehacer") }
                }
                TextButton(ajustar) { Text("Ajustar zoom") }
                Opcion("Escribir con el dedo", pagina.conDedo) { pagina.conDedo = !pagina.conDedo }
                Opcion("Medidor", verMedidor, alternarMedidor)
            }
            BarraPincel(pagina.estuche) {
                pagina.estuche = it
                pagina.herramienta = Herramienta.LAPIZ
            }
        }
    }
}

@Composable
private fun Opcion(texto: String, elegida: Boolean, alTocar: () -> Unit) =
    FilterChip(elegida, alTocar, { Text(texto) })

@Composable
private fun AvisoActualizacion() {
    var nueva by remember { mutableStateOf<Actualizacion?>(null) }
    val navegador = LocalUriHandler.current
    LaunchedEffect(Unit) { nueva = withContext(Dispatchers.IO) { comprobar() } }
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
                if (lectura.empeoro) "El lápiz responde peor que al inicio" else "Prototipo: lo escrito no se guarda",
                style = MaterialTheme.typography.bodySmall,
                color = if (lectura.empeoro) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline,
            )
            Row {
                TextButton(
                    {
                        llenando = true
                        alcance.launch {
                            pagina.agregar(withContext(Dispatchers.Default) { trazosDePrueba() })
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
