package io.github.jgarro123.secuencias

/** Cómo se acomoda la animación en su espacio. */
enum class Ajuste {
    /** Cubre todo el espacio. Recorta lo que sobre por los lados. */
    LLENAR,

    /** Se ve completa. Puede quedar espacio alrededor. */
    ENTERA,
}

/**
 * Cuántos píxeles de la pantalla ocupa cada píxel del dibujo. Siempre es un número entero: con decimales unos
 * saldrían más anchos que otros. [alto] es null si el espacio no lo fija.
 */
internal fun escala(ficha: Ficha, ajuste: Ajuste, ancho: Int, alto: Int?): Int = when (ajuste) {
    Ajuste.LLENAR -> maxOf(arriba(ancho, ficha.ancho), alto?.let { arriba(it, ficha.alto) } ?: 1)
    Ajuste.ENTERA -> minOf(ancho / ficha.ancho, alto?.let { it / ficha.alto } ?: Int.MAX_VALUE)
}.coerceAtLeast(1)

private fun arriba(espacio: Int, dibujo: Int) = (espacio + dibujo - 1) / dibujo
