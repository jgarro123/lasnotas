package io.github.jgarro123.lasnotas

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import kotlin.math.abs
import kotlin.math.ceil

/**
 * Dónde caerá el lápiz, con el color y el grosor de lo que se va a usar. Se mueve como propiedad de la
 * vista, que ocupa solo lo que el círculo: Android vuelve a dibujar todo lo que hay debajo de ella en cada
 * paso, y si ocupara el lienzo entero sería la página completa, con todos sus trazos, mientras el lápiz
 * flota entre letra y letra.
 */
class CursorLapiz(context: Context) : View(context) {
    private val dp = resources.displayMetrics.density
    private var radio = 0f
    private var lado = 0
    private val relleno = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borde = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp
        color = 0xB3808080.toInt()
    }

    init {
        alpha = 0f
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /** [x] e [y]: en píxeles del lienzo. Con [color] transparente se ve solo el contorno. */
    fun mostrar(x: Float, y: Float, radio: Float, color: Int) {
        val visible = radio.coerceAtLeast((if (color == Color.TRANSPARENT) 4 else 2) * dp)
        if (visible != this.radio || color != relleno.color) {
            this.radio = visible
            relleno.color = color
            ajustarLado()
            invalidate()
        }
        translationX = x - left - width / 2f
        translationY = y - top - height / 2f
        alpha = 1f
    }

    /** Cambia de tamaño sin pedir a Android que vuelva a colocar toda la pantalla. */
    private fun ajustarLado() {
        val nuevo = ladoCursor(radio, borde.strokeWidth)
        if (nuevo == lado) return
        lado = nuevo
        val exacto = MeasureSpec.makeMeasureSpec(nuevo, MeasureSpec.EXACTLY)
        forceLayout() // si no, Android podría recordar el tamaño de antes
        measure(exacto, exacto)
        layout(0, 0, nuevo, nuevo)
    }

    /** Diga lo que diga el lienzo, que por su cuenta le daría todo su tamaño. */
    override fun onMeasure(ancho: Int, alto: Int) = setMeasuredDimension(lado, lado)

    fun ocultar() {
        if (alpha != 0f) alpha = 0f
    }

    override fun hasOverlappingRendering() = false

    override fun onDraw(canvas: Canvas) {
        canvas.drawCircle(width / 2f, height / 2f, radio, relleno)
        canvas.drawCircle(width / 2f, height / 2f, radio, borde)
    }
}

/** Cuánto debe medir la vista del cursor: el círculo, su borde y un píxel de suavizado a cada lado. */
fun ladoCursor(radio: Float, borde: Float) = ceil(2 * radio + borde).toInt() + 2

/** La flecha que asoma por el borde al deslizar para pasar de página. Se llena cuando ya basta con soltar. */
class AvisoPagina(private val dp: Float) {
    /** De 0 a 1 hacia la siguiente, de 0 a -1 hacia la anterior. */
    var avance = 0f

    private val fondo = Paint(Paint.ANTI_ALIAS_FLAG)
    private val flecha = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3 * dp
        strokeCap = Paint.Cap.ROUND
        color = Color.WHITE
    }

    fun dibujar(canvas: Canvas, ancho: Int, alto: Int) {
        if (avance == 0f) return
        val parte = abs(avance)
        val sentido = if (avance > 0) 1 else -1
        val asoma = (56 * parte - 24) * dp // el centro empieza fuera de la pantalla
        val x = if (sentido > 0) ancho - asoma else asoma
        val y = alto / 2f
        fondo.color = if (parte >= 1f) 0xFF1E66D0.toInt() else 0x99606672.toInt()
        canvas.drawCircle(x, y, 24 * dp, fondo)
        canvas.drawLine(x - 4 * dp * sentido, y - 8 * dp, x + 4 * dp * sentido, y, flecha)
        canvas.drawLine(x + 4 * dp * sentido, y, x - 4 * dp * sentido, y + 8 * dp, flecha)
    }
}
