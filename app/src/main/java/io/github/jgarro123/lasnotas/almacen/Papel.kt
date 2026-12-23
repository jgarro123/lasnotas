package io.github.jgarro123.lasnotas.almacen

import io.github.jgarro123.lasnotas.contraste
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class TipoPapel(val clave: String, val nombre: String) {
    BLANCA("blanca", "Blanca"),
    LINEAS("lineas", "Líneas"),
    CUADRICULA("cuadricula", "Cuadrícula"),
    PUNTOS("puntos", "Puntos"),
}

/** El tipo de hoja. Se dibuja debajo de todo y no forma parte de lo escrito. */
data class Papel(
    /** Tal como se leyó: un tipo que esta versión no conozca se conserva y se ve como hoja blanca. */
    val clave: String,
    /** En unidades de página: 1000 son los 210 mm de un A4. */
    val separacion: Float = SEPARACION,
    /** El de las guías, ARGB: el alfa es su opacidad. */
    val color: Int = COLOR,
    /** El de las líneas. Un punto mide [PUNTO] veces más de lado a lado. */
    val grosor: Float = GROSOR,
    /** El fondo de la hoja. Siempre opaco. */
    val colorHoja: Int = BLANCO,
) {
    constructor(tipo: TipoPapel, separacion: Float = SEPARACION, color: Int = COLOR, grosor: Float = GROSOR, colorHoja: Int = BLANCO) :
        this(tipo.clave, separacion, color, grosor, colorHoja)

    val tipo get() = TipoPapel.entries.find { it.clave == clave } ?: TipoPapel.BLANCA

    /** Ni guías ni color: es lo mismo que no tener tipo de hoja. */
    val esBlanca get() = clave == TipoPapel.BLANCA.clave && colorHoja == BLANCO

    /** Solo lo que se ve: en una hoja sin guías da igual cómo serían. */
    val visible get() = if (clave == TipoPapel.BLANCA.clave) Papel(clave, colorHoja = colorHoja) else this

    // Un valor extraño no debe llenar la hoja de miles de líneas ni taparla.
    private val paso get() = separacion.coerceIn(10f, 300f)
    private fun ancho(veces: Float) = (grosor.coerceIn(GROSORES) * veces).coerceAtMost(paso / 2)
    val grosorLinea get() = ancho(1f)
    val radioPunto get() = ancho(PUNTO) / 2

    /**
     * El color con que se pintan las guías, ya mezclado con el de la hoja. Así, donde se cruzan dos líneas
     * translúcidas no se oscurece, y la pantalla, el PDF y el SVG salen iguales.
     */
    val colorGuias: Int
        get() {
            val alfa = (color ushr 24) / 255f
            fun canal(n: Int) = ((color ushr n and 0xFF) * alfa + (colorHoja ushr n and 0xFF) * (1 - alfa)).roundToInt() shl n
            return 0xFF shl 24 or canal(16) or canal(8) or canal(0)
        }

    /** El de la extensión de una página de PDF. Es clara aunque el cuaderno sea negro: la tinta se ve igual en toda la hoja. */
    val juntoAPdf get() = conHoja(BLANCO)

    /** Con otro color de hoja. Si las guías se perdían en él, toman el gris de siempre. */
    fun conHoja(nuevo: Int) = copy(colorHoja = nuevo).let {
        if (contraste(it.colorGuias, nuevo) < 1.1f && contraste(colorGuias, colorHoja) >= 1.1f) it.copy(color = COLOR) else it
    }

    /**
     * Las líneas de una hoja de [ancho] x [alto] y de lo que se amplió, como x0, y0, x1, y1… Vacío si no tiene.
     * Las de la extensión continúan las del original. Con [soloExtension], el original queda libre: lo ocupa un PDF.
     */
    fun lineas(ancho: Float, alto: Float, margen: Margen = Margen.NADA, soloExtension: Boolean = false): FloatArray {
        val zona = margen.zona(ancho, alto)
        val paso = aligerado((zona.ancho + zona.alto) / paso)
        val salida = ArrayList<Float>()
        fun horizontal(y: Float) {
            if (!soloExtension || y < 0 || y > alto) return Unit.also { salida += listOf(zona.izquierda, y, zona.derecha, y) }
            if (margen.izquierda > 0) salida += listOf(zona.izquierda, y, 0f, y)
            if (margen.derecha > 0) salida += listOf(ancho, y, zona.derecha, y)
        }
        fun vertical(x: Float) {
            if (!soloExtension || x < 0 || x > ancho) return Unit.also { salida += listOf(x, zona.arriba, x, zona.abajo) }
            if (margen.arriba > 0) salida += listOf(x, zona.arriba, x, 0f)
            if (margen.abajo > 0) salida += listOf(x, alto, x, zona.abajo)
        }
        when (tipo) {
            // El margen de arriba deja sitio para un título, como en un cuaderno. Si se amplió por arriba, siguen hasta el borde.
            TipoPapel.LINEAS -> generateSequence(if (margen.arriba > 0) primera(0f, zona.arriba, paso) else this.paso * 2) { it + paso }
                .takeWhile { it < zona.abajo - this.paso / 2 }.forEach(::horizontal)
            TipoPapel.CUADRICULA -> {
                posiciones(alto, zona.arriba, zona.abajo, paso).forEach(::horizontal)
                posiciones(ancho, zona.izquierda, zona.derecha, paso).forEach(::vertical)
            }
            TipoPapel.PUNTOS, TipoPapel.BLANCA -> Unit
        }
        return salida.toFloatArray()
    }

    /** El centro de cada punto, como x0, y0, x1, y1… Vacío si no tiene. Lo demás, como en [lineas]. */
    fun puntos(ancho: Float, alto: Float, margen: Margen = Margen.NADA, soloExtension: Boolean = false): FloatArray {
        if (tipo != TipoPapel.PUNTOS) return FloatArray(0)
        val zona = margen.zona(ancho, alto)
        // Al aligerar crece en las dos direcciones a la vez: por eso la raíz.
        val veces = sqrt(zona.ancho.toDouble() / paso * zona.alto / paso / GUIAS)
        val paso = paso * veces.enteroDeArriba()
        val columnas = posiciones(ancho, zona.izquierda, zona.derecha, paso)
        val filas = posiciones(alto, zona.arriba, zona.abajo, paso)
        // Pueden ser decenas de miles: sin una lista de por medio.
        val salida = FloatArray(filas.size * columnas.size * 2)
        var n = 0
        for (y in filas) for (x in columnas) {
            if (soloExtension && x in 0f..ancho && y in 0f..alto) continue
            salida[n++] = x
            salida[n++] = y
        }
        return if (n == salida.size) salida else salida.copyOf(n)
    }

    /**
     * Repartidas con el mismo margen a ambos lados del original, que mide [largo], y sin tocar el borde de la
     * hoja, que va de [desde] a [hasta].
     */
    private fun posiciones(largo: Float, desde: Float, hasta: Float, paso: Float): List<Float> =
        generateSequence(primera((largo % this.paso) / 2, desde, paso)) { it + paso }.takeWhile { it < hasta - 0.5f }.toList()

    /** La primera guía que no toca el borde, siguiendo el ritmo de [alguna]. */
    private fun primera(alguna: Float, desde: Float, paso: Float): Float = alguna + paso * ceil((desde + 1 - alguna) / paso)

    /**
     * Una hoja enorme con las guías muy juntas tendría millones, y llenaría la memoria. Entonces se dibuja una de cada
     * dos, de cada tres… las que hagan falta, siempre sobre las de verdad. Es solo cómo se ve: [separacion] no cambia. En
     * un A4, y en lo más grande que se puede elegir, salen todas.
     */
    private fun aligerado(cuantas: Float) = paso * (cuantas.toDouble() / GUIAS).enteroDeArriba()

    private fun Double.enteroDeArriba() = ceil(this - 0.001).coerceAtLeast(1.0).toFloat()

    companion object {
        /** Lo más que se dibuja en una hoja: los puntos cada 10 unidades de la más grande que se puede elegir. */
        const val GUIAS = 60_000
        const val SEPARACION = 34f
        const val COLOR = 0xFFC5CBD3.toInt()
        const val BLANCO = -1
        const val GROSOR = 1f
        const val PUNTO = 4f
        val GROSORES = 0.4f..5f
        val BLANCA = Papel(TipoPapel.BLANCA)

        /** 1000 unidades son los 210 mm de un A4. */
        const val MM = 0.21f

        /** Las separaciones de siempre, en milímetros. No son exactas: 34 unidades son 7,1 mm. */
        val HABITUALES = mapOf(5f to 24f, 7f to SEPARACION, 10f to 48f)

        /** En milímetros, de medio en medio. */
        fun aMm(separacion: Float) = (separacion * MM * 2).roundToInt() / 2f
        fun deMm(mm: Float) = ((mm * 2).roundToInt() / 2f).let { HABITUALES[it] ?: (it / MM) }
    }
}
