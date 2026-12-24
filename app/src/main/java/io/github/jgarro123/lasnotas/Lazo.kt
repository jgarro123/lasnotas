package io.github.jgarro123.lasnotas

import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RenderNode
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import androidx.ink.strokes.StrokeInput
import kotlin.math.hypot

/**
 * Rodea trazos para seleccionarlos. Lo seleccionado se mueve arrastrándolo, cambia de tamaño por las
 * esquinas y gira con el control de fuera. Un toque fuera lo suelta.
 * Arrastrándolo también se lleva a otra hoja.
 * Tras copiar o cortar, un toque dice dónde se pega.
 */
class Lazo(private val mesa: Mesa) : Utensilio {
    private val seleccion get() = mesa.pagina.seleccion

    /** Se tocó un control de la selección. Aún puede ser solo un toque. */
    private class Agarre(val control: Control, val marco: Recuadro, val x: Float, val y: Float)

    /**
     * Lo seleccionado mientras se arrastra: un dibujo grabado una vez que solo cambia de lugar. Sigue
     * a la vista hasta que los trazos nuevos están listos; entonces la selección ya es otra lista.
     */
    private inner class Vuelo(val trazos: List<Trazo>, val ladoGiro: Control, var marco: Recuadro) {
        val conjunto = trazos.toHashSet()
        private val inicial = marco
        var cambio = Transformacion(marco, marco)
            private set
        private val matriz = Matrix()

        fun llevar(nuevo: Recuadro) {
            marco = nuevo
            cambio = Transformacion(inicial, nuevo)
            matriz.setValues(cambio.valores())
        }

        private val aPantalla = Matrix().apply { setScale(escala, escala) }
        private val nodo = RenderNode("seleccion").apply {
            clipToBounds = false
            setPosition(0, 0, ANCHO_PAGINA.toInt(), ALTO_PAGINA.toInt())
            val lienzo = beginRecording()
            try {
                pintar(lienzo)
            } finally {
                endRecording()
            }
        }

        fun dibujar(canvas: Canvas) {
            canvas.save()
            canvas.concat(matriz)
            // Android puede vaciar un nodo que lleva tiempo sin dibujarse.
            if (canvas.isHardwareAccelerated && nodo.hasDisplayList()) canvas.drawRenderNode(nodo) else pintar(canvas)
            canvas.restore()
        }

        private fun pintar(canvas: Canvas) {
            val (debajo, encima) = trazos.partition { it.pincel.tipo == TipoPincel.RESALTADOR }
            for (trazo in debajo + encima) pintor.draw(canvas, trazo.tinta, aPantalla)
        }
    }

    /** El resplandor de lo seleccionado, por grosores: una sola línea para todos los del mismo. */
    private class Brillo(val trazos: List<Trazo>) {
        val lineas = trazos.groupBy { it.pincel.grosor }.mapValues { (_, iguales) ->
            Path().also { linea -> iguales.forEach { it.seguir(linea) } }
        }
    }

    private var camino: Camino? = null
    private var agarre: Agarre? = null
    private var vuelo: Vuelo? = null
        get() = field?.takeIf { it.trazos === seleccion.trazos }
    private var brillo: Brillo? = null
    private var brilloDelCorte: Brillo? = null

    private val dp get() = mesa.dp

    /** De unidades de página a píxeles. */
    private val escala get() = Resources.getSystem().displayMetrics.density / dp

    private val pintor by lazy { CanvasStrokeRenderer.create(Texturas) }
    private val linea = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = AZUL
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val resplandor = Paint(linea).apply { color = AZUL and 0x00FFFFFF or 0x59000000 }
    private val velo = Paint(linea)
    private val relleno = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val borde = Path()

    init {
        seleccion.mesa = mesa
    }

    override val ocultos: Set<Trazo> get() = vuelo?.conjunto.orEmpty()

    override val marco get() = if (camino != null || agarre != null || vuelo != null) null else seleccion.recuadro?.let(::marcoDe)

    // --- Toques ---

    private fun controlEn(x: Float, y: Float) =
        seleccion.recuadro?.let(::marcoDe)?.let { it.controlEn(x, y, RADIO * dp, SEPARACION * dp, ladoGiro(it)) }

