package io.github.jgarro123.lasnotas.almacen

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
    /** ARGB. */
    val color: Int = COLOR,
) {
    constructor(tipo: TipoPapel, separacion: Float = SEPARACION, color: Int = COLOR) : this(tipo.clave, separacion, color)

    val tipo get() = TipoPapel.entries.find { it.clave == clave } ?: TipoPapel.BLANCA
    val esBlanca get() = clave == TipoPapel.BLANCA.clave

    // Un valor extraño no debe llenar la hoja de miles de líneas.
    private val paso get() = separacion.coerceIn(10f, 300f)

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
        const val GROSOR = 1f
        const val RADIO_PUNTO = 2f
        val BLANCA = Papel(TipoPapel.BLANCA)
    }
}
