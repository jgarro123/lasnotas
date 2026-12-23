package io.github.jgarro123.lasnotas

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RenderNode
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import io.github.jgarro123.lasnotas.almacen.Margen
import io.github.jgarro123.lasnotas.almacen.Papel
import io.github.jgarro123.lasnotas.almacen.TipoPapel
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Dibuja el color de la hoja y sus líneas o puntos. Las posiciones se calculan una sola vez y se dibujan
 * como líneas, no como imagen: son nítidas con cualquier ampliación.
 */
class PapelLienzo {
    private data class Hecho(val papel: Papel, val ancho: Float, val alto: Float, val margen: Margen, val enPdf: Boolean)

    private var hecho: Hecho? = null
    private var lineas = FloatArray(0)
    private var puntos = FloatArray(0)
    private var bandas: List<RenderNode>? = null
    private val hoja = Paint()
    private val pintura = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }

    /**
     * [lienzo] ya está en unidades de página, y en blanco. [ancho] y [alto] son los del original. Con [enPdf] solo se
     * pinta lo ampliado: lo demás es del PDF.
     */
    fun dibujar(lienzo: Canvas, papel: Papel, ancho: Float, alto: Float, margen: Margen = Margen.NADA, enPdf: Boolean = false) {
        if (enPdf && margen.esNada) return
        val pedido = Hecho(papel, ancho, alto, margen, enPdf)
        if (hecho != pedido) {
            hecho = pedido
            lineas = papel.lineas(ancho, alto, margen, enPdf)
            puntos = papel.puntos(ancho, alto, margen, enPdf)
            bandas = null
            hoja.color = papel.colorHoja
            pintura.color = papel.colorGuias
        }
        if (!enPdf && papel.colorHoja != Papel.BLANCO) margen.zona(ancho, alto).let { lienzo.drawRect(it.izquierda, it.arriba, it.derecha, it.abajo, hoja) }
        if (lineas.isNotEmpty()) {
            pintura.strokeWidth = papel.grosorLinea
            lienzo.drawLines(lineas, pintura)
        }
        if (puntos.isEmpty()) return
        pintura.strokeWidth = papel.radioPunto * 2
        if (puntos.size <= POR_BANDA || !lienzo.isHardwareAccelerated) return lienzo.drawPoints(puntos, pintura)
        (bandas?.takeIf { todas -> todas.all { it.hasDisplayList() } } ?: grabarBandas(margen.zona(ancho, alto), papel.radioPunto).also { bandas = it }).forEach(lienzo::drawRenderNode)
    }

    /**
     * En una hoja ampliada puede haber decenas de miles de puntos. Se graban una vez, por bandas, y al mover la
     * hoja solo se repiten las bandas que se ven: de descartar las demás se encarga Android.
     */
    private fun grabarBandas(zona: Limites, radio: Float) = (puntos.indices step POR_BANDA).map { desde ->
        val cuantos = minOf(POR_BANDA, puntos.size - desde)
        val izquierda = floor(zona.izquierda).toInt()
        val arriba = floor(puntos[desde + 1] - radio).toInt()
        val abajo = ceil(puntos[desde + cuantos - 1] + radio).toInt()
        RenderNode("puntos").apply {
            setPosition(izquierda, arriba, ceil(zona.derecha).toInt(), abajo)
            val lienzo = beginRecording()
            try {
                lienzo.translate(-izquierda.toFloat(), -arriba.toFloat())
                lienzo.drawPoints(puntos, desde, cuantos, pintura)
            } finally {
                endRecording()
            }
        }
    }

    private companion object {
        /** Coordenadas, dos por punto. */
        const val POR_BANDA = 10_000
    }
}

private val coloresGuias = listOf(
    "Gris claro" to Papel.COLOR,
    "Gris oscuro" to 0xFF6B7380.toInt(),
    "Blanco" to Papel.BLANCO,
    "Azul" to 0xFFB9CFE8.toInt(),
    "Verde" to 0xFFB9D8C2.toInt(),
    "Arena" to 0xFFE0CFAE.toInt(),
    "Rosa" to 0xFFEBC6D0.toInt(),
)

private val coloresHoja = listOf(
    "Blanca" to Papel.BLANCO,
    "Negra" to 0xFF000000.toInt(),
    "Gris oscura" to 0xFF2B2D31.toInt(),
    "Marfil" to 0xFFFFFAEE.toInt(),
    "Amarilla" to 0xFFFFF5CC.toInt(),
    "Verde" to 0xFFEBF5EA.toInt(),
    "Azul" to 0xFFE9F2FB.toInt(),
    "Rosa" to 0xFFFCEEF1.toInt(),
    "Gris clara" to 0xFFF0F1F3.toInt(),
)