    override fun agarra(x: Float, y: Float) = controlEn(x, y) != null

    override fun bajar(x: Float, y: Float) {
        val antes = mesa.pagina.hoja
        seleccion.terminar()
        if (mesa.pagina.hoja !== antes) return // lo que se llevaba acaba de llegar a otra hoja, y este toque se contó en la de antes
        val marco = seleccion.recuadro?.let(::marcoDe)
        val control = controlEn(x, y)
        if (marco != null && control != null) agarre = Agarre(control, marco, x, y)
        else camino = Camino(x, y)
        mesa.redibujar()
    }

    override fun mover(x: Float, y: Float) {
        agarre?.let { return arrastrar(it, x, y) }
        if (camino?.seguir(x, y, dp) == true) mesa.redibujar()
    }

    private fun arrastrar(desde: Agarre, x: Float, y: Float) {
        var actual = vuelo
        if (actual == null) {
            // El pulso no cuenta: tocar la selección no debe moverla.
            if (hypot(x - desde.x, y - desde.y) < QUIETO * dp) return
            actual = Vuelo(seleccion.trazos, ladoGiro(desde.marco), desde.marco).also { vuelo = it }
            mesa.redibujarTrazos()
        }
        // Puede salirse de la hoja: al soltar se ve en cuál queda.
        actual.llevar(desde.marco.arrastrado(desde.control, desde.x, desde.y, x, y, MINIMO * dp))
        mesa.redibujar()
    }

    override val lleva get() = agarre?.control == Control.DENTRO && vuelo != null

    /** Queda en la hoja donde cae su centro o, entre dos, en la más cercana. Si no está lista, no sale de la suya. */
    private fun soltar(movido: Vuelo) {
        val hoja = mesa.pagina.hoja ?: return
        val recuadro = movido.cambio.de(seleccion.recuadro ?: return)
        val (destino, punto) = mesa.lugarDe(Punto(recuadro.centroX, recuadro.centroY))
        if (destino == null || destino === hoja) {
            // Nada se puede dejar fuera de la hoja, donde no se volvería a encontrar.
            movido.llevar(hoja.zona.retener(movido.marco))
            seleccion.transformar(movido.cambio)
        } else {
            seleccion.trasladar(recuadro.enOtraHoja(hoja.ancho, destino.ancho).paraCopiaEn(punto, destino.zona), destino)
        }
    }

    override fun levantar() {
        val rodeado = camino
        val movido = if (agarre != null) vuelo else null
        val cambiaDeSitio = lleva
        camino = null
        agarre = null
        when {
            movido != null && cambiaDeSitio -> soltar(movido)
            movido != null -> seleccion.transformar(movido.cambio)
            rodeado == null -> Unit
            rodeado.esToque -> if (seleccion.esperandoSitio) seleccion.pegarEn(rodeado.inicio) else seleccion.quitar()
            else -> elegir(rodeado.dentro(mesa.pagina.trazos))
        }
        mesa.redibujar()
    }

    private fun elegir(dentro: List<Trazo>) {
        // Si se usó un momento con el botón del lápiz, se queda elegido: hay algo que manejar.
        if (dentro.isNotEmpty()) mesa.pagina.herramienta = Herramienta.LAZO
        seleccion.elegir(dentro)
    }

    override fun cancelar() {
        camino = null
        agarre = null
        if (vuelo != null) {
            vuelo = null
            mesa.redibujarTrazos()
        }
        mesa.redibujar()
    }

    // --- Dibujo ---

    override fun dibujar(canvas: Canvas) {
        dibujarLoCortado(canvas)
        camino?.takeIf { !it.esToque }?.let { return it.dibujar(canvas, dp, linea) }
        val volando = vuelo
        if (volando != null) {
            volando.dibujar(canvas)
            dibujarMarco(canvas, volando.marco, volando.ladoGiro)
            return
        }
        val recuadro = seleccion.recuadro ?: return
        val brillo = brillo?.takeIf { it.trazos === seleccion.trazos } ?: Brillo(seleccion.trazos).also { brillo = it }
        for ((grosor, camino) in brillo.lineas) {
            resplandor.strokeWidth = grosor + 8 * dp
            canvas.drawPath(camino, resplandor)
        }
        val marco = marcoDe(recuadro)
        dibujarMarco(canvas, marco, ladoGiro(marco))
    }

