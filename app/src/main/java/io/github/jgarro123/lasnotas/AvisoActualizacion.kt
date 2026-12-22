package io.github.jgarro123.lasnotas

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import kotlinx.coroutines.flow.first

/** Arriba de los cuadernos, solo si hay una versión nueva. */
@Composable
fun AvisoActualizacion(actualizador: Actualizador) {
    val nueva = actualizador.nueva ?: return
    Card(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Hay una versión nueva: ${nueva.version}", style = MaterialTheme.typography.titleMedium)
            if (nueva.notas.isNotEmpty()) {
                Text(
                    nueva.notas,
                    Modifier.heightIn(max = 160.dp).verticalScroll(rememberScrollState()),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (BuildConfig.DEBUG) Text("Esta es la versión de pruebas y no se puede actualizar desde aquí.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!BuildConfig.DEBUG) Button(actualizador::actualizar) { Text("Actualizar") }
                TextButton(actualizador::ahoraNo) { Text("Ahora no") }
            }
        }
    }
}

/** Abajo de los cuadernos, siempre. */
@Composable
fun BuscarActualizaciones(actualizador: Actualizador) = Row(
    Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Text("Versión ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodySmall)
    TextButton(actualizador::buscar, enabled = !actualizador.buscando) {
        Text(if (actualizador.buscando) "Buscando…" else "Buscar actualizaciones")
    }
    actualizador.respuesta?.let {
        Text(it, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodySmall)
    }
}

/** Busca al mostrarse los cuadernos y lleva lo que pasa después de tocar «Actualizar». */
@Composable
fun ProcesoActualizacion(actualizador: Actualizador, libreta: Libreta, pagina: Pagina) {
    val contexto = LocalContext.current
    val ciclo = LocalLifecycleOwner.current.lifecycle
    val fase = actualizador.fase

    LifecycleResumeEffect(Unit) {
        actualizador.alMostrar()
        onPauseOrDispose {}
    }
    LaunchedEffect(fase) {
        when (fase) {
            is FaseActualizar.Descargada -> {
                ciclo.withResumed {}
                snapshotFlow { libreta.ocupada }.first { !it }
                libreta.guardarAntesDeInstalar(pagina) { actualizador.instalar(fase.archivo) }
            }
            // Android no deja abrir otra pantalla desde el fondo: se espera a tener la app a la vista.
            is FaseActualizar.Instalando -> if (fase.confirmar != null && !fase.abierta) {
                ciclo.withResumed {
                    fase.abierta = true
                    abrirInstalador(contexto, fase.confirmar, actualizador)
                }
            }
            else -> Unit
        }
    }

    when (fase) {
        null -> Unit
        is FaseActualizar.Permiso -> AlertDialog(
            onDismissRequest = actualizador::cancelar,
            title = { Text("Falta un permiso") },
            text = {
                Text(
                    (if (fase.negado) "Las notas todavía no tiene el permiso. " else "") +
                        "Android pide tu permiso para que Las notas pueda instalar su propia versión nueva. " +
                        "En la pantalla que se abre, actívalo para Las notas y vuelve atrás: la actualización sigue sola.",
                )
            },
            confirmButton = { TextButton({ abrirAjustes(contexto, actualizador) }) { Text("Abrir ajustes") } },
            dismissButton = { TextButton(actualizador::cancelar) { Text("Ahora no") } },
        )
        FaseActualizar.Descargando -> Trabajando("Descargando la versión ${actualizador.nueva?.version.orEmpty()}…", actualizador) {
            Text("${(actualizador.avance * 100).toInt()} %")
            LinearProgressIndicator({ actualizador.avance }, Modifier.fillMaxWidth())
        }
        is FaseActualizar.Descargada -> Trabajando("Guardando tus notas…", actualizador) { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        is FaseActualizar.Instalando -> {
            val confirmar = fase.confirmar
            if (confirmar == null) {
                Trabajando("Abriendo el instalador…", actualizador) { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            } else {
                Trabajando(
                    "Confirma la instalación", actualizador,
                    { TextButton({ abrirInstalador(contexto, confirmar, actualizador) }) { Text("Abrir el instalador") } },
                ) { Text("Android te pregunta si quieres actualizar. Al aceptar, Las notas se cierra; ábrela de nuevo cuando termine.") }
            }
        }
        is FaseActualizar.Fallo -> AlertDialog(
            onDismissRequest = actualizador::cancelar,
            title = { Text("No se pudo actualizar") },
            text = { Text(fase.texto) },
            confirmButton = { TextButton(actualizador::cancelar) { Text("Entendido") } },
        )
    }
}

@Composable
private fun Trabajando(titulo: String, actualizador: Actualizador, otro: @Composable () -> Unit = {}, contenido: @Composable () -> Unit) = AlertDialog(
    onDismissRequest = actualizador::cancelar, // el botón Atrás también cancela
    // Un toque fuera, con la mano o el lápiz, no debe cancelar sin querer.
    properties = DialogProperties(dismissOnClickOutside = false),
    title = { Text(titulo) },
    text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { contenido() } },
    confirmButton = {
        TextButton(actualizador::cancelar) { Text("Cancelar") }
        otro()
    },
)

private fun abrirAjustes(contexto: Context, actualizador: Actualizador) {
    actualizador.esperarPermiso()
    val ajustes = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
    try {
        contexto.startActivity(Intent(ajustes).setData("package:${contexto.packageName}".toUri()))
    } catch (_: ActivityNotFoundException) {
        try {
            contexto.startActivity(ajustes) // la lista de todas las apps
        } catch (_: ActivityNotFoundException) {
            actualizador.fallar("No se encontró ese ajuste. Búscalo en los ajustes de la tableta como «Instalar apps desconocidas».")
        }
    }
}

private fun abrirInstalador(contexto: Context, confirmar: Intent, actualizador: Actualizador) = try {
    contexto.startActivity(confirmar)
} catch (_: ActivityNotFoundException) {
    actualizador.fallar("Android no pudo abrir su instalador. Vuelve a intentarlo.")
}
