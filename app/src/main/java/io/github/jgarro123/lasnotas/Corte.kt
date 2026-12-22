package io.github.jgarro123.lasnotas

import io.github.jgarro123.lasnotas.almacen.Puntos
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sin

// La geometría del borrador. No depende de Android ni de androidx.ink: se prueba en el PC.

/**
 * Una parte de un trazo, entre dos posiciones. Una posición es un número de punto con decimales:
 * 2,5 queda a mitad de camino entre el 2 y el 3.
 */
data class Tramo(val desde: Float, val hasta: Float)

/** Une lo que se solapa. Las dos listas van ordenadas, y el resultado también. */
fun List<Tramo>.unir(otros: List<Tramo>): List<Tramo> {
    if (otros.isEmpty()) return this
    val unidos = ArrayList<Tramo>(size + otros.size)
    for (tramo in (this + otros).sortedBy { it.desde }) {
        val previo = unidos.lastOrNull()
        if (previo == null || tramo.desde > previo.hasta) unidos += tramo
        else if (tramo.hasta > previo.hasta) unidos[unidos.lastIndex] = Tramo(previo.desde, tramo.hasta)
    }
    return unidos
}

/** Los puntos de una parte. Si empieza o acaba entre dos puntos, ahí se calculan todos los canales. */
fun Puntos.de(tramo: Tramo): Puntos {
    val posiciones = ArrayList<Float>()
    posiciones += tramo.desde
    for (i in floor(tramo.desde).toInt() + 1 until ceil(tramo.hasta).toInt()) posiciones += i.toFloat()
    if (tramo.hasta > tramo.desde) posiciones += tramo.hasta

    fun canal(valores: FloatArray, mezclar: (Float, Float, Float) -> Float = ::entre) = FloatArray(posiciones.size) {
        val i = posiciones[it].toInt()
        val t = posiciones[it] - i
        if (t == 0f) valores[i] else mezclar(valores[i], valores[i + 1], t)
    }

    // El corte del principio se redondea hacia atrás y el del final hacia adelante: así el tiempo
    // nunca se repite ni retrocede. Cada pedazo empieza a contar desde cero.
    val tiempos = IntArray(posiciones.size) {
        val i = posiciones[it].toInt()
        val t = posiciones[it] - i
        val avance = if (t == 0f) 0f else (tiempo[i + 1] - tiempo[i]) * t
        tiempo[i] + if (it == 0) floor(avance).toInt() else ceil(avance).toInt()
    }
    val inicio = tiempos[0]
    return Puntos(
        canal(x),
        canal(y),
        IntArray(tiempos.size) { tiempos[it] - inicio },
        presion?.let { canal(it) },
        inclinacion?.let { canal(it) },
        orientacion?.let { canal(it, ::entreAngulos) },
    )
}

private fun entre(a: Float, b: Float, t: Float) = a + (b - a) * t

/** Por el lado corto: entre 350° y 10° está 0°, no 180°. El resultado queda entre 0 y 360°. */
private fun entreAngulos(a: Float, b: Float, t: Float): Float {
    val vuelta = (2 * PI).toFloat()
    val giro = (b - a + 1.5f * vuelta).mod(vuelta) - vuelta / 2
    return (a + giro * t).mod(vuelta).coerceAtMost(Math.nextDown(vuelta))
}

/**
 * La punta de un pincel, como una línea con borde redondo. La de una pluma es solo un punto con su
 * radio; la del resaltador es una línea inclinada.
 */
class Punta(ancho: Float, alto: Float, grados: Float = 0f) {
    val radio = minOf(ancho, alto) / 2
    private val brazo = abs(ancho - alto) / 2
    private val angulo = grados * PI / 180 + if (alto > ancho) PI / 2 else 0.0

    /** Del centro a un extremo de la línea. */
    val brazoX = brazo * cos(angulo).toFloat()
    val brazoY = brazo * sin(angulo).toFloat()
    val alcance = brazo + radio
}

/** Lo que recorre el borrador entre dos avisos del lápiz: un círculo que se arrastra en línea recta. */
class Pasada(val x0: Float, val y0: Float, val x1: Float, val y1: Float, val radio: Float)

