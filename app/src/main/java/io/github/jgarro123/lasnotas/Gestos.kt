package io.github.jgarro123.lasnotas

import kotlin.math.abs
import kotlin.math.hypot

/** Lo que hace la hoja con los [Gestos] reconocidos. Las posiciones y velocidades están en píxeles. */
interface RespuestaGestos {
    /** La hoja va a empezar a moverse: conviene recordar dónde estaba, por si hay que [volver]. */
    fun empezar()

    /** Lo que estaba en (xAntes, yAntes) pasa a (x, y), ampliado [factor] veces. */
    fun mover(xAntes: Float, yAntes: Float, x: Float, y: Float, factor: Float)

    /** Era la mano, no un gesto: la hoja regresa a donde estaba al [empezar]. */
    fun volver()

    /** Ya no hay dedos que atender. La velocidad es 0 si la hoja debe quedarse donde está. */
    fun soltar(vx: Float, vy: Float)

    /** Un toque breve con dos o tres dedos a la vez. */
    fun toque(dedos: Int)

    /** Si deslizar puede llevar a la página siguiente (1) o a la anterior (-1). */
    fun puedePasar(paso: Int): Boolean

    /** Cuánto falta para pasar de página: de 0 a 1 hacia la siguiente, de 0 a -1 hacia la anterior. */
    fun pasando(avance: Float)
    fun pasar(paso: Int)
}

/**
 * Reconoce lo que hacen los dedos. No conoce Android: recibe toques y tiempos (en milisegundos) y
 * avisa a [respuesta]. El lápiz no pasa por aquí; solo avisa de que está cerca, y eso basta para
 * abandonar cualquier gesto.
 *
 * Un dedo solo cuenta si se le vio llegar con [bajar]. Así, la mano que ya estaba apoyada cuando
 * apareció el lápiz queda descartada hasta que se levante.
 */
class Gestos(private val dp: Float, private val respuesta: RespuestaGestos) {
    /** Falso cuando un dedo escribe: entonces hacen falta dos para mover la hoja. */
    var unDedoMueve = true

    private class Dedo(val id: Int, var x: Float, var y: Float) {
        val x0 = x
        val y0 = y
    }

    private enum class Fase { ESPERA, MUEVE, PASA }

    private val dedos = ArrayList<Dedo>()
    private var fase = Fase.ESPERA

    private var primerToque = 0L
    private var masDedos = 0
    private var puedeSerToque = false

    private var empezoAMover = 0L
    private var paso = 0
    private var desdeX = 0f

    // Centro de los dedos y separación media respecto a él, en el último movimiento.
    private var centroX = 0f
    private var centroY = 0f
    private var separacion = 1f

    private class Muestra(val t: Long, val x: Float, val y: Float)
    private val muestras = ArrayDeque<Muestra>()

    private var vistoLapiz = Long.MIN_VALUE / 2

    /** El lápiz escribe, o acaba de estar encima: lo que toque ahora la pantalla es la mano. */
    fun lapizCerca(t: Long) = t - vistoLapiz < CALMA_LAPIZ

    /** El lápiz toca la pantalla o se acerca a ella: le gana a los dedos. */
    fun lapiz(t: Long) {
        vistoLapiz = t
        abandonar(t)
    }

    /** [esPalma]: el contacto es demasiado grande para ser un dedo. */
    fun bajar(id: Int, x: Float, y: Float, t: Long, esPalma: Boolean = false) {
        if (esPalma || lapizCerca(t)) {
            puedeSerToque = false
            return
        }
        if (dedos.isEmpty()) {
            fase = Fase.ESPERA
            primerToque = t
            masDedos = 0
            puedeSerToque = true
        }
        dedos.removeAll { it.id == id }
        dedos += Dedo(id, x, y)
        masDedos = maxOf(masDedos, dedos.size)
        if (t - primerToque > ENTRE_DEDOS) puedeSerToque = false
        if (fase == Fase.PASA) { // con otro dedo ya no se pasa de página: se amplía
            respuesta.pasando(0f)
            fase = Fase.ESPERA
        }
        tomarReferencia()
    }

    /** Anota dónde está un dedo. Después de anotarlos todos se llama a [mover]. */
    fun poner(id: Int, x: Float, y: Float) {
        val dedo = dedos.find { it.id == id } ?: return
        dedo.x = x
        dedo.y = y
    }

    fun mover(t: Long) {
        if (dedos.isEmpty()) return
        if (fase == Fase.ESPERA && !decidir(t)) return
        if (fase == Fase.PASA) return respuesta.pasando(avance())
        if (dedos.size == 1 && !unDedoMueve) return

        val xAntes = centroX
        val yAntes = centroY
        val separacionAntes = separacion
        tomarReferencia()
        val factor = if (dedos.size > 1) separacion / separacionAntes else 1f
        respuesta.mover(xAntes, yAntes, centroX, centroY, factor)
        muestras += Muestra(t, centroX, centroY)
        while (muestras.first().t < t - VENTANA_VELOCIDAD) muestras.removeFirst()
    }

