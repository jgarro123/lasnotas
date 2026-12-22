package io.github.jgarro123.lasnotas

import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.pdf.PdfDocument
import io.github.jgarro123.lasnotas.almacen.ContenidoPagina
import io.github.jgarro123.lasnotas.almacen.Contornos
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

/** Un A4 mide 595 puntos de ancho. */
private const val ANCHO_PDF = 595

/** El cuaderno como PDF, con los trazos como formas: se ve nítido al ampliar. */
fun crearPdf(paginas: Sequence<ContenidoPagina>, contornos: Contornos): ByteArray {
    val documento = PdfDocument()
    try {
        val pintura = Paint(Paint.ANTI_ALIAS_FLAG)
        paginas.forEachIndexed { i, contenido ->
            val escala = ANCHO_PDF / contenido.ancho
            val alto = (contenido.alto * escala).roundToInt()
            val hoja = documento.startPage(PdfDocument.PageInfo.Builder(ANCHO_PDF, alto, i + 1).create())
            hoja.canvas.drawColor(Color.WHITE)
            hoja.canvas.scale(escala, escala)
            // El resaltador va debajo de lo escrito, como en el lienzo.
            val (debajo, encima) = contenido.trazos.partition { it.pincel.ajuste.tipo == TipoPincel.RESALTADOR }
            for (trazo in debajo + encima) {
                val camino = Path()
                for (forma in contornos.de(trazo)) {
                    if (forma.size < 6) continue
                    camino.moveTo(forma[0], forma[1])
                    for (k in 2 until forma.size - 1 step 2) camino.lineTo(forma[k], forma[k + 1])
                    camino.close()
                }
                pintura.color = trazo.pincel.ajuste.colorVisible
                hoja.canvas.drawPath(camino, pintura)
            }
            documento.finishPage(hoja)
        }
        return ByteArrayOutputStream().also(documento::writeTo).toByteArray()
    } finally {
        documento.close()
    }
}
