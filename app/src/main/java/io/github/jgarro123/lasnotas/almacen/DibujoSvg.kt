package io.github.jgarro123.lasnotas.almacen

import io.github.jgarro123.lasnotas.TipoPincel
import io.github.jgarro123.lasnotas.aBrush
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * De dónde sale la forma de un trazo: una lista de polígonos, cada uno como x0, y0, x1, y1…
 * La app la tomará de androidx.ink para que la copia se vea igual que en la tableta.
 */
fun interface Contornos {
    fun de(trazo: TrazoGuardado): List<FloatArray>
}

/** Forma aproximada a partir de los puntos y la presión, sin ninguna biblioteca. */
object ContornoSimple : Contornos {
    override fun de(trazo: TrazoGuardado): List<FloatArray> {
        val p = trazo.puntos
        val n = p.cantidad
        if (n == 0) return emptyList()
        fun radio(i: Int) = trazo.pincel.ajuste.grosor / 2 * (0.4f + 0.6f * (p.presion?.get(i) ?: 1f))
        fun circulo(i: Int) = FloatArray(24) { k ->
            val angulo = (k / 2) * 2 * PI / 12
            if (k % 2 == 0) p.x[i] + radio(i) * cos(angulo).toFloat() else p.y[i] - radio(i) * sin(angulo).toFloat()
        }
        if (n == 1) return listOf(circulo(0))

        // Un lado de ida y el otro de vuelta; los círculos redondean las puntas. Todos giran en el
        // mismo sentido: si no, al superponerse dejarían huecos.
        val lados = FloatArray(n * 4)
        for (i in 0 until n) {
            val a = maxOf(i - 1, 0)
            val b = minOf(i + 1, n - 1)
            val dx = p.x[b] - p.x[a]
            val dy = p.y[b] - p.y[a]
            val largo = hypot(dx, dy)
            val nx = if (largo > 0) -dy / largo * radio(i) else 0f
            val ny = if (largo > 0) dx / largo * radio(i) else radio(i)
            lados[i * 2] = p.x[i] + nx
            lados[i * 2 + 1] = p.y[i] + ny
            lados[(2 * n - 1 - i) * 2] = p.x[i] - nx
            lados[(2 * n - 1 - i) * 2 + 1] = p.y[i] - ny
        }
        return listOf(lados, circulo(0), circulo(n - 1))
    }
}

/** La transparencia que [aBrush] da al resaltador; el color guardado es opaco. */
private const val ALFA_RESALTADOR = 0x73

/** La página como imagen que abre cualquier navegador. Se puede rehacer: el original son los puntos. */
fun dibujarSvg(pagina: ContenidoPagina, contornos: Contornos): String = buildString {
    val ancho = numero(pagina.ancho)
    val alto = numero(pagina.alto)
    append("""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 $ancho $alto">""")
    append("""<rect width="$ancho" height="$alto" fill="#fff"/>""")
    // Como en el lienzo: el resaltador va debajo de lo escrito, para que no destiña la tinta.
    val (debajo, encima) = pagina.trazos.partition { it.esResaltador }
    for (trazo in debajo + encima) {
        val formas = contornos.de(trazo).filter { it.size >= 6 }
        if (formas.isEmpty()) continue
        val argb = trazo.pincel.ajuste.color
        append("<path fill=\"#").append((argb and 0xFFFFFF).toString(16).padStart(6, '0')).append('"')
        val alfa = if (trazo.esResaltador) ALFA_RESALTADOR else argb ushr 24
        if (alfa < 255) append(" fill-opacity=\"").append(numero(alfa / 255f)).append('"')
        append(" d=\"")
        for (forma in formas) {
            for (i in 0 until forma.size - 1 step 2) {
                append(if (i == 0) 'M' else 'L').append(numero(forma[i])).append(' ').append(numero(forma[i + 1]))
            }
            append('Z')
        }
        append("\"/>")
    }
    append("</svg>")
}

private val TrazoGuardado.esResaltador get() = pincel.ajuste.tipo == TipoPincel.RESALTADOR

/** Dos decimales bastan: la página mide 1000 unidades de ancho. */
private fun numero(v: Float): String {
    val centesimas = if (v.isFinite()) (v * 100).roundToInt() else 0
    return if (centesimas % 100 == 0) (centesimas / 100).toString() else (centesimas / 100.0).toString()
}
