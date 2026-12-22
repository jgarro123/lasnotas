package io.github.jgarro123.lasnotas

import android.util.Log
import androidx.ink.brush.ExperimentalInkCustomBrushApi
import androidx.ink.brush.InputToolType
import androidx.ink.geometry.MutableVec
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.StrokeInput
import io.github.jgarro123.lasnotas.almacen.ContornoSimple
import io.github.jgarro123.lasnotas.almacen.Contornos
import io.github.jgarro123.lasnotas.almacen.Entrada
import io.github.jgarro123.lasnotas.almacen.Puntos
import io.github.jgarro123.lasnotas.almacen.TrazoGuardado
import kotlin.math.PI

/** El paso entre los trazos de androidx.ink y los nuestros. Se usa fuera del hilo de la interfaz. */
fun Stroke.aPuntos(): Puntos {
    val n = inputs.size
    val punto = StrokeInput()
    val x = FloatArray(n)
    val y = FloatArray(n)
    val tiempo = IntArray(n)
    val presion = if (inputs.hasPressure()) FloatArray(n) else null
    val inclinacion = if (inputs.hasTilt()) FloatArray(n) else null
    val orientacion = if (inputs.hasOrientation()) FloatArray(n) else null
    for (i in 0 until n) {
        inputs.populate(i, punto)
        x[i] = punto.x
        y[i] = punto.y
        tiempo[i] = punto.elapsedTimeMillis.toInt()
        presion?.set(i, punto.pressure)
        inclinacion?.set(i, punto.tiltRadians)
        orientacion?.set(i, punto.orientationRadians)
    }
    return Puntos(x, y, tiempo, presion, inclinacion, orientacion)
}

fun Stroke.entrada() = when (inputs.getToolType()) {
    InputToolType.STYLUS -> Entrada.LAPIZ
    InputToolType.TOUCH -> Entrada.DEDO
    InputToolType.MOUSE -> Entrada.RATON
    else -> Entrada.OTRA
}

/** Los pinceles con textura al azar la usan para verse siempre igual. */
@OptIn(ExperimentalInkCustomBrushApi::class)
fun Stroke.semilla() = inputs.getNoiseSeed()

/** Null si no se puede dibujar. El trazo guardado no se toca: sigue en el disco. */
@OptIn(ExperimentalInkCustomBrushApi::class) // solo por la semilla
fun TrazoGuardado.aTrazo(): Trazo? = try {
    val tipo = when (entrada) {
        Entrada.LAPIZ -> InputToolType.STYLUS
        Entrada.DEDO -> InputToolType.TOUCH
        Entrada.RATON -> InputToolType.MOUSE
        Entrada.OTRA -> InputToolType.UNKNOWN
    }
    val lote = MutableStrokeInputBatch()
    val p = puntos.saneados()
    for (i in 0 until p.cantidad) {
        lote.add(
            type = tipo,
            x = p.x[i],
            y = p.y[i],
            elapsedTimeMillis = p.tiempo[i].toLong(),
            strokeUnitLengthCm = cmPorUnidad ?: StrokeInput.NO_STROKE_UNIT_LENGTH,
            pressure = p.presion?.get(i) ?: StrokeInput.NO_PRESSURE,
            tiltRadians = p.inclinacion?.get(i) ?: StrokeInput.NO_TILT,
            orientationRadians = p.orientacion?.get(i) ?: StrokeInput.NO_ORIENTATION,
        )
    }
    lote.setNoiseSeed(semilla)
    Trazo(Stroke(pincel.ajuste.aBrush(), lote), pincel.ajuste, this)
} catch (e: IllegalArgumentException) {
    Log.w("Tinta", "Trazo $id sin dibujar", e)
    null
}

/** La forma exacta que dibuja androidx.ink, para que la copia se vea igual que en la tableta. */
object ContornoTinta : Contornos {
    override fun de(trazo: TrazoGuardado): List<FloatArray> {
        val forma = trazo.aTrazo()?.tinta?.shape ?: return ContornoSimple.de(trazo)
        val punto = MutableVec()
        return (0 until forma.getRenderGroupCount()).flatMap { grupo ->
            (0 until forma.getOutlineCount(grupo)).map { linea ->
                FloatArray(forma.getOutlineVertexCount(grupo, linea) * 2).also { salida ->
                    for (i in 0 until salida.size / 2) {
                        forma.populateOutlinePosition(grupo, linea, i, punto)
                        salida[i * 2] = punto.x
                        salida[i * 2 + 1] = punto.y
                    }
                }
            }
        }
    }
}

private const val INCLINACION_MAXIMA = (PI / 2).toFloat()
private val ORIENTACION_MAXIMA = Math.nextDown((2 * PI).toFloat())

/**
 * androidx.ink rechaza el trazo entero si un punto repite posición y tiempo, retrocede en el tiempo
 * o se sale de rango. Al guardar se redondea, y eso basta para provocarlo: aquí se corrige.
 */
fun Puntos.saneados(): Puntos {
    val validos = ArrayList<Int>(cantidad)
    for (i in 0 until cantidad) {
        val previo = validos.lastOrNull()
        val sirve = previo == null || tiempo[i] > tiempo[previo] ||
            tiempo[i] == tiempo[previo] && (x[i] != x[previo] || y[i] != y[previo])
        if (sirve && tiempo[i] >= 0) validos += i
    }
    fun FloatArray.elegir(maximo: Float) = FloatArray(validos.size) { this[validos[it]].coerceIn(0f, maximo) }
    return Puntos(
        FloatArray(validos.size) { x[validos[it]] },
        FloatArray(validos.size) { y[validos[it]] },
        IntArray(validos.size) { tiempo[validos[it]] },
        presion?.elegir(1f),
        inclinacion?.elegir(INCLINACION_MAXIMA),
        orientacion?.elegir(ORIENTACION_MAXIMA),
    )
}
