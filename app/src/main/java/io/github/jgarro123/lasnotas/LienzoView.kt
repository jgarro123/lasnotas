package io.github.jgarro123.lasnotas

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RenderNode
import android.os.Build
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import androidx.ink.authoring.ExperimentalLatencyDataApi
import androidx.ink.authoring.InProgressStrokeId
import androidx.ink.authoring.InProgressStrokesFinishedListener
import androidx.ink.authoring.InProgressStrokesView
import androidx.ink.authoring.latency.LatencyData
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import androidx.ink.strokes.Stroke
import androidx.input.motionprediction.MotionEventPredictor
import kotlin.math.hypot

/**
 * El lienzo. Tiene dos capas: los trazos terminados y, encima, el trazo en curso, que
 * androidx.ink dibuja por la vía de menor retraso. Recibe los toques directamente de Android,
 * sin pasar por Compose.
 *
 * El lápiz escribe; dos dedos mueven y amplían la página.
 */
@SuppressLint("ViewConstructor")
class LienzoView(context: Context, private val pagina: Pagina) :
    FrameLayout(context), InProgressStrokesFinishedListener {

    private val trazosTerminados = CapaTerminada(context)
    private val trazoEnCurso = InProgressStrokesView(context)
    private val fondo = FondoLienzo(trazosTerminados::invalidate)
    private val objetos = ImagenesLienzo(pagina, trazosTerminados::invalidate)
    private val predictor = MotionEventPredictor.newInstance(this)

    // De unidades de página a píxeles de la vista, y al revés.
    private val aVista = Matrix()
    private val aPagina = Matrix()
    private val ancho get() = pagina.hoja?.ancho ?: ANCHO_PAGINA
    private val alto get() = pagina.hoja?.alto ?: ALTO_PAGINA
    private var escala = 0f
    private var origenX = 0f
    private var origenY = 0f

    private var puntero = NINGUNO
    private var dispositivo = 0
    private var escribeElLapiz = false
    private var trazo: InProgressStrokeId? = null

    /** Con qué pincel y en qué hoja se hizo cada trazo que aún no ha pasado a la página. */
    private class Origen(val pincel: AjustePincel, val hoja: Hoja<Trazo>?)
    private val origenes = HashMap<InProgressStrokeId, Origen>()
    private var pincel = pagina.estuche.actual
    private var brush = pincel.aBrush()

    private val mesa = object : Mesa {
        override val pagina get() = this@LienzoView.pagina
        override val dp get() = resources.displayMetrics.density / escala
        override fun redibujar() = this@LienzoView.invalidate()
        override fun redibujarTrazos() = trazosTerminados.invalidate()
    }

    /** Las herramientas que no dejan tinta. Una nueva solo necesita su línea aquí. */
    private val utensilios: Map<Herramienta, Utensilio> = mapOf(
        Herramienta.BORRADOR to Borrador(mesa),
        Herramienta.LAZO to Lazo(mesa),
        Herramienta.OBJETOS to Objetos(mesa),
    )

    /** La que está tocando la página ahora: puede no ser la elegida, si se usa el botón del lápiz. */
    private var enUso: Utensilio? = null
    private val utensilioVisible get() = enUso ?: utensilios[pagina.herramienta]
    private val punto = FloatArray(2)

    private var gesto: Gesto? = null

    init {
        addView(trazosTerminados)
        addView(trazoEnCurso)
        setWillNotDraw(false) // para poder dibujar el círculo del borrador
        trazoEnCurso.textureBitmapStore = Texturas // antes de arrancar: después ya no se admite
        trazoEnCurso.addFinishedStrokesListener(this)
        trazoEnCurso.eagerInit() // el primer trazo no paga el costo de arrancar
        medirRetraso()
    }

    /**
     * androidx.ink estima cuándo llega cada punto a la pantalla, pero marca esa API como interna.
     * Se usa solo para el medidor: si desaparece en otra versión, el lienzo sigue funcionando.
     */
    @SuppressLint("RestrictedApi")
    @OptIn(ExperimentalLatencyDataApi::class)
    private fun medirRetraso() {
        trazoEnCurso.setLatencyDataCallback { dato ->
            val visible = dato.estimatedPixelPresentationTime
            if (dato.strokeAction == LatencyData.StrokeAction.ADD && dato.isOsDetectsEventSet && visible != Long.MIN_VALUE) {
                pagina.medidor.retraso((visible - dato.osDetectsEvent) / 1_000_000f)
            }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        pagina.alCambiar = {
            trazosTerminados.invalidate()
            invalidate() // el recuadro de lo elegido sigue a lo que se deshace o se borra
        }
        pagina.alCambiarHerramienta = ::guardarUtensilios
        if (width > 0) alQuedarQuieto()
    }

    override fun onDetachedFromWindow() {
        pagina.alCambiar = null
        pagina.alCambiarHerramienta = null
        fondo.soltar()
        objetos.soltar()
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w == 0 || h == 0) return
        if (w != oldw) return ajustar()
        // Si solo cambia el alto (por ejemplo, aparece un aviso arriba), se conserva la ampliación.
        actualizarMatrices()
        alQuedarQuieto()
    }

    /** Vuelve a dibujar todo con la ampliación actual, para que los bordes queden nítidos. */
    private fun alQuedarQuieto() {
        trazosTerminados.volverAGrabar()
        fondo.encargar(pagina.hoja, escala, origenX, origenY, width, height)
        objetos.encargar(escala, origenX, origenY, width, height)
    }

    /** Muestra la página completa a lo ancho. */
    fun ajustar() {
        escala = width / ancho
        origenX = 0f
        origenY = 0f
        actualizarMatrices()
        alQuedarQuieto()
    }

    private fun actualizarMatrices() {
        origenX = limitar(origenX, ancho * escala, width.toFloat())
        origenY = limitar(origenY, alto * escala, height.toFloat())
        aVista.setScale(escala, escala)
        aVista.postTranslate(origenX, origenY)
        aVista.invert(aPagina)
        trazosTerminados.invalidate()
    }

    /** Si la página cabe, la centra; si no, impide que se aleje del borde. */
    private fun limitar(origen: Float, tamano: Float, espacio: Float) =
        if (tamano <= espacio) (espacio - tamano) / 2 else origen.coerceIn(espacio - tamano, 0f)

    // --- Toques ---

    override fun onInterceptTouchEvent(evento: MotionEvent) = true

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(evento: MotionEvent): Boolean {
        if (esDeOtroDispositivo(evento)) return true
        Escritura.marcar()
        predictor.record(evento)
        when (evento.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> alBajar(evento)
            MotionEvent.ACTION_MOVE -> alMover(evento)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> alLevantar(evento)
            MotionEvent.ACTION_CANCEL -> cancelar(evento)
        }
        return true
    }

    /**
     * La mano y el lápiz pueden llegar como dos secuencias mezcladas, con los mismos números de
     * puntero. Mientras se escribe solo se atiende a quien empezó; el lápiz le gana al dedo.
     */
    private fun esDeOtroDispositivo(evento: MotionEvent): Boolean {
        if (puntero == NINGUNO) return false
        val empieza = evento.actionMasked == MotionEvent.ACTION_DOWN
        if (evento.deviceId == dispositivo) {
            if (empieza) cancelar(null) // se perdió el final del trazo anterior
            return false
        }
        if (!empieza || !evento.isFromSource(InputDevice.SOURCE_STYLUS)) return true
        if (escribeElLapiz) return true
        cancelar(null)
        return false
    }

    private fun alBajar(evento: MotionEvent) {
        val i = evento.actionIndex
        val tipo = evento.getToolType(i)
        val esLapiz = tipo == MotionEvent.TOOL_TYPE_STYLUS || tipo == MotionEvent.TOOL_TYPE_ERASER
        val esDedoQueEscribe = pagina.conDedo && !esLapiz && evento.pointerCount == 1

        if (puntero != NINGUNO) {
            // Con el lápiz apoyado, la mano se ignora. Con el dedo, el segundo dedo es para ampliar.
            if (escribeElLapiz) return
            cancelar(evento)
        }
        if (!esLapiz && !esDedoQueEscribe) {
            gesto = Gesto.de(evento)
            return
        }

        terminarGesto()
        puntero = evento.getPointerId(i)
        dispositivo = evento.deviceId
        escribeElLapiz = esLapiz
        // Recibe cada punto en cuanto llega, sin esperar al siguiente fotograma.
        requestUnbufferedDispatch(evento)
        val quiereBorrar = tipo == MotionEvent.TOOL_TYPE_ERASER ||
            evento.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY != 0
        enUso = utensilios[if (quiereBorrar) Herramienta.BORRADOR else pagina.herramienta]
        val utensilio = enUso
        if (utensilio != null) {
            enPagina(evento.getX(i), evento.getY(i), utensilio::bajar)
        } else {
            pagina.medidor.empezarTrazo(tiempoMs(evento))
            if (pincel != pagina.estuche.actual) {
                pincel = pagina.estuche.actual
                brush = pincel.aBrush()
            }
            trazo = trazoEnCurso.startStroke(evento, puntero, brush, aPagina).also { origenes[it] = Origen(pincel, pagina.hoja) }
        }
    }

    private fun alMover(evento: MotionEvent) {
        val i = evento.findPointerIndex(puntero)
        val actual = trazo
        when {
            i < 0 -> gesto?.let { ampliar(it, evento) }
            actual != null -> {
                for (h in 0 until evento.historySize) pagina.medidor.punto(tiempoMs(evento, h))
                pagina.medidor.punto(tiempoMs(evento))
                val prediccion = predictor.predict()
                val sirve = prediccion != null && prediccion.findPointerIndex(puntero) >= 0
                trazoEnCurso.addToStroke(evento, puntero, actual, if (sirve) prediccion else null)
                prediccion?.recycle()
            }
            else -> enUso?.let { utensilio ->
                for (h in 0 until evento.historySize) {
                    enPagina(evento.getHistoricalX(i, h), evento.getHistoricalY(i, h), utensilio::mover)
                }
                enPagina(evento.getX(i), evento.getY(i), utensilio::mover)
            }
        }
    }

    private inline fun enPagina(x: Float, y: Float, usar: (Float, Float) -> Unit) {
        punto[0] = x
        punto[1] = y
        aPagina.mapPoints(punto)
        usar(punto[0], punto[1])
    }

    private fun alLevantar(evento: MotionEvent) {
        if (evento.getPointerId(evento.actionIndex) != puntero) {
            if (gesto != null) {
                gesto = Gesto.de(evento, sin = evento.actionIndex)
                if (gesto == null) alQuedarQuieto()
            }
            return
        }
        // Android avisa así cuando decide que el contacto era la palma de la mano.
        if (evento.flags and MotionEvent.FLAG_CANCELED != 0) return cancelar(evento)

        trazo?.let { trazoEnCurso.finishStroke(evento, puntero, it) }
        enUso?.levantar()
        soltar()
    }

    private fun cancelar(evento: MotionEvent?) {
        trazo?.let {
            trazoEnCurso.cancelStroke(it, evento)
            origenes.remove(it)
        }
        enUso?.cancelar()
        soltar()
        terminarGesto()
    }

    private fun soltar() {
        puntero = NINGUNO
        trazo = null
        enUso = null
        invalidate()
    }

    private fun terminarGesto() {
        if (gesto == null) return
        gesto = null
        alQuedarQuieto()
    }

    fun pausar() = cancelar(null)

    /** Se cambió de página o de herramienta. */
    private fun guardarUtensilios() {
        pausar()
        utensilios.values.forEach(Utensilio::guardar)
    }

    /** El trazo pasa de una capa a la otra en el mismo fotograma, así no parpadea. */
    override fun onStrokesFinished(strokes: Map<InProgressStrokeId, Stroke>) {
        strokes.entries.groupBy({ origenes.remove(it.key) }, { it.value }).forEach { (origen, tintas) ->
            val hoja = if (origen == null) pagina.hoja else origen.hoja
            pagina.agregar(tintas.map { Trazo(it, origen?.pincel ?: pincel) }, hoja)
        }
        trazoEnCurso.removeFinishedStrokes(strokes.keys)
    }

    private fun tiempoMs(evento: MotionEvent) =
        if (Build.VERSION.SDK_INT >= 34) evento.eventTimeNanos / 1e6 else evento.eventTime.toDouble()

    private fun tiempoMs(evento: MotionEvent, h: Int) =
        if (Build.VERSION.SDK_INT >= 34) evento.getHistoricalEventTimeNanos(h) / 1e6
        else evento.getHistoricalEventTime(h).toDouble()

    override fun onDrawForeground(canvas: Canvas) {
        super.onDrawForeground(canvas)
        val utensilio = utensilioVisible ?: return
        canvas.save()
        canvas.concat(aVista)
        utensilio.dibujar(canvas)
        canvas.restore()
    }

    // --- Mover y ampliar con dos dedos ---

    private class Gesto(val a: Int, val b: Int, val x: Float, val y: Float, val separacion: Float) {
        companion object {
            /** Los dos primeros dedos apoyados, o null si hay menos de dos. */
            fun de(evento: MotionEvent, sin: Int = -1): Gesto? {
                val dedos = (0 until evento.pointerCount).filter {
                    it != sin && evento.getToolType(it) == MotionEvent.TOOL_TYPE_FINGER
                }
                return if (dedos.size < 2) null else entre(evento, dedos[0], dedos[1])
            }

            fun entre(evento: MotionEvent, i: Int, j: Int) = Gesto(
                evento.getPointerId(i),
                evento.getPointerId(j),
                (evento.getX(i) + evento.getX(j)) / 2,
                (evento.getY(i) + evento.getY(j)) / 2,
                hypot(evento.getX(i) - evento.getX(j), evento.getY(i) - evento.getY(j)).coerceAtLeast(1f),
            )
        }
    }

    private fun ampliar(antes: Gesto, evento: MotionEvent) {
        val i = evento.findPointerIndex(antes.a)
        val j = evento.findPointerIndex(antes.b)
        if (i < 0 || j < 0) return
        val ahora = Gesto.entre(evento, i, j)
        val base = width / ancho
        val nueva = (escala * ahora.separacion / antes.separacion).coerceIn(base * 0.5f, base * 8f)
        // El punto de la página que está entre los dedos se queda entre los dedos.
        origenX = ahora.x - (antes.x - origenX) * nueva / escala
        origenY = ahora.y - (antes.y - origenY) * nueva / escala
        escala = nueva
        gesto = ahora
        actualizarMatrices()
    }

    /**
     * Dibuja los trazos terminados en bloques ya grabados. Al escribir solo se vuelve a grabar el
     * último bloque, y al ampliar ninguno: por eso una página llena cuesta casi lo mismo que una vacía.
     */
    private inner class CapaTerminada(context: Context) : View(context) {
        private inner class Bloque(val trazos: List<Trazo>) {
            val nodo = RenderNode("trazos").apply {
                clipToBounds = false
                setPosition(0, 0, this@CapaTerminada.width, this@CapaTerminada.height)
                val lienzo = beginRecording()
                try {
                    dibujar(lienzo, trazos, grabadaEn)
                } finally {
                    endRecording()
                }
            }
        }

        private val pintor = CanvasStrokeRenderer.create(Texturas)
        private val papel = Paint().apply { color = Color.WHITE }
        private val papelHoja = PapelLienzo()
        private val resaltados = ArrayList<Bloque>()
        private val escritos = ArrayList<Bloque>()
        private val grabadaEn = Matrix()
        private val ajuste = Matrix()

        /** Repite la grabación con la ampliación actual, para que los bordes queden nítidos. */
        fun volverAGrabar() {
            resaltados.clear()
            escritos.clear()
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            canvas.drawColor(0xFFD9DCE1.toInt())
            canvas.save()
            canvas.concat(aVista)
            canvas.drawRect(0f, 0f, ancho, alto, papel)
            canvas.clipRect(0f, 0f, ancho, alto)
            pagina.hoja?.let { if (it.fondo == null) papelHoja.dibujar(canvas, it.papel, ancho, alto) }
            fondo.dibujar(canvas)
            objetos.dibujar(canvas, utensilioVisible?.cambiados.orEmpty())
            canvas.restore()

            if (resaltados.isEmpty() && escritos.isEmpty()) grabadaEn.set(aVista)
            // El resaltador va debajo de lo escrito, para que no destiña la tinta.
            val (debajo, encima) = pagina.trazos.partition { it.pincel.tipo == TipoPincel.RESALTADOR }
            dibujarBloques(canvas, resaltados, debajo)
            dibujarBloques(canvas, escritos, encima)
        }

        private fun dibujarBloques(canvas: Canvas, bloques: MutableList<Bloque>, trazos: List<Trazo>) {
            // Se agrupa antes de ocultar lo que tiene una herramienta: así solo cambia el bloque afectado.
            val ocultos = utensilioVisible?.ocultos.orEmpty()
            val grupos = trazos.chunked(TRAZOS_POR_BLOQUE) { grupo -> grupo.filter { it !in ocultos } }
            if (!canvas.isHardwareAccelerated) return grupos.forEach { dibujar(canvas, it, aVista) }

            grupos.forEachIndexed { i, grupo ->
                when {
                    i >= bloques.size -> bloques.add(Bloque(grupo))
                    bloques[i].trazos != grupo -> bloques[i] = Bloque(grupo)
                }
            }
            while (bloques.size > grupos.size) bloques.removeAt(bloques.lastIndex)

            // Lleva lo grabado con la ampliación anterior a la posición actual.
            grabadaEn.invert(ajuste)
            ajuste.postConcat(aVista)
            canvas.save()
            canvas.concat(ajuste)
            for (bloque in bloques) canvas.drawRenderNode(bloque.nodo)
            canvas.restore()
        }

        private fun dibujar(canvas: Canvas, trazos: List<Trazo>, matriz: Matrix) {
            canvas.save()
            canvas.concat(matriz)
            for (trazo in trazos) pintor.draw(canvas, trazo.tinta, matriz)
            canvas.restore()
        }
    }

    private companion object {
        const val NINGUNO = -1
        const val TRAZOS_POR_BLOQUE = 100
    }
}
