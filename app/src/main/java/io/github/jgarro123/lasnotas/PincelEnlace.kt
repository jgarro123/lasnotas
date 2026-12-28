package io.github.jgarro123.lasnotas

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import androidx.core.graphics.withTranslation
import io.github.jgarro123.lasnotas.almacen.BordeEnlace
import io.github.jgarro123.lasnotas.almacen.Enlace
import io.github.jgarro123.lasnotas.almacen.EnlaceInterno
import io.github.jgarro123.lasnotas.almacen.tintaFlecha
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

/** La posición se guarda solo al confirmar. El dedo puede mover la hoja sin desplazar la marca. */
internal data class PropuestaEnlace(val paginaId: String, val marco: Recuadro, val ajuste: AjusteEnlace)

/** Toda corrección se calcula desde el inicio del gesto y la punta actual, nunca desde su máximo. */
internal class ZonaEnlace(
    private val hoja: Limites, private val x0: Float, private val y0: Float, private val minimo: Float, val ajuste: AjusteEnlace,
    private val anterior: Recuadro? = null, dp: Float = 1f,
) {
    private var x = x0
    private var y = y0
    private val control = anterior?.takeUnless { ajuste.icono }?.let { marco ->
        val radio = if (marco.contiene(x0, y0)) min(12f * dp, min(marco.ancho, marco.alto) / 3) else 12f * dp
        val cerca = CONTROLES.minBy { c -> marco.posicion(c).let { hypot(it.x - x0, it.y - y0) } }
        val p = marco.posicion(cerca)
        when {
            hypot(p.x - x0, p.y - y0) <= radio -> cerca
            marco.contiene(x0, y0) -> Control.DENTRO
            else -> null
        }
    }
    fun incluir(x: Float, y: Float) {
        this.x = x.coerceIn(hoja.izquierda, hoja.derecha)
        this.y = y.coerceIn(hoja.arriba, hoja.abajo)
    }

    val esPunto get() = maxOf(abs(x - x0), abs(y - y0)) < minimo / 3

    fun marco(): Recuadro {
        if (ajuste.icono) {
            val lado = minOf(ajuste.lado, hoja.ancho, hoja.alto)
            return hoja.meter(Recuadro(x, y, lado, lado))
        }
        val m = anterior
        if (m != null && control != null) {
            if (control == Control.DENTRO) return hoja.meter(m.copy(centroX = m.centroX + x - x0, centroY = m.centroY + y - y0))
            val a = m.limites()
            val dx = x - x0
            val dy = y - y0
            val ancho = min(m.ancho, 6f)
            val alto = min(m.alto, 6f)
            return Recuadro.entre(
                if (control.h < 0) (a.izquierda + dx).coerceIn(hoja.izquierda, a.derecha - ancho) else a.izquierda,
                if (control.v < 0) (a.arriba + dy).coerceIn(hoja.arriba, a.abajo - alto) else a.arriba,
                if (control.h > 0) (a.derecha + dx).coerceIn(a.izquierda + ancho, hoja.derecha) else a.derecha,
                if (control.v > 0) (a.abajo + dy).coerceIn(a.arriba + alto, hoja.abajo) else a.abajo,
            )
        }
        val lado = if (esPunto) 36f else 6f
        return hoja.meter(Recuadro((x0 + x) / 2, (y0 + y) / 2,
            abs(x - x0).coerceAtLeast(lado).coerceAtMost(hoja.ancho), abs(y - y0).coerceAtLeast(lado).coerceAtMost(hoja.alto)))
    }

    companion object { val CONTROLES = Control.ESQUINAS + Control.LADOS }
}

/** El contorno de edición y los tiradores nunca forman parte de la marca guardada. */
internal class MarcaEnlace {
    private val borde = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val fondo = Paint(Paint.ANTI_ALIAS_FLAG)
    private val flecha = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private var paso = 0f
    private var puntos: DashPathEffect? = null

    fun dibujar(canvas: Canvas, marco: Recuadro, icono: Boolean, enlace: EnlaceInterno) =
        dibujar(canvas, marco, icono, enlace.color, enlace.grosor, enlace.borde, enlace.ladoMarca)

