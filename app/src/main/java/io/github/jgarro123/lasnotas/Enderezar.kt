package io.github.jgarro123.lasnotas

import io.github.jgarro123.lasnotas.almacen.Puntos
import io.github.jgarro123.lasnotas.almacen.TrazoGuardado
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

// Enderezar al sostener: si el lápiz se queda quieto antes de levantarlo, el trazo se vuelve una
// línea, una elipse, un rectángulo o un triángulo. Se decide al levantar, con los puntos ya escritos:
// mientras el lápiz se mueve no hay ningún trabajo añadido.

/**
 * Endereza los trazos [recien] agregados que se sostuvieron. Es un paso aparte: un «Deshacer»
 * devuelve lo que se dibujó.
 */
fun Pagina.enderezar(recien: List<Trazo>, en: Hoja<Trazo>?, dp: Float) {
    if (en !== hoja) return
    val cambios = recien.mapNotNull { trazo -> trazo.enderezado(PULSO * dp)?.let { trazo to listOf(it) } }.toMap()
    if (cambios.isNotEmpty()) reemplazar(cambios)
}

private fun Trazo.enderezado(pulso: Float): Trazo? {
    if (tinta.inputs.getDurationMillis() < SOSTENER_MS) return null // casi siempre, al escribir
    val puntos = tinta.aPuntos()
    val fin = puntos.hastaSostener(pulso) ?: return null
    val figura = reconocer(puntos.x.copyOf(fin), puntos.y.copyOf(fin)) ?: return null
    return retocado { it.conCambios(puntos = figura.dibujada(it.puntos)) }
}

/** Cuánto puede temblar un lápiz quieto, en dp. */
private const val PULSO = 4f
const val SOSTENER_MS = 500

/** Cuántos puntos hay hasta que el lápiz se quedó quieto al final, o null si no lo hizo. */
fun Puntos.hastaSostener(pulso: Float): Int? {
    val ultimo = cantidad - 1
    if (ultimo < 1) return null
    var i = ultimo
    while (i > 0 && hypot(x[i - 1] - x[ultimo], y[i - 1] - y[ultimo]) <= pulso) i--
    return if (i > 0 && tiempo[ultimo] - tiempo[i] >= SOSTENER_MS) i + 1 else null
}

sealed interface Figura {
    data class Linea(val a: Punto, val b: Punto) : Figura
    data class Elipse(val centro: Punto, val radioX: Float, val radioY: Float, val giro: Float) : Figura

    /** Cerrado: triángulo o rectángulo. */
    data class Poligono(val vertices: List<Punto>) : Figura
}

/** Más pequeño que esto es letra, no una figura. En unidades de página. */
private const val MENOR = 40f

/** La figura que más se parece, o null si ninguna se parece bastante. */
fun reconocer(x: FloatArray, y: FloatArray): Figura? {
    if (x.size < 3) return null
    val tamano = hypot(x.max() - x.min(), y.max() - y.min())
    if (tamano < MENOR) return null
    val largo = (1 until x.size).sumOf { hypot(x[it] - x[it - 1], y[it] - y[it - 1]).toDouble() }.toFloat()
    val a = Punto(x.first(), y.first())
    val b = Punto(x.last(), y.last())
    val cuerda = distancia(a, b)

    if (cuerda > 0 && largo <= 1.15f * cuerda && x.indices.all { distanciaATramo(Punto(x[it], y[it]), a, b) <= 0.06f * cuerda }) {
        return linea(a, b)
    }
    if (cuerda > 0.12f * largo) return null // quedó abierta

    val borde = repartidos(x, y)
    return listOfNotNull(elipse(borde), rectangulo(borde), triangulo(borde))
        .filter { (largo + cuerda) / it.perimetro in 0.8f..1.25f } // si no, son varias vueltas o un garabato
        .minByOrNull { it.error }
        ?.takeIf { it.error <= 0.035f * tamano }
        ?.figura
}

/** [error]: a qué distancia media pasa de lo dibujado. */
private class Candidata(val figura: Figura, val error: Float, val perimetro: Float)

private fun linea(a: Punto, b: Punto): Figura {
    val angulo = atan2(b.y - a.y, b.x - a.x)
    val recta = recto(angulo, 4f)
    return Figura.Linea(a, if (recta == angulo) b else if (abs(cos(recta)) > 0.5f) Punto(b.x, a.y) else Punto(a.x, b.y))
}