    /** Un velo del color del papel, encima: la hoja no se repinta, y al pegar o arrepentirse solo hay que quitarlo. */
    private fun dibujarLoCortado(canvas: Canvas) {
        val recuadro = seleccion.recuadroDelCorte
        val id = seleccion.hojaDelCorte
        if (recuadro == null || id == null) {
            brilloDelCorte = null
            return
        }
        val trazos = seleccion.cortados
        val (escalaDeEsa, abajo) = mesa.respectoALaActiva(id) ?: return
        val lineas = brilloDelCorte?.takeIf { it.trazos === trazos } ?: Brillo(trazos).also { brilloDelCorte = it }
        velo.color = (mesa.pagina.cargadas[id]?.colorHoja ?: Color.WHITE) and 0x00FFFFFF or VELO
        canvas.save()
        canvas.translate(0f, abajo)
        canvas.scale(escalaDeEsa, escalaDeEsa)
        for ((grosor, camino) in lineas.lineas) {
            velo.strokeWidth = grosor + 4 * dp
            canvas.drawPath(camino, velo)
        }
        linea.strokeWidth = 1.5f * dp / escalaDeEsa
        linea.pathEffect = DashPathEffect(floatArrayOf(6 * dp, 5 * dp), 0f)
        trazarBorde(recuadro.holgado(10 * dp))
        canvas.drawPath(borde, linea)
        linea.pathEffect = null
        canvas.restore()
    }

    private fun trazarBorde(marco: Recuadro) {
        borde.rewind()
        marco.esquinas().forEachIndexed { i, p -> if (i == 0) borde.moveTo(p.x, p.y) else borde.lineTo(p.x, p.y) }
        borde.close()
    }

    private fun dibujarMarco(canvas: Canvas, marco: Recuadro, ladoGiro: Control) {
        linea.strokeWidth = 1.5f * dp
        trazarBorde(marco)
        canvas.drawPath(borde, linea)

        val giro = marco.posicion(Control.GIRO, SEPARACION * dp, ladoGiro)
        val lado = marco.posicion(ladoGiro)
        canvas.drawLine(lado.x, lado.y, giro.x, giro.y, linea)
        for (p in marco.esquinas() + giro) {
            canvas.drawCircle(p.x, p.y, 6 * dp, relleno)
            canvas.drawCircle(p.x, p.y, 6 * dp, linea)
        }
    }

    private fun marcoDe(recuadro: Recuadro) = recuadro.holgado(10 * dp, 48 * dp)

    private fun ladoGiro(marco: Recuadro): Control {
        val hoja = mesa.pagina.hoja ?: return Control.ARRIBA
        return marco.ladoParaGiro(SEPARACION * dp, hoja.zona)
    }

    // En dp: miden lo mismo con cualquier ampliación.
    private companion object {
        const val AZUL = 0xFF1E88E5.toInt()
        const val VELO = 0xB3000000.toInt()
        const val RADIO = 22f
        const val SEPARACION = 34f
        const val QUIETO = 4f
        const val MINIMO = 32f
    }
}

internal fun Trazo.puntos(): Pair<FloatArray, FloatArray> {
    val punto = StrokeInput()
    val x = FloatArray(tinta.inputs.size)
    val y = FloatArray(x.size)
    for (i in x.indices) {
        tinta.inputs.populate(i, punto)
        x[i] = punto.x
        y[i] = punto.y
    }
    return x to y
}

/** Añade su recorrido a [linea], sin los puntos que no se distinguen. */
private fun Trazo.seguir(linea: Path) {
    val (x, y) = puntos()
    if (x.isEmpty()) return
    var previo = 0
    linea.moveTo(x[0], y[0])
    for (i in 1 until x.size) {
        if (i < x.lastIndex && hypot(x[i] - x[previo], y[i] - y[previo]) < 2f) continue
        linea.lineTo(x[i], y[i])
        previo = i
    }
    // Un punto suelto también debe brillar.
    if (previo == 0) linea.lineTo(x[0] + 0.01f, y[0])
}
