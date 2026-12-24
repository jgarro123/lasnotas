package io.github.jgarro123.lasnotas.almacen

import java.io.IOException
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** Un solo hilo de prioridad mínima para todo el guardado: el lápiz siempre va primero. */
fun hiloDeGuardado(): ExecutorService = Executors.newSingleThreadExecutor { tarea ->
    Thread(tarea, "guardado").apply { priority = Thread.MIN_PRIORITY }
}

/**
 * La página abierta. Sus métodos vuelven enseguida y se pueden llamar desde el hilo de la
 * interfaz; el trabajo ocurre en [hilo], que debe ser de una sola tarea a la vez.
 *
 * Si el disco falla, los cambios se quedan en memoria y se reintentan con el siguiente.
 */
class SesionPagina(
    private val almacen: AlmacenNotas,
    private val paginaId: String,
    private val hilo: Executor,
    /** Llega desde [hilo]: null cuando todo está guardado, o el error que lo impide. */
    private val alCambiarEstado: (Exception?) -> Unit = {},
    /**
     * Para una hoja que aún no existe: la crea en el disco. Se llama en [hilo] justo antes de guardar lo
     * primero, así que una hoja donde no se escribe nunca llega a existir. Si falla se repite: no debe
     * crearla dos veces.
     */
    private var crear: (() -> Unit)? = null,
) {
    // Solo los toca [hilo].
    private val pendientes = ArrayList<Pendiente>()
    private var guardadas = 0L
    private var vaciando = false

    /** Lo último que se cambió no se pudo ni preparar: aquí no llegó, y nadie debe quitarlo de donde estaba. */
    private var noLlego = false

    /** Con [espera], no se escribe hasta que esa otra página haya guardado sus primeras [hasta] operaciones. */
    private class Pendiente(val operacion: Operacion, val espera: SesionPagina? = null, val hasta: Long = 0) {
        val puede get() = espera == null || espera.guardadas >= hasta
    }

    /** [convertir] se ejecuta en el hilo de guardado: copiar los puntos no cuesta tiempo al lápiz. */
    fun agregar(convertir: () -> List<TrazoGuardado>) = encolar { Operacion.Agregar(convertir()) }

    fun quitar(ids: Collection<String>) {
        val copia = ids.toList()
        encolar { Operacion.Quitar(copia) }
    }

    /**
     * Quita unos trazos y pone otros en una sola escritura. Los nuevos van primero: si se apaga la
     * tableta a mitad, puede quedar algo repetido, pero nunca perdido.
     *
     * [despuesDe]: lo que se quita pasó a esa página. No se quita hasta que allí esté en el disco.
     */
    fun cambiar(quitar: Collection<String>, poner: List<Objeto> = emptyList(), despuesDe: SesionPagina? = null, convertir: () -> List<TrazoGuardado>) {
        val ids = quitar.toList()
        hilo.execute {
            val listo = intentar {
                val nuevos = convertir()
                if (nuevos.isNotEmpty()) pendientes += Pendiente(Operacion.Agregar(nuevos))
                if (poner.isNotEmpty()) pendientes += Pendiente(Operacion.Poner(poner))
                if (ids.isNotEmpty() && despuesDe?.noLlego != true) {
                    pendientes += Pendiente(Operacion.Quitar(ids), despuesDe, despuesDe?.let { it.guardadas + it.pendientes.size } ?: 0L)
                }
            }
            noLlego = !listo
            if (listo) vaciar()
        }
    }

    /** Vuelve a intentar lo que no se pudo guardar. */
    fun reintentar() = hilo.execute { vaciar() }

    /** Llamar en una pausa larga, al cambiar de página y al salir de la app. */
    fun consolidar() = hilo.execute {
        if (vaciar() && crear == null) intentar { almacen.consolidar(paginaId) }
    }

    private fun encolar(crear: () -> Operacion) = hilo.execute {
        if (intentar { pendientes += Pendiente(crear()) }) vaciar()
    }

    private fun vaciar(): Boolean {
        if (vaciando) return false // dos páginas se esperan: la otra sigue con lo que sí puede
        vaciando = true
        return try {
            intentar(::escribirPendientes)
        } finally {
            vaciando = false
        }
    }

    private fun escribirPendientes() {
        if (crear != null && pendientes.isEmpty()) return
        crear?.invoke()
        crear = null
        do {
            // Casi siempre todas, de una vez.
            pendientes.firstOrNull()?.let { if (!it.puede) it.espera?.vaciar() }
            val listas = pendientes.takeWhile { it.puede }
            if (listas.isEmpty() && pendientes.isNotEmpty()) throw IOException("Falta guardar la hoja a la que pasó lo que se movió.")
            almacen.anotar(paginaId, listas.map { it.operacion })
            pendientes.subList(0, listas.size).clear()
            guardadas += listas.size
        } while (pendientes.isNotEmpty())
    }

    private fun intentar(accion: () -> Unit): Boolean = try {
        accion()
        alCambiarEstado(null)
        true
    } catch (e: Exception) {
        alCambiarEstado(e)
        false
    }
}