/** La elipse con la misma área y el mismo reparto que lo encerrado. */
private fun elipse(borde: List<Punto>): Candidata? {
    var doble = 0.0
    var sx = 0.0
    var sy = 0.0
    var sxx = 0.0
    var syy = 0.0
    var sxy = 0.0
    val o = borde[0] // cerca del cero se pierde menos precisión
    borde.indices.forEach { i ->
        val x0 = (borde[i].x - o.x).toDouble()
        val y0 = (borde[i].y - o.y).toDouble()
        val sig = borde[(i + 1) % borde.size]
        val x1 = (sig.x - o.x).toDouble()
        val y1 = (sig.y - o.y).toDouble()
        val c = x0 * y1 - x1 * y0
        doble += c
        sx += (x0 + x1) * c
        sy += (y0 + y1) * c
        sxx += (x0 * x0 + x0 * x1 + x1 * x1) * c
        syy += (y0 * y0 + y0 * y1 + y1 * y1) * c
        sxy += (x0 * y1 + 2 * x0 * y0 + 2 * x1 * y1 + x1 * y0) * c
    }
    if (abs(doble) < 1) return null
    val cx = sx / (3 * doble)
    val cy = sy / (3 * doble)
    val vx = sxx / (6 * doble) - cx * cx
    val vy = syy / (6 * doble) - cy * cy
    val vxy = sxy / (12 * doble) - cx * cy
    val medio = (vx + vy) / 2
    val resto = sqrt((vx - vy) * (vx - vy) / 4 + vxy * vxy)
    if (medio - resto <= 0) return null
    var mayor = 2 * sqrt(medio + resto).toFloat()
    var menor = 2 * sqrt(medio - resto).toFloat()
    if (menor < 0.1f * mayor) return null
    var giro = recto((atan2(2 * vxy, vx - vy) / 2).toFloat(), 8f)
    if (menor > 0.85f * mayor) { // casi un círculo: se quería un círculo
        mayor = sqrt(mayor * menor)
        menor = mayor
        giro = 0f
    }
    val centro = Punto((cx + o.x).toFloat(), (cy + o.y).toFloat())
    val error = borde.map { p ->
        val dx = p.x - centro.x
        val dy = p.y - centro.y
        val u = (dx * cos(giro) + dy * sin(giro)) / mayor
        val v = (dy * cos(giro) - dx * sin(giro)) / menor
        val r = hypot(u, v)
        if (r == 0f) menor else hypot(dx, dy) * abs(1 - 1 / r)
    }.average().toFloat()
    val perimetro = PI.toFloat() * (3 * (mayor + menor) - sqrt((3 * mayor + menor) * (mayor + 3 * menor)))
    return Candidata(Figura.Elipse(centro, mayor, menor, giro), error, perimetro)
}

/** El triángulo más grande con las esquinas en el borde. */
private fun triangulo(borde: List<Punto>): Candidata? {
    var mejor: List<Punto>? = null
    var area = 0f
    porParejas(borde) { a, b ->
        val c = borde.maxBy { abs(cruz(a, b, it)) }
        if (abs(cruz(a, b, c)) > area) {
            area = abs(cruz(a, b, c))
            mejor = listOf(a, b, c)
        }
    }
    return mejor?.let { poligono(it, borde) }
}

/** El rectángulo que resulta de las cuatro esquinas que más encierran, si son casi rectas. */
private fun rectangulo(borde: List<Punto>): Candidata? {
    var mejor: List<Punto>? = null
    var area = 0f
    porParejas(borde) { a, b ->
        val c = borde.maxBy { cruz(a, b, it) }
        val d = borde.minBy { cruz(a, b, it) }
        val esta = cruz(a, b, c) - cruz(a, b, d)
        if (cruz(a, b, c) > 0 && cruz(a, b, d) < 0 && esta > area) {
            area = esta
            mejor = listOf(a, c, b, d)
        }
    }
    val v = mejor ?: return null
    // La dirección media de los lados. Multiplicar por cuatro iguala los que están a 90°.
    var sx = 0f
    var sy = 0f
    v.indices.forEach { i ->
        val p = v[i]
        val q = v[(i + 1) % 4]
        val angulo = 4 * atan2(q.y - p.y, q.x - p.x)
        sx += distancia(p, q) * cos(angulo)
        sy += distancia(p, q) * sin(angulo)
        val previo = v[(i + 3) % 4]
        val coseno = ((q.x - p.x) * (previo.x - p.x) + (q.y - p.y) * (previo.y - p.y)) / (distancia(p, q) * distancia(p, previo))
        if (abs(coseno) > 0.35f) return null // más de 20° de diferencia
    }
    val giro = recto(atan2(sy, sx) / 4, 6f)
    val cx = v.map { it.x }.average().toFloat()
    val cy = v.map { it.y }.average().toFloat()
    val ancho = 2 * v.map { abs((it.x - cx) * cos(giro) + (it.y - cy) * sin(giro)) }.average().toFloat()
    val alto = 2 * v.map { abs((it.y - cy) * cos(giro) - (it.x - cx) * sin(giro)) }.average().toFloat()
    return poligono(Recuadro(cx, cy, ancho, alto, giro).esquinas(), borde)
}