    fun dibujar(canvas: Canvas, marco: Recuadro, ajuste: AjusteEnlace, editando: Float = 0f) {
        dibujar(canvas, marco, ajuste.icono, ajuste.color, ajuste.grosor, ajuste.borde, ajuste.ladoMarca)
        if (editando <= 0f) return
        borde.pathEffect = null
        borde.color = ajuste.color
        borde.strokeWidth = editando
        if (ajuste.icono) {
            if (marco.ancho < 24f * editando) canvas.drawCircle(marco.centroX, marco.centroY, 12f * editando, borde)
            return
        }
        val a = marco.limites()
        if (ajuste.borde == BordeEnlace.NINGUNO) {
            borde.alpha = 110
            canvas.drawRect(a.izquierda, a.arriba, a.derecha, a.abajo, borde)
        }
        for (c in ZonaEnlace.CONTROLES) {
            if (c in Control.LADOS && (if (c.h == 0) marco.ancho else marco.alto) < 38f * editando) continue
            val p = marco.posicion(c)
            fondo.color = Enlace.FONDO
            canvas.drawCircle(p.x, p.y, 4.5f * editando, fondo)
            fondo.color = ajuste.color
            canvas.drawCircle(p.x, p.y, 3f * editando, fondo)
        }
    }

    private fun dibujar(canvas: Canvas, marco: Recuadro, icono: Boolean, color: Int, grosor: Float, tipo: BordeEnlace, marca: Float) =
        canvas.withTranslation(marco.centroX, marco.centroY) {
            canvas.rotate(Math.toDegrees(marco.giro.toDouble()).toFloat())
            canvas.translate(-marco.ancho / 2, -marco.alto / 2)
            val lado = minOf(if (icono) marco.ancho else marca, marco.ancho, marco.alto)
            val r = lado * 0.24f
            if (!icono && tipo != BordeEnlace.NINGUNO) {
                borde.color = color
                borde.strokeWidth = grosor
                val separacion = maxOf(5f, grosor * 3f)
                if (tipo == BordeEnlace.PUNTOS && paso != separacion) {
                    paso = separacion
                    puntos = DashPathEffect(floatArrayOf(0.1f, paso), 0f)
                }
                borde.pathEffect = if (tipo == BordeEnlace.PUNTOS) puntos else null
                canvas.drawRoundRect(0f, 0f, marco.ancho, marco.alto, r, r, borde)
            }
            fondo.color = color
            canvas.drawRoundRect(0f, 0f, lado, lado, r, r, fondo)
            flecha.color = tintaFlecha(color)
            flecha.strokeWidth = lado * 0.095f
            val a = lado * 0.27f
            val b = lado - a
            canvas.drawLine(a, b, b, a, flecha)
            canvas.drawLine(a * 1.28f, a, b, a, flecha)
            canvas.drawLine(b, a, b, b - a * 0.28f, flecha)
        }
}

internal class PincelEnlace(private val mesa: Mesa) : Utensilio {
    private var zona: ZonaEnlace? = null
    private val marca by lazy { MarcaEnlace() }
    private val pagina get() = mesa.pagina
    private val puesta get() = pagina.propuestaEnlace?.takeIf { it.paginaId == pagina.hoja?.paginaId }
    override val marco get() = if (zona == null) puesta?.marco else null

    override fun bajar(x: Float, y: Float) {
        val hoja = pagina.hoja ?: return
        if (pagina.origenExcluido == hoja.paginaId || !hoja.zona.contiene(x, y)) return
        zona = ZonaEnlace(hoja.zona, x, y, 12f * mesa.dp, pagina.ajustes.enlace, puesta?.marco, mesa.dp)
        mesa.redibujar()
    }

    override fun mover(x: Float, y: Float) {
        zona?.incluir(x, y) ?: return
        mesa.redibujar()
    }

    override fun levantar() {
        val trazo = zona ?: return
        zona = null
        val hoja = pagina.hoja ?: return
        val marco = trazo.marco()
        val alcance = mesa.dp
        val lapiz = !mesa.tocaUnDedo
        pagina.alLevantar {
            if (pagina.hoja !== hoja || pagina.herramienta != Herramienta.ENLACE) return@alLevantar
            val existentes = if (trazo.esPunto && puesta == null && pagina.origenExcluido == null)
                pagina.conexiones.en(hoja, marco.centroX, marco.centroY, alcance, lapiz) else emptyList()
            if (existentes.isEmpty()) pagina.propuestaEnlace = PropuestaEnlace(hoja.paginaId, marco, trazo.ajuste)
            else pagina.listaEnlaces = existentes
        }
    }

    override fun cancelar() {
        if (zona == null) return
        zona = null
        mesa.redibujar()
    }

    override fun dibujar(canvas: Canvas) {
        val actual = zona
        if (actual != null) marca.dibujar(canvas, actual.marco(), actual.ajuste, mesa.dp)
        else puesta?.let { marca.dibujar(canvas, it.marco, it.ajuste, mesa.dp) }
    }
}
