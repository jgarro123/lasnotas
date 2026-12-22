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
import io.github.jgarro123.lasnotas.almacen.Papel
import kotlin.math.hypot

/**
 * Rodea trazos para seleccionarlos. Lo seleccionado se mueve arrastrándolo, cambia de tamaño por las
 * esquinas y gira con el control de fuera. Un toque fuera lo suelta.
 */
class Lazo(private val mesa: Mesa) : Utensilio {
    private val seleccion get() = mesa.pagina.seleccion

    /** Lo que se va rodeando. */
    private class Camino(x: Float, y: Float) {
        val xs = arrayListOf(x)
        val ys = arrayListOf(y)
        val linea = Path().apply { moveTo(x, y) }
        var esToque = true
    }

    /** Se tocó un control de la selección. Aún puede ser solo un toque. */
    private class Agarre(val control: Control, val marco: Recuadro, val x: Float, val y: Float)

    /**
     * Lo seleccionado mientras se arrastra: un dibujo grabado una vez que solo cambia de lugar. Sigue
     * a la vista hasta que los trazos nuevos están listos; entonces la selección ya es otra lista.
     */
    private inner class Vuelo(val trazos: List<Trazo>, val ladoGiro: Control, var marco: Recuadro) {
        val conjunto = trazos.toHashSet()
        var cambio = Transformacion(marco, marco)
        val matriz = Matrix()
        private val colorHoja = mesa.pagina.hoja?.colorHoja ?: Papel.BLANCO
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
            if (canvas.isHardwareAccelerated) canvas.drawRenderNode(nodo) else pintar(canvas)
            canvas.restore()
        }

        private fun pintar(canvas: Canvas) {
            val (debajo, encima) = trazos.partition { it.pincel.tipo == TipoPincel.RESALTADOR }
            for (trazo in debajo + encima) pintor.draw(canvas, trazo.tintaSobre(colorHoja), aPantalla)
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
    private val relleno = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val borde = Path()

    init {
        seleccion.mesa = mesa
    }

    override val ocultos: Set<Trazo> get() = vuelo?.conjunto.orEmpty()

    override val marco get() = if (camino != null || agarre != null || vuelo != null) null else seleccion.recuadro?.let(::marcoDe)

    // --- Toques ---

    override fun bajar(x: Float, y: Float) {
        seleccion.terminar()
        val marco = seleccion.recuadro?.let(::marcoDe)
        val control = marco?.controlEn(x, y, RADIO * dp, SEPARACION * dp, ladoGiro(marco))
        if (marco != null && control != null) agarre = Agarre(control, marco, x, y)
        else camino = Camino(x, y)
        mesa.redibujar()
    }

    override fun mover(x: Float, y: Float) {
        agarre?.let { return arrastrar(it, x, y) }
        val camino = camino ?: return
        if (hypot(x - camino.xs.last(), y - camino.ys.last()) < 2 * dp) return
        camino.xs += x
        camino.ys += y
        camino.linea.lineTo(x, y)
        if (hypot(x - camino.xs[0], y - camino.ys[0]) > TOQUE * dp) camino.esToque = false
        mesa.redibujar()
    }

    private fun arrastrar(desde: Agarre, x: Float, y: Float) {
        var actual = vuelo
        if (actual == null) {
            // El pulso no cuenta: tocar la selección no debe moverla.
            if (hypot(x - desde.x, y - desde.y) < QUIETO * dp) return
            actual = Vuelo(seleccion.trazos, ladoGiro(desde.marco), desde.marco).also { vuelo = it }
            mesa.redibujarTrazos()
        }
        var marco = desde.marco.arrastrado(desde.control, desde.x, desde.y, x, y, MINIMO * dp)
        val hoja = mesa.pagina.hoja
        if (desde.control == Control.DENTRO && hoja != null) {
            // Nada se puede dejar fuera de la hoja, donde no se volvería a encontrar.
            marco = marco.copy(centroX = marco.centroX.coerceIn(0f, hoja.ancho), centroY = marco.centroY.coerceIn(0f, hoja.alto))
        }
        actual.marco = marco
        actual.cambio = Transformacion(desde.marco, marco)
        actual.matriz.setValues(actual.cambio.valores())
        mesa.redibujar()
    }

    override fun levantar() {
        val rodeado = camino
        val movido = if (agarre != null) vuelo else null
        camino = null
        agarre = null
        when {
            movido != null -> seleccion.transformar(movido.cambio)
            rodeado == null -> Unit
            rodeado.esToque -> seleccion.quitar()
            else -> elegir(Cerco(rodeado.xs.toFloatArray(), rodeado.ys.toFloatArray()))
        }
        mesa.redibujar()
    }

    private fun elegir(cerco: Cerco) {
        val l = cerco.limites
        val dentro = mesa.pagina.trazos.filter { trazo ->
            trazo.contorno?.intersects(l.izquierda, l.arriba, l.derecha, l.abajo) == true && trazo.puntos().let { (x, y) -> cerco.toma(x, y) }
        }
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
        camino?.takeIf { !it.esToque }?.let { return dibujarCamino(canvas, it) }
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

    private fun dibujarCamino(canvas: Canvas, camino: Camino) {
        linea.strokeWidth = 2 * dp
        linea.pathEffect = DashPathEffect(floatArrayOf(6 * dp, 5 * dp), 0f)
        canvas.drawPath(camino.linea, linea)
        // Por dónde se va a cerrar.
        linea.strokeWidth = dp
        canvas.drawLine(camino.xs.last(), camino.ys.last(), camino.xs[0], camino.ys[0], linea)
        linea.pathEffect = null
    }

    private fun dibujarMarco(canvas: Canvas, marco: Recuadro, ladoGiro: Control) {
        linea.strokeWidth = 1.5f * dp
        val esquinas = marco.esquinas()
        borde.rewind()
        esquinas.forEachIndexed { i, p -> if (i == 0) borde.moveTo(p.x, p.y) else borde.lineTo(p.x, p.y) }
        borde.close()
        canvas.drawPath(borde, linea)

        val giro = marco.posicion(Control.GIRO, SEPARACION * dp, ladoGiro)
        val lado = marco.posicion(ladoGiro)
        canvas.drawLine(lado.x, lado.y, giro.x, giro.y, linea)
        for (p in esquinas + giro) {
            canvas.drawCircle(p.x, p.y, 6 * dp, relleno)
            canvas.drawCircle(p.x, p.y, 6 * dp, linea)
        }
    }

    private fun marcoDe(recuadro: Recuadro) = recuadro.holgado(10 * dp, 48 * dp)

    private fun ladoGiro(marco: Recuadro): Control {
        val hoja = mesa.pagina.hoja ?: return Control.ARRIBA
        return marco.ladoParaGiro(SEPARACION * dp, hoja.ancho, hoja.alto)
    }

    // En dp: miden lo mismo con cualquier ampliación.
    private companion object {
        const val AZUL = 0xFF1E88E5.toInt()
        const val RADIO = 22f
        const val SEPARACION = 34f
        const val TOQUE = 8f
        const val QUIETO = 4f
        const val MINIMO = 32f
    }
}

private fun Trazo.puntos(): Pair<FloatArray, FloatArray> {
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
