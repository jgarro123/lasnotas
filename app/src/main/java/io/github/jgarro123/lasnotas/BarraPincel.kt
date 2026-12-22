package io.github.jgarro123.lasnotas

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal val coloresPincel = listOf(
    "Azul oscuro" to 0xFF1B2440,
    "Negro" to 0xFF000000,
    "Gris" to 0xFF757575,
    "Azul" to 0xFF1E66D0,
    "Verde" to 0xFF2E8B57,
    "Rojo" to 0xFFD32F2F,
    "Naranja" to 0xFFF57C00,
    "Amarillo" to 0xFFFFD600,
    "Rosa" to 0xFFEC5FA0,
    "Morado" to 0xFF7E57C2,
).map { (nombre, color) -> nombre to color.toInt() }

/** Color y grosor del pincel elegido, los pinceles propios y los favoritos. */
@Composable
fun BarraPincel(estuche: Estuche, alCambiar: (Estuche) -> Unit) {
    val actual = estuche.actual
    var eligiendoColor by remember { mutableStateOf(false) }
    var editando by rememberSaveable(stateSaver = guardaPropio) { mutableStateOf<PincelPropio?>(null) }

    // Se prepara al elegirlo, fuera del hilo de la interfaz: el primer trazo no espera.
    LaunchedEffect(actual.tipo, actual.rasgos) { withContext(Dispatchers.Default) { actual.aBrush() } }

    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        coloresPincel.forEach { (nombre, color) ->
            Muestra(nombre, color, elegida = color == actual.color) { alCambiar(estuche.retocar(color = color)) }
        }
        if (coloresPincel.none { it.second == actual.color }) {
            Muestra("Color propio", actual.color, elegida = true) { eligiendoColor = true }
        }
        TextButton({ eligiendoColor = true }) { Text("Otro color") }

        Text("Grosor %.1f".format(actual.grosor), Modifier.width(88.dp), style = MaterialTheme.typography.bodySmall)
        Slider(
            value = actual.grosor,
            onValueChange = { alCambiar(estuche.retocar(grosor = it)) },
            modifier = Modifier.width(180.dp).semantics { contentDescription = "Grosor" },
            valueRange = actual.tipo.grosores,
        )
        TextButton({ alCambiar(estuche.alternarFavorito()) }) {
            Text(if (estuche.actualEsFavorito) "Quitar favorito" else "Guardar favorito")
        }
        estuche.propioElegido?.let { propio -> TextButton({ editando = propio }) { Text("Editar pincel") } }
        TextButton({ editando = PincelPropio(PincelPropio.nuevoId(), "", actual) }) { Text("Crear pincel") }

        if (estuche.propios.isNotEmpty() || estuche.favoritos.isNotEmpty()) VerticalDivider(Modifier.height(28.dp))
        estuche.propios.forEach { propio ->
            FilterChip(
                selected = propio.id == estuche.propioElegido?.id,
                onClick = { alCambiar(estuche.usarPropio(propio)) },
                label = { Text(propio.nombre) },
                leadingIcon = { Punto(propio.ajuste.color) },
            )
        }
        estuche.favoritos.forEach { favorito ->
            FilterChip(
                selected = favorito == actual,
                onClick = { alCambiar(estuche.usar(favorito)) },
                label = { Text("${favorito.tipo.nombre} %.1f".format(favorito.grosor)) },
                leadingIcon = { Punto(favorito.color) },
            )
        }
    }

    if (eligiendoColor) {
        SelectorColor(actual.color, { eligiendoColor = false }) {
            eligiendoColor = false
            alCambiar(estuche.retocar(color = it))
        }
    }
    editando?.let { propio ->
        EditorPincel(
            inicial = propio,
            existe = estuche.propios.any { it.id == propio.id },
            cerrar = { editando = null },
            guardar = { alCambiar(estuche.guardarPropio(it)) },
            duplicar = { alCambiar(estuche.guardarPropio(it).duplicarPropio(it.id)) },
            borrar = { alCambiar(estuche.borrarPropio(propio.id)) },
        )
    }
}

@Composable
private fun Punto(color: Int) = Box(Modifier.size(16.dp).background(Color(color), CircleShape))

@Composable
internal fun Muestra(nombre: String, color: Int, elegida: Boolean, alTocar: () -> Unit) {
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .selectable(elegida, role = Role.RadioButton, onClick = alTocar)
            .semantics { contentDescription = nombre },
        contentAlignment = Alignment.Center,
    ) {
        val borde = if (elegida) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        Box(Modifier.size(if (elegida) 34.dp else 26.dp).border(if (elegida) 3.dp else 1.dp, borde, CircleShape))
        Box(Modifier.size(24.dp).background(Color(color), CircleShape))
    }
}

@Composable
internal fun SelectorColor(inicial: Int, cerrar: () -> Unit, elegir: (Int) -> Unit) {
    val partes = remember { FloatArray(3).also { android.graphics.Color.colorToHSV(inicial, it) } }
    var tono by remember { mutableFloatStateOf(partes[0]) }
    var intensidad by remember { mutableFloatStateOf(partes[1]) }
    var brillo by remember { mutableFloatStateOf(partes[2]) }
    val color = android.graphics.Color.HSVToColor(floatArrayOf(tono, intensidad, brillo))

    AlertDialog(
        onDismissRequest = cerrar,
        title = { Text("Otro color") },
        text = {
            Column {
                Box(Modifier.fillMaxWidth().height(48.dp).background(Color(color), MaterialTheme.shapes.medium))
                Control("Tono", tono, 0f..360f) { tono = it }
                Control("Intensidad", intensidad, 0f..1f) { intensidad = it }
                Control("Brillo", brillo, 0f..1f) { brillo = it }
            }
        },
        confirmButton = { TextButton({ elegir(color) }) { Text("Usar") } },
        dismissButton = { TextButton(cerrar) { Text("Cancelar") } },
    )
}

@Composable
private fun Control(nombre: String, valor: Float, rango: ClosedFloatingPointRange<Float>, alCambiar: (Float) -> Unit) {
    Text(nombre)
    Slider(valor, alCambiar, Modifier.semantics { contentDescription = nombre }, valueRange = rango)
}
