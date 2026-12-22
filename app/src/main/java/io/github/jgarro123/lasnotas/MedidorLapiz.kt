package io.github.jgarro123.lasnotas

import kotlin.math.roundToInt

/**
 * Mide el lápiz y compara el comienzo de la sesión con lo más reciente,
 * para detectar si la respuesta se deteriora con el uso.
 */
class MedidorLapiz(private val muestrasInicio: Int = 1000, private val muestrasRecientes: Int = 500) {
    data class Lectura(
        val puntosPorSegundo: Int?,
        val puntosAlInicio: Int?,
        val retrasoMs: Int?,
        val retrasoPeorMs: Int?,
        val retrasoAlInicioMs: Int?,
        val segundosEscribiendo: Int,
        val empeoro: Boolean,
    )

    private inner class Serie {
        val inicio = ArrayList<Float>(muestrasInicio)
        val recientes = ArrayDeque<Float>(muestrasRecientes)

        fun agregar(valor: Float) {
            if (inicio.size < muestrasInicio) inicio.add(valor)
            if (recientes.size == muestrasRecientes) recientes.removeFirst()
            recientes.addLast(valor)
        }

        fun limpiar() {
            inicio.clear()
            recientes.clear()
        }
    }

    private val intervalos = Serie()
    private val retrasos = Serie()
    private var anteriorMs: Double? = null
    private var escribiendoMs = 0.0

    fun empezarTrazo(tiempoMs: Double) {
        anteriorMs = tiempoMs
    }

    fun punto(tiempoMs: Double) {
        val intervalo = tiempoMs - (anteriorMs ?: tiempoMs)
        anteriorMs = tiempoMs
        if (intervalo <= 0) return
        escribiendoMs += intervalo
        intervalos.agregar(intervalo.toFloat())
    }

    fun retraso(ms: Float) = retrasos.agregar(ms)

    fun reiniciar() {
        intervalos.limpiar()
        retrasos.limpiar()
        anteriorMs = null
        escribiendoMs = 0.0
    }

    fun leer(): Lectura {
        val ritmo = ritmo(intervalos.recientes)
        val ritmoInicio = ritmo(intervalos.inicio)
        val retraso = percentil(retrasos.recientes, 0.5)
        val retrasoInicio = percentil(retrasos.inicio, 0.5)
        // Solo se compara cuando el comienzo está completo.
        val menosPuntos = intervalos.inicio.size == muestrasInicio && ritmo!! < ritmoInicio!! * 0.8f
        val masRetraso = retrasos.inicio.size == muestrasInicio &&
            retraso!! > retrasoInicio!! * 1.3f && retraso - retrasoInicio > 5f
        return Lectura(
            puntosPorSegundo = ritmo?.roundToInt(),
            puntosAlInicio = ritmoInicio?.roundToInt(),
            retrasoMs = retraso?.roundToInt(),
            retrasoPeorMs = percentil(retrasos.recientes, 0.95)?.roundToInt(),
            retrasoAlInicioMs = retrasoInicio?.roundToInt(),
            segundosEscribiendo = (escribiendoMs / 1000).toInt(),
            empeoro = menosPuntos || masRetraso,
        )
    }

    /** Las pausas con el lápiz quieto no cuentan: la tableta no envía puntos si no hay movimiento. */
    private fun ritmo(valores: Collection<Float>): Float? {
        val mediana = percentil(valores, 0.5) ?: return null
        return 1000f / valores.filter { it <= mediana * 2 }.average().toFloat()
    }

    private fun percentil(valores: Collection<Float>, parte: Double): Float? =
        if (valores.isEmpty()) null else valores.sorted()[((valores.size - 1) * parte).roundToInt()]
}
