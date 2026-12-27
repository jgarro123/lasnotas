package io.github.jgarro123.lasnotas.almacen


import io.github.jgarro123.lasnotas.Recuadro

/**
 * Lo que va debajo de la tinta, descrito con lo mínimo que entiende cualquier formato de dibujo. El
 * SVG sale de aquí y el PDF puede hacer lo mismo: así no hay dos versiones de cómo se ve una página.
 *
 * Todo está en unidades de página, con la altura hacia abajo.
 */
sealed interface Pieza {
    /** Segmentos sueltos, como x0, y0, x1, y1… */
    class Lineas(val color: Int, val grosor: Float, val extremos: FloatArray) : Pieza

    /** Círculos rellenos del mismo radio, como x, y… */
    class Puntos(val color: Int, val radio: Float, val centros: FloatArray) : Pieza

    /** El original de [imagen], solo la parte que deja su recorte, ocupando todo el [marco] aunque se deforme. El giro va en radianes. */
    class Foto(val imagen: Imagen, val marco: Recuadro) : Pieza

    /** Polígonos rellenos: las letras de un texto, ya en su sitio. Regla de relleno «distinto de cero». */
    class Formas(val color: Int, val contornos: List<FloatArray>) : Pieza
}

/**
 * La forma de las letras de un texto, como en [Contornos]: polígonos medidos desde la esquina superior
 * izquierda de un cuadro de ese ancho. Así un texto se ve igual sin tener el mismo tipo de letra.
 */
fun interface Letras {
    fun de(texto: Texto, ancho: Float): List<FloatArray>

    /** El comienzo de [texto] que cabe en esos [renglones], con «…» si falta algo. Sin saber medir, entero. */
    fun cortar(texto: Texto, ancho: Float, renglones: Int): Texto = texto

    /** [texto] con la letra lo bastante pequeña para no pasar de ese [alto]. Sin saber medir, igual. */
    fun encajar(texto: Texto, ancho: Float, alto: Float): Texto = texto
}

/** Una barra por renglón: dice dónde hay texto cuando no se puede dibujar. */
object LetrasSimples : Letras {
    override fun de(texto: Texto, ancho: Float) = texto.texto.lines().mapIndexedNotNull { i, renglon ->
        val largo = minOf(ancho, renglon.length * texto.tamano / 2)
        val arriba = (i * 1.2f + 0.4f) * texto.tamano
        val abajo = arriba + texto.tamano / 2
        if (largo == 0f) null else floatArrayOf(0f, arriba, largo, arriba, largo, abajo, 0f, abajo)
    }
}

/** El borde de algo que no se puede mostrar. */
const val COLOR_HUECO = 0xFFB0B4BA.toInt()

fun hueco(marco: Recuadro): Pieza.Lineas {
    val e = marco.esquinas()
    return Pieza.Lineas(COLOR_HUECO, 2f, e.indices.flatMap { i -> listOf(e[i], e[(i + 1) % 4]) }.flatMap { listOf(it.x, it.y) }.toFloatArray())
}

/** Las piezas de una página, de abajo arriba. El color de la hoja y la página del PDF van antes y no están aquí. */
fun piezasDe(pagina: ContenidoPagina, letras: Letras = LetrasSimples): List<Pieza> = buildList {
    val enPdf = pagina.fondo != null
    if (!enPdf || !pagina.margen.esNada) { // junto a un PDF, las guías rodean su página y no la tapan
        val papel = if (enPdf) pagina.papel.juntoAPdf else pagina.papel
        papel.lineas(pagina.ancho, pagina.alto, pagina.margen, soloExtension = enPdf).let { if (it.isNotEmpty()) add(Pieza.Lineas(papel.colorGuias, papel.grosorLinea, it)) }
        papel.puntos(pagina.ancho, pagina.alto, pagina.margen, soloExtension = enPdf).let { if (it.isNotEmpty()) add(Pieza.Puntos(papel.colorGuias, papel.radioPunto, it)) }
    }
    for (objeto in pagina.objetos.sortedWith(DE_ABAJO_ARRIBA)) {
        val marco = objeto.marco ?: continue
        when (val contenido = objeto.contenido) {
            is Imagen -> add(Pieza.Foto(contenido, marco))
            is Texto -> add(Pieza.Formas(contenido.color, letras.de(contenido, marco.ancho).enSuSitio(marco)))
            is Enlace -> addAll(piezasDe(contenido, marco, letras, pagina.zona))
            is EnlaceInterno -> addAll(marcaEnlace(marco, contenido))
            null -> add(hueco(marco))
        }
    }
}
