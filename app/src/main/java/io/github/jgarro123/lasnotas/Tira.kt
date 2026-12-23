package io.github.jgarro123.lasnotas

import io.github.jgarro123.lasnotas.almacen.Margen
import io.github.jgarro123.lasnotas.almacen.Papel
import kotlin.math.abs

/** Lo que hay que saber de una hoja para reservarle sitio, aunque todavía no esté cargada. */
class FichaTira(
    val id: String,
    /** Los del original, sin lo ampliado. */
    val ancho: Float,
    val alto: Float,
    val colorHoja: Int = Papel.BLANCO,
    val margen: Margen = Margen.NADA,
) {
    /** Toda la hoja, con lo ampliado. */
    val zona = margen.zona(ancho, alto)
}

/**
 * Las hojas de un cuaderno, una debajo de otra. Los originales se ven todos igual de anchos, y ese ancho es
 * la unidad: así las cuentas no dependen de la ampliación. Lo añadido a una hoja asoma alrededor del suyo. No conoce Android ni lo escrito; solo dónde va cada hoja.
 */
class Tira(val cuadernoId: String, val hojas: List<FichaTira>) {
    private val indices = hojas.withIndex().associate { (i, hoja) -> hoja.id to i }

    // Con double: a mil hojas y mucha ampliación, un float ya se equivocaría en varios píxeles.
    private val inicios = DoubleArray(hojas.size).also { salida ->
        var y = 0.0
        hojas.forEachIndexed { i, hoja ->
            salida[i] = y
            y += alto(hoja) + SEPARACION
        }
    }

    /** -1 si no está. */
    fun indiceDe(id: String?) = indices[id] ?: -1
    private fun alto(hoja: FichaTira) = hoja.zona.alto.toDouble() / hoja.ancho

    /** Donde empieza y acaba la hoja, con lo ampliado. */
    fun arriba(i: Int) = inicios[i]
    fun abajo(i: Int) = inicios[i] + alto(hojas[i])

    /** Donde cae su 0,0: la esquina del original. */
    fun cero(i: Int) = inicios[i] + -hojas[i].zona.arriba.toDouble() / hojas[i].ancho

    /** Lo que más asoma alguna hoja a cada lado de los originales. */
    val izquierda = hojas.maxOfOrNull { -it.zona.izquierda.toDouble() / it.ancho } ?: 0.0
    val derecha = hojas.maxOfOrNull { it.zona.derecha.toDouble() / it.ancho - 1 } ?: 0.0
    val alto get() = if (hojas.isEmpty()) 0.0 else abajo(hojas.lastIndex)

    /** La hoja que hay a esa altura. Entre dos, la más cercana. */
    fun en(y: Double): Int {
        val i = ultimaQueEmpiezaAntesDe(y)
        return if (i < hojas.lastIndex && y - abajo(i) > SEPARACION / 2) i + 1 else i
    }

    /** Las que se ven, aunque sea en parte, entre esas alturas. */
    fun entre(desde: Double, hasta: Double): IntRange {
        if (hojas.isEmpty()) return IntRange.EMPTY
        val primera = ultimaQueEmpiezaAntesDe(desde).let { if (abajo(it) <= desde && it < hojas.lastIndex) it + 1 else it }
        return primera..maxOf(primera, ultimaQueEmpiezaAntesDe(hasta))
    }

    private fun ultimaQueEmpiezaAntesDe(y: Double): Int {
        val i = inicios.binarySearch(y)
        return (if (i >= 0) i else -i - 2).coerceIn(0, maxOf(0, hojas.lastIndex))
    }

    companion object {
        /** El hueco entre dos hojas, en anchos de hoja: unos 3 mm en un A4. */
        const val SEPARACION = 0.015

        /** Una sola hoja, sin nada alrededor. */
        fun de(hoja: Hoja<*>) = Tira("", listOf(FichaTira(hoja.paginaId, hoja.ancho, hoja.alto, hoja.colorHoja, hoja.margen)))
    }
}

/** Cuántas hojas se tienen listas como mucho, por muchas que se vean al alejarse. */
const val HOJAS_CARGADAS = 8

/** Los puestos de las que hay que tener listas: las que se ven y una a cada lado, de la más cercana a la más lejana. */
internal fun hojasCercanas(visibles: IntRange, centro: Int, ultima: Int): List<Int> =
    (maxOf(0, visibles.first - 1)..minOf(ultima, visibles.last + 1)).sortedBy { abs(it - centro) }.take(HOJAS_CARGADAS)

/**
 * Hasta dónde se puede llevar el origen de la hoja activa, con [arriba] píxeles por encima de él y [abajo]
 * desde él hasta el final. Vale igual a lo ancho. Si todo cabe en la pantalla, se centra.
 */
fun limitarTira(origen: Float, arriba: Double, abajo: Double, espacio: Float, antes: Float, despues: Float): Float {
    val maximo = antes + arriba
    val minimo = espacio - despues - abajo
    if (minimo < maximo) return origen.toDouble().coerceIn(minimo, maximo).toFloat()
    return ((espacio - abajo + arriba) / 2).coerceIn(maximo, minimo).toFloat()
}
