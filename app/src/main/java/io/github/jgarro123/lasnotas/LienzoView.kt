package io.github.jgarro123.lasnotas

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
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
 * El lienzo, con las hojas del cuaderno una debajo de otra. Lo ya escrito está en una [CapaHoja] por hoja y,
 * encima de todas, el trazo en curso, que androidx.ink dibuja por la vía de menor retraso. Recibe los toques directamente de Android,
 * sin pasar por Compose.
 *
 * Todo lo que aquí se llama «página» sin más es la hoja activa: la última que tocó el lápiz o, si ya no se
 * ve, la que ocupa la pantalla. La posición de las demás se calcula desde ella.
 *
 * El lápiz escribe; los dedos mueven y amplían. Qué hace cada toque lo decide [Gestos].
 */
@SuppressLint("ViewConstructor")
class LienzoView(context: Context, private val pagina: Pagina) :
    FrameLayout(context), InProgressStrokesFinishedListener {

    private val trazoEnCurso = InProgressStrokesView(context)
    private val pintor = CanvasStrokeRenderer.create(Texturas)
    private val capas = ArrayList<CapaHoja>()

    /** Las que se quieren tener listas, de la más cercana a la más lejana. */
    private var deseadas: List<String> = emptyList()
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

    private val filtro = FiltroLapiz()

    /** La señal del lápiz que se creyó en este toque. */
    private var creida = Senal.NADA
    private var toque: RegistroLapiz.Toque? = null

    /** Dice ser la punta de borrador, pero escribe: a la tinta hay que presentarla como un lápiz. */
    private var puntaEscribe = false

    /** Se borra solo porque el botón está pulsado: al soltarlo hay que parar. */
    private var borraElBoton = false
    private var botonSueltoDesde = 0L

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
            (-origenX / escala).coerceIn(0f, ancho),
            (-origenY / escala).coerceIn(0f, alto),
            ((width - origenX) / escala).coerceIn(0f, ancho),
            ((height - origenY) / escala).coerceIn(0f, alto),
        )
        override fun redibujar() = this@LienzoView.invalidate()
        override fun redibujarTrazos() {
            capaDe(this@LienzoView.pagina.hoja)?.invalidate()
        }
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

    /** Qué hojas hay que tener listas: las que se ven y sus vecinas, de la más cercana a la más lejana. */
    var alVer: (ids: List<String>) -> Unit = {}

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

    private val papelVacio = Paint()
    private val letraVacia = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.GRAY
        textSize = 16 * densidad
        textAlign = Paint.Align.CENTER
    }

    init {
        addView(trazoEnCurso)
        addView(cursor)
        repeat(CAPAS) { nuevaCapa() } // casi siempre bastan: añadirlas luego obliga a recolocar la pantalla
        setWillNotDraw(false) // la mesa, y lo que muestran las herramientas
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
        pagina.alCambiar = { hoja ->
            if (hoja == null) capas.forEach { it.invalidate() } else capaDe(hoja)?.invalidate()
            invalidate() // el recuadro de lo elegido sigue a lo que se deshace o se borra
        }
        pagina.alCambiarHerramienta = ::guardarUtensilios
        pagina.alDejarHoja = { utensilioVisible?.guardar() } // al escribir no hay ninguna
        pagina.alActivar = ::cambiarActiva
        pagina.alCambiarTira = ::revisarCapas
        indice = pagina.tira.indiceDe(pagina.hoja?.paginaId)
        if (width > 0) {
            actualizarMatrices()
            alQuedarQuieto()
        }
    }

    override fun onDetachedFromWindow() {
        pagina.alCambiar = null
        pagina.alCambiarHerramienta = null
        pagina.alDejarHoja = null
        pagina.alActivar = null
        pagina.alCambiarTira = null
        pagina.levantado()
        detener()
        removeCallbacks(nitidez)
        capas.forEach { it.vaciar() }
        deseadas = emptyList()
        FondoLienzo.cerrar()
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
        capas.forEach { it.aclarar(todo = !soloSeMovio, width, height) }
        if (pagina.hoja != null) pagina.zonaVisible = mesa.visible
        elegirActiva()
        congelar()
    }

    // --- Las hojas, una debajo de otra ---

    /** El puesto de la activa en la tira. */
    private var indice = -1

    /** Cuánto mide de ancho cualquier hoja, en píxeles. */
    private val anchoHoja get() = width.toDouble() * aumento

    /** Dónde empieza la hoja [i], en píxeles de la vista. */
    private fun origenDe(i: Int): Double =
        if (i == indice) origenY.toDouble() else origenY + (pagina.tira.arriba(i) - pagina.tira.arriba(indice)) * anchoHoja

    /** De píxeles de la vista a la altura en la tira. */
    private fun enTira(y: Float): Double = (y - origenY) / anchoHoja + pagina.tira.arriba(indice)

    private fun capaDe(hoja: Hoja<Trazo>?) = if (hoja == null) null else capas.find { it.hoja === hoja }

    /** La activa es otra: nada se mueve en la pantalla, solo se cuenta desde ella. */
    private fun cambiarActiva() {
        val nuevo = pagina.tira.indiceDe(pagina.hoja?.paginaId)
        if (nuevo < 0 || indice < 0) return
        val y = origenDe(nuevo)
        indice = nuevo
        escala = (anchoHoja / ancho).toFloat()
        origenY = y.toFloat()
        ponerMatrices()
        if (escala > 0f) pagina.zonaVisible = mesa.visible
        // Sin redibujar: ocurre al apoyar el lápiz, y en la pantalla no cambia nada.
    }

    /** Pasa a la hoja que se está mirando si la activa ya casi no se ve o, con algo elegido en ella, si no se ve nada. */
    private fun elegirActiva() {
        if (indice < 0 || width == 0 || height == 0 || puntero != NINGUNO || pagina.tecleando) return
        fun seVe(i: Int): Double {
            val arriba = origenDe(i)
            val abajo = arriba + (pagina.tira.abajo(i) - pagina.tira.arriba(i)) * anchoHoja
            return minOf(abajo, height.toDouble()) - maxOf(arriba, margenArriba.toDouble())
        }
        if ((pagina.seleccion.recuadro != null || pagina.objetoElegido != null) && seVe(indice) > 0) return
        val altoActiva = (pagina.tira.abajo(indice) - pagina.tira.arriba(indice)) * anchoHoja
        if (seVe(indice) >= minOf(altoActiva, height.toDouble()) / 4) return
        val mejor = pagina.tira.entre(enTira(0f), enTira(height.toFloat())).maxByOrNull(::seVe) ?: return
        pagina.cargadas[pagina.tira.hojas[mejor].id]?.let(pagina::activar)
    }

    /** Las hojas donde no se escribe se muestran como una foto. Con el lápiz apoyado no se cambia nada. */
    private fun congelar() {
        if (puntero != NINGUNO || porAclarar) return
        capas.forEach { if (it.hoja != null) it.congelar(it.hoja !== pagina.hoja && it.visibility == VISIBLE) }
    }

    /** Qué hojas hacen falta para lo que se ve. Se llama en cada movimiento: solo avisa si cambian. */
    private fun mirarHojas() {
        val tira = pagina.tira
        if (indice < 0 || width == 0 || height == 0) return
        val visibles = tira.entre(enTira(0f), enTira(height.toFloat()))
        val centro = tira.en(enTira(height / 2f))
        val cerca = (maxOf(0, visibles.first - 1)..minOf(tira.hojas.lastIndex, visibles.last + 1)).sortedBy { abs(it - centro) }
        val ids = cerca.map { tira.hojas[it].id }
        // La activa, y las que esperan un trazo que aún no ha pasado a ellas, no se sueltan.
        val nuevas = (ids + listOfNotNull(pagina.hoja?.paginaId) + origenes.values.mapNotNull { it.hoja?.paginaId }).distinct()
        if (nuevas == deseadas) return
        deseadas = nuevas
        repartirCapas()
        alVer(nuevas)
    }

    /** Llegó una hoja, o el cuaderno tiene otras. Nunca ocurre con el lápiz apoyado. */
    private fun revisarCapas() {
        indice = pagina.tira.indiceDe(pagina.hoja?.paginaId)
        if (indice < 0 || escala <= 0f) return
        mirarHojas()
        repartirCapas()
        colocarCapas()
        invalidate()
        if (!porAclarar) {
            porAclarar = true
            aclararLuego(ESPERA_QUIETA)
        }
    }

    private fun repartirCapas() {
        val hojas = deseadas.mapNotNull { pagina.cargadas[it] }
        capas.forEach { if (it.hoja != null && it.hoja !in hojas) it.vaciar() }
        for (hoja in hojas) {
            if (capaDe(hoja) != null) continue
            val capa = capas.find { it.hoja == null } ?: nuevaCapa()
            capa.poner(hoja)
            colocar(capa)
            capa.aclarar(todo = false, width, height) // que el fondo y las imágenes vayan llegando
        }
    }

    private fun nuevaCapa() = CapaHoja(context, pagina, pintor) { if (it === pagina.hoja) utensilioVisible else null }.also {
        capas += it
        addView(it, 0) // debajo de la tinta en curso
    }

    private fun colocarCapas() = capas.forEach(::colocar)

    private fun colocar(capa: CapaHoja) {
        val hoja = capa.hoja ?: return
        val i = pagina.tira.indiceDe(hoja.paginaId)
        if (i >= 0) capa.colocar((anchoHoja / hoja.ancho).toFloat(), origenX, origenDe(i).toFloat(), height)
    }

    /** La mesa y, donde una hoja aún no está lista, su papel en blanco. */
    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(mesaColor)
        val tira = pagina.tira
        if (indice < 0 || pagina.hoja == null) return
        for (i in tira.entre(enTira(0f), enTira(height.toFloat()))) {
            val ficha = tira.hojas[i]
            if (ficha.id in pagina.cargadas) continue
            val arriba = origenDe(i).toFloat()
            val abajo = arriba + ((tira.abajo(i) - tira.arriba(i)) * anchoHoja).toFloat()
            papelVacio.color = ficha.colorHoja
            canvas.drawRect(origenX, arriba, origenX + anchoHoja.toFloat(), abajo, papelVacio)
            val texto = if (ficha.id in pagina.ilegibles) "Esta hoja no se pudo abrir. Lo escrito sigue guardado." else "Abriendo…"
            canvas.drawText(texto, width / 2f, (maxOf(arriba, 0f) + minOf(abajo, height.toFloat())) / 2, letraVacia)
        }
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
        indice = pagina.tira.indiceDe(pagina.hoja?.paginaId)
        deseadas = emptyList() // puede ser el mismo cuaderno recién abierto: hay que volver a pedirlas
        if (indice < 0) {
            capas.forEach { it.vaciar() }
            FondoLienzo.cerrar()
            return invalidate()
        }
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
        if (indice < 0) return
        origenX = limitarX(origenX)
        origenY = limitarY(origenY)
        ponerMatrices()
        mirarHojas()
        colocarCapas()
        invalidate() // la mesa y lo que dibuja la herramienta se mueven con la hoja
    }

    private fun ponerMatrices() {
        aVista.setScale(escala, escala)
        aVista.postTranslate(origenX, origenY)
        aVista.invert(aPagina)
    }

    private fun limitarX(origen: Float) = limitarTira(origen, 0.0, anchoHoja, width.toFloat(), 0f, 0f)
    private fun limitarY(origen: Float): Float {
        val arriba = pagina.tira.arriba(indice)
        return limitarTira(origen, arriba * anchoHoja, (pagina.tira.alto - arriba) * anchoHoja, height.toFloat(), margenArriba, margenAbajo)
    }

    // --- Toques ---

    override fun onInterceptTouchEvent(evento: MotionEvent) = true

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(evento: MotionEvent): Boolean {
        if (puntaEscribe) return seguirComoLapiz(evento)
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
        val senal = if (esLapiz) senalDe(evento, i) else Senal.NADA
        creida = filtro.creer(senal, evento.eventTime)
        val usada = pagina.ajustes.herramientaCon(creida, pagina.herramienta)
        // Una hoja que aún se está abriendo no puede recibir nada: iría a parar a otra.
        if (!apoyarEn(evento.getX(i), evento.getY(i), utensilios[usada])) return
        anotarToque(evento, senal, usada, esLapiz)

        puntero = evento.getPointerId(i)
        dispositivo = evento.deviceId
        escribeElLapiz = esLapiz
        // Recibe cada punto en cuanto llega, sin esperar al siguiente fotograma.
        requestUnbufferedDispatch(evento)
        borraElBoton = creida == Senal.BOTON && usada == Herramienta.BORRADOR && pagina.herramienta != Herramienta.BORRADOR
        botonSueltoDesde = 0
        enUso = utensilios[usada]
        val utensilio = enUso
        if (utensilio != null) {
            enPagina(evento.getX(i), evento.getY(i), utensilio::bajar)
        } else {
            pagina.medidor.empezarTrazo(tiempoMs(evento))
            pincel = pincelPara(creida)
            val visible = pincel.sobre(colorHoja)
            if (pincelVisible != visible) {
                pincelVisible = visible
                brush = visible.aBrush()
            }
            pagina.pincelesUsados.usar(pincel)
            if (tipo == MotionEvent.TOOL_TYPE_ERASER) {
                val copia = evento.comoLapiz()
                predictor.record(copia)
                empezarTrazo(copia)
                copia.recycle()
                puntaEscribe = true
            } else {
                empezarTrazo(evento)
            }
        }
    }

    private fun empezarTrazo(evento: MotionEvent) {
        trazo = trazoEnCurso.startStroke(evento, puntero, brush, aPagina).also { origenes[it] = Origen(pincel, pagina.hoja) }
    }

    /** Solo mientras escribe un lápiz que dice ser borrador: con uno normal no se copia nada. */
    private fun seguirComoLapiz(evento: MotionEvent): Boolean {
        puntaEscribe = false
        val copia = evento.comoLapiz()
        onTouchEvent(copia)
        copia.recycle()
        puntaEscribe = puntaEscribe || puntero != NINGUNO && trazo != null
        return true
    }

    private fun senalDe(evento: MotionEvent, i: Int) = Senal.de(
        punta = evento.getToolType(i) == MotionEvent.TOOL_TYPE_ERASER,
        boton = botonPulsado(evento),
    )

    /** Una vez por toque: con cada punto no se anota nada. */
    private fun anotarToque(evento: MotionEvent, senal: Senal, usada: Herramienta, esLapiz: Boolean) {
        val t = evento.eventTime
        toque = pagina.registro.nuevo(t, System.currentTimeMillis()).also {
            it.dispositivo = evento.deviceId
            it.conDedo = !esLapiz
            it.senal = senal
            it.alSoltar = senal
            it.duda = filtro.duda(senal, t)
            it.vuelo = filtro.vuelo(t)
            it.sostenida = filtro.sostenida(t)
            it.cambiosAntes = filtro.cambios
            it.elegida = pagina.herramienta
            it.usada = usada
            it.ajuste = pagina.ajustes.boton
            it.botonNoBorra = pagina.ajustes.botonNoBorra
            it.botones = evento.buttonState
        }
    }

    /** Android avisa aparte de cada cambio del botón. Solo se cuenta, para el registro. */
    override fun onGenericMotionEvent(evento: MotionEvent): Boolean {
        val cambia = evento.actionMasked == MotionEvent.ACTION_BUTTON_PRESS || evento.actionMasked == MotionEvent.ACTION_BUTTON_RELEASE
        if (cambia && puntero != NINGUNO && evento.deviceId == dispositivo) toque?.let { it.cambiosDurante++ }
        return super.onGenericMotionEvent(evento)
    }

    /**
     * Si se borraba por el botón y ya no está pulsado, no se borra más. Lo rodeado se borra al levantar:
     * ahí se perdona soltar el botón un instante antes; si pasa más tiempo, es que se arrepintió.
     */
    private fun seSoltoElBoton(evento: MotionEvent): Boolean {
        if (!borraElBoton) return false
        if (botonPulsado(evento)) {
            botonSueltoDesde = 0
            return false
        }
        if (botonSueltoDesde == 0L) botonSueltoDesde = evento.eventTime
        val rodea = pagina.borrador.rodear
        if (rodea && evento.eventTime - botonSueltoDesde <= PERDON_BOTON) return true
        val borrador = enUso
        enUso = null
        borraElBoton = false
        toque?.soltoElBoton = true
        if (rodea) borrador?.cancelar() else borrador?.levantar()
        invalidate()
        return true
    }

    /** Hace activa la hoja que hay ahí. Falso si todavía no está lista. */
    private fun apoyarEn(x: Float, y: Float, utensilio: Utensilio?): Boolean {
        if (indice < 0) return false
        val tira = pagina.tira
        val i = tira.en(enTira(y))
        val hoja = pagina.cargadas[tira.hojas[i].id]
        pagina.apoyado() // desde aquí la interfaz espera a que se levante el lápiz
        if (i == indice) return true
        if (utensilio != null) enPagina(x, y) { px, py -> if (utensilio.agarra(px, py)) return true }
        if (hoja == null) {
            pagina.levantado()
            return false
        }
        pagina.activar(hoja)
        return true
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

    /** Con el botón se escribe con el pincel de antes o, desde otra herramienta, con el elegido. */
    private fun pincelPara(senal: Senal): AjustePincel {
        val actual = pagina.estuche.actual
        val anterior = senal == Senal.BOTON && pagina.ajustes.boton == BotonLapiz.ULTIMO_PINCEL && pagina.herramienta == Herramienta.LAPIZ
        return if (anterior) pagina.pincelesUsados.antesDe(actual) else actual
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
                if (seSoltoElBoton(evento)) return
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
        if (botonSueltoDesde == 0L || !seArrepintio(evento)) enUso?.levantar() else enUso?.cancelar()
        if (escribeElLapiz) terminarToque(evento, i)
        if (escribeElLapiz) gestos.lapiz(evento.eventTime) else gestos.abandonar(evento.eventTime)
        soltar()
    }

    private fun seArrepintio(evento: MotionEvent) = evento.eventTime - botonSueltoDesde > PERDON_BOTON

    private fun terminarToque(evento: MotionEvent, i: Int) {
        // Aquí un lápiz que escribe siendo la punta ya va disfrazado: lo que dijo al tocar sigue valiendo.
        val senal = if (toque?.senal == Senal.PUNTA) Senal.PUNTA else senalDe(evento, i)
        filtro.levantar(senal, creida, evento.eventTime)
        toque?.let {
            it.alSoltar = senal
            it.dura = evento.eventTime - it.empezo
        }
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
        toque = null
        puntaEscribe = false
        borraElBoton = false
        botonSueltoDesde = 0
        if (porAclarar) aclararLuego(ESPERA_LAPIZ)
        post(alLevantarse)
        if (habiaUtensilio) invalidate() // deja de verse; con el lápiz no hay nada que quitar
    }

    /** Lo que esperaba al lápiz. En su propio turno: lo recién escrito pasa antes. */
    private val alLevantarse = Runnable {
        if (puntero != NINGUNO) return@Runnable
        pagina.levantado()
        congelar()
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
            filtro.salir(evento.eventTime)
            cursor.ocultar()
            return true
        }
        val senal = senalDe(evento, 0)
        filtro.flotar(senal, evento.eventTime)
        val usada = pagina.ajustes.herramientaCon(filtro.creer(senal, evento.eventTime), pagina.herramienta)
        // Solo lo que tiene tamaño, como el borrador: al escribir, un círculo junto a la punta estorba.
        val alcance = utensilios[usada]?.alcance ?: 0f
        if (alcance > 0f) cursor.mostrar(evento.x, evento.y, alcance * escala) else cursor.ocultar()
        return true
    }

    /** Tampoco se quiere el de Android: la punta ya dice dónde se escribe. */
    override fun onResolvePointerIcon(evento: MotionEvent, i: Int): PointerIcon? {
        val esLapiz = evento.isFromSource(InputDevice.SOURCE_STYLUS)
        return if (esLapiz) PointerIcon.getSystemIcon(context, PointerIcon.TYPE_NULL) else super.onResolvePointerIcon(evento, i)
    }

    // --- Mover y ampliar ---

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
    }

    private companion object {
        const val NINGUNO = -1

        /** Milisegundos: lo normal al levantar es soltar el botón casi a la vez. */
        const val PERDON_BOTON = 150L

        /** Dos hojas a la vista y una a cada lado. */
        const val CAPAS = 4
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

/** Una copia igual, con todos sus puntos, en la que quien toca es la punta normal y sin botones. */
internal fun MotionEvent.comoLapiz(): MotionEvent {
    val quienes = Array(pointerCount) { i ->
        MotionEvent.PointerProperties().also {
            getPointerProperties(i, it)
            if (it.toolType == MotionEvent.TOOL_TYPE_ERASER) it.toolType = MotionEvent.TOOL_TYPE_STYLUS
        }
    }
    fun donde(h: Int) = Array(pointerCount) { i ->
        MotionEvent.PointerCoords().also { if (h < historySize) getHistoricalPointerCoords(i, h, it) else getPointerCoords(i, it) }
    }
    val primero = if (historySize > 0) getHistoricalEventTime(0) else eventTime
    val copia = MotionEvent.obtain(
        downTime, primero, action, pointerCount, quienes, donde(0), metaState, 0, xPrecision, yPrecision, deviceId, edgeFlags, source, flags,
    )
    for (h in 1..historySize) copia.addBatch(if (h < historySize) getHistoricalEventTime(h) else eventTime, donde(h), metaState)
    return copia
}
