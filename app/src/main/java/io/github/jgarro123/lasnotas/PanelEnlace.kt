package io.github.jgarro123.lasnotas

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.jgarro123.lasnotas.almacen.BordeEnlace
import io.github.jgarro123.lasnotas.almacen.EnlaceInterno
import io.github.jgarro123.lasnotas.almacen.Objeto
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt

@Composable
internal fun PanelEnlace(pagina: Pagina) {
    val inicial = pagina.ajustes.enlace
    var ajuste by remember(inicial) { mutableStateOf(inicial) }
    fun guardar() {
        pagina.ajustes = pagina.ajustes.copy(enlace = ajuste)
        pagina.actualizarPropuesta(ajuste)
    }
    Titulo("Enlazar páginas") {
        TextButton({ guardar(); pagina.cerrarPanel() }) { Text("Listo") }
    }
    ModosEnlace(ajuste.icono) {
        ajuste = ajuste.copy(icono = it)
        guardar()
    }
    EstiloEnlace(ajuste, { ajuste = it }, ::guardar)
}

@Composable
internal fun CambiarEstilo(pagina: Pagina, objeto: Objeto, cerrar: () -> Unit) {
    val enlace = objeto.contenido as? EnlaceInterno ?: return
    var ajuste by remember(objeto) { mutableStateOf(enlace.ajusteDeVuelta().copy(icono = enlace.icono, lado = objeto.marco?.ancho ?: 16f)) }
    AlertDialog(onDismissRequest = cerrar, title = { Text("Estilo del enlace") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            EstiloEnlace(ajuste, { ajuste = it }, {}, tamanoIcono = false)
        }
    }, confirmButton = {
        TextButton({
            val nuevo = enlace.copy(color = ajuste.color, grosor = ajuste.grosor, borde = ajuste.borde, ladoMarca = ajuste.ladoMarca)
            if (nuevo != enlace && objeto in pagina.objetos && !objeto.bloqueado) pagina.cambiarObjeto(objeto, objeto.con(contenido = nuevo))
            cerrar()
        }) { Text("Guardar") }
    }, dismissButton = { TextButton(cerrar) { Text("Cancelar") } })
}

@Composable
private fun EstiloEnlace(ajuste: AjusteEnlace, cambiar: (AjusteEnlace) -> Unit, guardar: () -> Unit, tamanoIcono: Boolean = true) {
    var color by remember { mutableStateOf(false) }
    val marca = remember { MarcaEnlace() }
    Canvas(Modifier.fillMaxWidth().height(90.dp).background(MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.shapes.medium)) {
        val lado = ajuste.lado.coerceAtMost(AjusteEnlace.MAXIMO) * 0.3.dp.toPx()
        val marco = if (ajuste.icono) Recuadro(center.x, center.y, lado, lado)
            else Recuadro(center.x, center.y, size.width * 0.64f, 52.dp.toPx())
        marca.dibujar(drawContext.canvas.nativeCanvas, marco, ajuste.copy(grosor = ajuste.grosor * 0.85.dp.toPx(), ladoMarca = ajuste.ladoMarca.dp.toPx()))
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Color", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
        for (tono in listOf(0xFF048464, 0xFF3C65A8, 0xFF7950A4, 0xFFC36240).map { it.toInt() }) {
            Muestra(nombreDeColor(tono), tono, ajuste.color == tono) { cambiar(ajuste.copy(color = tono)); guardar() }
        }
        BotonIcono(Iconos.Agregar, "Más colores", tinta = androidx.compose.ui.graphics.Color(ajuste.color)) { color = true }
    }
    if (color) SelectorColor(ajuste.color, { color = false }) { cambiar(ajuste.copy(color = it)); guardar() }
    if (ajuste.icono) {
        if (tamanoIcono) TamanoIcono(ajuste.lado, { cambiar(ajuste.copy(lado = it)) }, guardar)
    } else {
        Text("Delimitación", style = MaterialTheme.typography.labelLarge)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            for (tipo in BordeEnlace.entries) FilterChip(ajuste.borde == tipo, {
                cambiar(ajuste.copy(borde = tipo))
                guardar()
            }, { Text(tipo.nombre, style = MaterialTheme.typography.labelMedium) })
        }
        if (ajuste.borde != BordeEnlace.NINGUNO) {
            Text("Grosor · ${ajuste.grosor}", style = MaterialTheme.typography.labelLarge)
            Slider(ajuste.grosor, { cambiar(ajuste.copy(grosor = (it * 4).roundToInt() / 4f)) },
                valueRange = 0.25f..8f, onValueChangeFinished = guardar)
        }
        TamanoIcono(ajuste.ladoMarca, { cambiar(ajuste.copy(ladoMarca = it)) }, guardar, 36f, "Flecha")
        Text("Arrastra una esquina o un lado para ajustar la zona. Desde el centro la puedes mover.", style = MaterialTheme.typography.bodySmall)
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
internal fun TamanoIcono(
    lado: Float, cambiar: (Float) -> Unit, listo: () -> Unit = {}, maximo: Float = AjusteEnlace.MAXIMO,
    nombre: String = "Tamaño", minimo: Float = AjusteEnlace.MINIMO,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("$nombre · ${lado.roundToInt()}", Modifier.widthIn(min = 88.dp), style = MaterialTheme.typography.labelLarge)
        Slider(log2(lado.coerceIn(minimo, maximo)), { cambiar(2f.pow(it).roundToInt().toFloat()) },
            Modifier.weight(1f).semantics { contentDescription = nombre },
            valueRange = log2(minimo)..log2(maximo), onValueChangeFinished = listo)
        TextButton({ cambiar(minimo); listo() }) { Text("Mini") }
    }
}
