package io.github.jgarro123.lasnotas

import kotlin.math.ceil
import kotlin.math.hypot

/**
 * Lo que se rodeó con el lazo. Se cierra solo, uniendo el final con el principio.
 *
 * Un trazo queda seleccionado si al menos la mitad de su longitud está dentro ([toma]): no hace falta
 * rodearlo con cuidado, y rozar una palabra vecina no la arrastra.
 */
class Cerco(private val xs: FloatArray, private val ys: FloatArray) {
    val limites = if (xs.isEmpty()) Limites(0f, 0f, 0f, 0f) else Limites(xs.min(), ys.min(), xs.max(), ys.max())

    /** También es «dentro» lo rodeado dos veces y las dos mitades de un ocho. */
    fun contiene(x: Float, y: Float): Boolean {
        if (x < limites.izquierda || x > limites.derecha || y < limites.arriba || y > limites.abajo) return false
        var vueltas = 0
        var j = xs.lastIndex
        for (i in xs.indices) {
            val baja = ys[j] <= y
            if (baja != (ys[i] <= y)) {
                val lado = (xs[i] - xs[j]) * (y - ys[j]) - (x - xs[j]) * (ys[i] - ys[j])
                if (baja && lado > 0) vueltas++ else if (!baja && lado < 0) vueltas--
            }
            j = i
        }
        return vueltas != 0
    }

    fun toma(x: FloatArray, y: FloatArray) = parteDentro(x, y) >= MITAD

    /** De 0 a 1, cuánto de la longitud del trazo queda dentro. */
    fun parteDentro(x: FloatArray, y: FloatArray): Float {
        if (x.isEmpty()) return 0f
        var total = 0f
        var dentro = 0f
        for (i in 1 until x.size) {
            val dx = x[i] - x[i - 1]
            val dy = y[i] - y[i - 1]
            val largo = hypot(dx, dy)
            if (largo == 0f) continue
            total += largo
            // Un tramo largo, como el de una línea recta, se prueba por partes.
            val partes = ceil(largo / TRAMO).toInt().coerceAtMost(1000)
            for (p in 0 until partes) {
                val f = (p + 0.5f) / partes
                if (contiene(x[i - 1] + dx * f, y[i - 1] + dy * f)) dentro += largo / partes
            }
        }
        // Un punto no tiene longitud: está o no está.
        return if (total == 0f) (if (contiene(x[0], y[0])) 1f else 0f) else dentro / total
    }

    private companion object {
        const val MITAD = 0.5f
        const val TRAMO = 5f
    }
}
