package io.github.jgarro123.lasnotas

import android.graphics.RectF
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.ink.brush.Brush
import androidx.ink.brush.InputToolType
import androidx.ink.brush.StockBrushes
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import androidx.lifecycle.ViewModel
import kotlin.math.sin

/** La página mide 1000 unidades de ancho con la proporción de una hoja A4. */
const val ANCHO_PAGINA = 1000f
const val ALTO_PAGINA = 1414f

enum class Herramienta { LAPIZ, BORRADOR }

/** Un trazo terminado, con su contorno ya calculado para que borrar sea rápido. */
class Trazo(val tinta: Stroke) {
    val contorno: RectF? = tinta.shape.computeBoundingBox()?.let { RectF(it.xMin, it.yMin, it.xMax, it.yMax) }
}

/** Vive más que la pantalla: girar la tableta no borra lo escrito. Todavía no se guarda en disco. */
class Pagina : ViewModel() {
    private val historial = Historial<Trazo>()
    val medidor = MedidorLapiz()

    /** Cambia con cada modificación, para que la interfaz se entere. */
    var revision by mutableIntStateOf(0)
        private set
    var herramienta by mutableStateOf(Herramienta.LAPIZ)
    var conDedo by mutableStateOf(false)

    val trazos: List<Trazo> get() = historial.elementos
    val puedeDeshacer get() = historial.puedeDeshacer
    val puedeRehacer get() = historial.puedeRehacer

    /** El lienzo se suscribe aquí para redibujarse. */
    var alCambiar: (() -> Unit)? = null

    fun agregar(nuevos: List<Trazo>) = cambiar { historial.agregar(nuevos) }
    fun borrar(quitar: Set<Trazo>) = cambiar { historial.borrar(quitar) }
    fun deshacer() = cambiar { historial.deshacer() }
    fun rehacer() = cambiar { historial.rehacer() }

    private fun cambiar(accion: () -> Unit) {
        accion()
        revision++
        alCambiar?.invoke()
    }
}

val pincel: Brush = Brush.createWithColorIntArgb(
    family = StockBrushes.pressurePen(),
    colorIntArgb = 0xFF1B2440.toInt(),
    size = 3.5f,
    epsilon = 0.05f,
)

/** Mil garabatos del tamaño de una palabra, para probar el lápiz con la página cargada. */
fun trazosDePrueba(): List<Trazo> = List(1000) { n ->
    val x0 = 40f + (n % 20) * 46f
    val y0 = 40f + (n / 20) * 27f
    val puntos = MutableStrokeInputBatch()
    repeat(30) { i ->
        puntos.add(
            type = InputToolType.STYLUS,
            x = x0 + i * 1.3f,
            y = y0 + 7f * sin(i * 0.9f + n),
            elapsedTimeMillis = i * 5L,
            pressure = 0.5f,
        )
    }
    Trazo(Stroke(pincel, puntos))
}
