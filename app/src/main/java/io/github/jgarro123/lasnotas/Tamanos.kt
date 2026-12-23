package io.github.jgarro123.lasnotas

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.jgarro123.lasnotas.almacen.AlmacenNotas
import io.github.jgarro123.lasnotas.almacen.Biblioteca
import io.github.jgarro123.lasnotas.almacen.Lado
import io.github.jgarro123.lasnotas.almacen.Margen
import io.github.jgarro123.lasnotas.almacen.PaginaGuardada
import java.util.concurrent.Executor

/** Lo que [Tamanos] necesita de la libreta. Todo se llama en el hilo de la interfaz, salvo [abrir] y [registrar]. */
interface Casa {
    val biblioteca: Biblioteca?
    val ocupada: Boolean
    fun ocupar()
    fun liberar()
    fun abrir(): AlmacenNotas

    /** Hay una biblioteca más nueva. La libreta descarta las que lleguen tarde. */
    fun recibir(nueva: Biblioteca)

    /** Los tamaños que se ven cambiaron: hay que recolocar las hojas. Espera a que se levante el lápiz. */
    fun recolocar()
    fun avisar(texto: String)
    fun registrar(que: String, e: Exception)
}

/**
 * Ampliar y achicar páginas sin dejar nunca nada fuera. Los hilos llegan desde fuera: así las pruebas eligen en qué
 * orden ocurren las cosas.
 */
