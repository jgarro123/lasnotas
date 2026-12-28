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
import android.view.HapticFeedbackConstants
import android.view.InputDevice
import android.view.MotionEvent
import android.view.PointerIcon
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.OverScroller
import androidx.core.view.WindowInsetsCompat
import androidx.ink.authoring.ExperimentalLatencyDataApi
import androidx.ink.authoring.InProgressStrokeId
import androidx.ink.authoring.InProgressStrokesFinishedListener
import androidx.ink.authoring.InProgressStrokesView
import androidx.ink.authoring.latency.LatencyData
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import androidx.ink.strokes.Stroke
import androidx.input.motionprediction.MotionEventPredictor
import io.github.jgarro123.lasnotas.almacen.Enlace
import io.github.jgarro123.lasnotas.almacen.Lado
import io.github.jgarro123.lasnotas.almacen.Objeto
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

    /** Dónde cae cada hoja, contando desde la activa. Las cuentas están allí. */
    private val sitio = Colocacion()
    private val escala get() = sitio.escala

    /** Nadie ha movido la hoja desde que se encuadró. */
    private var recienEncuadrada = true

    private var puntero = NINGUNO
    private var dispositivo = 0
    private var escribeElLapiz = false
    private var trazo: InProgressStrokeId? = null

    private val filtro = FiltroLapiz()
    private val pulsacion = PulsacionLapiz()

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

    /** Aquel para el que se preparó [brush]. */
    private var pincelListo = pincel
    private var brush = pincel.aBrush()

    private val mesa = object : Mesa {
        override val pagina get() = this@LienzoView.pagina
        override val dp get() = resources.displayMetrics.density / escala
        override val visible: Limites
            get() {
                val zona = pagina.hoja?.zona ?: return super.visible
                val desde = sitio.aPagina(0f, 0f)
                val hasta = sitio.aPagina(width.toFloat(), height.toFloat())
                return Limites(
                    desde.x.coerceIn(zona.izquierda, zona.derecha), desde.y.coerceIn(zona.arriba, zona.abajo),
                    hasta.x.coerceIn(zona.izquierda, zona.derecha), hasta.y.coerceIn(zona.arriba, zona.abajo),
                )
            }
        override val masVisible: Hoja<Trazo>?
            get() = if (sitio.indice < 0) null else sitio.visibles.sortedByDescending(sitio::seVe)
                .firstNotNullOfOrNull { this@LienzoView.pagina.cargadas[sitio.tira.hojas[it].id] }
        override fun lugarDe(punto: Punto): Pair<Hoja<Trazo>?, Punto> {
            val (i, en) = sitio.desdeLaActiva(punto) ?: return super.lugarDe(punto)
            return this@LienzoView.pagina.cargadas[sitio.tira.hojas[i].id] to en
        }
        override fun respectoALaActiva(id: String): Pair<Float, Float>? {
            val i = sitio.tira.indiceDe(id)
            return if (sitio.indice < 0 || i !in sitio.visibles) null else sitio.respectoALaActiva(i)
        }
        override val tocaUnDedo get() = puntero != NINGUNO && !escribeElLapiz
        override fun dibujarObjeto(canvas: Canvas, objeto: Objeto) {
            capaDe(this@LienzoView.pagina.hoja)?.dibujarObjeto(canvas, objeto)
        }
        override fun redibujar() = this@LienzoView.invalidate()
        override fun redibujarTrazos() {
            capaDe(this@LienzoView.pagina.hoja)?.invalidate()
        }
    }

    private val objetos = Objetos(mesa)

    /** Las herramientas que no dejan tinta. Una nueva solo necesita su línea aquí. */
    private val utensilios: Map<Herramienta, Utensilio> = mapOf(
        Herramienta.BORRADOR to Borrador(mesa),
        Herramienta.LAZO to Lazo(mesa),
        Herramienta.OBJETOS to objetos,
        Herramienta.ENLACE to PincelEnlace(mesa),
    )

    /** La que está tocando la página ahora: puede no ser la elegida, si se usa el botón del lápiz. */
    private var enUso: Utensilio? = null
    private val utensilioVisible get() = enUso ?: if (pagina.objetoElegido != null ||
        pagina.colocandoCuadrito != null || pagina.imagenes.esperando) objetos else utensilios[pagina.herramienta]

    /** Hay algo elegido con el dedo, sin cambiar de herramienta: el lápiz sigue haciendo lo suyo. */
    private val elegidoConDedo get() = pagina.objetoElegido != null && pagina.herramienta != Herramienta.OBJETOS

    /** Sus opciones se quedan a la vista con él, como los controles: esconderlas al apoyar el lápiz repinta lo de debajo. */
    fun siguenALaVista(evento: MotionEvent) = elegidoConDedo && evento.getToolType(0) != MotionEvent.TOOL_TYPE_FINGER

    /** El dedo tocó la hoja para frenarla, no para elegir. */
    private var frenaba = false
    private val punto = FloatArray(2)

    /** Qué hojas hay que tener listas: las que se ven y sus vecinas, de la más cercana a la más lejana. */
    var alVer: (ids: List<String>) -> Unit = {}

    /** Empieza o termina un toque que no es de la mano apoyada. Al empezar no se puede hacer nada que tarde. */
    var alTocar: (MotionEvent) -> Unit = {}
    var alSoltar: () -> Unit = {}

    /**
     * Dónde está en la pantalla lo elegido con el lazo o con las imágenes, o null. Solo avisa con esas
     * herramientas: al escribir no se llama nunca.
     */
    var alMoverMarco: (RectF?) -> Unit = {}

    /** Se tocó con el dedo un enlace al libro. El lápiz nunca los sigue: escribe encima. */
    var alSeguirEnlace: (Enlace) -> Unit = {}
    internal var alSeguirZona: (Salto) -> Unit = {}
    private val esquinas = FloatArray(8)
    private val mesaColor = colorMesa(
        resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES,
    )

    private val densidad = resources.displayMetrics.density
    private val gestos = Gestos(densidad, Movimiento())
    private val bordeLapiz = BordeLapiz(BordeEnVista(this), pagina.atrasDelLapiz)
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
        pagina.alDejarHoja = {
            // Al escribir no se repinta nada: lo elegido con el dedo se suelta al levantar el lápiz.
            if (pagina.tocando && elegidoConDedo) utensilios[pagina.herramienta]?.guardar() else utensilioVisible?.guardar()
        }
        pagina.alActivar = ::cambiarActiva
        pagina.alCambiarTira = ::revisarCapas
        pagina.alAmpliar = ::mostrarLado
        pagina.alSenalar = ::mostrarSenal
        sitio.poner(pagina.tira, pagina.hoja?.paginaId)
        if (width > 0) {
            actualizarMatrices()
            alQuedarQuieto()
        }
    }

    override fun onDetachedFromWindow() {
        bordeLapiz.reiniciar()
        pagina.alCambiar = null
        pagina.alCambiarHerramienta = null
        pagina.alDejarHoja = null
        pagina.alActivar = null
        pagina.alCambiarTira = null
        pagina.alAmpliar = null
        pagina.alSenalar = null
        pagina.levantado()
        detener()
        removeCallbacks(sostener)
        removeCallbacks(apagarSenal)
        removeCallbacks(nitidez)
        capas.forEach { it.vaciar() }
        deseadas = emptyList()
        FondoLienzo.cerrar()
        super.onDetachedFromWindow()
    }

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        val zonas = WindowInsetsCompat.toWindowInsetsCompat(insets, this)
        bordeLapiz.ajustar(zonas.getInsets(WindowInsetsCompat.Type.systemGestures()).left)
        return super.onApplyWindowInsets(insets)
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (!hasWindowFocus) bordeLapiz.reiniciar()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        bordeLapiz.reiniciar()
        if (w == 0 || h == 0) return
        if (w != oldw) {
            encuadrar()
            return mostrarSenal() // la petición pudo llegar antes de saber cuánto mide la pantalla
        }
        // Si solo cambia el alto (por ejemplo, aparece un aviso arriba), se conserva la ampliación.
        actualizarMatrices()
        alQuedarQuieto()
    }

    /** Vuelve a dibujar todo con la ampliación actual, para que los bordes queden nítidos. */
    private fun alQuedarQuieto(soloSeMovio: Boolean = false) {
        removeCallbacks(nitidez)
        porAclarar = false
        capas.forEach { it.aclarar(todo = !soloSeMovio, width, height, pixelesFondo) }
        if (pagina.hoja != null) pagina.zonaVisible = mesa.visible
        elegirActiva()
        congelar()
    }

    // --- Las hojas, una debajo de otra ---

    private val pixelesFondo get() = pixelesDeFondo(deseadas.size)

    private fun capaDe(hoja: Hoja<Trazo>?) = if (hoja == null) null else capas.find { it.hoja === hoja }

    /** La activa es otra: nada se mueve en la pantalla, solo se cuenta desde ella. */
    private fun cambiarActiva() {
        val nuevo = sitio.tira.indiceDe(pagina.hoja?.paginaId)
        if (nuevo < 0 || sitio.indice < 0) return
        sitio.activar(nuevo)
        ponerMatrices()
        if (escala > 0f) pagina.zonaVisible = mesa.visible
        // Sin redibujar: ocurre al apoyar el lápiz, y en la pantalla no cambia nada.
    }

    /** Pasa a la hoja que se está mirando si la activa ya casi no se ve o, con algo elegido en ella, si no se ve nada. */
    private fun elegirActiva() {
        val actual = sitio.indice
        if (actual < 0 || width == 0 || height == 0 || puntero != NINGUNO || pagina.tecleando) return
        if ((pagina.seleccion.recuadro != null || pagina.objetoElegido != null ||
            pagina.propuestaEnlace?.paginaId == pagina.hoja?.paginaId) && sitio.seVe(actual) > 0) return
        if (sitio.seVe(actual) >= minOf(sitio.abajoDe(actual) - sitio.arribaDe(actual), height.toDouble()) / 4) return
        val mejor = sitio.visibles.maxByOrNull(sitio::seVe) ?: return
        pagina.cargadas[sitio.tira.hojas[mejor].id]?.let(pagina::activar)
    }

    /** Las hojas donde no se escribe se muestran como una foto. Con el lápiz apoyado no se cambia nada. */
    private fun congelar() {
        if (puntero != NINGUNO || porAclarar) return
        // Cada foto mide lo que la pantalla, aunque la hoja se vea pequeña: con muchas a la vista, solo las más llenas.
        val fotos = capas.filter { it.hoja != null && it.hoja !== pagina.hoja && it.visibility == VISIBLE }
            .sortedByDescending { it.hoja?.trazos?.size ?: 0 }.take(FOTOS)
        capas.forEach { if (it.hoja != null) it.congelar(it in fotos) }
    }

    /** Qué hojas hacen falta para lo que se ve. Se llama en cada movimiento: solo avisa si cambian. */
    private fun mirarHojas() {
        val tira = sitio.tira
        if (sitio.indice < 0 || width == 0 || height == 0) return
        val ids = hojasCercanas(sitio.visibles, tira.en(sitio.enTira(height / 2f)), tira.hojas.lastIndex).map { tira.hojas[it].id }
        // La activa, y las que esperan un trazo que aún no ha pasado a ellas, no se sueltan.
        val nuevas = (ids + listOfNotNull(pagina.hoja?.paginaId) + origenes.values.mapNotNull { it.hoja?.paginaId }).distinct()
        if (nuevas == deseadas) return
        deseadas = nuevas
        repartirCapas()
        alVer(nuevas)
    }

    /** Llegó una hoja, o el cuaderno tiene otras. Nunca ocurre con el lápiz apoyado. */
    private fun revisarCapas() {
        sitio.poner(pagina.tira, pagina.hoja?.paginaId)
        if (sitio.indice < 0 || escala <= 0f) return
        sitio.limitar() // una hoja pudo achicarse
        ponerMatrices()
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
            capa.aclarar(todo = false, width, height, pixelesFondo) // que el fondo y las imágenes vayan llegando
        }
    }

    private fun nuevaCapa() = CapaHoja(context, pagina, pintor) { if (it === pagina.hoja) utensilioVisible else null }.also {
        capas += it
        addView(it, 0) // debajo de la tinta en curso
    }

    private fun colocarCapas() = capas.forEach(::colocar)

    private fun colocar(capa: CapaHoja) {
        val hoja = capa.hoja ?: return
        val i = sitio.tira.indiceDe(hoja.paginaId)
        if (i >= 0) capa.colocar(sitio.escalaDe(i), sitio.origenX, sitio.origenDe(i).toFloat(), height)
    }

    /** La mesa y, donde una hoja aún no está lista, su papel en blanco. */
    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(mesaColor)
        if (sitio.indice < 0 || pagina.hoja == null) return
        for (i in sitio.visibles) {
            val ficha = sitio.tira.hojas[i]
            if (ficha.id in pagina.cargadas && ficha.id in deseadas) continue // cargada para «Deshacer» puede no tener capa
            val arriba = sitio.arribaDe(i).toFloat()
            val abajo = sitio.abajoDe(i).toFloat()
            papelVacio.color = ficha.colorHoja
            canvas.drawRect(sitio.izquierdaDe(i), arriba, sitio.derechaDe(i), abajo, papelVacio)
            val texto = when (ficha.id) {
                in pagina.ilegibles -> pagina.porQueNoSeLee(ficha.id)
                in deseadas -> "Abriendo…"
                else -> continue // con todo muy alejado no se cargan todas las que se ven
            }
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
        colocarArriba(conservarAumento = false)
    }

    /** Al abrir una hoja o cambiar el ancho. Con el zoom bloqueado se conserva la ampliación. */
    fun encuadrar() {
        colocarArriba(conservarAumento = pagina.ajustes.zoomFijo)
    }

    private fun colocarArriba(conservarAumento: Boolean) {
        detener()
        sitio.poner(pagina.tira, pagina.hoja?.paginaId)
        sitio.ancho = width
        sitio.alto = height
        deseadas = emptyList() // puede ser el mismo cuaderno recién abierto: hay que volver a pedirlas
        if (sitio.indice < 0) {
            capas.forEach { it.vaciar() }
            FondoLienzo.cerrar()
            return invalidate()
        }
        sitio.encuadrar(conservarAumento)
        recienEncuadrada = true
        actualizarMatrices()
        alQuedarQuieto()
    }

    private fun mostrarLado(lado: Lado) {
        if (puntero != NINGUNO || width == 0 || sitio.indice < 0) return
        detener()
        sitio.mostrar(lado, conservarAumento = pagina.ajustes.zoomFijo)
        recienEncuadrada = false
        actualizarMatrices()
        alQuedarQuieto(soloSeMovio = true)
    }

    // --- Señalar algo ---

    private val apagarSenal = Runnable {
        pagina.alLevantar {
            pagina.apagarSenal()
            invalidate()
        }
    }

    /** Lleva la hoja hasta lo señalado. Con el lápiz apoyado no se mueve nada. */
    private fun mostrarSenal() {
        val senal = pagina.senal ?: return
        if (puntero != NINGUNO || width == 0 || sitio.indice < 0 || senal.paginaId != pagina.hoja?.paginaId) return
        detener()
        val centro = if (senal.centrarX) (senal.donde.izquierda + senal.donde.derecha) / 2 else null
        sitio.acercar(senal.donde.arriba, centro)
        recienEncuadrada = false
        actualizarMatrices()
        alQuedarQuieto()
        removeCallbacks(apagarSenal)
        postDelayed(apagarSenal, DURA_SENAL)
    }

    private val pinturaSenal by lazy {
        Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    }

    /** Una línea gris oscuro con un borde blanco, como las etiquetas: se ve en una hoja blanca y en una negra. */
    private fun dibujarSenal(canvas: Canvas, senal: Pagina.Senal) {
        if (senal.paginaId != pagina.hoja?.paginaId) return
        val dp = mesa.dp
        val aire = 5 * dp
        val l = senal.donde
        canvas.save()
        canvas.concat(aVista)
        for ((grosor, tono) in listOf(6f to Enlace.FONDO, 2.5f to Enlace.TINTA)) {
            pinturaSenal.strokeWidth = grosor * dp
            pinturaSenal.color = tono
            canvas.drawRoundRect(l.izquierda - aire, l.arriba - aire, l.derecha + aire, l.abajo + aire, 12 * dp, 12 * dp, pinturaSenal)
        }
        canvas.restore()
    }

    /** Las barras tapan otra parte del lienzo. Nunca mueve la hoja mientras se escribe. */
    fun margenes(arriba: Int, abajo: Int) {
        if (arriba.toFloat() == sitio.margenArriba && abajo.toFloat() == sitio.margenAbajo) return
        sitio.margenArriba = arriba.toFloat()
        sitio.margenAbajo = abajo.toFloat()
        if (puntero != NINGUNO || width == 0 || sitio.indice < 0) return
        val x = sitio.origenX
        val y = sitio.origenY
        // Al elegir algo con el lazo, o una imagen, aparecen sus opciones: la hoja no debe saltar por eso.
        if (recienEncuadrada && pagina.herramienta != Herramienta.LAZO && pagina.herramienta != Herramienta.OBJETOS) sitio.subir()
        actualizarMatrices()
        if (sitio.origenX != x || sitio.origenY != y) {
            porAclarar = true
            aclararLuego(ESPERA_QUIETA)
        }
    }

    private fun actualizarMatrices() {
        if (sitio.indice < 0) return
        sitio.ancho = width
        sitio.alto = height
        sitio.limitar()
        ponerMatrices()
        mirarHojas()
        colocarCapas()
        invalidate() // la mesa y lo que dibuja la herramienta se mueven con la hoja
    }

    private fun ponerMatrices() {
        aVista.setScale(escala, escala)
        aVista.postTranslate(sitio.origenX, sitio.origenY)
        aVista.invert(aPagina)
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
                if (evento.actionMasked == MotionEvent.ACTION_DOWN && !esLaMano(evento)) alTocar(evento)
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
        if (evento.actionMasked == MotionEvent.ACTION_DOWN || esLapiz) {
            bordeLapiz.bajar(esLapiz, evento.getX(i), evento.getY(i))
        }
        val deslizaba = !deslizador.isFinished
        detener()
        var tomaObjeto = false
        if (esLapiz) {
            gestos.lapiz(evento.eventTime)
            cursor.ocultar()
        } else if (!escribeElDedo(evento, i)) {
            frenaba = deslizaba
            tomaObjeto = !deslizaba && agarraElDedo(evento, i) // frenar la hoja no es tocar lo elegido
            if (!tomaObjeto) return esperarSostenido()
        }
        val senal = if (esLapiz) senalDe(evento, i) else Senal.NADA
        creida = filtro.creer(senal, evento.eventTime)
        if (esLapiz && creida == Senal.NADA && pagina.objetoElegido != null) {
            enPagina(evento.getX(i), evento.getY(i)) { x, y -> tomaObjeto = objetos.agarraCuadrito(x, y) }
        }
        val usada = when {
            pagina.origenExcluido != null -> Herramienta.ENLACE
            pagina.imagenes.esperando -> Herramienta.OBJETOS
            pagina.colocandoCuadrito != null || tomaObjeto -> Herramienta.OBJETOS
            else -> pagina.ajustes.herramientaCon(creida, pagina.herramienta)
        }
        // Una hoja que aún se está abriendo no puede recibir nada: iría a parar a otra.
        if (!apoyarEn(evento.getX(i), evento.getY(i), utensilios[usada])) return
        if (elegidoConDedo && !tomaObjeto) pagina.alLevantar(::soltarElegido)
        anotarToque(evento, senal, usada, esLapiz)

        puntero = evento.getPointerId(i)
        dispositivo = evento.deviceId
        escribeElLapiz = esLapiz
        // Recibe cada punto en cuanto llega, sin esperar al siguiente fotograma.
        requestUnbufferedDispatch(evento)
        borraElBoton = (creida == Senal.BOTON || creida == Senal.SEGUNDO) && usada == Herramienta.BORRADOR && pagina.herramienta != Herramienta.BORRADOR
        botonSueltoDesde = 0
        enUso = utensilios[usada]
        val utensilio = enUso
        if (utensilio != null) {
            enPagina(evento.getX(i), evento.getY(i), utensilio::bajar)
        } else {
            pagina.medidor.empezarTrazo(tiempoMs(evento))
            pincel = pincelPara(creida)
            if (pincelListo != pincel) {
                pincelListo = pincel
                brush = pincel.aBrush()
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

    private fun senalDe(evento: MotionEvent, i: Int) = pagina.ajustes.senalDe(
        punta = evento.getToolType(i) == MotionEvent.TOOL_TYPE_ERASER,
        boton = evento.buttonState and PRIMER_BOTON != 0,
        segundo = evento.buttonState and SEGUNDO_BOTON != 0,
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
            it.ajuste = pagina.ajustes.usoDe(senal)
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
        if (evento.buttonState and mascaraDe(creida) != 0) {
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
        if (sitio.indice < 0) return false
        val i = sitio.tira.en(sitio.enTira(y))
        // Un trazo que empieza en la mesa no está en ninguna hoja. Las herramientas sí: el lazo rodea desde fuera.
        if (utensilio == null && !sitio.dentroDe(i, x, HOLGURA * densidad)) return false
        val hoja = pagina.cargadas[sitio.tira.hojas[i].id]
        pagina.apoyado() // desde aquí la interfaz espera a que se levante el lápiz
        if (i == sitio.indice) return true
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
        val escribe = pagina.conDedo && pagina.colocandoCuadrito == null && !pagina.imagenes.esperando
        if (evento.getToolType(i) == MotionEvent.TOOL_TYPE_FINGER) {
            gestos.unDedoMueve = !escribe
            anotarDedos(evento)
            gestos.bajar(evento.getPointerId(i), evento.getX(i), evento.getY(i), t, palma)
        }
        return escribe && evento.pointerCount == 1 && !palma && !gestos.lapizCerca(t)
    }

    /** Un solo dedo sobre lo ya elegido lo mueve, en vez de mover la hoja. */
    private fun agarraElDedo(evento: MotionEvent, i: Int): Boolean {
        if (pagina.objetoElegido == null || pagina.conDedo || evento.pointerCount > 1) return false
        if (evento.getToolType(i) != MotionEvent.TOOL_TYPE_FINGER || esPalma(evento, i) || gestos.lapizCerca(evento.eventTime)) return false
        enPagina(evento.getX(i), evento.getY(i)) { x, y -> return utensilios.getValue(Herramienta.OBJETOS).agarra(x, y) }
        return false
    }

    private val sostener = Runnable { gestos.sostener(SystemClock.uptimeMillis()) }

    /** Solo con un dedo que no escribe: el lápiz no pone en marcha ningún reloj. */
    private fun esperarSostenido() {
        removeCallbacks(sostener)
        postDelayed(sostener, Gestos.SOSTENER)
    }

    /**
     * Elige la imagen, el texto o el enlace que haya ahí, en cualquier hoja a la vista, o suelta lo elegido. Un toque
     * breve en un enlace no lo elige: lo sigue, salvo que el lápiz acabe de escribir, porque pudo ser la mano. Solo con un dedo.
     */
    private fun elegirEn(x: Float, y: Float, sostenido: Boolean = false) {
        if (pagina.tecleando || pagina.origenExcluido != null || pagina.propuestaEnlace != null ||
            pagina.colocandoCuadrito != null || pagina.imagenes.esperando) return
        val (i, punto) = sitio.hojaEn(x, y) ?: return soltarElegido()
        val hoja = pagina.cargadas[sitio.tira.hojas[i].id] ?: return soltarElegido()
        val dp = densidad / sitio.escalaDe(i)
        val zonas = pagina.conexiones.en(hoja, punto.x, punto.y, dp)
        val origen = zonas.singleOrNull()?.desde?.objetoId
        val tocado = origen?.let { id -> hoja.objetos.find { it.id == id } } ?: hoja.objetos.en(punto.x, punto.y, dp)
        if (!sostenido || origen == null) {
            if (zonas.isNotEmpty()) {
                soltarElegido()
                if (gestos.lapizCerca(SystemClock.uptimeMillis(), CALMA_ENLACE)) return
                if (zonas.size == 1 && !sostenido) alSeguirZona(zonas.single()) else {
                    pagina.activar(hoja)
                    pagina.listaEnlaces = zonas
                }
                return
            }
        }
        if (!sostenido && pagina.herramienta == Herramienta.ENLACE && tocado?.contenido !is Enlace) {
            if (gestos.lapizCerca(SystemClock.uptimeMillis(), CALMA_ENLACE)) return
            soltarElegido()
            pagina.activar(hoja)
            val ajuste = pagina.ajustes.enlace
            val marco = ZonaEnlace(hoja.zona, punto.x, punto.y, 24f * dp, ajuste).marco()
            pagina.propuestaEnlace = PropuestaEnlace(hoja.paginaId, marco, ajuste)
            return
        }
        if (tocado == null) return soltarElegido()
        val enlace = tocado.contenido as? Enlace
        if (enlace != null && !sostenido) {
            soltarElegido()
            if (!gestos.lapizCerca(SystemClock.uptimeMillis(), CALMA_ENLACE)) alSeguirEnlace(enlace)
            return
        }
        if (hoja !== pagina.hoja) pagina.activar(hoja)
        pagina.seleccion.quitar()
        pagina.objetoElegido = tocado.id
        invalidate()
    }

    /** Tras copiar o cortar, también un dedo dice dónde se pega. Devuelve si el toque era para eso. */
    private fun pegarEn(x: Float, y: Float): Boolean {
        if (!pagina.seleccion.esperandoSitio && !pagina.imagenes.esperando) return false
        if (gestos.lapizCerca(SystemClock.uptimeMillis(), CALMA_ENLACE)) return true // pudo ser la mano
        val (i, punto) = sitio.hojaEn(x, y) ?: return true
        pagina.activar(pagina.cargadas[sitio.tira.hojas[i].id] ?: return true)
        if (pagina.imagenes.esperando) pagina.imagenes.pegar(punto) else pagina.seleccion.pegarEn(punto)
        return true
    }

    private fun soltarElegido() {
        if (pagina.objetoElegido == null) return
        pagina.objetoElegido = null
        pagina.editandoTexto = false
        invalidate()
    }

    /** Con el botón se escribe con el pincel de antes o, desde otra herramienta, con el elegido. */
    private fun pincelPara(senal: Senal): AjustePincel {
        val actual = pagina.estuche.actual
        val anterior = pagina.ajustes.usoDe(senal) == BotonLapiz.ULTIMO_PINCEL && pagina.herramienta == Herramienta.LAPIZ
        return if (anterior) pagina.pincelesUsados.antesDe(actual) else actual
    }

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
                // La mano toca primero con poco: si resulta que era ella, todo vuelve a su sitio.
                if (!escribeElLapiz && esPalma(evento, i)) return cancelar(evento)
                if (seSoltoElBoton(evento)) return
                for (h in 0 until evento.historySize) {
                    enPagina(evento.getHistoricalX(i, h), evento.getHistoricalY(i, h), utensilio::mover)
                }
                enPagina(evento.getX(i), evento.getY(i), utensilio::mover)
                if (utensilio.lleva) empujarDesde(evento.getX(i), evento.getY(i))
            }
        }
    }

    // --- Llevar algo hasta el borde de la pantalla desplaza las hojas. Solo con una herramienta que lleve algo: nunca al escribir. ---

    private var empujaX = 0f
    private var empujaY = 0f
    private var empujando = false
    private var ultimoEmpuje = 0L

    private fun empujarDesde(x: Float, y: Float) {
        empujaX = x
        empujaY = y
        if (empujando || fuerzaX() == 0f && fuerzaY() == 0f) return
        empujando = true
        ultimoEmpuje = SystemClock.uptimeMillis()
        postOnAnimation(empujar)
    }

    private fun fuerzaX() = empuje(empujaX, 0f, width.toFloat(), BORDE * densidad)
    private fun fuerzaY() = empuje(empujaY, sitio.margenArriba, height - sitio.margenAbajo, BORDE * densidad)

    private val empujar = object : Runnable {
        override fun run() {
            val utensilio = enUso?.takeIf { it.lleva }
            val ahora = SystemClock.uptimeMillis()
            val paso = VELOCIDAD_BORDE * densidad * (ahora - ultimoEmpuje).coerceAtMost(50) / 1000f
            ultimoEmpuje = ahora
            empujando = utensilio != null && desplazar(-fuerzaX() * paso, -fuerzaY() * paso)
            if (!empujando || utensilio == null) return
            enPagina(empujaX, empujaY, utensilio::mover) // el lápiz sigue quieto, pero sobre otro punto
            postOnAnimation(this)
        }
    }

    /**
     * Falso si no hay nada más que desplazar. No pasa de las hojas ya listas: con el lápiz apoyado no llegan otras,
     * y no se puede soltar nada en ellas.
     */
    private fun desplazar(dx: Float, dy: Float): Boolean {
        val x = sitio.origenX
        val y = sitio.origenY
        sitio.origenX += dx
        sitio.origenY += dy
        sitio.limitar()
        val asoma = sitio.tira.en(sitio.enTira(if (dy < 0) height.toFloat() else 0f))
        if (dy != 0f && sitio.tira.hojas[asoma].id !in pagina.cargadas) sitio.origenY = y
        if (sitio.origenX == x && sitio.origenY == y) return false
        porAclarar = true
        recienEncuadrada = false
        actualizarMatrices()
        return true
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
        if (evento.actionMasked == MotionEvent.ACTION_UP || evento.getPointerId(i) == puntero) {
            bordeLapiz.levantar(cancelado = eraPalma, tiempo = evento.eventTime)
        }
        if (evento.getPointerId(i) != puntero) {
            if (evento.getToolType(i) == MotionEvent.TOOL_TYPE_FINGER) gestos.levantar(evento.getPointerId(i), evento.eventTime, eraPalma)
            return
        }
        if (eraPalma) return cancelar(evento)

        // El último movimiento de una corrección corta puede venir en el propio evento de levantar.
        (enUso as? PincelEnlace)?.let { enlace -> enPagina(evento.getX(i), evento.getY(i), enlace::mover) }
        if (enUso === objetos && escribeElLapiz && (objetos.ajustandoCuadrito || pagina.imagenes.esperando)) {
            enPagina(evento.getX(i), evento.getY(i), objetos::mover)
        }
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
        if (evento == null) bordeLapiz.reiniciar()
        else if (evento.actionMasked == MotionEvent.ACTION_CANCEL) bordeLapiz.levantar(cancelado = true, tiempo = evento.eventTime)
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
        pagina.senal?.let { dibujarSenal(canvas, it) }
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
            bordeLapiz.salir(evento.eventTime)
            filtro.salir(evento.eventTime)
            pulsacion.salir()
            cursor.ocultar()
            return true
        }
        bordeLapiz.flotar(evento.x, evento.y, evento.eventTime)
        if (pagina.ajustes.segundoBoton == BotonLapiz.DESHACER &&
            pulsacion.flotar(evento.buttonState and SEGUNDO_BOTON != 0, evento.eventTime) && pagina.puedeDeshacer
        ) pagina.deshacer()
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
            sitio.origenX = deslizador.currX.toFloat()
            sitio.origenY = deslizador.currY.toFloat()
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
        private var aumentoPrevio = 1f
        private var xPrevia = 0f
        private var yPrevia = 0f

        // Con la hoja entera a la vista, lo que se ha movido el dedo antes de saber si va de lado o hacia abajo.
        private var soloVertical: Boolean? = null
        private var deLado = 0f
        private var haciaAbajo = 0f

        override fun empezar() {
            soloVertical = if (sitio.cabeALoAncho) null else false
            deLado = 0f
            haciaAbajo = 0f
            aumentoPrevio = sitio.aumento
            xPrevia = sitio.origenX
            yPrevia = sitio.origenY
            removeCallbacks(nitidez)
        }

        override fun mover(xAntes: Float, yAntes: Float, x: Float, y: Float, factor: Float) {
            if (sitio.indice < 0) return
            if (factor != 1f) soloVertical = false // con dos dedos se va a cualquier parte
            if (soloVertical == null) {
                deLado += x - xAntes
                haciaAbajo += y - yAntes
                if (abs(deLado) + abs(haciaAbajo) > DECIDE * densidad) soloVertical = abs(haciaAbajo) > 2 * abs(deLado)
            }
            sitio.mover(xAntes, yAntes, if (soloVertical == false) x else xAntes, y, if (pagina.ajustes.zoomFijo) 1f else factor)
            seMovio()
        }

        override fun volver() {
            sitio.aumento = aumentoPrevio
            sitio.origenX = xPrevia
            sitio.origenY = yPrevia
            seMovio()
        }

        private fun seMovio() {
            porAclarar = true
            recienEncuadrada = false
            actualizarMatrices()
        }

        override fun soltar(vx: Float, vy: Float) {
            if (sitio.indice < 0) return
            val minX = sitio.limitarX(-LEJOS).toInt()
            val maxX = sitio.limitarX(LEJOS).toInt()
            val minY = sitio.limitarY(-LEJOS).toInt()
            val maxY = sitio.limitarY(LEJOS).toInt()
            // Si la página cabe entera en una dirección, no hay nada que deslizar en ella.
            val sx = if (maxX > minX && soloVertical == false) vx.coerceIn(-velocidadMaxima, velocidadMaxima) else 0f
            val sy = if (maxY > minY) vy.coerceIn(-velocidadMaxima, velocidadMaxima) else 0f
            if (maxOf(abs(sx), abs(sy)) > velocidadMinima) {
                removeCallbacks(nitidez)
                deslizador.fling(sitio.origenX.toInt(), sitio.origenY.toInt(), sx.toInt(), sy.toInt(), minX, maxX, minY, maxY)
                postOnAnimation(deslizar)
            } else if (porAclarar) {
                aclararLuego(ESPERA_QUIETA)
            }
        }

        override fun toqueDeUno(x: Float, y: Float) {
            if (!frenaba && pegarEn(x, y)) return
            if (!frenaba) elegirEn(x, y)
        }

        override fun sostenido(x: Float, y: Float) {
            if (frenaba) return
            elegirEn(x, y, sostenido = true)
            if (pagina.objetoElegido != null) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        }

        override fun toque(dedos: Int) {
            when (if (dedos == 2) pagina.ajustes.dosDedos else pagina.ajustes.tresDedos) {
                AccionToque.DESHACER -> if (pagina.puedeDeshacer) pagina.deshacer()
                AccionToque.REHACER -> if (pagina.puedeRehacer) pagina.rehacer()
                AccionToque.NADA -> Unit
            }
        }
    }

    private companion object {
        const val NINGUNO = -1

        /** Milisegundos: lo normal al levantar es soltar el botón casi a la vez. */
        const val PERDON_BOTON = 150L

        /** Dos hojas a la vista y una a cada lado. */
        const val CAPAS = 4

        /** Hojas que se muestran como una foto a la vez. Cada una ocupa la pantalla entera. */
        const val FOTOS = 4

        /** Lo que recorre el dedo hasta saber si va de lado o hacia abajo, en dp. */
        const val DECIDE = 12f

        // En dp: a qué distancia del borde empiezan a desplazarse las hojas, y cuánto por segundo en el mismo borde.
        const val BORDE = 56f
        const val VELOCIDAD_BORDE = 900f

        /** Cuánto se puede fallar el borde de la hoja al empezar a escribir, en dp. */
        const val HOLGURA = 16f
        const val LEJOS = 1e9f

        /** `MotionEvent.TOOL_TYPE_PALM`: algunas tabletas lo envían, pero Android no lo publica. */
        const val TIPO_PALMA = 5

        /** A partir de este ancho, en dp (unos 2 cm), el contacto no es un dedo. */
        const val PALMA = 130

        // Milisegundos antes de volver a dibujar nítido: tras un gesto, y tras usar el lápiz.
        const val ESPERA_QUIETA = 80L
        const val ESPERA_LAPIZ = 600L
        const val DURA_SENAL = 2500L

        /** Lo que hay que esperar después del lápiz para que un toque lleve al libro. */
        const val CALMA_ENLACE = 1000L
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