/** Un trazo visto como un camino que se puede partir. */
class Recorrido(
    val puntos: Puntos,
    private val punta: Punta,
    /** El borde que se dibuja, como en [io.github.jgarro123.lasnotas.almacen.Contornos]: dice cuánto engorda la presión. */
    private val contorno: List<FloatArray> = emptyList(),
    /** En una línea discontinua, dónde está cada guion. Un guion se borra entero o no se toca. */
    private val guiones: List<Float>? = null,
    /** Se ve lo que hay debajo: dos pedazos que se pisen dejarían una mancha. */
    private val translucido: Boolean = false,
) {
    private val x = puntos.x
    private val y = puntos.y
    private val fin = (puntos.cantidad - 1).toFloat()

    /** El trazo sin cortar. */
    val entero = Tramo(0f, fin)

    /** Cuántas veces más gorda que la punta es la línea en cada punto. Solo se mide donde pasa el borrador. */
    private val escalas = FloatArray(puntos.cantidad) { Float.NaN }

    /** Lo que toca el borrador, de principio a fin. Si pasa por un cruce del trazo, son varias partes. */
    fun tocado(pasada: Pasada): List<Tramo> {
        val lejos = pasada.radio + ESCALA_MAXIMA * punta.alcance
        if (puntos.cantidad == 1) {
            return if (holgura(0, 0f, pasada) < 0) listOf(Tramo(0f, 0f)) else emptyList()
        }
        var tocados = emptyList<Tramo>()
        for (i in 0 until puntos.cantidad - 1) {
            val largo = hypot(x[i + 1] - x[i], y[i + 1] - y[i])
            if (distancia(x[i], y[i], pasada) > lejos + largo) continue
            tocado(i, largo, pasada)?.let { tocados = tocados.unir(listOf(it)) }
        }
        return tocados
    }

    /**
     * La parte tocada entre un punto y el siguiente. Como el borrador y la punta son convexos, es una
     * sola: basta con encontrar un punto dentro y buscar los dos bordes.
     */
    private fun tocado(i: Int, largo: Float, pasada: Pasada): Tramo? {
        val alPrincipio = holgura(i, 0f, pasada)
        val alFinal = holgura(i, 1f, pasada)
        // Al avanzar, la holgura cambia como mucho lo que mide el camino más lo que engorda.
        if (alPrincipio + alFinal > largo + abs(escala(i + 1) - escala(i)) * punta.alcance) return null

        var dentro = if (alPrincipio <= alFinal) 0f else 1f
        if (minOf(alPrincipio, alFinal) >= 0) {
            var a = 0f
            var b = 1f
            var hallado = false
            for (paso in 1..PASOS) {
                val t1 = a + (b - a) / 3
                val t2 = b - (b - a) / 3
                val h1 = holgura(i, t1, pasada)
                val h2 = holgura(i, t2, pasada)
                dentro = if (h1 < h2) t1 else t2
                hallado = minOf(h1, h2) < 0
                if (hallado) break
                if (h1 < h2) b = t2 else a = t1
            }
            if (!hallado) return null
        }
        return Tramo(
            i + if (alPrincipio < 0) 0f else borde(i, dentro, 0f, pasada),
            i + if (alFinal < 0) 1f else borde(i, dentro, 1f, pasada),
        )
    }

    /** Dónde se deja de tocar, yendo de [dentro] a [fuera]. */
    private fun borde(i: Int, dentro: Float, fuera: Float, pasada: Pasada): Float {
        var a = dentro
        var b = fuera
        repeat(PASOS) {
            val t = (a + b) / 2
            if (holgura(i, t, pasada) < 0) a = t else b = t
        }
        return b
    }

    /** Cuánto falta para que el borrador toque la tinta en ese lugar. Negativo si ya la toca. */
    private fun holgura(i: Int, t: Float, pasada: Pasada): Float {
        val j = minOf(i + 1, puntos.cantidad - 1)
        val escala = entre(escala(i), escala(j), t)
        val cx = entre(x[i], x[j], t)
        val cy = entre(y[i], y[j], t)
        var brazoX = punta.brazoX * escala
        var brazoY = punta.brazoY * escala
        if (guiones != null) { // los guiones apuntan hacia donde va el trazo
            val largo = hypot(x[j] - x[i], y[j] - y[i])
            val brazo = punta.alcance - punta.radio
            brazoX = if (largo > 0) (x[j] - x[i]) / largo * brazo else brazo
            brazoY = if (largo > 0) (y[j] - y[i]) / largo * brazo else 0f
        }
        return distanciaEntreLineas(
            cx - brazoX, cy - brazoY, cx + brazoX, cy + brazoY, pasada.x0, pasada.y0, pasada.x1, pasada.y1,
        ) - punta.radio * escala - pasada.radio
    }

    private fun escala(i: Int): Float {
        if (escalas[i].isNaN()) escalas[i] = medir(i)
        return escalas[i]
    }

    /** Compara el grosor dibujado, de lado a lado del camino, con el que tendría la punta sola. */
    private fun medir(i: Int): Float {
        if (guiones != null) return 1f
        val a = maxOf(i - 1, 0)
        val b = minOf(i + 1, puntos.cantidad - 1)
        val largo = hypot(x[b] - x[a], y[b] - y[a])
        val nx = if (largo > 0) -(y[b] - y[a]) / largo else 0f
        val ny = if (largo > 0) (x[b] - x[a]) / largo else 1f
        val sinPresion = abs(punta.brazoX * nx + punta.brazoY * ny) + punta.radio
        // En un cruce hay bordes de varias ramas. El propio es el más parecido al que tendría la punta.
        fun mejor(a: Float, b: Float) = if (abs(a - sinPresion) < abs(b - sinPresion)) a else b
        var unLado = Float.MAX_VALUE
        var otroLado = Float.MAX_VALUE
        for (linea in contorno) {
            var px = linea[linea.size - 2] - x[i]
            var py = linea[linea.size - 1] - y[i]
            for (k in linea.indices step 2) {
                val qx = linea[k] - x[i]
                val qy = linea[k + 1] - y[i]
                // A qué lado de la perpendicular queda cada extremo: si cambia, la cruza.
                val ladoP = px * ny - py * nx
                val ladoQ = qx * ny - qy * nx
                if (ladoP < 0 != ladoQ < 0) {
                    val t = ladoP / (ladoP - ladoQ)
                    val d = entre(px, qx, t) * nx + entre(py, qy, t) * ny
                    if (d >= 0) unLado = mejor(d, unLado) else otroLado = mejor(-d, otroLado)
                }
                px = qx
                py = qy
            }
        }
        if (unLado == Float.MAX_VALUE || otroLado == Float.MAX_VALUE) return 1f
        // El lado más ancho: androidx.ink suaviza las curvas, y la tinta no queda centrada en los puntos.
        return (maxOf(unLado, otroLado) / sinPresion).coerceIn(ESCALA_MINIMA, ESCALA_MAXIMA)
    }

    /** Los pedazos que sobreviven. */
    fun quedan(borrado: List<Tramo>): List<Tramo> {
        val pedazos = ArrayList<Tramo>()
        var desde = 0f
        for (b in borrado) {
            // Un roce tan leve que los extremos redondos de los pedazos lo volverían a tapar.
            if (translucido && largo(b) < punta.radio && b.desde > 0 && b.hasta < fin) continue
            if (b.desde > desde) pedazo(desde, b.desde)?.let(pedazos::add)
            desde = b.hasta
        }
        if (borrado.isEmpty() || desde < fin) pedazo(desde, fin)?.let(pedazos::add)
        return pedazos
    }

    private fun pedazo(desde: Float, hasta: Float): Tramo? {
        if (guiones != null) {
            // Empieza justo en un guion: los demás caen donde estaban, porque van a distancia fija.
            val primero = guiones.firstOrNull { it >= desde } ?: return null
            return if (primero <= hasta) Tramo(primero, hasta) else null
        }
        val tramo = Tramo(desde, hasta)
        if (tramo == entero) return tramo
        // Un resto tan corto no se ve como un trazo sino como una mota.
        return if (largo(tramo) < minOf(punta.radio, LARGO_MINIMO)) null else tramo
    }

    /**
     * Divide un pedazo largo para mostrarlo mientras se borra: así solo se rehace el bloque del corte,
     * no miles de puntos en cada fotograma. Los bloques se montan un poco unos sobre otros para que no
     * se vea la unión; por eso lo translúcido no se divide, ni tampoco los guiones.
     */
    fun enBloques(tramo: Tramo): List<Tramo> {
        if (translucido || guiones != null || tramo.hasta - tramo.desde < 2 * PUNTOS_POR_BLOQUE) return listOf(tramo)
        val bloques = ArrayList<Tramo>()
        var desde = tramo.desde
        // Los límites son siempre los mismos, así que los bloques lejanos al corte no cambian.
        for (limite in (desde.toInt() / PUNTOS_POR_BLOQUE + 1) * PUNTOS_POR_BLOQUE..tramo.hasta.toInt() step PUNTOS_POR_BLOQUE) {
            var hasta = limite
            var montado = 0f
            while (hasta < tramo.hasta.toInt() && montado < 8 * punta.alcance) {
                montado += hypot(x[hasta + 1] - x[hasta], y[hasta + 1] - y[hasta])
                hasta++
            }
            bloques += Tramo(desde, hasta.toFloat())
            desde = limite.toFloat()
        }
        if (desde < tramo.hasta) bloques += Tramo(desde, tramo.hasta)
        return bloques
    }

    private fun largo(tramo: Tramo): Float {
        var suma = 0f
        var px = lugar(x, tramo.desde)
        var py = lugar(y, tramo.desde)
        for (i in floor(tramo.desde).toInt() + 1..ceil(tramo.hasta).toInt()) {
            val posicion = minOf(i.toFloat(), tramo.hasta)
            val qx = lugar(x, posicion)
            val qy = lugar(y, posicion)
            suma += hypot(qx - px, qy - py)
            px = qx
            py = qy
        }
        return suma
    }

    private companion object {
        /** androidx.ink nunca dibuja más del doble del grosor elegido. */
        const val ESCALA_MAXIMA = 2f
        const val ESCALA_MINIMA = 0.1f

        /** Bastan para acertar a menos de una milésima de unidad en los trazos habituales. */
        const val PASOS = 16
        const val LARGO_MINIMO = 2f
        const val PUNTOS_POR_BLOQUE = 100
    }
}