class Tamanos(
    private val casa: Casa,
    /** El de guardar: los cambios de tamaño van en la misma cola que lo escrito. */
    private val disco: Executor,
    /** Para mirar muchas páginas sin retrasar el guardado. */
    private val aparte: Executor,
    private val enPrincipal: (() -> Unit) -> Unit,
) {
    /** Se están abriendo las páginas escritas para no dejar nada fuera al achicarlas. */
    class Revision(val total: Int) {
        var hechas by mutableIntStateOf(0)
        @Volatile var cancelada = false
    }

    var revision by mutableStateOf<Revision?>(null)
        private set

    /** Lo último que se hizo en todo el cuaderno: qué decir y cómo volver atrás. */
    class CambioCuaderno(val cuadernoId: String, val texto: String, internal val antes: Map<String, Margen>, internal val despues: Map<String, Margen>) {
        val sePuedeDeshacer get() = antes.isNotEmpty()
    }

    var cambioCuaderno by mutableStateOf<CambioCuaderno?>(null)
        private set

    /** Por qué la página abierta no se quedó como se pidió, o null. */
    var aviso by mutableStateOf<String?>(null)
        private set

    private class Pedido(val margen: Margen)

    /** Lo pedido que aún no confirma el disco. Se ve ya, y el cambio siguiente parte de aquí. */
    private var pedidos by mutableStateOf<Map<String, Pedido>>(emptyMap())

    /** El tamaño que se ve: el último pedido o, si no hay, el guardado. */
    fun margenDe(p: PaginaGuardada) = pedidos[p.id]?.margen ?: p.margen

    fun olvidar() {
        cambioCuaderno = null
        aviso = null
    }

    // --- Una página ---

    /** Pone un lado de la página abierta a [parte] del original. Si hay algo escrito ahí, se queda donde haga falta. */
    fun ampliar(pagina: Pagina, lado: Lado, parte: Float) {
        val hoja = pagina.hoja ?: return
        pagina.seleccion.terminar()
        val antes = hoja.margen
        val pedido = antes.conParte(lado, parte, hoja.ancho, hoja.alto)
        val seguro = antes.achicadoA(pedido, hoja.ocupado(), hoja.ancho, hoja.alto)
        aviso = if (seguro == pedido) null else "Ahí hay algo escrito: se quedó justo hasta donde llega."
        if (seguro == antes) return
        pagina.anotarMargen(hoja, antes, seguro)
        guardar(pagina, mapOf(hoja.paginaId to seguro), siFalla = { pagina.olvidarMargen(hoja, antes, seguro) })
        if (seguro[lado] > antes[lado]) pagina.alLevantar { pagina.alAmpliar?.invoke(lado) }
    }

    /** «Deshacer» o «Rehacer» en la hoja. También aquí manda lo escrito. */
    fun volver(pagina: Pagina, hoja: Hoja<Trazo>, margen: Margen) =
        guardar(pagina, mapOf(hoja.paginaId to hoja.margen.achicadoA(margen, hoja.ocupado(), hoja.ancho, hoja.alto)))

    // --- Todo el cuaderno ---

    private fun fichas() = casa.biblioteca?.paginas?.mapValues { (_, p) -> margenDe(p).let { if (it == p.margen) p else p.copy(margen = it) } }

    /** La misma parte de cada original en todas las páginas. */
    fun ampliarTodas(pagina: Pagina, lado: Lado, parte: Float) {
        val paginas = casa.biblioteca?.paginasDe(pagina.tira.cuadernoId) ?: return
        cambiarTodas(pagina, paginas.associate { it.id to margenDe(it).conParte(lado, parte, it.ancho, it.alto) }, lado, deshaciendo = false)
    }

    /** Las que cambiaron de tamaño después, una a una, se quedan como están. */
    fun deshacerTodas(pagina: Pagina) {
        val cambio = cambioCuaderno?.takeIf { it.cuadernoId == pagina.tira.cuadernoId } ?: return
        val fichas = fichas() ?: return
        cambiarTodas(pagina, cambio.antes.filter { (id, _) -> fichas[id]?.margen == cambio.despues[id] }, null, deshaciendo = true)
    }

    private fun cambiarTodas(pagina: Pagina, pedidos: Map<String, Margen>, lado: Lado?, deshaciendo: Boolean) {
        if (casa.ocupada) return
        pagina.seleccion.terminar()
        val fichas = fichas() ?: return
        val cambian = pedidos.filter { (id, m) -> id in fichas && fichas.getValue(id).margen != m }
        if (cambian.isEmpty()) return
        casa.ocupar()
        mirar(Encargo(pagina, pagina.turno, pagina.tira.cuadernoId, fichas, cambian, lado, deshaciendo))
    }

    private class Encargo(
        val pagina: Pagina, val turno: Int, val cuadernoId: String, val fichas: Map<String, PaginaGuardada>,
        val cambian: Map<String, Margen>, val lado: Lado?, val deshaciendo: Boolean,
    ) {
        /** Lo que ocupa cada página que se abrió. Null: se miró y está vacía. Si no está aquí, no se ha mirado. */
        val leidas = HashMap<String, Limites?>()
        val ilegibles = HashSet<String>()
    }

    /**
     * Abre las que se achican y no están en la pantalla. Se repite hasta que no falte ninguna: una que estaba cargada
     * al empezar puede haberse soltado mientras tanto, y entonces lo escrito solo se sabe leyéndola.
     */
    private fun mirar(e: Encargo) {
        val faltan = e.cambian.filter { (id, m) ->
            id !in e.pagina.cargadas && id !in e.leidas && id !in e.ilegibles && e.fichas.getValue(id).margen.achicaAlgo(m)
        }.keys.toList()
        if (faltan.isEmpty()) {
            revision = null
            casa.liberar()
            return aplicar(e)
        }
        val avance = Revision(faltan.size)
        revision = avance
        aparte.execute {
            val leidas = HashMap<String, Limites?>()
            val ilegibles = HashSet<String>()
            for (id in faltan) {
                if (avance.cancelada) break
                try {
                    val almacen = casa.abrir()
                    leidas[id] = if (almacen.puedeTenerAlgo(id)) almacen.leerPagina(id).ocupado() else null
                } catch (x: Exception) {
                    casa.registrar("No se pudo mirar una página: se queda con su tamaño", x)
                    ilegibles += id
                }
                enPrincipal { avance.hechas++ }
            }
            enPrincipal {
                if (avance.cancelada) {
                    revision = null
                    casa.liberar()
                } else {
                    e.leidas += leidas
                    e.ilegibles += ilegibles
                    mirar(e)
                }
            }
        }
    }

    private fun aplicar(e: Encargo) {
        val r = resolverMargenes(e.fichas, e.cambian, e.ilegibles) { id ->
            val hoja = e.pagina.cargadas[id] // manda lo que hay en la pantalla, aunque aún no esté en el disco
            if (hoja != null) hoja.ocupado() else e.leidas[id]
        }
        val crece = r.nuevos.any { (id, m) -> m.achicaAlgo(e.fichas.getValue(id).margen) }
        val antes = if (e.deshaciendo) emptyMap() else r.nuevos.mapValues { e.fichas.getValue(it.key).margen }
        val cambio = CambioCuaderno(e.cuadernoId, textoDeCambio(r.nuevos.size, r.retenidas, crece), antes, r.nuevos)
        if (r.nuevos.isEmpty()) {
            cambioCuaderno = cambio
            return
        }
        guardar(e.pagina, r.nuevos) {
            if (e.pagina.turno != e.turno) return@guardar // se abrió otro cuaderno
            cambioCuaderno = cambio
            if (e.lado != null) e.pagina.alLevantar { e.pagina.alAmpliar?.invoke(e.lado) }
        }
    }

    // --- Guardar ---

    /** Se ve al momento; el disco lo confirma después, en una sola escritura. Si falla, vuelve a como estaba. */
    private fun guardar(pagina: Pagina, margenes: Map<String, Margen>, siFalla: () -> Unit = {}, alGuardar: () -> Unit = {}) {
        val antes = casa.biblioteca?.paginas.orEmpty().filterKeys { it in margenes }.mapValues { margenDe(it.value) }
        val mios = margenes.mapValues { Pedido(it.value) }
        pedidos = pedidos + mios
        mostrar(pagina, margenes)
        disco.execute {
            val nueva = try {
                val almacen = casa.abrir()
                almacen.cambiarMargenes(margenes)
                almacen.biblioteca
            } catch (e: Exception) {
                casa.registrar("No se pudo cambiar el tamaño", e)
                enPrincipal {
                    confirmar(mios)
                    siFalla()
                    mostrar(pagina, casa.biblioteca?.paginas.orEmpty().filterKeys { it in margenes }.mapValues { margenDe(it.value) })
                    casa.avisar("No se pudo cambiar el tamaño: ${e.message ?: "error desconocido"}. Todo sigue como estaba.")
                }
                return@execute
            }
            enPrincipal {
                casa.recibir(nueva)
                confirmar(mios)
                casa.recolocar()
                alGuardar()
                pagina.alLevantar { revisarCortas(pagina, margenes, antes) }
            }
        }
    }

    /** Un pedido posterior sobre la misma página sigue mandando. */
    private fun confirmar(mios: Map<String, Pedido>) {
        pedidos = pedidos.filter { (id, p) -> mios[id] !== p }
    }

    private fun mostrar(pagina: Pagina, margenes: Map<String, Margen>) {
        for ((id, margen) in margenes) pagina.cargadas[id]?.margen = margen
        casa.recolocar()
    }

    /** Mientras se guardaba se pudo escribir justo en lo que se quitaba. */
    private fun revisarCortas(pagina: Pagina, margenes: Map<String, Margen>, antes: Map<String, Margen>) {
        val cortas = pagina.cargadas.filterKeys { it in margenes && it !in pedidos }.mapNotNull { (id, hoja) ->
            val seguro = (antes[id] ?: Margen.NADA).achicadoA(hoja.margen, hoja.ocupado(), hoja.ancho, hoja.alto)
            (id to seguro).takeIf { seguro != hoja.margen }
        }.toMap()
        if (cortas.isNotEmpty()) guardar(pagina, cortas)
    }
}