    /** Elige qué gesto es en cuanto un dedo se aparta de donde cayó. Mientras tanto devuelve falso. */
    private fun decidir(t: Long): Boolean {
        val movido = dedos.filter { hypot(it.x - it.x0, it.y - it.y0) > MARGEN * dp }.ifEmpty { return false }.first()
        puedeSerToque = false
        if (dedos.size == 1) {
            if (!unDedoMueve) return false
            val dx = movido.x - movido.x0
            val hacia = if (dx < 0) 1 else -1
            if (abs(dx) > 2 * abs(movido.y - movido.y0) && respuesta.puedePasar(hacia)) {
                fase = Fase.PASA
                paso = hacia
                desdeX = movido.x
                muestras.clear()
                return true
            }
        }
        fase = Fase.MUEVE
        empezoAMover = t
        muestras.clear()
        tomarReferencia() // desde aquí: sin el salto de lo recorrido mientras se decidía
        respuesta.empezar()
        return true
    }

    private fun avance() = paso * ((desdeX - dedos[0].x) * paso / (RECORRIDO_PASAR * dp)).coerceIn(0f, 1f)

    /** [cancelado]: Android decidió que ese contacto era la palma. */
    fun levantar(id: Int, t: Long, cancelado: Boolean = false) {
        val dedo = dedos.find { it.id == id } ?: return
        if (cancelado) return descartar(volver = true)
        val avance = if (fase == Fase.PASA) avance() else 0f
        dedos -= dedo
        if (dedos.isNotEmpty()) {
            // Los dedos nunca se levantan a la vez: lo que queda no debe dar un tirón ni un impulso.
            muestras.clear()
            return tomarReferencia()
        }
        when (fase) {
            Fase.ESPERA -> {
                if (puedeSerToque && t - primerToque <= DURA_TOQUE && masDedos in 2..3) respuesta.toque(masDedos)
                respuesta.soltar(0f, 0f)
            }
            Fase.MUEVE -> {
                val primera = muestras.firstOrNull()
                val ultima = muestras.lastOrNull()
                val dura = if (primera == null || ultima == null) 0 else ultima.t - primera.t
                if (dura < MINIMO_VELOCIDAD || t - ultima!!.t > PARADO) respuesta.soltar(0f, 0f)
                else respuesta.soltar((ultima.x - primera!!.x) * 1000 / dura, (ultima.y - primera.y) * 1000 / dura)
            }
            Fase.PASA -> {
                respuesta.pasando(0f)
                respuesta.soltar(0f, 0f)
                if (abs(avance) >= 1f) respuesta.pasar(paso)
            }
        }
    }

    /**
     * Se interrumpe el gesto: llegó el lápiz, o el sistema se quedó con los toques. Si la hoja acababa
     * de empezar a moverse, fue la mano al apoyarse y se deshace; si no, se queda donde está.
     */
    fun abandonar(t: Long) = descartar(volver = t - empezoAMover < RECIENTE)

    private fun descartar(volver: Boolean) {
        puedeSerToque = false
        if (dedos.isEmpty()) return
        dedos.clear()
        if (fase == Fase.MUEVE && volver) respuesta.volver()
        if (fase == Fase.PASA) respuesta.pasando(0f)
        respuesta.soltar(0f, 0f)
    }

    private fun tomarReferencia() {
        var x = 0f
        var y = 0f
        for (dedo in dedos) {
            x += dedo.x
            y += dedo.y
        }
        x /= dedos.size
        y /= dedos.size
        var suma = 0f
        for (dedo in dedos) suma += hypot(dedo.x - x, dedo.y - y)
        centroX = x
        centroY = y
        separacion = (suma / dedos.size).coerceAtLeast(1f)
    }

    companion object {
        /** Lo que puede temblar un dedo sin que se considere movimiento, en dp. */
        const val MARGEN = 10f

        /** Lo que hay que deslizar para pasar de página, en dp. */
        const val RECORRIDO_PASAR = 110f

        // Tiempos en milisegundos.
        const val ENTRE_DEDOS = 150L
        const val DURA_TOQUE = 300L
        const val CALMA_LAPIZ = 400L
        const val RECIENTE = 300L
        const val VENTANA_VELOCIDAD = 100L
        const val MINIMO_VELOCIDAD = 15L
        const val PARADO = 60L
    }
}

/**
 * Dónde queda el borde de la página en una dirección. Si cabe entre los márgenes, la centra; si no,
 * impide que se aleje de ellos. Los márgenes son lo que tapan las barras a cada lado.
 */
fun limitarOrigen(origen: Float, tamano: Float, espacio: Float, antes: Float = 0f, despues: Float = 0f): Float {
    val minimo = espacio - despues - tamano
    return if (minimo >= antes) ((espacio - tamano) / 2).coerceIn(antes, minimo) else origen.coerceIn(minimo, antes)
}
