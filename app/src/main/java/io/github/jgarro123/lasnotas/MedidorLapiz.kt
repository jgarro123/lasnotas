package io.github.jgarro123.lasnotas

import kotlin.math.roundToInt

/**
 * Mide el lápiz. Compara el comienzo de la sesión con lo más reciente, para detectar si la respuesta se
 * deteriora con el uso, y resume todo lo escrito desde que se reinició, para comparar versiones.
 *
 * Medir no puede frenar el lápiz: anotar un dato no crea objetos ni depende de cuántos haya. Las cuentas
 * se hacen en [leer], que solo se llama en las pausas. Todo ocurre en el hilo de la interfaz.
 */
class MedidorLapiz(private val muestrasInicio: Int = 1000, private val muestrasRecientes: Int = 500) {
    /** En milisegundos: la mitad de las veces tarda menos que [mitad], y 95 de cada 100, menos que [peor]. */
    data class Resumen(val mitad: Float, val peor: Float)

    data class Lectura(
        val puntosPorSegundo: Int?,
        val puntosAlInicio: Int?,
        /** De los últimos puntos, desde que Android detecta cada uno hasta que su tinta está dibujada. */
        val retrasoMs: Int?,
        val retrasoAlInicioMs: Int?,
        val segundosEscribiendo: Int,
        val empeoro: Boolean,
        /** Lo mismo, de todos los puntos desde que se reinició. */
        val retraso: Resumen?,
        /** El primer punto de cada trazo: espera si la pantalla aún está ocupada con el trazo anterior. */
        val arranque: Resumen?,
        /** Lo que ocupa a la interfaz pasar a la página lo recién escrito. */
        val cierre: Resumen?,
        val trazos: Int,
    )

    /** Los primeros valores, los últimos y cuántos hubo de cada tamaño, siempre en la misma memoria. */
    private inner class Serie {
        private val primeros = FloatArray(muestrasInicio)
        private val ultimos = FloatArray(muestrasRecientes)
        private val porTamano = IntArray(CASILLAS)
        var total = 0
            private set

        fun agregar(valor: Float) {
            if (total < primeros.size) primeros[total] = valor
            ultimos[total % ultimos.size] = valor
            porTamano[(valor / PASO_MS).toInt().coerceIn(0, CASILLAS - 1)]++
            total++
        }

        fun limpiar() {
            porTamano.fill(0)
            total = 0
        }

        val inicioCompleto get() = total >= primeros.size
        fun inicio() = primeros.copyOf(minOf(total, primeros.size)).apply { sort() }
        fun recientes() = ultimos.copyOf(minOf(total, ultimos.size)).apply { sort() }
        fun resumen() = if (total == 0) null else Resumen(percentil(0.5), percentil(0.95))

        private fun percentil(parte: Double): Float {
            val buscado = ((total - 1) * parte).roundToInt()
            var antes = 0
            for (i in porTamano.indices) {
                antes += porTamano[i]
                if (antes > buscado) return (i + 0.5f) * PASO_MS
            }
            return CASILLAS * PASO_MS
        }
    }

    private val intervalos = Serie()
    private val retrasos = Serie()
    private val arranques = Serie()
    private val cierres = Serie()
    private var anteriorMs = Double.NaN
    private var escribiendoMs = 0.0
    private var trazos = 0

    fun empezarTrazo(tiempoMs: Double) {
        anteriorMs = tiempoMs
        trazos++
    }

    fun punto(tiempoMs: Double) {
        val intervalo = tiempoMs - anteriorMs
        anteriorMs = tiempoMs
        if (!(intervalo > 0)) return // tampoco si aún no había otro
        escribiendoMs += intervalo
        intervalos.agregar(intervalo.toFloat())
    }

    fun retraso(ms: Float) = retrasos.agregar(ms)
    fun arranque(ms: Float) = arranques.agregar(ms)
    fun cierre(ms: Float) = cierres.agregar(ms)

    fun reiniciar() {
        intervalos.limpiar()
        retrasos.limpiar()
        arranques.limpiar()
        cierres.limpiar()
        anteriorMs = Double.NaN
        escribiendoMs = 0.0
        trazos = 0
    }

    fun leer(): Lectura {
        val ritmo = ritmo(intervalos.recientes())
        val ritmoInicio = ritmo(intervalos.inicio())
        val retraso = mediana(retrasos.recientes())
        val retrasoInicio = mediana(retrasos.inicio())
        // Solo se compara cuando el comienzo está completo.
        val menosPuntos = intervalos.inicioCompleto && ritmo!! < ritmoInicio!! * 0.8f
        val masRetraso = retrasos.inicioCompleto && retraso!! > retrasoInicio!! * 1.3f && retraso - retrasoInicio > 5f
        return Lectura(
            puntosPorSegundo = ritmo?.roundToInt(),
            puntosAlInicio = ritmoInicio?.roundToInt(),
            retrasoMs = retraso?.roundToInt(),
            retrasoAlInicioMs = retrasoInicio?.roundToInt(),
            segundosEscribiendo = (escribiendoMs / 1000).toInt(),
            empeoro = menosPuntos || masRetraso,
            retraso = retrasos.resumen(),
            arranque = arranques.resumen(),
            cierre = cierres.resumen(),
            trazos = trazos,
        )
    }

    /** Las pausas con el lápiz quieto no cuentan: la tableta no envía puntos si no hay movimiento. */
    private fun ritmo(ordenados: FloatArray): Float? {
        val mediana = mediana(ordenados) ?: return null
        return 1000f / ordenados.filter { it <= mediana * 2 }.average().toFloat()
    }

    private fun mediana(ordenados: FloatArray): Float? =
        if (ordenados.isEmpty()) null else ordenados[((ordenados.size - 1) * 0.5).roundToInt()]

    private companion object {
        /** Los resúmenes distinguen hasta un cuarto de milisegundo, y agrupan lo que pase de 250. */
        const val PASO_MS = 0.25f
        const val CASILLAS = 1000
    }
}
