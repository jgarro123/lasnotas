package io.github.jgarro123.lasnotas

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** Lo que se elige una vez y se olvida, en un solo lugar. Lo abre la tuerca, en el inicio y al escribir. */
@Composable
fun DialogoConfiguracion(ajustes: Ajustes, cerrar: () -> Unit, verToques: () -> Unit, cambiar: (Ajustes) -> Unit) = AlertDialog(
    onDismissRequest = cerrar,
    title = { Text("Configuración") },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            SeccionGestos(ajustes, cambiar)
            HorizontalDivider(Modifier.padding(top = 16.dp))
            SeccionLapiz(ajustes, verToques, cambiar)
            HorizontalDivider(Modifier.padding(top = 16.dp))
            SeccionPantalla(ajustes, cambiar)
        }
    },
    confirmButton = { TextButton(cerrar) { Text("Listo") } },
)

@Composable
private fun SeccionGestos(ajustes: Ajustes, cambiar: (Ajustes) -> Unit) {
    Seccion("Gestos")
    Interruptor("Tocar con dos dedos deshace", ajustes.dosDedos != AccionToque.NADA) {
        cambiar(ajustes.copy(dosDedos = if (it) AccionToque.DESHACER else AccionToque.NADA))
    }
    Interruptor("Tocar con tres dedos rehace", ajustes.tresDedos != AccionToque.NADA) {
        cambiar(ajustes.copy(tresDedos = if (it) AccionToque.REHACER else AccionToque.NADA))
    }
    Nota("Si los apagas, esos toques no hacen nada. Los botones Deshacer y Rehacer de la barra siguen igual.")
    Interruptor("Bloquear el zoom", ajustes.zoomFijo) { cambiar(ajustes.copy(zoomFijo = it)) }
}

@Composable
private fun SeccionLapiz(ajustes: Ajustes, verToques: () -> Unit, cambiar: (Ajustes) -> Unit) {
    var probando by remember { mutableStateOf(false) }
    Seccion("Botones del lápiz")
    TextButton({ probando = true }) { Text("Probar los botones") }
    if (probando) DialogoPruebaBotones({ probando = false }) { if (!ajustes.haySegundo) cambiar(ajustes.copy(haySegundo = true)) }
    Subtitulo("Primer botón")
    Nota("Con él presionado y cualquier pincel elegido, el lápiz usa:")
    BotonLapiz.DEL_PRIMERO.forEach { Eleccion(it.nombre, ajustes.boton == it) { cambiar(ajustes.copy(boton = it)) } }
    Subtitulo("Segundo botón")
    if (ajustes.haySegundo || ajustes.segundoBoton != BotonLapiz.NADA) {
        BotonLapiz.entries.forEach { Eleccion(it.nombre, ajustes.segundoBoton == it) { cambiar(ajustes.copy(segundoBoton = it)) } }
        Nota("Deshacer: con el lápiz en el aire, cerca de la hoja, presiónalo y suéltalo. Deshace una vez cada vez.")
    } else {
        Nota("Podrás elegir su uso cuando «Probar los botones» lo detecte.")
    }
    Interruptor("Apagar el borrado con el botón", ajustes.botonNoBorra) { cambiar(ajustes.copy(botonNoBorra = it)) }
    Nota("Si lo enciendes, hundir un botón ya no borra. Tampoco la punta de borrador. Tendrás que elegir el borrador en la barra.")
    TextButton(verToques) { Text("Ver los últimos toques del lápiz") }
}

@Composable
private fun SeccionPantalla(ajustes: Ajustes, cambiar: (Ajustes) -> Unit) {
    Seccion("Pantalla")
    Interruptor("Mantener la pantalla encendida", ajustes.pantallaEncendida) { cambiar(ajustes.copy(pantallaEncendida = it)) }
    Nota("Con una hoja abierta, no se apaga sola aunque no la toques. Gasta más batería.")
}

@Composable
private fun Seccion(nombre: String) = Text(
    nombre,
    Modifier.padding(top = 16.dp, bottom = 4.dp).semantics { heading() },
    style = MaterialTheme.typography.titleMedium,
)

@Composable
private fun Subtitulo(nombre: String) = Text(
    nombre,
    Modifier.padding(top = 12.dp, bottom = 4.dp).semantics { heading() },
    style = MaterialTheme.typography.titleSmall,
)

@Composable
private fun Nota(texto: String) = Text(texto, Modifier.padding(bottom = 4.dp), style = MaterialTheme.typography.bodySmall)

@Composable
private fun Eleccion(nombre: String, elegida: Boolean, alTocar: () -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = BOTON).selectable(elegida, role = Role.RadioButton, onClick = alTocar),
    verticalAlignment = Alignment.CenterVertically,
) {
    RadioButton(elegida, null, Modifier.padding(end = 12.dp))
    Text(nombre)
}
