package io.github.jgarro123.lasnotas

import android.graphics.Canvas
import android.graphics.Paint
import androidx.core.graphics.withTranslation
import io.github.jgarro123.lasnotas.almacen.COLOR_ENLACE
import io.github.jgarro123.lasnotas.almacen.Enlace
import kotlin.math.max
import kotlin.math.min

/** En modo icono el lápiz coloca la marca sin agrandarla. En modo zona delimita un área. */
internal class ZonaEnlace(
    private val hoja: Limites, x: Float, y: Float, private val minimo: Float, val ajuste: AjusteEnlace,
) {
    private var izquierda = x
    private var derecha = x
    private var arriba = y
    private var abajo = y

    fun incluir(x: Float, y: Float) {
        if (ajuste.icono) {
            izquierda = x
            arriba = y
            return
        }
        izquierda = min(izquierda, max(x, hoja.izquierda))
        derecha = max(derecha, min(x, hoja.derecha))
        arriba = min(arriba, max(y, hoja.arriba))
        abajo = max(abajo, min(y, hoja.abajo))
    }

    val esPunto get() = ajuste.icono || max(derecha - izquierda, abajo - arriba) < minimo / 3

    fun marco(): Recuadro {
        if (ajuste.icono) {
            val lado = minOf(ajuste.lado, hoja.ancho, hoja.alto)
            return hoja.meter(Recuadro(izquierda, arriba, lado, lado))
        }
        val base = Recuadro.entre(izquierda, arriba, derecha, abajo)
        val lado = if (esPunto) max(36f, minimo) else minimo
        return hoja.meter(base.copy(ancho = min(hoja.ancho, max(base.ancho, lado)), alto = min(hoja.alto, max(base.alto, lado))))
    }
}

/** La misma marca en las dos puntas y durante el gesto. */
internal class MarcaEnlace(tono: Int = COLOR_ENLACE) {
    private val borde = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2f; color = tono }
    private val fondo = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = tono }
    private val flecha = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Enlace.FONDO; strokeCap = Paint.Cap.ROUND }

    fun dibujar(canvas: Canvas, marco: Recuadro, icono: Boolean, grosor: Float) = canvas.withTranslation(marco.centroX, marco.centroY) {
        canvas.rotate(Math.toDegrees(marco.giro.toDouble()).toFloat())
        canvas.translate(-marco.ancho / 2, -marco.alto / 2)
        val lado = if (icono) min(marco.ancho, marco.alto) else minOf(32f, marco.ancho, marco.alto)
        val r = lado * 0.24f
        if (!icono) {
            borde.strokeWidth = grosor
            canvas.drawRoundRect(0f, 0f, marco.ancho, marco.alto, r, r, borde)
        }
        canvas.drawRoundRect(0f, 0f, lado, lado, r, r, fondo)
        flecha.strokeWidth = lado * 0.085f
        val a = lado * 0.28f
        val b = lado - a
        canvas.drawLine(a, b, b, a, flecha)
        canvas.drawLine(a * 1.28f, a, b, a, flecha)
        canvas.drawLine(b, a, b, b - a * 0.28f, flecha)
    }
}

internal class PincelEnlace(private val mesa: Mesa) : Utensilio {
    private var zona: ZonaEnlace? = null
    private val marca by lazy { MarcaEnlace() }

    override fun bajar(x: Float, y: Float) {
        val limites = mesa.pagina.hoja?.zona ?: return
        if (limites.contiene(x, y)) {
            zona = ZonaEnlace(limites, x, y, 24f * mesa.dp, mesa.pagina.ajustes.enlace)
            mesa.redibujar()
        }
    }

    override fun mover(x: Float, y: Float) {
        zona?.incluir(x, y) ?: return
        mesa.redibujar()
    }

    override fun levantar() {
        val trazo = zona ?: return
        zona = null
        val pagina = mesa.pagina
        val hoja = pagina.hoja ?: return
        val marco = trazo.marco()
        pagina.alLevantar {
            if (pagina.hoja !== hoja || pagina.herramienta != Herramienta.ENLACE) return@alLevantar
            val existentes = if (trazo.esPunto) pagina.conexiones.en(hoja, marco.centroX, marco.centroY, mesa.dp, !mesa.tocaUnDedo) else emptyList()
            if (existentes.isEmpty()) pagina.edicionEnlace = EdicionEnlace(hoja.paginaId, marco, ajuste = trazo.ajuste)
            else pagina.listaEnlaces = existentes
        }
    }

    override fun cancelar() {
        if (zona == null) return
        zona = null
        mesa.redibujar()
    }

    override fun dibujar(canvas: Canvas) {
        zona?.let { marca.dibujar(canvas, it.marco(), it.ajuste.icono, it.ajuste.grosor) }
    }
}
