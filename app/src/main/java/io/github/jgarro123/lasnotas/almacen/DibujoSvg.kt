package io.github.jgarro123.lasnotas.almacen

import io.github.jgarro123.lasnotas.TipoPincel
import io.github.jgarro123.lasnotas.sobre
import java.util.Base64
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

/**
 * Una copia reducida de una imagen, en un formato que entienda cualquier navegador, para meterla dentro
 * del SVG. Un SVG que se muestra como imagen no puede cargar otros archivos, y un HEIC no se vería.
 */
fun interface Reducidas {
    /** Ya recortada. Null si no está o no se puede leer. */
    fun de(imagen: Imagen): Reducida?
}

/** [tipo]: `image/jpeg` o `image/png`. El tamaño va en píxeles. */
class Reducida(val tipo: String, val datos: ByteArray, val ancho: Int, val alto: Int)

/** La página como imagen que abre cualquier navegador. Se puede rehacer: el original son los puntos. */
fun dibujarSvg(
    pagina: ContenidoPagina,
    contornos: Contornos,
    letras: Letras = LetrasSimples,
    reducidas: Reducidas = Reducidas { null },
): String = buildString {
    val zona = pagina.zona
    val ancho = numero(zona.ancho)
    val alto = numero(zona.alto)
    val x = numero(zona.izquierda)
    val y = numero(zona.arriba)
    append("""<svg xmlns="http://www.w3.org/2000/svg" viewBox="$x $y $ancho $alto">""")
    // Sobre un PDF queda transparente: el visor lo pone encima de la página original.
    // Lo ampliado sí lleva papel, con un hueco del tamaño del original.
    if (pagina.fondo != null && !pagina.margen.esNada) {
        append("<path fill-rule=\"evenodd\"").color("fill", pagina.colorHoja)
            .append(" d=\"M$x ${y}h${ancho}v${alto}h-${ancho}zM0 0h${numero(pagina.ancho)}v${numero(pagina.alto)}h-${numero(pagina.ancho)}z\"/>")
    }
    if (pagina.fondo == null) append("<rect").append(if (pagina.margen.esNada) "" else " x=\"$x\" y=\"$y\"").append(" width=\"").append(ancho).append("\" height=\"").append(alto).append('"').color("fill", pagina.colorHoja).append("/>")
    piezasDe(pagina, letras).forEach { pieza(it, reducidas) }
    // Como en el lienzo: el resaltador va debajo de lo escrito, para que no destiña la tinta.
    val (debajo, encima) = pagina.trazos.partition { it.esResaltador }
    for (trazo in debajo + encima) {
        val formas = contornos.de(trazo).filter { it.size >= 6 }
        if (formas.isEmpty()) continue
        append("<path").color("fill", trazo.pincel.ajuste.sobre(pagina.colorHoja).colorVisible).append(" d=\"").contornos(formas).append("\"/>")
    }
    append("</svg>")
}

private fun StringBuilder.pieza(pieza: Pieza, reducidas: Reducidas) {
    when (pieza) {
        is Pieza.Foto -> {
            val imagen = reducidas.de(pieza.imagen) ?: return pieza(hueco(pieza.marco), reducidas)
            val m = pieza.marco
            append("<image width=\"").append(numero(m.ancho)).append("\" height=\"").append(numero(m.alto))
                .append("\" preserveAspectRatio=\"none\" transform=\"translate(").append(numero(m.centroX)).append(' ')
                .append(numero(m.centroY)).append(") rotate(").append(numero((m.giro * 180 / PI).toFloat())).append(") translate(")
                .append(numero(-m.ancho / 2)).append(' ').append(numero(-m.alto / 2)).append(")\" href=\"data:").append(imagen.tipo)
                .append(";base64,").append(Base64.getEncoder().encodeToString(imagen.datos)).append("\"/>")
        }
        is Pieza.Formas -> {
            val formas = pieza.contornos.filter { it.size >= 6 }
            if (formas.isNotEmpty()) append("<path").color("fill", pieza.color).append(" d=\"").contornos(formas).append("\"/>")
        }
        is Pieza.Lineas -> {
            append("<path").color("stroke", pieza.color).append(" stroke-width=\"").append(numero(pieza.grosor)).append("\" d=\"")
            val e = pieza.extremos
            for (i in 0 until e.size - 3 step 4) {
                append('M').append(numero(e[i])).append(' ').append(numero(e[i + 1]))
                append('L').append(numero(e[i + 2])).append(' ').append(numero(e[i + 3]))
            }
            append("\"/>")
        }
        // Una línea de largo cero con puntas redondas es un punto, y ocupa mucho menos que un círculo.
        is Pieza.Puntos -> {
            append("<path").color("stroke", pieza.color)
                .append(" stroke-linecap=\"round\" stroke-width=\"").append(numero(pieza.radio * 2)).append("\" d=\"")
            val c = pieza.centros
            for (i in 0 until c.size - 1 step 2) append('M').append(numero(c[i])).append(' ').append(numero(c[i + 1])).append("h0")
            append("\"/>")
        }
    }
}

/** [uso]: fill o stroke. */
private fun StringBuilder.color(uso: String, argb: Int): StringBuilder {
    append(' ').append(uso).append("=\"#").append((argb and 0xFFFFFF).toString(16).padStart(6, '0')).append('"')
    val alfa = argb ushr 24
    if (alfa < 255) append(' ').append(uso).append("-opacity=\"").append(numero(alfa / 255f)).append('"')
    return this
}

private fun StringBuilder.contornos(formas: List<FloatArray>): StringBuilder {
    for (forma in formas) {
        for (i in 0 until forma.size - 1 step 2) {
            append(if (i == 0) 'M' else 'L').append(numero(forma[i])).append(' ').append(numero(forma[i + 1]))
        }
        append('Z')
    }
    return this
}

private val TrazoGuardado.esResaltador get() = pincel.ajuste.tipo == TipoPincel.RESALTADOR

/** Dos decimales bastan: la página mide 1000 unidades de ancho. */
private fun numero(v: Float): String {
    val centesimas = if (v.isFinite()) (v * 100).roundToInt() else 0
    return if (centesimas % 100 == 0) (centesimas / 100).toString() else (centesimas / 100.0).toString()
}
