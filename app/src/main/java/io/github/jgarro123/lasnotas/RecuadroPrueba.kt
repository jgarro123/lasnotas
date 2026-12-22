package io.github.jgarro123.lasnotas

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.view.MotionEvent
import android.view.View
import androidx.ink.brush.InputToolType
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import androidx.ink.strokes.ImmutableStrokeInputBatch
import androidx.ink.strokes.InProgressStroke
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.StrokeInput
import kotlin.math.PI
import kotlin.math.sin

/**
 * Una hoja pequeña para probar un pincel, al mismo tamaño que la página sin ampliar. Dibuja por la
 * vía normal, no por la de menor retraso: así no compite con el lienzo por la pantalla.
 */
@SuppressLint("ViewConstructor")
class RecuadroPrueba(context: Context, ajuste: AjustePincel) : View(context) {
    private var brush = ajuste.aBrushDePrueba()
    private val pintor = CanvasStrokeRenderer.create(Texturas)
    private val trazos = ArrayList<Stroke>()
    private var muestra: Stroke? = null
    private var enCurso: InProgressStroke? = null
    private var ultimoMs = -1L

    private val escala = resources.displayMetrics.widthPixels / ANCHO_PAGINA
    private val matriz = Matrix().apply { setScale(escala, escala) }
    private val cmPorUnidad = escala / resources.displayMetrics.xdpi * 2.54f

    /** Lo ya dibujado cambia con cada ajuste, para comparar sin volver a escribir. */
    var ajuste = ajuste
        set(nuevo) {
            if (nuevo == field) return
            field = nuevo
            brush = nuevo.aBrushDePrueba()
            muestra = muestra?.copy(brush)
            trazos.replaceAll { it.copy(brush) }
            invalidate()
        }

    fun limpiar() {
        trazos.clear()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        muestra = if (w > 0 && h > 0) Stroke(brush, onda(w / escala, h / escala)) else null
    }

    /** Una onda que aprieta y afloja: enseña de un vistazo la presión y el ángulo de la punta. */
    private fun onda(ancho: Float, alto: Float): MutableStrokeInputBatch {
        val puntos = MutableStrokeInputBatch()
        repeat(PUNTOS_ONDA) { i ->
            val avance = i / (PUNTOS_ONDA - 1f)
            puntos.add(
                type = InputToolType.STYLUS,
                x = ancho * (0.08f + 0.84f * avance),
                y = alto * 0.2f - alto * 0.1f * sin(avance * 6 * PI).toFloat(),
                elapsedTimeMillis = i * 8L,
                strokeUnitLengthCm = cmPorUnidad,
                pressure = 0.1f + 0.85f * sin(avance * PI).toFloat(),
            )
        }
        return puntos
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(evento: MotionEvent): Boolean {
        when (evento.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent.requestDisallowInterceptTouchEvent(true)
                requestUnbufferedDispatch(evento)
                ultimoMs = -1
                enCurso = InProgressStroke().also { it.start(brush) }
                anotar(evento)
            }
            MotionEvent.ACTION_MOVE -> anotar(evento)
            MotionEvent.ACTION_UP -> {
                anotar(evento)
                enCurso?.let {
                    it.finishInput()
                    it.updateShape()
                    trazos += it.toImmutable()
                }
                enCurso = null
            }
            MotionEvent.ACTION_CANCEL -> enCurso = null
        }
        invalidate()
        return true
    }

    /** Solo cuenta el primer puntero. */
    private fun anotar(evento: MotionEvent) {
        val trazo = enCurso ?: return
        if (evento.getPointerId(0) != 0) return
        val tipo = when (evento.getToolType(0)) {
            MotionEvent.TOOL_TYPE_STYLUS -> InputToolType.STYLUS
            MotionEvent.TOOL_TYPE_MOUSE -> InputToolType.MOUSE
            else -> InputToolType.TOUCH
        }
        val esLapiz = tipo == InputToolType.STYLUS
        val puntos = MutableStrokeInputBatch()
        fun punto(x: Float, y: Float, hora: Long, presion: Float, inclinacion: Float) {
            val ms = hora - evento.downTime
            if (ms <= ultimoMs) return // androidx.ink rechaza tiempos repetidos
            ultimoMs = ms
            puntos.add(
                type = tipo,
                x = x / escala,
                y = y / escala,
                elapsedTimeMillis = ms,
                strokeUnitLengthCm = cmPorUnidad,
                pressure = if (esLapiz) presion.coerceIn(0f, 1f) else StrokeInput.NO_PRESSURE,
                tiltRadians = if (esLapiz) inclinacion.coerceIn(0f, INCLINACION_MAXIMA) else StrokeInput.NO_TILT,
            )
        }
        for (h in 0 until evento.historySize) {
            punto(
                evento.getHistoricalX(0, h), evento.getHistoricalY(0, h), evento.getHistoricalEventTime(h),
                evento.getHistoricalPressure(0, h), evento.getHistoricalAxisValue(MotionEvent.AXIS_TILT, 0, h),
            )
        }
        punto(evento.getX(0), evento.getY(0), evento.eventTime, evento.getPressure(0), evento.getAxisValue(MotionEvent.AXIS_TILT, 0))
        if (puntos.isEmpty()) return
        trazo.enqueueInputs(puntos, ImmutableStrokeInputBatch.EMPTY)
        trazo.updateShape(ultimoMs)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(Color.WHITE)
        canvas.clipRect(0, 0, width, height)
        canvas.concat(matriz)
        muestra?.let { pintor.draw(canvas, it, matriz) }
        for (trazo in trazos) pintor.draw(canvas, trazo, matriz)
        enCurso?.let { pintor.draw(canvas, it, matriz) }
    }

    private companion object {
        const val PUNTOS_ONDA = 90
        val INCLINACION_MAXIMA = (PI / 2).toFloat()
    }
}
