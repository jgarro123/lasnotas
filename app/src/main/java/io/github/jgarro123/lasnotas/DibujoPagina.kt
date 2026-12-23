package io.github.jgarro123.lasnotas

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.Log
import io.github.jgarro123.lasnotas.almacen.AlmacenNotas
import io.github.jgarro123.lasnotas.almacen.ContenidoPagina
import io.github.jgarro123.lasnotas.almacen.Pieza
import io.github.jgarro123.lasnotas.almacen.hueco
import io.github.jgarro123.lasnotas.almacen.piezasDe
import java.io.IOException
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

private const val MAXIMO_PIXELES = 8_000_000f

/** Lo más largo que admite una imagen WebP. */
private const val MAXIMO_LADO = 16_383f

/** Píxeles por unidad para que mida [ancho] píxeles, o menos si la página es tan larga que no cabría. */
internal fun escalaDeImagen(ancho: Int, paginaAncho: Float, paginaAlto: Float) =
    minOf(ancho / paginaAncho, MAXIMO_LADO / max(paginaAncho, paginaAlto), sqrt(MAXIMO_PIXELES / (paginaAncho * paginaAlto)))

/**
 * La página entera como mapa de bits, igual que en el PDF que exporta la app: la tinta con su forma exacta y
 * el grafito liso. Es de quien llama, que debe reciclarlo.
 *
 * @param comprobar se llama a menudo y puede lanzar una excepción para dejarlo.
 */
fun dibujarPagina(almacen: AlmacenNotas, pagina: ContenidoPagina, ancho: Int, comprobar: () -> Unit): Bitmap {
    val zona = pagina.zona
    val escala = escalaDeImagen(ancho, zona.ancho, zona.alto)
    val mapa = Bitmap.createBitmap(
        (zona.ancho * escala).roundToInt().coerceAtLeast(1), (zona.alto * escala).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888,
    )
    try {
        mapa.eraseColor(pagina.colorHoja)
        val lienzo = Canvas(mapa)
        lienzo.translate(-zona.izquierda * escala, -zona.arriba * escala)
        dibujarFondo(lienzo, almacen, pagina, escala)
        lienzo.scale(escala, escala)
        for (pieza in piezasDe(pagina, LetrasAndroid)) {
            comprobar()
            lienzo.dibujar(pieza, almacen, escala)
        }
        // El resaltador va debajo de lo escrito, como en el lienzo.
        val (debajo, encima) = pagina.trazos.partition { it.pincel.ajuste.tipo == TipoPincel.RESALTADOR }
        for (trazo in debajo + encima) {
            comprobar()
            lienzo.rellenar(ContornoTinta.de(trazo), trazo.pincel.ajuste.sobre(pagina.colorHoja).colorVisible)
        }
        return mapa
    } catch (e: Throwable) {
        mapa.recycle()
        throw e
    }
}

/** Si falta el PDF original se ve al menos lo escrito. */
private fun dibujarFondo(lienzo: Canvas, almacen: AlmacenNotas, pagina: ContenidoPagina, escala: Float) {
    val fondo = pagina.fondo ?: return
    val original = almacen.documento(fondo.documentoId) ?: return
    try {
        val mapa = DibujantePdf().use { it.dibujar(original, fondo.pagina, pagina.ancho, pagina.alto, escala) }
        lienzo.drawBitmap(mapa, 0f, 0f, null)
        mapa.recycle()
    } catch (e: IOException) {
        Log.w("DibujoPagina", "No se pudo dibujar el PDF", e)
    }
}

private fun Canvas.dibujar(pieza: Pieza, almacen: AlmacenNotas, escala: Float) {
    val pintura = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    when (pieza) {
        is Pieza.Lineas -> {
            pintura.color = pieza.color
            pintura.strokeWidth = pieza.grosor
            drawLines(pieza.extremos, pintura)
        }
        is Pieza.Puntos -> {
            pintura.color = pieza.color
            for (i in 0 until pieza.centros.size - 1 step 2) drawCircle(pieza.centros[i], pieza.centros[i + 1], pieza.radio, pintura)
        }
        is Pieza.Formas -> rellenar(pieza.contornos, pieza.color)
        is Pieza.Foto -> {
            val m = pieza.marco
            val foto = almacen.imagen(pieza.imagen.archivo)?.let {
                try {
                    leerImagen(it, (max(m.ancho, m.alto) * escala).roundToInt().coerceIn(1, 4096), paraPantalla = false, recorte = pieza.imagen.recorte)
                } catch (e: IOException) {
                    Log.w("DibujoPagina", "No se pudo leer una imagen", e)
                    null
                }
            } ?: return dibujar(hueco(m), almacen, escala)
            save()
            rotate(Math.toDegrees(m.giro.toDouble()).toFloat(), m.centroX, m.centroY)
            drawBitmap(foto, null, RectF(m.centroX - m.ancho / 2, m.centroY - m.alto / 2, m.centroX + m.ancho / 2, m.centroY + m.alto / 2), pintura)
            restore()
            foto.recycle()
        }
    }
}

/** Todos los contornos juntos, con la regla «distinto de cero»: donde un trazo se cruza no se oscurece. */
private fun Canvas.rellenar(contornos: List<FloatArray>, argb: Int) {
    val camino = Path()
    for (c in contornos) {
        if (c.size < 6) continue
        camino.moveTo(c[0], c[1])
        for (i in 2 until c.size - 1 step 2) camino.lineTo(c[i], c[i + 1])
        camino.close()
    }
    drawPath(camino, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = argb })
}
