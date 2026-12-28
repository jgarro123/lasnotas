package io.github.jgarro123.lasnotas

import android.graphics.Rect
import android.os.SystemClock
import android.view.View

/** Conserva la prioridad de Atrás en el editor. Los botones de la barra siguen sus propias acciones. */
internal fun Pagina.atrasEnHoja(tiempo: Long, salir: () -> Unit) {
    when {
        atrasDelLapiz.consumir(tiempo) -> Unit
        imagenes.esperando -> imagenes.cancelar()
        colocandoCuadrito != null -> cancelarCuadrito()
        propuestaEnlace != null && edicionEnlace == null -> propuestaEnlace = null
        pantallaCompleta -> pantallaCompleta = false
        else -> salir()
    }
}

/**
 * Android puede cancelar el trazo que empezó en el borde para ejecutar Atrás.
 * Solo se descarta ese retroceso. El siguiente contacto vuelve a decidir por sí mismo.
 */
internal class AtrasDelLapiz {
    private var enElBorde = false
    private var canceladoEn: Long? = null

    fun empezar(esLapiz: Boolean, x: Float, ancho: Int) {
        enElBorde = esLapiz && ancho > 0 && x < ancho
        canceladoEn = null
    }

    fun terminar(cancelado: Boolean, tiempo: Long) {
        if (enElBorde && cancelado) canceladoEn = tiempo
        enElBorde = false
    }

    fun consumir(tiempo: Long): Boolean {
        val reciente = canceladoEn?.let { tiempo - it in 0L..900L } == true
        val impedir = enElBorde || reciente
        olvidar()
        return impedir
    }

    fun olvidar() {
        enElBorde = false
        canceladoEn = null
    }
}

/** Coordenadas de la vista, en píxeles. La reserva nunca llega al borde derecho. */
internal data class FranjaIzquierda(val ancho: Int, val arriba: Int, val abajo: Int)

/** Android admite hasta 200 dp verticales de exclusión. Se sigue la altura de la punta, sin mover la franja por cada muestra. */
internal class FranjaLapiz(private val dp: Float) {
    var actual: FranjaIzquierda? = null
        private set

    fun acercar(x: Float, y: Float, ancho: Int, alto: Int) {
        if (ancho <= 0 || alto <= 0 || x > ancho + 80f * dp || !x.isFinite() || !y.isFinite()) {
            soltar()
            return
        }
        val largo = minOf(alto, (196f * dp).toInt())
        val centro = y.toInt().coerceIn(0, alto - 1)
        val anterior = actual
        if (anterior != null && anterior.ancho == ancho && anterior.abajo <= alto && anterior.abajo - anterior.arriba == largo) {
            val margen = largo / 4
            if ((anterior.arriba == 0 || centro >= anterior.arriba + margen) &&
                (anterior.abajo == alto || centro < anterior.abajo - margen)) return
        }
        val arriba = (centro - largo / 2).coerceIn(0, alto - largo)
        actual = FranjaIzquierda(ancho, arriba, arriba + largo)
    }

    fun soltar() { actual = null }
}

internal interface VentanaBorde {
    val densidad: Float
    val ancho: Int
    val alto: Int
    fun mostrar(franja: FranjaIzquierda?)
    fun ahora(): Long
    fun programar(tarea: Runnable, cuando: Long)
    fun cancelar(tarea: Runnable)
}

internal class BordeEnVista(private val vista: View) : VentanaBorde {
    override val densidad = vista.resources.displayMetrics.density
    override val ancho get() = vista.width
    override val alto get() = vista.height
    override fun mostrar(franja: FranjaIzquierda?) {
        vista.systemGestureExclusionRects = if (franja == null) emptyList()
            else listOf(Rect(0, franja.arriba, franja.ancho, franja.abajo))
    }
    override fun ahora() = SystemClock.uptimeMillis()
    override fun programar(tarea: Runnable, cuando: Long) { vista.handler?.postAtTime(tarea, cuando) }
    override fun cancelar(tarea: Runnable) { vista.removeCallbacks(tarea) }
}

/** Solo se llama al acercar, apoyar o soltar la punta. No interviene en los puntos de tinta. */
internal class BordeLapiz(private val ventana: VentanaBorde, private val atras: AtrasDelLapiz) {
    private val densidad = ventana.densidad
    private val franja = FranjaLapiz(densidad)
    private var anunciada: FranjaIzquierda? = null
    private var anchoSistema = 0
    private val ancho get() = minOf(ventana.ancho / 2, if (anchoSistema > 0) anchoSistema else (32f * densidad).toInt())
    private var vence = 0L
    private val retirar = object : Runnable {
        override fun run() {
            if (ventana.ahora() >= vence) soltar() else ventana.programar(this, vence)
        }
    }

    fun ajustar(izquierda: Int) {
        if (anchoSistema == izquierda) return
        anchoSistema = izquierda
        soltar()
    }

    fun flotar(x: Float, y: Float, tiempo: Long) {
        franja.acercar(x, y, ancho, ventana.alto)
        if (franja.actual == null) return soltar()
        anunciar()
        // Si se pierde el aviso de salida, nunca queda una reserva permanente.
        esperar(tiempo + 1500L)
    }

    fun salir(tiempo: Long) {
        // HOVER_EXIT también llega justo antes de DOWN. Dejar que la punta se apoye.
        if (anunciada != null) esperar(tiempo + 200L)
    }

    fun bajar(esLapiz: Boolean, x: Float, y: Float) {
        val ancho = this.ancho
        atras.empezar(esLapiz, x, ancho)
        if (!esLapiz || x >= ancho) return soltar()
        detenerReloj()
        franja.acercar(x, y, ancho, ventana.alto)
        anunciar()
    }

    fun levantar(cancelado: Boolean, tiempo: Long) {
        atras.terminar(cancelado, tiempo)
        if (anunciada != null) esperar(tiempo + if (cancelado) Gestos.CALMA_LAPIZ else 120L)
    }

    fun reiniciar() {
        atras.olvidar()
        soltar()
    }

    private fun esperar(hasta: Long) {
        // Al continuar flotando solo se cambia el plazo, sin encolar otra tarea.
        if (vence == 0L || hasta < vence) {
            detenerReloj()
            ventana.programar(retirar, hasta)
        }
        vence = hasta
    }

    private fun detenerReloj() {
        if (vence == 0L) return
        ventana.cancelar(retirar)
        vence = 0L
    }

    private fun soltar() {
        if (anunciada == null) return
        detenerReloj()
        franja.soltar()
        anunciar()
    }

    private fun anunciar() {
        val f = franja.actual
        if (f === anunciada) return
        anunciada = f
        ventana.mostrar(f)
    }
}
