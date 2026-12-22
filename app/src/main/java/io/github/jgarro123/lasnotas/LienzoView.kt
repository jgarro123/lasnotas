package io.github.jgarro123.lasnotas

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.RenderNode
import android.os.Build
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.PointerIcon
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.OverScroller
import androidx.ink.authoring.ExperimentalLatencyDataApi
import androidx.ink.authoring.InProgressStrokeId
import androidx.ink.authoring.InProgressStrokesFinishedListener
import androidx.ink.authoring.InProgressStrokesView
import androidx.ink.authoring.latency.LatencyData
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import androidx.ink.strokes.Stroke
import androidx.input.motionprediction.MotionEventPredictor
import io.github.jgarro123.lasnotas.almacen.Papel
import kotlin.math.abs

/**
 * El lienzo. Tiene dos capas: los trazos terminados y, encima, el trazo en curso, que
 * androidx.ink dibuja por la vía de menor retraso. Recibe los toques directamente de Android,
 * sin pasar por Compose.
 *
 * El lápiz escribe; los dedos mueven y amplían la página. Qué hace cada toque lo decide [Gestos].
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

    /** Ampliación respecto a la página completa a lo ancho. */
    private var aumento = 1f

    // Lo que tapan las barras por arriba y por abajo, en píxeles: la hoja se puede apartar esa medida.
    private var margenArriba = 0f
    private var margenAbajo = 0f

    /** Nadie ha movido la hoja desde que se encuadró. */
    private var recienEncuadrada = true

    private var puntero = NINGUNO
    private var dispositivo = 0
    private var escribeElLapiz = false
    private var trazo: InProgressStrokeId? = null

    /** Con qué pincel y en qué hoja se hizo cada trazo que aún no ha pasado a la página. */
    private class Origen(val pincel: AjustePincel, val hoja: Hoja<Trazo>?)
    private val origenes = HashMap<InProgressStrokeId, Origen>()
    private var pincel = pagina.estuche.actual
    private val colorHoja get() = pagina.hoja?.colorHoja ?: Papel.BLANCO

    /** [pincel] con el color que se ve en la hoja, y listo para escribir. */
    private var pincelVisible = pincel
    private var brush = pincel.aBrush()

    private val mesa = object : Mesa {
        override val pagina get() = this@LienzoView.pagina
        override val dp get() = resources.displayMetrics.density / escala
        override val visible get() = Limites(
            (-origenX / escala).coerceAtLeast(0f),
            (-origenY / escala).coerceAtLeast(0f),
            ((width - origenX) / escala).coerceAtMost(ancho),
            ((height - origenY) / escala).coerceAtMost(alto),
        )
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

    /** Si hay página siguiente (1) o anterior (-1), y cómo ir. Lo pone la pantalla. */
    var hayPagina: (paso: Int) -> Boolean = { false }
    var irAPagina: (paso: Int) -> Unit = {}

    /** Empieza o termina un toque que no es de la mano apoyada. Al empezar no se puede hacer nada que tarde. */
    var alTocar: () -> Unit = {}
    var alSoltar: () -> Unit = {}

    /**
     * Dónde está en la pantalla lo elegido con el lazo o con las imágenes, o null. Solo avisa con esas
     * herramientas: al escribir no se llama nunca.
     */
    var alMoverMarco: (RectF?) -> Unit = {}
    private val esquinas = FloatArray(8)
    private val mesaColor = colorMesa(
        resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES,
    )

    private val densidad = resources.displayMetrics.density
    private val gestos = Gestos(densidad, Movimiento())
    private val cursor = CursorLapiz(context)
    private val avisoPagina = AvisoPagina(densidad)

    init {
        addView(trazosTerminados)
        addView(trazoEnCurso)
        addView(cursor)
        setWillNotDraw(false) // para poder dibujar el círculo del borrador
        trazoEnCurso.textureBitmapStore = Texturas // antes de arrancar: después ya no se admite
        trazoEnCurso.addFinishedStrokesListener(this)
        trazoEnCurso.eagerInit() // el primer trazo no paga el costo de arrancar
        medirRetraso()
    }

    /**
     * androidx.ink anota cuándo entrega a la pantalla el dibujo de cada punto, pero marca esa API como interna.
     * Se usa solo para el medidor: si desaparece en otra versión, el lienzo sigue funcionando. Falta lo que
     * tarda después la pantalla: ink tiene un campo para eso (estimatedPixelPresentationTime), pero la 1.0.0
     * nunca lo rellena.
     */
    @SuppressLint("RestrictedApi")
    @OptIn(ExperimentalLatencyDataApi::class)
    private fun medirRetraso() {
        trazoEnCurso.setLatencyDataCallback { dato ->
            val dibujo = dato.canvasFrontBufferStrokesRenderHelperData
            if (dato.isOsDetectsEventSet && dibujo.isFinishesDrawCallsSet) {
                val ms = (dibujo.finishesDrawCalls - dato.osDetectsEvent) / 1_000_000f
                when (dato.strokeAction) {
                    LatencyData.StrokeAction.START -> pagina.medidor.arranque(ms)
                    LatencyData.StrokeAction.ADD -> pagina.medidor.retraso(ms)
                }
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
        detener()
        removeCallbacks(nitidez)
        fondo.soltar()
        objetos.soltar()
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w == 0 || h == 0) return
        if (w != oldw) return encuadrar()
        // Si solo cambia el alto (por ejemplo, aparece un aviso arriba), se conserva la ampliación.
        actualizarMatrices()
        alQuedarQuieto()
    }

    /** Vuelve a dibujar todo con la ampliación actual, para que los bordes queden nítidos. */
    private fun alQuedarQuieto(soloSeMovio: Boolean = false) {
        removeCallbacks(nitidez)
        porAclarar = false
        if (!soloSeMovio || trazosTerminados.cambioEscala()) trazosTerminados.volverAGrabar()
        fondo.encargar(pagina.hoja, escala, origenX, origenY, width, height)
        objetos.encargar(escala, origenX, origenY, width, height)
    }

    /** La hoja se movió y falta volver a dibujarla nítida. */
    private var porAclarar = false
    private val nitidez = Runnable {
        // Si el lápiz volvió a escribir se deja para después: redibujar una página llena lo haría esperar.
        if (porAclarar && puntero == NINGUNO) alQuedarQuieto(soloSeMovio = true)
    }

    private fun aclararLuego(espera: Long) {
        removeCallbacks(nitidez)
        postDelayed(nitidez, espera)
    }

    /** Muestra la página completa a lo ancho. */
    fun ajustar() {
        aumento = 1f
        colocarArriba()
    }

    /** Al abrir una hoja o cambiar el ancho. Con el zoom bloqueado se conserva la ampliación. */
    fun encuadrar() {
        if (!pagina.ajustes.zoomFijo) aumento = 1f
        colocarArriba()
    }

    private fun colocarArriba() {
        detener()
        escala = width / ancho * aumento
        origenX = 0f
        origenY = margenArriba
        recienEncuadrada = true
        actualizarMatrices()
        alQuedarQuieto()
    }

    /** Las barras tapan otra parte del lienzo. Nunca mueve la hoja mientras se escribe. */
    fun margenes(arriba: Int, abajo: Int) {
        if (arriba.toFloat() == margenArriba && abajo.toFloat() == margenAbajo) return
        margenArriba = arriba.toFloat()
        margenAbajo = abajo.toFloat()
        if (puntero != NINGUNO || width == 0) return
        val x = origenX
        val y = origenY
        // Al elegir algo con el lazo, o una imagen, aparecen sus opciones: la hoja no debe saltar por eso.
        if (recienEncuadrada && pagina.herramienta != Herramienta.LAZO && pagina.herramienta != Herramienta.OBJETOS) origenY = margenArriba
        actualizarMatrices()
        if (origenX != x || origenY != y) {
            porAclarar = true
            aclararLuego(ESPERA_QUIETA)
        }
    }

    private fun actualizarMatrices() {
        origenX = limitarX(origenX)
        origenY = limitarY(origenY)
        aVista.setScale(escala, escala)
        aVista.postTranslate(origenX, origenY)
        aVista.invert(aPagina)
        trazosTerminados.invalidate()
        invalidate() // lo que dibuja la herramienta se mueve con la hoja
    }

    private fun limitarX(origen: Float) = limitarOrigen(origen, ancho * escala, width.toFloat())
    private fun limitarY(origen: Float) = limitarOrigen(origen, alto * escala, height.toFloat(), margenArriba, margenAbajo)

    // --- Toques ---

    override fun onInterceptTouchEvent(evento: MotionEvent) = true

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(evento: MotionEvent): Boolean {
        if (esDeOtroDispositivo(evento)) return true
        Escritura.marcar()
        predictor.record(evento)
        when (evento.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                if (evento.actionMasked == MotionEvent.ACTION_DOWN && !esLaMano(evento)) alTocar()
                alBajar(evento)
            }
            MotionEvent.ACTION_MOVE -> alMover(evento)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> alLevantar(evento)
            MotionEvent.ACTION_CANCEL -> cancelar(evento)
        }
        if (evento.actionMasked == MotionEvent.ACTION_UP || evento.actionMasked == MotionEvent.ACTION_CANCEL) alSoltar()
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
        // Con el lápiz apoyado, la mano se ignora. Con el dedo, el segundo dedo es para ampliar.
        if (puntero != NINGUNO) {
            if (escribeElLapiz) return
            cancelarTrazo(evento)
        }
        detener()
        if (esLapiz) {
            gestos.lapiz(evento.eventTime)
            cursor.ocultar()
        } else if (!escribeElDedo(evento, i)) {
            return
        }

        puntero = evento.getPointerId(i)
        dispositivo = evento.deviceId
        escribeElLapiz = esLapiz
        // Recibe cada punto en cuanto llega, sin esperar al siguiente fotograma.
        requestUnbufferedDispatch(evento)
        enUso = utensilios[herramientaPara(evento, i)]
        val utensilio = enUso
        if (utensilio != null) {
            enPagina(evento.getX(i), evento.getY(i), utensilio::bajar)
        } else {
            pagina.medidor.empezarTrazo(tiempoMs(evento))
            pincel = pincelPara(evento)
            val visible = pincel.sobre(colorHoja)
            if (pincelVisible != visible) {
                pincelVisible = visible
                brush = visible.aBrush()
            }
            pagina.pincelesUsados.usar(pincel)
            trazo = trazoEnCurso.startStroke(evento, puntero, brush, aPagina).also { origenes[it] = Origen(pincel, pagina.hoja) }
        }
    }

    /** Un contacto que no es el lápiz: lo anota para los gestos y dice si además debe escribir. */
    private fun escribeElDedo(evento: MotionEvent, i: Int): Boolean {
        val t = evento.eventTime
        val palma = esPalma(evento, i)
        if (evento.actionMasked == MotionEvent.ACTION_DOWN) gestos.abandonar(t) // por si se perdió el final del anterior
        if (evento.getToolType(i) == MotionEvent.TOOL_TYPE_FINGER) {
            gestos.unDedoMueve = !pagina.conDedo
            anotarDedos(evento)
            gestos.bajar(evento.getPointerId(i), evento.getX(i), evento.getY(i), t, palma)
        }
        return pagina.conDedo && evento.pointerCount == 1 && !palma && !gestos.lapizCerca(t)
    }

    /** La punta de borrador siempre borra; el botón hace lo que eligió el usuario. */
    private fun herramientaPara(evento: MotionEvent, i: Int) = when {
        evento.getToolType(i) == MotionEvent.TOOL_TYPE_ERASER -> Herramienta.BORRADOR
        botonPulsado(evento) -> pagina.ajustes.boton.herramienta
        else -> pagina.herramienta
    }

    /** Con el botón se escribe con el pincel de antes o, desde otra herramienta, con el elegido. */
    private fun pincelPara(evento: MotionEvent): AjustePincel {
        val actual = pagina.estuche.actual
        return if (botonPulsado(evento) && pagina.herramienta == Herramienta.LAPIZ) pagina.pincelesUsados.antesDe(actual) else actual
    }

    private fun botonPulsado(evento: MotionEvent) = evento.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY != 0

    @SuppressLint("WrongConstant") // el tipo de la palma existe, pero no es público
    internal fun esPalma(evento: MotionEvent, i: Int) =
        evento.getToolType(i) == TIPO_PALMA || evento.getTouchMajor(i) > PALMA * densidad

    /** El toque es de la mano que se apoya, no de quien quiere tocar algo. */
    internal fun esLaMano(evento: MotionEvent): Boolean {
        if (evento.flags and MotionEvent.FLAG_CANCELED != 0) return true
        return (0 until evento.pointerCount).any { i ->
            esPalma(evento, i) || evento.getToolType(i) == MotionEvent.TOOL_TYPE_FINGER && lapizCerca(evento.eventTime)
        }
    }

    /** El lápiz escribe o acaba de estar encima: lo que toque ahora la pantalla es la mano. */
    internal fun lapizCerca(t: Long) = puntero != NINGUNO && escribeElLapiz || gestos.lapizCerca(t)

    private fun anotarDedos(evento: MotionEvent) {
        for (i in 0 until evento.pointerCount) {
            if (evento.getToolType(i) == MotionEvent.TOOL_TYPE_FINGER) gestos.poner(evento.getPointerId(i), evento.getX(i), evento.getY(i))
        }
    }

    private fun moverDedos(evento: MotionEvent) {
        for (i in 0 until evento.pointerCount) {
            // La mano toca primero con poco y va creciendo al apoyarse.
            if (esPalma(evento, i)) gestos.levantar(evento.getPointerId(i), evento.eventTime, cancelado = true)
        }
        anotarDedos(evento)
        gestos.mover(evento.eventTime)
    }

    private fun alMover(evento: MotionEvent) {
        val i = evento.findPointerIndex(puntero)
        val actual = trazo
        when {
            puntero == NINGUNO -> moverDedos(evento)
            i < 0 -> Unit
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
        // Android avisa así cuando decide que el contacto era la palma de la mano.
        val eraPalma = evento.flags and MotionEvent.FLAG_CANCELED != 0
        val i = evento.actionIndex
        if (evento.getPointerId(i) != puntero) {
            if (evento.getToolType(i) == MotionEvent.TOOL_TYPE_FINGER) gestos.levantar(evento.getPointerId(i), evento.eventTime, eraPalma)
            return
        }
        if (eraPalma) return cancelar(evento)

        trazo?.let { trazoEnCurso.finishStroke(evento, puntero, it) }
        enUso?.levantar()
        if (escribeElLapiz) gestos.lapiz(evento.eventTime) else gestos.abandonar(evento.eventTime)
        soltar()
    }

    private fun cancelar(evento: MotionEvent?) {
        cancelarTrazo(evento)
        gestos.abandonar(evento?.eventTime ?: SystemClock.uptimeMillis())
        detener()
    }

    private fun cancelarTrazo(evento: MotionEvent?) {
        trazo?.let {
            trazoEnCurso.cancelStroke(it, evento)
            origenes.remove(it)
        }
        enUso?.cancelar()
        soltar()
    }

    private fun soltar() {
        val habiaUtensilio = enUso != null
        puntero = NINGUNO
        trazo = null
        enUso = null
        if (porAclarar) aclararLuego(ESPERA_LAPIZ)
        if (habiaUtensilio) invalidate() // deja de verse; con el lápiz no hay nada que quitar
    }

    fun pausar() = cancelar(null)

    /** Se cambió de página o de herramienta. */
    private fun guardarUtensilios() {
        pausar()
        utensilios.values.forEach { it.guardar() }
    }

    /** El trazo pasa de una capa a la otra en el mismo fotograma, así no parpadea. */
    override fun onStrokesFinished(strokes: Map<InProgressStrokeId, Stroke>) {
        val desde = System.nanoTime()
        strokes.entries.groupBy({ origenes.remove(it.key) }, { it.value }).forEach { (origen, tintas) ->
            val hoja = if (origen == null) pagina.hoja else origen.hoja
            val nuevos = tintas.map { Trazo(it, origen?.pincel ?: pincel) }
            pagina.agregar(nuevos, hoja)
            pagina.enderezar(nuevos, hoja, mesa.dp)
        }
        trazoEnCurso.removeFinishedStrokes(strokes.keys)
        pagina.medidor.cierre((System.nanoTime() - desde) / 1_000_000f)
    }

    private fun tiempoMs(evento: MotionEvent) =
        if (Build.VERSION.SDK_INT >= 34) evento.eventTimeNanos / 1e6 else evento.eventTime.toDouble()

    private fun tiempoMs(evento: MotionEvent, h: Int) =
        if (Build.VERSION.SDK_INT >= 34) evento.getHistoricalEventTimeNanos(h) / 1e6
        else evento.getHistoricalEventTime(h).toDouble()

    override fun onDrawForeground(canvas: Canvas) {
        super.onDrawForeground(canvas)
        avisoPagina.dibujar(canvas, width, height)
        val utensilio = utensilioVisible ?: return
        canvas.save()
        canvas.concat(aVista)
        utensilio.dibujar(canvas)
        canvas.restore()
        alMoverMarco(utensilio.marco?.let(::enVista))
    }

    private fun enVista(marco: Recuadro): RectF {
        marco.esquinas().forEachIndexed { i, p ->
            esquinas[2 * i] = p.x
            esquinas[2 * i + 1] = p.y
        }
        aVista.mapPoints(esquinas)
        val xs = esquinas.filterIndexed { i, _ -> i % 2 == 0 }
        val ys = esquinas.filterIndexed { i, _ -> i % 2 == 1 }
        return RectF(xs.min(), ys.min(), xs.max(), ys.max())
    }

    // --- El lápiz se acerca sin tocar ---

    override fun onInterceptHoverEvent(evento: MotionEvent) = true

    /** Solo ocurre entre trazos: Android avisa de que el lápiz deja de flotar antes de que toque. */
    override fun onHoverEvent(evento: MotionEvent): Boolean {
        val tipo = evento.getToolType(0)
        if (tipo != MotionEvent.TOOL_TYPE_STYLUS && tipo != MotionEvent.TOOL_TYPE_ERASER) return super.onHoverEvent(evento)
        if (puntero != NINGUNO || pagina.hoja == null) return true
        gestos.lapiz(evento.eventTime)
        if (evento.actionMasked == MotionEvent.ACTION_HOVER_EXIT) {
            cursor.ocultar()
            return true
        }
        val utensilio = utensilios[herramientaPara(evento, 0)]
        if (utensilio != null) {
            cursor.mostrar(evento.x, evento.y, utensilio.alcance * escala, Color.TRANSPARENT)
        } else {
            val pincel = pincelPara(evento).sobre(colorHoja)
            cursor.mostrar(evento.x, evento.y, pincel.grosor * escala / 2, pincel.colorVisible)
        }
        return true
    }

    /** Ya se dibuja nuestro cursor: sobra el de Android. */
    override fun onResolvePointerIcon(evento: MotionEvent, i: Int): PointerIcon? {
        val esLapiz = evento.isFromSource(InputDevice.SOURCE_STYLUS)
        return if (esLapiz) PointerIcon.getSystemIcon(context, PointerIcon.TYPE_NULL) else super.onResolvePointerIcon(evento, i)
    }

    // --- Mover, ampliar y pasar de página ---

    private val deslizador = OverScroller(context)
    private val deslizar = object : Runnable {
        override fun run() {
            if (!deslizador.computeScrollOffset()) return aclararLuego(ESPERA_QUIETA)
            origenX = deslizador.currX.toFloat()
            origenY = deslizador.currY.toFloat()
            actualizarMatrices()
            postOnAnimation(this)
        }
    }
    private val velocidadMinima = ViewConfiguration.get(context).scaledMinimumFlingVelocity
    private val velocidadMaxima = ViewConfiguration.get(context).scaledMaximumFlingVelocity.toFloat()

    /** Frena el deslizamiento. */
    private fun detener() {
        if (deslizador.isFinished) return
        deslizador.forceFinished(true)
        removeCallbacks(deslizar)
        aclararLuego(ESPERA_LAPIZ)
    }

    private inner class Movimiento : RespuestaGestos {
        private var escalaPrevia = 0f
        private var xPrevia = 0f
        private var yPrevia = 0f

        override fun empezar() {
            escalaPrevia = escala
            xPrevia = origenX
            yPrevia = origenY
            removeCallbacks(nitidez)
        }

        override fun mover(xAntes: Float, yAntes: Float, x: Float, y: Float, factor: Float) {
            val base = width / ancho
            val nueva = if (pagina.ajustes.zoomFijo) escala else (escala * factor).coerceIn(base * 0.5f, base * 8f)
            // El punto de la página que está entre los dedos se queda entre los dedos.
            colocar(nueva, x - (xAntes - origenX) * nueva / escala, y - (yAntes - origenY) * nueva / escala)
        }

        override fun volver() = colocar(escalaPrevia, xPrevia, yPrevia)

        private fun colocar(nueva: Float, x: Float, y: Float) {
            escala = nueva
            aumento = nueva * ancho / width
            origenX = x
            origenY = y
            porAclarar = true
            recienEncuadrada = false
            actualizarMatrices()
        }

        override fun soltar(vx: Float, vy: Float) {
            val minX = limitarX(-LEJOS).toInt()
            val maxX = limitarX(LEJOS).toInt()
            val minY = limitarY(-LEJOS).toInt()
            val maxY = limitarY(LEJOS).toInt()
            // Si la página cabe entera en una dirección, no hay nada que deslizar en ella.
            val sx = if (maxX > minX) vx.coerceIn(-velocidadMaxima, velocidadMaxima) else 0f
            val sy = if (maxY > minY) vy.coerceIn(-velocidadMaxima, velocidadMaxima) else 0f
            if (maxOf(abs(sx), abs(sy)) > velocidadMinima) {
                removeCallbacks(nitidez)
                deslizador.fling(origenX.toInt(), origenY.toInt(), sx.toInt(), sy.toInt(), minX, maxX, minY, maxY)
                postOnAnimation(deslizar)
            } else if (porAclarar) {
                aclararLuego(ESPERA_QUIETA)
            }
        }

        override fun toque(dedos: Int) {
            if (dedos == 2 && pagina.puedeDeshacer) pagina.deshacer()
            if (dedos == 3 && pagina.puedeRehacer) pagina.rehacer()
        }

        override fun puedePasar(paso: Int): Boolean {
            val enElBorde = if (paso > 0) origenX <= limitarX(-LEJOS) + 1 else origenX >= limitarX(LEJOS) - 1
            return pagina.ajustes.pasarDeslizando && enElBorde && hayPagina(paso)
        }

        override fun pasando(avance: Float) {
            avisoPagina.avance = avance
            invalidate()
        }

        override fun pasar(paso: Int) = irAPagina(paso)
    }

    /**
     * Dibuja los trazos terminados en bloques ya grabados. Al escribir solo se mira lo nuevo ([Reparto]) y se
     * vuelve a grabar el último bloque; al ampliar, ninguno. La tarjeta gráfica sí los dibuja todos cada vez
     * que esta capa se repinta: por eso nada debe repintarla mientras se escribe.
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
        private val reparto = Reparto<Trazo>(TRAZOS_POR_BLOQUE) { it.pincel.tipo == TipoPincel.RESALTADOR }
        private val grabadaEn = Matrix()
        private var grabadaSobre = Papel.BLANCO
        private val ajuste = Matrix()

        /** Si lo grabado se hizo con otra ampliación. Si la hoja solo se movió, sigue nítido. */
        fun cambioEscala() = abs(grabadaEn.mapRadius(1f) / escala - 1f) > 0.001f

        /** Repite la grabación con la ampliación actual, para que los bordes queden nítidos. */
        fun volverAGrabar() {
            resaltados.clear()
            escritos.clear()
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            canvas.drawColor(mesaColor)
            canvas.save()
            canvas.concat(aVista)
            canvas.drawRect(0f, 0f, ancho, alto, papel)
            canvas.clipRect(0f, 0f, ancho, alto)
            pagina.hoja?.let { if (it.fondo == null) papelHoja.dibujar(canvas, it.papel, ancho, alto) }
            fondo.dibujar(canvas)
            objetos.dibujar(canvas, utensilioVisible?.cambiados.orEmpty())
            canvas.restore()

            if (grabadaSobre != colorHoja) { // la tinta puede verse de otro color
                grabadaSobre = colorHoja
                resaltados.clear()
                escritos.clear()
            }
            if (resaltados.isEmpty() && escritos.isEmpty()) grabadaEn.set(aVista)
            // El resaltador va debajo de lo escrito, para que no destiña la tinta.
            reparto.actualizar(pagina.trazos, pagina.hoja?.reordenes ?: 0)
            dibujarBloques(canvas, resaltados, reparto.debajo)
            dibujarBloques(canvas, escritos, reparto.encima)
        }

        private fun dibujarBloques(canvas: Canvas, bloques: MutableList<Bloque>, repartidos: List<List<Trazo>>) {
            // Se agrupa antes de ocultar lo que tiene una herramienta: así solo cambia el bloque afectado.
            val ocultos = utensilioVisible?.ocultos.orEmpty()
            val sustitutos = utensilioVisible?.sustitutos.orEmpty()
            val grupos = if (ocultos.isEmpty() && sustitutos.isEmpty()) repartidos else repartidos.map { grupo ->
                if (sustitutos.isEmpty()) grupo.filter { it !in ocultos }
                else grupo.flatMap { sustitutos[it] ?: if (it in ocultos) emptyList() else listOf(it) }
            }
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
            for (trazo in trazos) pintor.draw(canvas, trazo.tintaSobre(colorHoja), matriz)
            canvas.restore()
        }
    }

    private companion object {
        const val NINGUNO = -1
        const val TRAZOS_POR_BLOQUE = 100
        const val LEJOS = 1e9f

        /** `MotionEvent.TOOL_TYPE_PALM`: algunas tabletas lo envían, pero Android no lo publica. */
        const val TIPO_PALMA = 5

        /** A partir de este ancho, en dp (unos 2 cm), el contacto no es un dedo. */
        const val PALMA = 130

        // Milisegundos antes de volver a dibujar nítido: tras un gesto, y tras usar el lápiz.
        const val ESPERA_QUIETA = 80L
        const val ESPERA_LAPIZ = 600L
    }
}