private fun lugar(valores: FloatArray, posicion: Float): Float {
    val i = posicion.toInt()
    return if (i >= valores.size - 1) valores.last() else entre(valores[i], valores[i + 1], posicion - i)
}

/** La posición del camino más cercana a cada centro. Van en orden, así que un cruce no las confunde. */
fun Puntos.posicionesDe(centros: List<Pair<Float, Float>>, separacion: Float): List<Float> {
    val posiciones = ArrayList<Float>(centros.size)
    var desde = 0
    for ((cx, cy) in centros) {
        var mejor = desde.toFloat()
        var menor = Float.MAX_VALUE
        var recorrido = 0f
        for (i in desde until maxOf(cantidad - 1, desde + 1)) {
            val j = minOf(i + 1, cantidad - 1)
            val t = cercania(cx, cy, x[i], y[i], x[j], y[j])
            val d = hypot(entre(x[i], x[j], t) - cx, entre(y[i], y[j], t) - cy)
            if (d < menor) {
                menor = d
                mejor = i + t
            }
            recorrido += hypot(x[j] - x[i], y[j] - y[i])
            if (recorrido > 2 * separacion) break // el siguiente guion no puede estar más lejos
        }
        posiciones += maxOf(mejor, posiciones.lastOrNull() ?: 0f)
        desde = posiciones.last().toInt().coerceAtMost(cantidad - 1)
    }
    return posiciones
}

