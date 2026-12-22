package io.github.jgarro123.lasnotas

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/** Las opciones del borrador. Se ve mientras está elegido. */
@Composable
fun BarraBorrador(pagina: Pagina) {
    val contexto = LocalContext.current
    val ajuste = pagina.borrador
    var vaciando by remember { mutableStateOf(false) }

    fun usar(nuevo: AjusteBorrador) {
        pagina.borrador = nuevo
        nuevo.guardar(contexto)
    }

    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TamanoBorrador.entries.forEach { tamano ->
            FilterChip(
                selected = ajuste.tamano == tamano,
                onClick = { usar(ajuste.copy(tamano = tamano)) },
                label = { Text(tamano.nombre) },
                leadingIcon = { Box(Modifier.size((6 + 5 * tamano.ordinal).dp).background(MaterialTheme.colorScheme.outline, CircleShape)) },
            )
        }
        VerticalDivider(Modifier.height(28.dp))
        FilterChip(!ajuste.parcial, { usar(ajuste.copy(parcial = false)) }, { Text("Trazo entero") })
        FilterChip(ajuste.parcial, { usar(ajuste.copy(parcial = true)) }, { Text("Solo lo que toca") })
        VerticalDivider(Modifier.height(28.dp))
        FilterChip(ajuste.soloResaltador, { usar(ajuste.copy(soloResaltador = !ajuste.soloResaltador)) }, { Text("Solo resaltador") })
        FilterChip(ajuste.volver, { usar(ajuste.copy(volver = !ajuste.volver)) }, { Text("Volver al pincel al levantar") })
        key(pagina.revision) { // los trazos no son estado de Compose: se releen con cada cambio
            TextButton({ vaciando = true }, enabled = pagina.trazos.isNotEmpty()) { Text("Vaciar página") }
        }
    }

    if (vaciando) {
        AlertDialog(
            onDismissRequest = { vaciando = false },
            title = { Text("¿Vaciar la página?") },
            text = { Text("Se borra todo lo escrito, también el resaltador. Las imágenes y los textos se quedan. Puedes recuperarlos con Deshacer mientras sigas en esta página.") },
            confirmButton = {
                TextButton({
                    vaciando = false
                    pagina.vaciar()
                }) { Text("Vaciar") }
            },
            dismissButton = { TextButton({ vaciando = false }) { Text("Cancelar") } },
        )
    }
}
