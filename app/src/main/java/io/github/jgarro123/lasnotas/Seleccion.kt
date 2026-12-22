package io.github.jgarro123.lasnotas

import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.setValue
import io.github.jgarro123.lasnotas.almacen.TrazoGuardado
import java.time.Instant
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.FutureTask

/**
 * Lo seleccionado en la página y lo copiado. Vive en [Pagina]: resiste los giros, y lo copiado se
 * puede pegar en otra página o cuaderno mientras la app siga abierta.
 *
 * Rehacer muchos trazos tarda, así que se preparan aparte. Mientras tanto la herramienta sigue
 * mostrando el resultado, y cualquier otro cambio de la página espera a que termine ([terminar]):
 * así deshacer siempre revierte lo último que se hizo.
 */
class Seleccion(private val pagina: Pagina) {
    /** En el orden de la página. Es otra lista cada vez que cambia. */
    var trazos by mutableStateOf<List<Trazo>>(emptyList(), referentialEqualityPolicy())
        private set

    /** Null si no hay nada seleccionado. */
    var recuadro: Recuadro? = null
        private set

    /** La pone el lazo del lienzo que esté abierto. */
    var mesa: Mesa? = null

    private class Copia(val trazos: List<Trazo>, val recuadro: Recuadro) {
        /** Cuántas hay ya en cada hoja. */
        val veces = HashMap<String, Int>()
    }

    private var copia by mutableStateOf<Copia?>(null)
    val hayCopia get() = copia != null

    private class Encargo(val tarea: FutureTask<List<Trazo?>>, val aplicar: (List<Trazo?>) -> Unit)

    private var encargo: Encargo? = null

    fun elegir(nuevos: List<Trazo>) {
        terminar()
        poner(nuevos, recuadroDe(nuevos))
    }

    fun quitar() {
        terminar()
        if (trazos.isNotEmpty()) poner(emptyList(), null)
    }

    /** La página cambió: lo que ya no está en ella deja de estar seleccionado. */
    fun revisar() {
        if (trazos.isEmpty()) return // siempre, mientras se escribe
        val enPagina = pagina.trazos.toHashSet()
        val quedan = trazos.filter { it in enPagina }
        if (quedan.size != trazos.size) poner(quedan, recuadroDe(quedan))
    }

    fun transformar(t: Transformacion) {
        terminar()
        cambiar(t.de(recuadro ?: return)) { it.transformado(t) }
    }

    fun colorear(color: Int) {
        terminar()
        cambiar(recuadro ?: return) { it.conColor(color) }
    }

    fun borrar() {
        terminar()
        pagina.borrar(trazos.toSet())
    }

    fun copiar() = copiar(quedan = 1)

    fun cortar() {
        copiar(quedan = 0)
        borrar()
    }

    private fun copiar(quedan: Int) {
        terminar()
        val hoja = pagina.hoja ?: return
        copia = Copia(trazos, recuadro ?: return).also { it.veces[hoja.paginaId] = quedan }
    }

    fun pegar() {
        terminar()
        val copia = copia ?: return
        val hoja = pagina.hoja ?: return
        val vez = copia.veces[hoja.paginaId] ?: 0
        copia.veces[hoja.paginaId] = vez + 1
        val visible = mesa?.visible ?: Limites(0f, 0f, hoja.ancho, hoja.alto)
        agregar(copia.trazos, copia.recuadro, copia.recuadro.paraCopia(visible, hoja.ancho, hoja.alto, vez))
    }

    fun duplicar() {
        terminar()
        val hoja = pagina.hoja ?: return
        val actual = recuadro ?: return
        agregar(trazos, actual, actual.paraCopia(Limites(0f, 0f, hoja.ancho, hoja.alto), hoja.ancho, hoja.alto, vez = 1))
    }

    private fun agregar(modelos: List<Trazo>, de: Recuadro, a: Recuadro) {
        val t = Transformacion(de, a)
        val ahora = Instant.now().toString()
        encargar({ modelos.map { it.retocado { datos -> datos.transformado(t).conCambios(creadoEn = ahora) } } }) { nuevos ->
            val puestos = nuevos.filterNotNull()
            if (puestos.isEmpty()) return@encargar
            poner(puestos, a)
            pagina.agregar(puestos, pagina.hoja)
        }
    }

    private fun cambiar(nuevoRecuadro: Recuadro, retoque: (TrazoGuardado) -> TrazoGuardado) {
        val viejos = trazos
        encargar({ viejos.map { it.retocado(retoque) } }) { nuevos ->
            // Si alguno no se pudo rehacer, se queda como estaba: nunca se pierde.
            poner(viejos.zip(nuevos) { viejo, nuevo -> nuevo ?: viejo }, nuevoRecuadro)
            pagina.reemplazar(viejos.zip(nuevos).mapNotNull { (viejo, nuevo) -> nuevo?.let { viejo to listOf(it) } }.toMap())
        }
    }

    private fun poner(nuevos: List<Trazo>, nuevoRecuadro: Recuadro?) {
        trazos = if (nuevoRecuadro == null) emptyList() else nuevos
        recuadro = if (nuevos.isEmpty()) null else nuevoRecuadro
        redibujar()
    }

    private fun redibujar() {
        mesa?.redibujar()
        mesa?.redibujarTrazos()
    }

    // --- Trabajo aparte ---

    private fun encargar(preparar: () -> List<Trazo?>, aplicar: (List<Trazo?>) -> Unit) {
        val nuevo = Encargo(FutureTask(preparar), aplicar)
        encargo = nuevo
        hilo.execute {
            nuevo.tarea.run()
            principal.post { if (encargo === nuevo) terminar() }
        }
    }

    /** Aplica ya lo que se estaba preparando, si había algo. */
    fun terminar() {
        val listo = encargo ?: return
        encargo = null
        try {
            listo.aplicar(listo.tarea.get())
        } catch (e: ExecutionException) {
            Log.e("Seleccion", "No se pudo aplicar el cambio", e)
            trazos = trazos.toList() // otra lista: la herramienta deja de mostrar lo que no se hizo
            redibujar()
        }
    }

    private companion object {
        val hilo by lazy { Executors.newSingleThreadExecutor() }
        val principal by lazy { Handler(Looper.getMainLooper()) }

        fun recuadroDe(trazos: List<Trazo>): Recuadro? {
            val contornos = trazos.mapNotNull { it.contorno }
            if (contornos.isEmpty()) return null
            return Recuadro.entre(
                contornos.minOf { it.left }, contornos.minOf { it.top }, contornos.maxOf { it.right }, contornos.maxOf { it.bottom },
            )
        }
    }
}

/** Uno nuevo a partir de los datos de este, o null si no se puede dibujar. */
fun Trazo.retocado(retoque: (TrazoGuardado) -> TrazoGuardado): Trazo? {
    val datos = retoque(aGuardado(0))
    val nuevo = datos.aTrazo() ?: return null
    return if (seGuarda) nuevo else Trazo(nuevo.tinta, nuevo.pincel, datos, seGuarda = false)
}
