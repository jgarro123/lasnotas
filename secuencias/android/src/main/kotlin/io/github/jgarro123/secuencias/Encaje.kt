package io.github.jgarro123.secuencias

/** Cómo se acomoda la animación en su espacio. */
enum class Ajuste {
    /** Cubre todo el espacio. Recorta lo que sobre por los lados. */
    LLENAR,

    /** Se ve completa. Puede quedar espacio alrededor. */
    ENTERA,

    /** Se ve completa y lo más grande que quepa. Un dibujo fino puede no quedar en una escala entera. */
    CABER,
}

/**
 * Cuántos píxeles de la pantalla ocupa cada píxel del dibujo. Siempre es un número entero: con decimales unos
 * saldrían más anchos que otros. [alto] es null si el espacio no lo fija.
 */
internal fun escala(ficha: Medida, ajuste: Ajuste, ancho: Int, alto: Int?): Int = when (ajuste) {
    Ajuste.LLENAR -> maxOf(arriba(ancho, ficha.ancho), alto?.let { arriba(it, ficha.alto) } ?: 1)
    Ajuste.ENTERA, Ajuste.CABER -> minOf(ancho / ficha.ancho, alto?.let { it / ficha.alto } ?: Int.MAX_VALUE)
}.coerceAtLeast(1)

/**
 * Lo que mide en la pantalla, ancho y alto. Con [Ajuste.CABER], si cada píxel del dibujo ocupa menos de tres, llena
 * el espacio aunque la escala tenga decimales: redondear hacia abajo lo dejaría en la mitad, y a ese tamaño
 * [suave] disimula la diferencia. De tres en adelante se notaría, y manda el número entero.
 */
internal fun medidaEnPantalla(dibujo: Medida, ajuste: Ajuste, ancho: Int, alto: Int): Pair<Int, Int> {
    val cabe = minOf(ancho.toFloat() / dibujo.ancho, alto.toFloat() / dibujo.alto)
    if (ajuste == Ajuste.CABER && cabe < 3) {
        return (dibujo.ancho * cabe).toInt().coerceIn(1, maxOf(1, ancho)) to (dibujo.alto * cabe).toInt().coerceIn(1, maxOf(1, alto))
    }
    val k = escala(dibujo, ajuste, ancho, alto)
    return dibujo.ancho * k to dibujo.alto * k
}

/** Si hay que suavizarlo: solo cuando no quedó en una escala entera. */
internal fun suave(dibujo: Medida, anchoEnPantalla: Int) = anchoEnPantalla % dibujo.ancho != 0

private fun arriba(espacio: Int, dibujo: Int) = (espacio + dibujo - 1) / dibujo