private fun poligono(vertices: List<Punto>, borde: List<Punto>): Candidata {
    val lados = vertices.indices.map { vertices[it] to vertices[(it + 1) % vertices.size] }
    val error = borde.map { p -> lados.minOf { (a, b) -> distanciaATramo(p, a, b) } }.average().toFloat()
    return Candidata(Figura.Poligono(vertices), error, lados.sumOf { (a, b) -> distancia(a, b).toDouble() }.toFloat())
}

/** Los puntos con que se dibuja, como si los hubiera hecho un lápiz de pulso perfecto. */
fun Figura.dibujada(original: Puntos): Puntos {
    val x = ArrayList<Float>()
    val y = ArrayList<Float>()
    val tiempo = ArrayList<Int>()
    fun poner(p: Punto, espera: Int) {
        x += p.x
        y += p.y
        tiempo += if (tiempo.isEmpty()) 0 else tiempo.last() + espera
    }
    fun recta(a: Punto, b: Punto) {
        val partes = max(1, (distancia(a, b) / PASO).roundToInt())
        for (i in 1..partes) poner(Punto(a.x + (b.x - a.x) * i / partes, a.y + (b.y - a.y) * i / partes), PASO_MS)
    }
    when (this) {
        is Figura.Linea -> {
            poner(a, 0)
            recta(a, b)
        }
        is Figura.Poligono -> {
            poner(vertices[0], 0)
            vertices.indices.forEach { i ->
                val hasta = vertices[(i + 1) % vertices.size]
                recta(vertices[i], hasta)
                // Los pinceles promedian el pulso: sin una pausa redondearían la esquina.
                if (i < vertices.lastIndex) poner(hasta, ESQUINA_MS)
            }
        }
        is Figura.Elipse -> {
            val partes = max(48, (2 * PI * max(radioX, radioY) / PASO).roundToInt())
            for (i in 0..partes) {
                val angulo = 2 * PI.toFloat() * (i % partes) / partes
                val u = radioX * cos(angulo)
                val v = radioY * sin(angulo)
                poner(Punto(centro.x + u * cos(giro) - v * sin(giro), centro.y + u * sin(giro) + v * cos(giro)), PASO_MS)
            }
        }
    }
    val mitad = original.cantidad / 2
    fun fijo(canal: FloatArray?, valor: (FloatArray) -> Float) = canal?.let { c -> valor(c).let { v -> FloatArray(x.size) { v } } }
    return Puntos(
        x.toFloatArray(), y.toFloatArray(), tiempo.toIntArray(),
        fijo(original.presion) { it.average().toFloat() }, fijo(original.inclinacion) { it[mitad] }, fijo(original.orientacion) { it[mitad] },
    )
}

private const val PASO = 5f
private const val PASO_MS = 6
private const val ESQUINA_MS = 80

// --- Ayudas ---

private const val MUESTRAS = 64

/** Puntos a la misma distancia unos de otros a lo largo del borde ya cerrado. */
private fun repartidos(x: FloatArray, y: FloatArray): List<Punto> {
    val n = x.size
    val hasta = FloatArray(n + 1)
    for (i in 1..n) hasta[i] = hasta[i - 1] + hypot(x[i % n] - x[i - 1], y[i % n] - y[i - 1])
    var i = 1
    return List(MUESTRAS) { m ->
        val objetivo = hasta[n] * m / MUESTRAS
        while (i < n && hasta[i] < objetivo) i++
        val tramo = hasta[i] - hasta[i - 1]
        val f = if (tramo == 0f) 0f else (objetivo - hasta[i - 1]) / tramo
        Punto(x[i - 1] + (x[i % n] - x[i - 1]) * f, y[i - 1] + (y[i % n] - y[i - 1]) * f)
    }
}

private inline fun porParejas(puntos: List<Punto>, usar: (Punto, Punto) -> Unit) {
    for (i in puntos.indices) for (j in i + 1 until puntos.size) usar(puntos[i], puntos[j])
}

/** Si le faltan menos de [grados] para ser horizontal o vertical, lo es. */
private fun recto(angulo: Float, grados: Float): Float {
    val cuarto = (PI / 2).toFloat()
    val cercano = cuarto * round(angulo / cuarto)
    return if (abs(angulo - cercano) < grados * PI / 180) cercano else angulo
}

private fun distancia(a: Punto, b: Punto) = hypot(b.x - a.x, b.y - a.y)

/** El doble del área de a, b y p; el signo dice de qué lado está p. */
private fun cruz(a: Punto, b: Punto, p: Punto) = (b.x - a.x) * (p.y - a.y) - (b.y - a.y) * (p.x - a.x)

private fun distanciaATramo(p: Punto, a: Punto, b: Punto): Float {
    val dx = b.x - a.x
    val dy = b.y - a.y
    val largo2 = dx * dx + dy * dy
    val f = if (largo2 == 0f) 0f else min(1f, max(0f, ((p.x - a.x) * dx + (p.y - a.y) * dy) / largo2))
    return hypot(p.x - a.x - f * dx, p.y - a.y - f * dy)
}
