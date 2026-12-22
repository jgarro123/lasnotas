package io.github.jgarro123.lasnotas

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Qué hacer con lo seleccionado. Se ve mientras el lazo está elegido. */
@Composable
fun BarraLazo(pagina: Pagina) {
    val seleccion = pagina.seleccion
    val trazos = seleccion.trazos
    var eligiendoColor by remember { mutableStateOf(false) }

    Row(
        // Siempre del mismo alto: al seleccionar no se mueve la hoja.
        Modifier.horizontalScroll(rememberScrollState()).heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            when (trazos.size) {
                0 -> "Rodea lo que quieras seleccionar"
                1 -> "1 trazo"
                else -> "${trazos.size} trazos"
            },
            Modifier.padding(horizontal = 8.dp),
            style = MaterialTheme.typography.bodyMedium,
        )
        if (trazos.isNotEmpty()) {
            TextButton(seleccion::duplicar) { Text("Duplicar") }
            TextButton(seleccion::copiar) { Text("Copiar") }
            TextButton(seleccion::cortar) { Text("Cortar") }
        }
        if (seleccion.hayCopia) TextButton(seleccion::pegar) { Text("Pegar") }
        if (trazos.isNotEmpty()) {
            TextButton(seleccion::borrar) { Text("Borrar") }
            val color = remember(trazos) { trazos.map { it.pincel.color }.distinct().singleOrNull() }
            coloresPincel.forEach { (nombre, opcion) ->
                Muestra(nombre, opcion, elegida = opcion == color) { seleccion.colorear(opcion) }
            }
            TextButton({ eligiendoColor = true }) { Text("Otro color") }
        }
    }

    if (eligiendoColor && trazos.isNotEmpty()) {
        SelectorColor(trazos.first().pincel.color, { eligiendoColor = false }) {
            eligiendoColor = false
            seleccion.colorear(it)
        }
    }
}
