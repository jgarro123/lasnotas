package io.github.jgarro123.lasnotas

import android.graphics.Path
import android.text.StaticLayout
import android.text.TextPaint
import android.util.LruCache
import io.github.jgarro123.lasnotas.almacen.Letras
import io.github.jgarro123.lasnotas.almacen.Texto
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Los textos ya repartidos en renglones: repartirlos de nuevo en cada fotograma costaría más que dibujarlos. */
private val maquetas = LruCache<Pair<Texto, Float>, StaticLayout>(100)

/** El texto en renglones de ese ancho. Igual en el lienzo y en las copias. */
fun maquetar(texto: Texto, ancho: Float): StaticLayout = synchronized(maquetas) {
    maquetas.get(texto to ancho) ?: crearMaqueta(texto, ancho).also { maquetas.put(texto to ancho, it) }
}

private fun crearMaqueta(texto: Texto, ancho: Float): StaticLayout {
    // Medida lineal: los renglones se parten igual con cualquier ampliación.
    val pintura = TextPaint(TextPaint.ANTI_ALIAS_FLAG or TextPaint.LINEAR_TEXT_FLAG or TextPaint.SUBPIXEL_TEXT_FLAG).apply {
        textSize = texto.tamano
        color = texto.color
    }
    return StaticLayout.Builder.obtain(texto.texto, 0, texto.texto.length, pintura, ceil(ancho).toInt().coerceAtLeast(1))
        .setIncludePad(false)
        .build()
}

/** Lo que ocupa sin partir renglones, hasta [maximo]. */
fun anchoNatural(texto: Texto, maximo: Float): Float {
    val maqueta = maquetar(texto, maximo)
    return ((0 until maqueta.lineCount).maxOf { maqueta.getLineWidth(it) } + 2).coerceIn(texto.tamano, maximo)
}

/** El mismo recuadro con otro alto, sin mover su lado de arriba. */
fun Recuadro.conAlto(nuevo: Float): Recuadro {
    val baja = (nuevo - alto) / 2
    return copy(centroX = centroX - baja * sin(giro), centroY = centroY + baja * cos(giro), alto = nuevo)
}

/** La forma de las letras que muestra el lienzo. Los emojis son imágenes, no formas, y no salen. */
object LetrasAndroid : Letras {
    override fun de(texto: Texto, ancho: Float): List<FloatArray> {
        val maqueta = maquetar(texto, ancho)
        val camino = Path()
        return (0 until maqueta.lineCount).flatMap { i ->
            maqueta.paint.getTextPath(
                texto.texto, maqueta.getLineStart(i), maqueta.getLineVisibleEnd(i),
                maqueta.getLineLeft(i), maqueta.getLineBaseline(i).toFloat(), camino,
            )
            if (camino.isEmpty) emptyList() else separarContornos(camino.approximate(0.05f))
        }
    }
}

/**
 * `Path.approximate` da todos los contornos seguidos, como avance, x, y… Donde uno acaba y empieza otro
 * hay un salto: cambia la posición pero no el avance.
 */
internal fun separarContornos(puntos: FloatArray): List<FloatArray> {
    val salida = ArrayList<FloatArray>()
    var actual = ArrayList<Float>()
    for (i in 0 until puntos.size - 2 step 3) {
        val x = puntos[i + 1]
        val y = puntos[i + 2]
        if (i > 0 && puntos[i] == puntos[i - 3]) {
            // Un avance diminuto también se redondea a cero, pero no se mueve de sitio.
            if (hypot(x - puntos[i - 2], y - puntos[i - 1]) < 0.01f) continue
            salida += actual.toFloatArray()
            actual = ArrayList()
        }
        actual += x
        actual += y
    }
    salida += actual.toFloatArray()
    return salida.filter { it.size >= 6 }
}
