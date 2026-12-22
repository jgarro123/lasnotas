package io.github.jgarro123.lasnotas

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import io.github.jgarro123.lasnotas.almacen.Papel
import io.github.jgarro123.lasnotas.almacen.SesionPagina
import io.github.jgarro123.lasnotas.almacen.TrazoGuardado

/** Algo que se puede guardar en una página. */
interface Guardable {
    val id: String

    /** false en los trazos de prueba: se ven, pero no llegan al disco. */
    val seGuarda: Boolean

    /** El orden con que se leyó del disco, o null si es nuevo. */
    val ordenGuardado: Long? get() = null

    /** Se llama en el hilo de guardado. */
    fun aGuardado(orden: Long): TrazoGuardado
}

/** La página abierta: lo que se ve, su historial y la conexión con el disco. Todo cambio se guarda. */
class Hoja<T : Guardable>(
    val paginaId: String,
    iniciales: List<T>,
    private val sesion: SesionPagina,
    private var siguienteOrden: Long,
    /** Por qué no se está guardando, o null si todo va bien. */
    val error: MutableState<String?> = mutableStateOf(null),
    /** El tamaño en unidades de página: puede no ser A4 ni vertical. */
    val ancho: Float = ANCHO_PAGINA,
    val alto: Float = ALTO_PAGINA,
    /** La página de PDF que va debajo, o null en una hoja en blanco. */
    val fondo: FondoHoja? = null,
    /** El tipo de hoja. Cambiarlo no se puede deshacer: no es algo escrito en ella. */
    var papel: Papel = Papel.BLANCA,
) {
    private val historial = Historial(iniciales)

    /** Orden de cada trazo nuevo. Si se borra y se deshace, vuelve a su mismo lugar. */
    private val ordenes = HashMap<String, Long>()

    val trazos: List<T> get() = historial.elementos
    val puedeDeshacer get() = historial.puedeDeshacer
    val puedeRehacer get() = historial.puedeRehacer

    fun agregar(nuevos: List<T>) {
        nuevos.forEach { ordenes[it.id] = siguienteOrden++ }
        guardar(historial.agregar(nuevos))
    }

    /**
     * Cambia cada trazo por los de su lista, que deben ser nuevos: con otro id. Heredan su orden, así
     * que en el disco también quedan en su lugar.
     */
    fun reemplazar(cambios: Map<T, List<T>>) {
        cambios.forEach { (viejo, nuevos) -> nuevos.forEach { ordenes[it.id] = orden(viejo) } }
        guardar(historial.reemplazar(cambios))
    }

    fun borrar(quitar: Set<T>) = guardar(historial.borrar(quitar))
    fun deshacer() = guardar(historial.deshacer())
    fun rehacer() = guardar(historial.rehacer())
    fun consolidar() = sesion.consolidar()
    fun reintentar() = sesion.reintentar()

    private fun orden(trazo: T) = ordenes[trazo.id] ?: trazo.ordenGuardado ?: 0L

    private fun guardar(cambio: Cambio<T>?) {
        if (cambio == null) return
        val salen = cambio.salieron.filter { it.seGuarda }.map { it.id }
        val entran = cambio.entraron.filter { it.seGuarda }.map { it to orden(it) }
        if (salen.isEmpty() && entran.isEmpty()) return
        sesion.cambiar(salen) { entran.map { (trazo, orden) -> trazo.aGuardado(orden) } }
    }
}
