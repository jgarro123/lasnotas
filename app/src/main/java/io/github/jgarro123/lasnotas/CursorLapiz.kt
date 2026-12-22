package io.github.jgarro123.lasnotas

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import kotlin.math.ceil

/**
 * Qué tocará el borrador, mientras el lápiz se acerca. Al escribir no se muestra nada. Se mueve como propiedad de la
 * vista, que ocupa solo lo que el círculo: Android vuelve a dibujar todo lo que hay debajo de ella en cada
 * paso, y si ocupara el lienzo entero sería la página completa, con todos sus trazos, mientras el lápiz
 * flota entre letra y letra.
 */
class CursorLapiz(context: Context) : View(context) {
    private val dp = resources.displayMetrics.density
    private var radio = 0f
    private var lado = 0
    private val borde = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp
        color = 0xB3808080.toInt()
    }

    init {
        alpha = 0f
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /** Todo en píxeles del lienzo. */
    fun mostrar(x: Float, y: Float, radio: Float) {
        val visible = radio.coerceAtLeast(4 * dp)
        if (visible != this.radio) {
            this.radio = visible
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
        canvas.drawCircle(width / 2f, height / 2f, radio, borde)
    }
}

/** Cuánto debe medir la vista del cursor: el círculo, su borde y un píxel de suavizado a cada lado. */
fun ladoCursor(radio: Float, borde: Float) = ceil(2 * radio + borde).toInt() + 2
