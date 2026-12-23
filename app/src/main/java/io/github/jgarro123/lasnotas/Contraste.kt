package io.github.jgarro123.lasnotas

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

private fun canal(argb: Int, n: Int) = (argb ushr n and 0xFF) / 255f

/** Cuánta luz da un color, de 0 a 1, como la percibe el ojo. */
private fun luz(argb: Int): Float {
    fun lineal(c: Float) = if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)
    return 0.2126f * lineal(canal(argb, 16)) + 0.7152f * lineal(canal(argb, 8)) + 0.0722f * lineal(canal(argb, 0))
}

/** Iguales da 1; negro y blanco, 21. */
fun contraste(uno: Int, otro: Int): Float {
    val a = luz(uno)
    val b = luz(otro)
    return (max(a, b) + 0.05f) / (min(a, b) + 0.05f)
}

fun esOscura(hoja: Int) = luz(hoja) < 0.18f