private const val SIN_ALFA = 0xFFFFFF

/** Cambia el color de las guías sin tocar su opacidad. */
private fun Papel.conColor(rgb: Int) = copy(color = rgb and SIN_ALFA or (color and SIN_ALFA.inv()))
private fun Papel.conOpacidad(parte: Float) = copy(color = color and SIN_ALFA or ((parte * 255).roundToInt() shl 24))

/**
 * Elegir y personalizar la hoja. La muestra queda fija y los controles se desplazan debajo, para ver cada
 * cambio al momento; si la pantalla es baja se desplaza todo.
 */
@Composable
private fun EditorHoja(
    papel: Papel,
    elegir: (Papel) -> Unit,
    paraNuevos: Boolean,
    alCambiarParaNuevos: (Boolean) -> Unit,
    antes: @Composable () -> Unit = {},
    despues: @Composable () -> Unit = {},
) {
    var otroColor by remember { mutableStateOf(false) }
    if (otroColor) SelectorColor(papel.colorHoja, { otroColor = false }) { elegir(papel.conHoja(opaco(it))) }
    val desplazable = Modifier.verticalScroll(rememberScrollState())
    val fija = LocalConfiguration.current.screenHeightDp >= 700
    Column(if (fija) Modifier else desplazable, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        antes()
        Fichas { TipoPapel.entries.forEach { FilterChip(papel.clave == it.clave, { elegir(papel.copy(clave = it.clave)) }, { Text(it.nombre) }) } }
        MuestraHoja(papel)
        Column(if (fija) Modifier.weight(1f, fill = false).then(desplazable) else Modifier) {
            if (papel.tipo != TipoPapel.BLANCA) ControlesGuias(papel, elegir)
            Text("Color de la hoja", style = MaterialTheme.typography.labelLarge)
            Fichas {
                coloresHoja.forEach { (nombre, color) ->
                    FichaColor(nombre, color, papel.colorHoja == color) { elegir(papel.conHoja(color)) }
                }
                val propia = coloresHoja.none { it.second == papel.colorHoja }
                FichaColor("Otro color", if (propia) papel.colorHoja else null, propia) { otroColor = true }
            }
            if (esOscura(papel.colorHoja)) {
                Text("En esta hoja, la tinta negra o muy oscura no se ve. Escribe con colores claros.", style = MaterialTheme.typography.bodySmall)
            }
            despues()
            Row(
                Modifier.fillMaxWidth().heightIn(min = BOTON).toggleable(paraNuevos, role = Role.Checkbox, onValueChange = alCambiarParaNuevos),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(paraNuevos, null, Modifier.padding(end = 12.dp))
                Text("Empezar con esta hoja los cuadernos nuevos")
            }
        }
    }
}