private fun distancia(px: Float, py: Float, p: Pasada) = distancia(px, py, p.x0, p.y0, p.x1, p.y1)

/** De un punto a una línea que va de A a B. */
private fun distancia(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
    val t = cercania(px, py, ax, ay, bx, by)
    return hypot(entre(ax, bx, t) - px, entre(ay, by, t) - py)
}

/** Qué parte de la línea, de 0 a 1, queda más cerca del punto. */
private fun cercania(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
    val dx = bx - ax
    val dy = by - ay
    val cuadrado = dx * dx + dy * dy
    return if (cuadrado == 0f) 0f else (((px - ax) * dx + (py - ay) * dy) / cuadrado).coerceIn(0f, 1f)
}

private fun distanciaEntreLineas(
    ax: Float, ay: Float, bx: Float, by: Float, cx: Float, cy: Float, dx: Float, dy: Float,
): Float {
    if (ax == bx && ay == by) return distancia(ax, ay, cx, cy, dx, dy)
    fun lado(px: Float, py: Float, qx: Float, qy: Float, rx: Float, ry: Float) = (qx - px) * (ry - py) - (qy - py) * (rx - px)
    val seCruzan = lado(ax, ay, bx, by, cx, cy) * lado(ax, ay, bx, by, dx, dy) < 0 &&
        lado(cx, cy, dx, dy, ax, ay) * lado(cx, cy, dx, dy, bx, by) < 0
    if (seCruzan) return 0f
    return minOf(
        minOf(distancia(ax, ay, cx, cy, dx, dy), distancia(bx, by, cx, cy, dx, dy)),
        minOf(distancia(cx, cy, ax, ay, bx, by), distancia(dx, dy, ax, ay, bx, by)),
    )
}
