package io.github.jgarro123.lasnotas

import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.dp
import io.github.jgarro123.lasnotas.almacen.Papel
import io.github.jgarro123.lasnotas.almacen.TipoPapel

/**
 * Dibuja las líneas o los puntos de la hoja. Las posiciones se calculan una sola vez y se dibujan como
 * líneas, no como imagen: son nítidas con cualquier ampliación.
 */
class PapelLienzo {
    private var hecho: Triple<Papel, Float, Float>? = null
    private var lineas = FloatArray(0)
    private var puntos = FloatArray(0)
    private val pintura = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }

    /** [lienzo] ya está en unidades de página. */
    fun dibujar(lienzo: Canvas, papel: Papel, ancho: Float, alto: Float) {
        if (papel.tipo == TipoPapel.BLANCA) return
        if (hecho?.let { it.first == papel && it.second == ancho && it.third == alto } != true) {
            hecho = Triple(papel, ancho, alto)
            lineas = papel.lineas(ancho, alto)
            puntos = papel.puntos(ancho, alto)
        }
        pintura.color = papel.color
        if (lineas.isNotEmpty()) {
            pintura.strokeWidth = Papel.GROSOR
            lienzo.drawLines(lineas, pintura)
        }
        if (puntos.isNotEmpty()) {
            pintura.strokeWidth = Papel.RADIO_PUNTO * 2
            lienzo.drawPoints(puntos, pintura)
        }
    }
}

/** 1000 unidades son 210 mm. */
private val separaciones = listOf("5 mm" to 24f, "7 mm" to Papel.SEPARACION, "10 mm" to 48f)

private val colores = listOf(
    "Gris" to Papel.COLOR,
    "Azul" to 0xFFB9CFE8.toInt(),
    "Verde" to 0xFFB9D8C2.toInt(),
    "Arena" to 0xFFE0CFAE.toInt(),
    "Rosa" to 0xFFEBC6D0.toInt(),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SelectorPapel(papel: Papel, elegir: (Papel) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TipoPapel.entries.forEach { tipo ->
                FilterChip(papel.clave == tipo.clave, { elegir(papel.copy(clave = tipo.clave)) }, { Text(tipo.nombre) })
            }
        }
        if (papel.tipo != TipoPapel.BLANCA) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                separaciones.forEach { (nombre, valor) ->
                    FilterChip(papel.separacion == valor, { elegir(papel.copy(separacion = valor)) }, { Text(nombre) })
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                colores.forEach { (nombre, color) ->
                    FilterChip(
                        papel.color == color, { elegir(papel.copy(color = color)) }, { Text(nombre) },
                        leadingIcon = { Box(Modifier.size(16.dp).background(Color(color), CircleShape)) },
                    )
                }
            }
        }
        val dibujo = remember { PapelLienzo() }
        Box(
            Modifier.fillMaxWidth().height(120.dp).background(Color.White)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant).clipToBounds()
                .drawBehind {
                    // La muestra tiene el ancho de una hoja: así se compara la separación de verdad.
                    val escala = size.width / ANCHO_PAGINA
                    if (escala > 0) drawIntoCanvas { lienzo ->
                        lienzo.save()
                        lienzo.scale(escala, escala)
                        dibujo.dibujar(lienzo.nativeCanvas, papel, ANCHO_PAGINA, ALTO_PAGINA)
                        lienzo.restore()
                    }
                },
        )
    }
}

/** El nombre y el tipo de hoja de un cuaderno nuevo. */
@Composable
fun DialogoNuevoCuaderno(cerrar: () -> Unit, crear: (nombre: String, papel: Papel) -> Unit) {
    var nombre by remember { mutableStateOf("") }
    var papel by remember { mutableStateOf(Papel.BLANCA) }
    val foco = remember { FocusRequester() }
    LaunchedEffect(Unit) { foco.requestFocus() }
    AlertDialog(
        onDismissRequest = cerrar,
        title = { Text("Nuevo cuaderno") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    nombre, { nombre = it }, Modifier.fillMaxWidth().focusRequester(foco),
                    label = { Text("Nombre") }, singleLine = true,
                )
                Text("Tipo de hoja")
                SelectorPapel(papel) { papel = it }
            }
        },
        confirmButton = {
            TextButton({
                cerrar()
                crear(nombre, papel)
            }, enabled = nombre.isNotBlank()) { Text("Crear") }
        },
        dismissButton = { TextButton(cerrar) { Text("Cancelar") } },
    )
}

/** Cambia la hoja de la página abierta o la de todo su cuaderno. */
@Composable
fun DialogoTipoHoja(paginaId: String, pagina: Pagina, libreta: Libreta, cerrar: () -> Unit) {
    val biblioteca = libreta.biblioteca ?: return
    val ficha = biblioteca.paginas[paginaId] ?: return
    var papel by remember { mutableStateOf(biblioteca.papelDe(ficha)) }
    var todas by remember { mutableStateOf(ficha.fondo != null) }
    AlertDialog(
        onDismissRequest = cerrar,
        title = { Text("Tipo de hoja") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SelectorPapel(papel) { papel = it }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!todas, { todas = false }, { Text("Solo esta página") }, enabled = ficha.fondo == null)
                    FilterChip(todas, { todas = true }, { Text("Todo el cuaderno") })
                }
                if (ficha.fondo != null) {
                    Text("Las páginas del PDF no cambian: solo las hojas que agregues.", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton({
                cerrar()
                libreta.cambiarPapel(paginaId, papel, todas, pagina)
            }) { Text("Aplicar") }
        },
        dismissButton = { TextButton(cerrar) { Text("Cancelar") } },
    )
}
