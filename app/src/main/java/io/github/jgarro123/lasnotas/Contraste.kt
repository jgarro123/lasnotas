package io.github.jgarro123.lasnotas

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** Con menos que esto, un trazo se pierde sobre la hoja. Iguales da 1; negro y blanco, 21. */
private const val SE_VE = 2.2f

private fun canal(argb: Int, n: Int) = (argb ushr n and 0xFF) / 255f

/** Cuánta luz da un color, de 0 a 1, como la percibe el ojo. */
private fun luz(argb: Int): Float {
    fun lineal(c: Float) = if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)
    return 0.2126f * lineal(canal(argb, 16)) + 0.7152f * lineal(canal(argb, 8)) + 0.0722f * lineal(canal(argb, 0))
}

fun contraste(uno: Int, otro: Int): Float {
    val a = luz(uno)
    val b = luz(otro)
    return (max(a, b) + 0.05f) / (min(a, b) + 0.05f)
}

fun esOscura(hoja: Int) = luz(hoja) < 0.18f

/**
 * Cómo se ve una tinta en esa hoja. En una oscura, la que se perdería se aclara sin cambiar de tono: el
 * negro sale blanco. Es solo la forma de dibujarla: se guarda la elegida, y en una hoja clara vuelve a
 * verse como era. En una hoja clara nunca cambia nada.
 */
fun colorSobre(argb: Int, hoja: Int): Int {
    if (!esOscura(hoja) || contraste(argb, hoja) >= SE_VE) return argb
    val rgb = listOf(16, 8, 0).map { canal(argb, it) }
    val claridad = (rgb.max() + rgb.min()) / 2
    var nueva = max(1 - claridad, 0.75f)
    while (true) {
        val color = conClaridad(argb, rgb, claridad, nueva)
        if (nueva >= 1f || contraste(color, hoja) >= SE_VE) return color
        nueva = min(1f, nueva + 0.05f)
    }
}

/** El mismo tono y la misma saturación, más claro. */
private fun conClaridad(argb: Int, rgb: List<Float>, antes: Float, despues: Float): Int {
    fun margen(l: Float) = min(l, 1 - l)
    val factor = if (margen(antes) > 0f) margen(despues) / margen(antes) else 0f
    return rgb.fold(argb ushr 24) { suma, c -> suma shl 8 or ((despues + (c - antes) * factor).coerceIn(0f, 1f) * 255).roundToInt() }
}

/** El resaltador no cambia: ya es translúcido y va debajo de la tinta. */
fun AjustePincel.sobre(hoja: Int): AjustePincel {
    val visible = if (tipo == TipoPincel.RESALTADOR) color else colorSobre(color, hoja)
    return if (visible == color) this else copy(color = visible)
}
