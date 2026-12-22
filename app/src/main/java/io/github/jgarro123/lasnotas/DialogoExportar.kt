package io.github.jgarro123.lasnotas

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties

private enum class Alcance { PAGINA, CUADERNO, INTERVALO }

/** Todo lo que se ve al exportar: elegir las páginas, el avance y los fallos. */
@Composable
fun DialogoExportar(exportacion: Exportacion) {
    when (val estado = exportacion.estado) {
        null -> Unit
        is EstadoExportar.Elegir -> ElegirPaginas(estado, exportacion)
        is EstadoExportar.Trabajando -> Avance(estado.total, exportacion)
        is EstadoExportar.Aviso -> AlertDialog(
            onDismissRequest = exportacion::cancelar,
            text = { Text(estado.texto) },
            confirmButton = { TextButton(exportacion::cancelar) { Text("Entendido") } },
        )
    }
}

@Composable
private fun ElegirPaginas(pedido: EstadoExportar.Elegir, exportacion: Exportacion) {
    val total = pedido.paginas.size
    var alcance by remember(pedido) { mutableStateOf(if (pedido.actual != null) Alcance.PAGINA else Alcance.CUADERNO) }
    var desde by remember(pedido) { mutableStateOf("${pedido.actual ?: 1}") }
    var hasta by remember(pedido) { mutableStateOf("$total") }
    val paginas = when (alcance) {
        Alcance.PAGINA -> pedido.actual?.let { it..it }
        Alcance.CUADERNO -> 1..total
        Alcance.INTERVALO -> intervalo(desde, hasta, total)
    }

    @Composable
    fun opcion(valor: Alcance, texto: String) = Row(
        Modifier.fillMaxWidth().selectable(alcance == valor, role = Role.RadioButton) { alcance = valor }.padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(alcance == valor, onClick = null)
        Text(texto)
    }

    AlertDialog(
        onDismissRequest = exportacion::cancelar,
        title = { Text("Exportar «${pedido.cuaderno}» a PDF") },
        text = {
            Column(Modifier.selectableGroup().verticalScroll(rememberScrollState())) {
                pedido.actual?.let { opcion(Alcance.PAGINA, "Esta página ($it)") }
                opcion(Alcance.CUADERNO, if (total == 1) "Todo el cuaderno (1 página)" else "Todo el cuaderno ($total páginas)")
                if (total > 1) opcion(Alcance.INTERVALO, "Un intervalo")
                if (alcance == Alcance.INTERVALO) {
                    Row(Modifier.padding(start = 40.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CampoPagina("Desde", desde, paginas == null) { desde = it }
                        CampoPagina("Hasta", hasta, paginas == null) { hasta = it }
                    }
                    if (paginas == null) Text("Escribe dos páginas entre 1 y $total, de menor a mayor.", Modifier.padding(start = 40.dp))
                }
            }
        },
        confirmButton = {
            TextButton({ paginas?.let { exportacion.exportar(it, compartir = true) } }, enabled = paginas != null) { Text("Compartir…") }
            TextButton({ paginas?.let { exportacion.exportar(it, compartir = false) } }, enabled = paginas != null) { Text("Guardar en…") }
        },
        dismissButton = { TextButton(exportacion::cancelar) { Text("Cancelar") } },
    )
}

@Composable
private fun CampoPagina(nombre: String, valor: String, error: Boolean, cambiar: (String) -> Unit) = OutlinedTextField(
    valor, cambiar, Modifier.width(120.dp), label = { Text(nombre) }, singleLine = true, isError = error,
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
)

@Composable
private fun Avance(total: Int?, exportacion: Exportacion) = AlertDialog(
    onDismissRequest = exportacion::cancelar, // el botón Atrás también cancela
    // Un toque fuera, con la mano o el lápiz, no debe cancelar sin querer.
    properties = DialogProperties(dismissOnClickOutside = false),
    title = { Text(if (total == null) "Guardando el PDF…" else "Creando el PDF…") },
    text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (total == null) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            } else {
                val hechas = exportacion.hechas
                Text("Página ${(hechas + 1).coerceAtMost(total)} de $total")
                LinearProgressIndicator({ hechas / total.toFloat() }, Modifier.fillMaxWidth())
            }
        }
    },
    confirmButton = { TextButton(exportacion::cancelar) { Text("Cancelar") } },
)
