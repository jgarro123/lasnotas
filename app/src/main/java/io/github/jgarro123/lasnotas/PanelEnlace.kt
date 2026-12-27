package io.github.jgarro123.lasnotas

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.dp
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt

@Composable
internal fun PanelEnlace(pagina: Pagina) {
    val inicial = pagina.ajustes.enlace
    var ajuste by remember(inicial) { mutableStateOf(inicial) }
    fun guardar() { pagina.ajustes = pagina.ajustes.copy(enlace = ajuste) }
    Titulo("Enlazar páginas") {
        TextButton({ guardar(); pagina.cerrarPanel() }) { Text("Listo") }
    }
    ModosEnlace(ajuste.icono) {
        ajuste = ajuste.copy(icono = it)
        guardar()
    }
    val marca = remember { MarcaEnlace() }
    Canvas(Modifier.fillMaxWidth().height(90.dp).background(MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.shapes.medium)) {
        val lado = ajuste.lado * 0.3.dp.toPx()
        val marco = if (ajuste.icono) Recuadro(center.x, center.y, lado, lado)
            else Recuadro(center.x, center.y, size.width * 0.64f, 52.dp.toPx())
        marca.dibujar(drawContext.canvas.nativeCanvas, marco, ajuste.icono, ajuste.grosor * 0.7.dp.toPx())
    }
    if (ajuste.icono) {
        TamanoIcono(ajuste.lado, { ajuste = ajuste.copy(lado = it) }, ::guardar)
        Text("Toca la hoja o desliza el lápiz para colocar el icono.", style = MaterialTheme.typography.bodySmall)
    } else {
        Text("Grosor del borde · ${ajuste.grosor.toInt()}", style = MaterialTheme.typography.labelLarge)
        Slider(ajuste.grosor, { ajuste = ajuste.copy(grosor = it) }, valueRange = 1f..8f, steps = 6, onValueChangeFinished = ::guardar)
        Text("Rodea lo escrito o traza una diagonal entre dos esquinas.", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun ModosEnlace(icono: Boolean, elegir: (Boolean) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(icono, { elegir(true) }, { Text("Icono") })
        FilterChip(!icono, { elegir(false) }, { Text("Zona") })
    }
}

/** Cada tramo duplica el lado. Entre 4 y 8 hay tanto recorrido como entre 128 y 256. */
@Composable
internal fun TamanoIcono(lado: Float, cambiar: (Float) -> Unit, listo: () -> Unit = {}) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Tamaño · ${lado.roundToInt()}", style = MaterialTheme.typography.labelLarge)
        Slider(log2(lado), { cambiar(2f.pow(it).roundToInt().toFloat()) }, Modifier.weight(1f),
            valueRange = log2(AjusteEnlace.MINIMO)..log2(AjusteEnlace.MAXIMO), onValueChangeFinished = listo)
        TextButton({ cambiar(AjusteEnlace.MINIMO); listo() }) { Text("Mini") }
    }
}
