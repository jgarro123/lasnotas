package io.github.jgarro123.lasnotas

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import io.github.jgarro123.lasnotas.almacen.Contenido
import io.github.jgarro123.lasnotas.almacen.Imagen
import io.github.jgarro123.lasnotas.almacen.ImagenRecibida
import io.github.jgarro123.lasnotas.almacen.Objeto
import java.time.Instant
import java.util.UUID
import kotlin.math.hypot

/** Elegir, mover, agrandar y girar las imágenes de la página. */
class Objetos(private val mesa: Mesa) : Utensilio {
    private val pagina get() = mesa.pagina

    /** Un arrastre en marcha: siempre se calcula desde el principio, para no acumular errores. */
    private class Arrastre(val objeto: Objeto, val control: Control, val x: Float, val y: Float)

    private var arrastre: Arrastre? = null

    /** El objeto como va quedando. Null hasta que el toque se mueve de verdad. */
    private var provisional: Objeto? = null
    override val cambiados get() = provisional?.let { mapOf(it.id to it) }.orEmpty()

    private val linea = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = AZUL
    }
    private val relleno = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }

    override fun bajar(x: Float, y: Float) {
        val elegido = pagina.elegido
        val marco = elegido?.marco
        val control = marco?.controlEn(
            x, y, ALCANCE * mesa.dp, SEPARACION * mesa.dp, ladoGiro(marco),
        )
        if (control != null) {
            arrastre = Arrastre(elegido, control, x, y)
            return
        }
        // El de más arriba. Uno diminuto también se puede tocar.
        val tocado = pagina.objetos.sortedByDescending { it.orden }.find { it.marco?.holgado(0f, ALCANCE * mesa.dp)?.contiene(x, y) == true }
        pagina.objetoElegido = tocado?.id
        if (tocado != null) arrastre = Arrastre(tocado, Control.DENTRO, x, y)
        mesa.redibujar()
    }

    override fun mover(x: Float, y: Float) {
        val a = arrastre ?: return
        // Un toque nunca es del todo quieto: hasta aquí todavía no se quiere mover nada.
        if (provisional == null && hypot(x - a.x, y - a.y) < 4 * mesa.dp) return
        provisional = arrastrado(a.objeto, a.control, a.x, a.y, x, y, pagina.hoja ?: return)
        mesa.redibujarTrazos()
        mesa.redibujar()
    }

    override fun levantar() {
        val a = arrastre
        val nuevo = provisional
        arrastre = null
        provisional = null
        when {
            a == null -> Unit
            nuevo != null -> pagina.cambiarObjeto(a.objeto, nuevo)
        }
        mesa.redibujar()
    }

    override fun cancelar() {
        arrastre = null
        if (provisional != null) {
            provisional = null
            mesa.redibujarTrazos()
        }
        mesa.redibujar()
    }

    override fun guardar() {
        cancelar()
        pagina.objetoElegido = null
    }

    override fun dibujar(canvas: Canvas) {
        val objeto = provisional ?: pagina.elegido ?: return
        val marco = objeto.marco ?: return
        val dp = mesa.dp
        linea.strokeWidth = 1.5f * dp
        val e = marco.esquinas()
        for (i in e.indices) canvas.drawLine(e[i].x, e[i].y, e[(i + 1) % 4].x, e[(i + 1) % 4].y, linea)
        val lado = ladoGiro(marco)
        val desde = marco.posicion(lado)
        val giro = marco.posicion(Control.GIRO, SEPARACION * dp, lado)
        canvas.drawLine(desde.x, desde.y, giro.x, giro.y, linea)
        for (p in Control.ESQUINAS.map { marco.posicion(it) } + giro) {
            canvas.drawCircle(p.x, p.y, 7 * dp, relleno)
            canvas.drawCircle(p.x, p.y, 7 * dp, linea)
        }
    }

    private fun ladoGiro(marco: Recuadro): Control {
        val hoja = pagina.hoja ?: return Control.ARRIBA
        return marco.ladoParaGiro(SEPARACION * mesa.dp, hoja.ancho, hoja.alto)
    }

    private companion object {
        const val AZUL = 0xFF1E66D0.toInt()
        const val ALCANCE = 24f
        const val SEPARACION = 36f
    }
}

/** Lo mínimo que puede medir un objeto por su lado mayor, en unidades de página. */
private const val MINIMO = 20f

internal fun arrastrado(objeto: Objeto, control: Control, desdeX: Float, desdeY: Float, x: Float, y: Float, hoja: Hoja<*>): Objeto {
    val antes = objeto.marco ?: return objeto
    var marco = antes.arrastrado(control, desdeX, desdeY, x, y, MINIMO)
    // El centro no sale de la hoja: siempre queda algo a la vista para volver a cogerlo.
    if (control == Control.DENTRO) {
        marco = marco.copy(centroX = marco.centroX.coerceIn(0f, hoja.ancho), centroY = marco.centroY.coerceIn(0f, hoja.alto))
    }
    return objeto.con(marco)
}

/** Dónde poner algo nuevo: en el centro de lo que se ve. */
private fun Pagina.centro(): Punto {
    val z = zonaVisible ?: return Punto(ANCHO_PAGINA / 2, ALTO_PAGINA / 2)
    return Punto((z.izquierda + z.derecha) / 2, (z.arriba + z.abajo) / 2)
}

private fun Pagina.poner(objeto: Objeto) {
    agregarObjeto(objeto)
    herramienta = Herramienta.OBJETOS
    objetoElegido = objeto.id
}

private fun nuevoObjeto(marco: Recuadro, contenido: Contenido) =
    Objeto(UUID.randomUUID().toString(), Instant.now().toString(), marco, contenido)

/** Queda elegida, para colocarla enseguida. Ocupa como mucho seis décimos de lo que se ve. */
fun Pagina.ponerImagen(imagen: ImagenRecibida) {
    val visible = zonaVisible ?: Limites(0f, 0f, ANCHO_PAGINA, ALTO_PAGINA)
    val (ancho, alto) = encajar(imagen.medida.ancho.toFloat(), imagen.medida.alto.toFloat(), visible.ancho * 0.6f, visible.alto * 0.6f)
    val centro = centro()
    poner(nuevoObjeto(Recuadro(centro.x, centro.y, ancho, alto), Imagen(imagen.archivo)))
}

/** El mayor tamaño con esa proporción que cabe en el espacio. */
internal fun encajar(ancho: Float, alto: Float, anchoMaximo: Float, altoMaximo: Float): Pair<Float, Float> {
    val factor = minOf(anchoMaximo / ancho, altoMaximo / alto)
    // Una tira larguísima no puede quedar tan fina que no se vea ni se toque.
    return (ancho * factor).coerceAtLeast(1f) to (alto * factor).coerceAtLeast(1f)
}
