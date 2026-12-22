package io.github.jgarro123.lasnotas.almacen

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
}

/** Las piezas de una página, de abajo arriba. El blanco y la página del PDF van antes y no están aquí. */
fun piezasDe(pagina: ContenidoPagina): List<Pieza> = buildList {
    if (pagina.fondo == null) {
        val papel = pagina.papel
        papel.lineas(pagina.ancho, pagina.alto).let { if (it.isNotEmpty()) add(Pieza.Lineas(papel.color, Papel.GROSOR, it)) }
        papel.puntos(pagina.ancho, pagina.alto).let { if (it.isNotEmpty()) add(Pieza.Puntos(papel.color, Papel.RADIO_PUNTO, it)) }
    }
}