@Composable
private fun ControlesGuias(papel: Papel, elegir: (Papel) -> Unit) {
    var otroColor by remember { mutableStateOf(false) }
    val cuadros = papel.tipo == TipoPapel.CUADRICULA
    val mm = Papel.aMm(papel.separacion)
    Deslizador(if (cuadros) "Tamaño de los cuadros" else "Separación", "%.1f mm".format(mm), mm, 3f..30f) {
        elegir(papel.copy(separacion = Papel.deMm(it)))
    }
    Fichas {
        Papel.HABITUALES.forEach { (medida, separacion) ->
            FilterChip(mm == medida, { elegir(papel.copy(separacion = separacion)) }, { Text("${medida.toInt()} mm") })
        }
    }
    val (nombre, ancho) = if (papel.tipo == TipoPapel.PUNTOS) "Tamaño del punto" to papel.radioPunto * 2 else "Grosor" to papel.grosorLinea
    Deslizador(nombre, "%.2f mm".format(ancho * Papel.MM), papel.grosor, Papel.GROSORES) { elegir(papel.copy(grosor = it)) }
    val opacidad = (papel.color ushr 24) / 255f
    Deslizador("Opacidad", "${(opacidad * 100).roundToInt()} %", opacidad, 0.1f..1f) { elegir(papel.conOpacidad(it)) }

    Text("Color de las guías", style = MaterialTheme.typography.labelLarge)
    val rgb = papel.color and SIN_ALFA
    Fichas {
        coloresGuias.forEach { (nombre, color) -> FichaColor(nombre, color, rgb == color and SIN_ALFA) { elegir(papel.conColor(color)) } }
        val propio = coloresGuias.none { rgb == it.second and SIN_ALFA }
        FichaColor("Otro color", if (propio) papel.color or SIN_ALFA.inv() else null, propio) { otroColor = true }
    }
    if (otroColor) {
        SelectorColor(papel.color, { otroColor = false }) {
            elegir(papel.conColor(it))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Fichas(contenido: @Composable () -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { contenido() }

@Composable
private fun FichaColor(nombre: String, color: Int?, elegida: Boolean, alTocar: () -> Unit) = FilterChip(
    elegida, alTocar, { Text(nombre) },
    leadingIcon = color?.let {
        { Box(Modifier.size(16.dp).background(Color(it), CircleShape).border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)) }
    },
)

@Composable
private fun Deslizador(nombre: String, valor: String, posicion: Float, rango: ClosedFloatingPointRange<Float>, mover: (Float) -> Unit) = Column {
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        Text(nombre, style = MaterialTheme.typography.labelLarge)
        Text(valor, style = MaterialTheme.typography.bodyMedium)
    }
    Slider(
        posicion.coerceIn(rango), mover,
        Modifier.semantics {
            contentDescription = nombre
            stateDescription = valor
        },
        valueRange = rango,
    )
}

/** Un trozo de hoja, para elegir el tipo de un vistazo. Las guías van a tamaño legible, no al de verdad. */
@Composable
internal fun MiniaturaPapel(papel: Papel, modifier: Modifier) {
    val dibujo = remember { PapelLienzo() }
    val visible = papel.copy(separacion = Papel.SEPARACION, grosor = papel.grosor.coerceAtLeast(2f))
    Box(
        modifier.background(Color.White).clipToBounds().drawBehind {
            val escala = size.width / LADO_MINIATURA
            if (escala > 0) drawIntoCanvas { lienzo ->
                lienzo.save()
                lienzo.scale(escala, escala)
                dibujo.dibujar(lienzo.nativeCanvas, visible, LADO_MINIATURA, size.height / escala)
                lienzo.restore()
            }
        },
    )
}

/** En unidades de página: caben unas cinco líneas. */
private const val LADO_MINIATURA = 180f

@Composable
private fun MuestraHoja(papel: Papel) {
    val dibujo = remember { PapelLienzo() }
    Box(
        Modifier.fillMaxWidth().height(140.dp).background(Color.White)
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

/** Para volver a empezar en blanco basta con marcarlo en una hoja blanca. */
private fun Pagina.recordarHoja(papel: Papel, paraNuevos: Boolean) {
    if (paraNuevos) ajustes = ajustes.copy(hojaNueva = papel.visible.takeUnless { it.esBlanca })
}

private val Pagina.hojaNueva get() = ajustes.hojaNueva ?: Papel.BLANCA

/** El nombre y el tipo de hoja de un cuaderno nuevo. */
@Composable
fun DialogoNuevoCuaderno(pagina: Pagina, cerrar: () -> Unit, crear: (nombre: String, papel: Papel) -> Unit) {
    var nombre by remember { mutableStateOf("") }
    var papel by remember { mutableStateOf(pagina.hojaNueva) }
    var paraNuevos by remember { mutableStateOf(false) }
    val foco = remember { FocusRequester() }
    LaunchedEffect(Unit) { foco.requestFocus() }
    AlertDialog(
        onDismissRequest = cerrar,
        title = { Text("Nuevo cuaderno") },
        text = {
            EditorHoja(papel, { papel = it }, paraNuevos, { paraNuevos = it }, antes = {
                OutlinedTextField(
                    nombre, { nombre = it }, Modifier.fillMaxWidth().focusRequester(foco),
                    label = { Text("Nombre") }, singleLine = true,
                )
            })
        },
        confirmButton = {
            TextButton({
                cerrar()
                pagina.recordarHoja(papel, paraNuevos)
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
    var paraNuevos by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = cerrar,
        title = { Text("Color y medidas del fondo") },
        text = {
            EditorHoja(papel, { papel = it }, paraNuevos, { paraNuevos = it }, despues = {
                Text("Dónde", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelLarge)
                Fichas {
                    FilterChip(!todas, { todas = false }, { Text("Solo esta página") }, enabled = ficha.fondo == null)
                    FilterChip(todas, { todas = true }, { Text("Todo el cuaderno") })
                }
                if (ficha.fondo != null) {
                    Text("Las páginas del PDF no cambian: solo las hojas que agregues.", style = MaterialTheme.typography.bodySmall)
                }
            })
        },
        confirmButton = {
            TextButton({
                cerrar()
                pagina.recordarHoja(papel, paraNuevos)
                libreta.cambiarPapel(paginaId, papel, todas)
            }) { Text("Aplicar") }
        },
        dismissButton = { TextButton(cerrar) { Text("Cancelar") } },
    )
}
