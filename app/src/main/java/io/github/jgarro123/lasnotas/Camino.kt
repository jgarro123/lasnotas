package io.github.jgarro123.lasnotas

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import kotlin.math.hypot

/** Lo que se va rodeando, con el lazo o con el borrador. En unidades de página. */
class Camino(x: Float, y: Float) {
    private val xs = arrayListOf(x)
    private val ys = arrayListOf(y)
    private val linea = Path().apply { moveTo(x, y) }

    val inicio get() = Punto(xs[0], ys[0])

    /** Aún no se ha separado de donde empezó: no rodea nada. */
    var esToque = true
        private set

    /** Devuelve si cambió: lo que no se distingue se descarta. */
    fun seguir(x: Float, y: Float, dp: Float): Boolean {
        if (hypot(x - xs.last(), y - ys.last()) < 2 * dp) return false
        xs += x
        ys += y
        linea.lineTo(x, y)
        if (hypot(x - xs[0], y - ys[0]) > TOQUE * dp) esToque = false
        return true
    }

    /** Los trazos con al menos la mitad dentro. */
    fun dentro(trazos: List<Trazo>): List<Trazo> {
        val cerco = Cerco(xs.toFloatArray(), ys.toFloatArray())
        val l = cerco.limites
        return trazos.filter { trazo ->
            trazo.contorno?.intersects(l.izquierda, l.arriba, l.derecha, l.abajo) == true && trazo.puntos().let { (x, y) -> cerco.toma(x, y) }
        }
    }

    /** [relleno]: para la zona rodeada, si conviene que se note. */
    fun dibujar(canvas: Canvas, dp: Float, pintura: Paint, relleno: Paint? = null) {
        if (relleno != null) canvas.drawPath(linea, relleno)
        pintura.strokeWidth = 2 * dp
        pintura.pathEffect = DashPathEffect(floatArrayOf(6 * dp, 5 * dp), 0f)
        canvas.drawPath(linea, pintura)
        // Por dónde se va a cerrar.
        pintura.strokeWidth = dp
        canvas.drawLine(xs.last(), ys.last(), xs[0], ys[0], pintura)
        pintura.pathEffect = null
    }

    private companion object {
        /** En dp. */
        const val TOQUE = 8f
    }
}
