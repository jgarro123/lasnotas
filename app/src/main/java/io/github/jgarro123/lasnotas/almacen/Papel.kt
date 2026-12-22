package io.github.jgarro123.lasnotas.almacen

import io.github.jgarro123.lasnotas.contraste
import kotlin.math.roundToInt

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

    /** Con otro color de hoja. Si las guías se perdían en él, toman el gris de siempre. */
    fun conHoja(nuevo: Int) = copy(colorHoja = nuevo).let {
        if (contraste(it.colorGuias, nuevo) < 1.1f && contraste(colorGuias, colorHoja) >= 1.1f) it.copy(color = COLOR) else it
    }

    /** Las líneas de la hoja, como x0, y0, x1, y1… Vacío si no tiene. */
    fun lineas(ancho: Float, alto: Float): FloatArray {
        val salida = ArrayList<Float>()
        fun horizontal(y: Float) = salida.addAll(listOf(0f, y, ancho, y))
        when (tipo) {
            // El margen de arriba deja sitio para un título, como en un cuaderno.
            TipoPapel.LINEAS -> generateSequence(paso * 2) { it + paso }.takeWhile { it < alto - paso / 2 }.forEach(::horizontal)
            TipoPapel.CUADRICULA -> {
                posiciones(alto).forEach(::horizontal)
                posiciones(ancho).forEach { x -> salida.addAll(listOf(x, 0f, x, alto)) }
            }
            TipoPapel.PUNTOS, TipoPapel.BLANCA -> Unit
        }
        return salida.toFloatArray()
    }

    /** El centro de cada punto, como x0, y0, x1, y1… Vacío si no tiene. */
    fun puntos(ancho: Float, alto: Float): FloatArray {
        if (tipo != TipoPapel.PUNTOS) return FloatArray(0)
        val columnas = posiciones(ancho)
        return posiciones(alto).flatMap { y -> columnas.flatMap { x -> listOf(x, y) } }.toFloatArray()
    }

    /** Repartidas con el mismo margen a ambos lados y sin tocar el borde. */
    private fun posiciones(largo: Float): List<Float> {
        val margen = (largo % paso) / 2
        val inicio = if (margen < 1f) margen + paso else margen
        return generateSequence(inicio) { it + paso }.takeWhile { it < largo - 0.5f }.toList()
    }

    companion object {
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
