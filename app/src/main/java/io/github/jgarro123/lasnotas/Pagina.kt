package io.github.jgarro123.lasnotas

import android.graphics.RectF
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.ink.brush.Brush
import androidx.ink.brush.InputToolType
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import androidx.lifecycle.ViewModel
import kotlin.math.sin

/** La página mide 1000 unidades de ancho con la proporción de una hoja A4. */
const val ANCHO_PAGINA = 1000f
const val ALTO_PAGINA = 1414f

enum class Herramienta { LAPIZ, BORRADOR }

/** Un trazo terminado y el pincel con que se hizo. El contorno ya calculado hace que borrar sea rápido. */
class Trazo(val tinta: Stroke, val pincel: AjustePincel) {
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
    var estuche by mutableStateOf(Estuche())
    var conDedo by mutableStateOf(false)

    private var estucheCargado = false

    /**
     * Lee los pinceles guardados una sola vez por cada Pagina. Al girar la tableta ya están; si Android
     * cerró la app en segundo plano, se leen de nuevo y no se pisan con los de fábrica.
     */
    fun cargarEstuche(leer: () -> String?) {
        if (estucheCargado) return
        estuche = Estuche.deTexto(leer())
        estucheCargado = true
    }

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

/** Mil garabatos del tamaño de una palabra, para probar el lápiz con la página cargada. */
fun trazosDePrueba(): List<Trazo> {
    val pincel = AjustePincel(TipoPincel.PLUMA)
    val brush = pincel.aBrush()
    return List(1000) { n -> garabato(n, pincel, brush) }
}

private fun garabato(n: Int, pincel: AjustePincel, brush: Brush): Trazo {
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
    return Trazo(Stroke(brush, puntos), pincel)
}
