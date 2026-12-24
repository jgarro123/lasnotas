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

    private class Copia(val trazos: List<Trazo>, val recuadro: Recuadro, val anchoHoja: Float) {
        /** Cuántas hay ya en cada hoja. */
        val veces = HashMap<String, Int>()

        /** Si se cortó, de qué hoja y en qué paso. Pegarlo en otra completa el traslado; las veces siguientes son copias. */
        var corte: Pair<Hoja<Trazo>, Paso<Trazo>>? = null
    }

    private var copia by mutableStateOf<Copia?>(null)
    val hayCopia get() = copia != null

    /** No se suelta: al pegar en otra, «Deshacer» debe poder devolverlo. */
    val hojaDelCorte get() = copia?.corte?.first?.paginaId

    /** Se acaba de copiar o cortar: el siguiente toque dice dónde se pega. Solo uno, para no pegar sin querer. */
    var esperandoSitio by mutableStateOf(false)
        private set

    fun noEsperar() {
        esperandoSitio = false
    }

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

    /** Suelta lo seleccionado: así el siguiente toque solo puede querer decir una cosa. */
    fun copiar() {
        if (copiar(quedan = 1)) esperarSitio()
    }

    fun cortar() {
        if (!copiar(quedan = 0)) return
        borrar()
        copia?.corte = pagina.hoja?.let { hoja -> hoja.ultimoPaso?.let { hoja to it } }
        esperarSitio()
    }

    private fun esperarSitio() {
        quitar()
        esperandoSitio = true
    }

    private fun copiar(quedan: Int): Boolean {
        terminar()
        val hoja = pagina.hoja ?: return false
        copia = Copia(trazos, recuadro ?: return false, hoja.ancho).also { it.veces[hoja.paginaId] = quedan }
        return true
    }

    /** Sin decir dónde: en la hoja que más se ve, que puede no ser la activa. */
    fun pegar() {
        mesa?.masVisible?.let(pagina::activar)
        pegar { recuadro, hoja, vez -> recuadro.paraCopia(mesa?.visible ?: hoja.zona, hoja.zona, vez) }
    }

    /** Con el centro en ese punto de la hoja activa, o lo más cerca que quepa. */
    fun pegarEn(punto: Punto) = pegar { recuadro, hoja, _ -> recuadro.paraCopiaEn(punto, hoja.zona) }

    private fun pegar(donde: (Recuadro, Hoja<Trazo>, vez: Int) -> Recuadro) {
        terminar()
        noEsperar()
        val copia = copia ?: return
        val hoja = pagina.hoja ?: return
        val vez = copia.veces[hoja.paginaId] ?: 0
        copia.veces[hoja.paginaId] = vez + 1
        agregar(copia.trazos, copia.recuadro, donde(copia.recuadro.enOtraHoja(copia.anchoHoja, hoja.ancho), hoja, vez)) { puestos ->
            val (origen, paso) = copia.corte ?: return@agregar null
            copia.corte = null
            if (origen === hoja || pagina.cargadas[origen.paginaId] !== origen) return@agregar null
            Traslado(origen.paginaId, copia.trazos, hoja.paginaId, puestos).takeIf { origen.enlazar(paso, it) }
        }
    }

    fun duplicar() {
        terminar()
        val hoja = pagina.hoja ?: return
        val actual = recuadro ?: return
        agregar(trazos, actual, actual.paraCopia(hoja.zona, hoja.zona, vez = 1))
    }

    /** Lo lleva a otra hoja cargada, que pasa a ser la activa. [a]: donde queda, contado en ella. */
    fun trasladar(a: Recuadro, destino: Hoja<Trazo>) {
        terminar()
        val origen = pagina.hoja ?: return
        val viejos = trazos
        val t = Transformacion(recuadro ?: return, a)
        encargar({ viejos.map { it.retocado { datos -> datos.transformado(t) } } }) { nuevos ->
            // Si alguno no se pudo rehacer, se queda donde estaba.
            val pasan = viejos.zip(nuevos).filter { it.second != null }
            val puestos = pasan.mapNotNull { it.second }
            if (puestos.isEmpty() || pagina.cargadas[destino.paginaId] !== destino) return@encargar poner(viejos.toList(), recuadro)
            pagina.trasladar(Traslado(origen.paginaId, pasan.map { it.first }, destino.paginaId, puestos))
            pagina.activar(destino)
            poner(puestos, a)
        }
    }

    /** [traslado]: si con esto se completa uno. */
    private fun agregar(modelos: List<Trazo>, de: Recuadro, a: Recuadro, traslado: (List<Trazo>) -> Traslado<Trazo>? = { null }) {
        val t = Transformacion(de, a)
        val ahora = Instant.now().toString()
        encargar({ modelos.map { it.retocado { datos -> datos.transformado(t).conCambios(creadoEn = ahora) } } }) { nuevos ->
            val puestos = nuevos.filterNotNull()
            if (puestos.isEmpty()) return@encargar
            poner(puestos, a)
            pagina.agregar(puestos, pagina.hoja, traslado(puestos))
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
        if (recuadro != null) noEsperar()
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
