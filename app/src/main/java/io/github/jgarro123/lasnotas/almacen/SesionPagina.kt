package io.github.jgarro123.lasnotas.almacen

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
    private val pendientes = ArrayList<Operacion>()

    /** [convertir] se ejecuta en el hilo de guardado: copiar los puntos no cuesta tiempo al lápiz. */
    fun agregar(convertir: () -> List<TrazoGuardado>) = encolar { Operacion.Agregar(convertir()) }

    fun quitar(ids: Collection<String>) {
        val copia = ids.toList()
        encolar { Operacion.Quitar(copia) }
    }

    /**
     * Quita unos trazos y pone otros en una sola escritura. Los nuevos van primero: si se apaga la
     * tableta a mitad, puede quedar algo repetido, pero nunca perdido.
     */
    fun cambiar(quitar: Collection<String>, poner: List<Objeto> = emptyList(), convertir: () -> List<TrazoGuardado>) {
        val ids = quitar.toList()
        hilo.execute {
            val listo = intentar {
                val nuevos = convertir()
                if (nuevos.isNotEmpty()) pendientes += Operacion.Agregar(nuevos)
                if (poner.isNotEmpty()) pendientes += Operacion.Poner(poner)
                if (ids.isNotEmpty()) pendientes += Operacion.Quitar(ids)
            }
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
        if (intentar { pendientes += crear() }) vaciar()
    }

    private fun vaciar() = intentar {
        if (crear != null && pendientes.isEmpty()) return@intentar
        crear?.invoke()
        crear = null
        almacen.anotar(paginaId, pendientes)
        pendientes.clear()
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
