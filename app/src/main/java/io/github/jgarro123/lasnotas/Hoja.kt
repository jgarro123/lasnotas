package io.github.jgarro123.lasnotas

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import io.github.jgarro123.lasnotas.almacen.Margen
import io.github.jgarro123.lasnotas.almacen.Objeto
import io.github.jgarro123.lasnotas.almacen.Papel
import io.github.jgarro123.lasnotas.almacen.SesionPagina
import io.github.jgarro123.lasnotas.almacen.TrazoGuardado
import java.io.File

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

internal enum class ClasePaso { TRAZOS, OBJETOS, MARGEN }

/** Un paso de «Deshacer». [traslado]: si lo hecho también cambió otra hoja. */
class Paso<T : Guardable> internal constructor(internal val clase: ClasePaso, internal val traslado: Traslado<T>? = null)

/** La página abierta: lo que se ve, su historial y la conexión con el disco. Todo cambio se guarda. */
class Hoja<T : Guardable>(
    val paginaId: String,
    iniciales: List<T>,
    private val sesion: SesionPagina,
    private var siguienteOrden: Long,
    /** Por qué no se está guardando, o null si todo va bien. */
    val error: MutableState<String?> = mutableStateOf(null),
    /** El del original, en unidades de página: puede no ser A4 ni vertical. */
    val ancho: Float = ANCHO_PAGINA,
    val alto: Float = ALTO_PAGINA,
    /** La página de PDF que va debajo, o null en una hoja en blanco. */
    val fondo: FondoHoja? = null,
    /** El tipo de hoja. Cambiarlo no se puede deshacer: no es algo escrito en ella. */
    @Volatile var papel: Papel = Papel.BLANCA, // al estrenarla se lee en el hilo de guardado
    objetosIniciales: List<Objeto> = emptyList(),
    /** Dónde está el original de una imagen, o null si falta. Se llama en un hilo de fondo. */
    val original: (archivo: String) -> File? = { null },
    /** Lo ampliado alrededor de [ancho] x [alto]. Manda la biblioteca; aquí está lo que se ve. */
    var margen: Margen = Margen.NADA,
    /** Lo que ocupan los trazos guardados que esta versión no sabe dibujar: también se respetan al achicar. */
    val escondido: Limites? = null,
) {
    /** Toda la hoja. Empieza en 0,0 solo si no creció por la izquierda ni por arriba. */
    val zona get() = margen.zona(ancho, alto)

    /** El fondo que se ve. Debajo de un PDF siempre es blanco. */
    val colorHoja get() = if (fondo == null) papel.colorHoja else Papel.BLANCO

    private val historial = Historial(iniciales)
    private val historialObjetos = Historial(objetosIniciales)
    private var siguienteOrdenObjetos = (objetosIniciales.maxOfOrNull { it.orden } ?: -1) + 1

    /** A cuál de los historiales pertenece cada paso: «Deshacer» los recorre como uno solo. */
    private val hechos = ArrayDeque<Paso<T>>()
    private val deshechos = ArrayDeque<Paso<T>>()

    // De qué margen a cuál fue cada cambio.
    private val margenesHechos = ArrayDeque<Pair<Margen, Margen>>()
    private val margenesDeshechos = ArrayDeque<Pair<Margen, Margen>>()

    /** «Deshacer» o «Rehacer» llegó a un cambio de tamaño. Guardarlo y mostrarlo es cosa de la libreta. */
    var alVolverMargen: ((Margen) -> Unit)? = null

    /** Orden de cada trazo nuevo. Si se borra y se deshace, vuelve a su mismo lugar. */
    private val ordenes = HashMap<String, Long>()

    val trazos: List<T> get() = historial.elementos

    /** Cambia cuando a [trazos] le pasa algo que no sea crecer por el final. */
    val reordenes get() = historial.reordenes

    /** Imágenes y textos. Para dibujarlos hay que ordenarlos por [Objeto.orden]. */
    val objetos: List<Objeto> get() = historialObjetos.elementos
    internal var alCambiarEnlaces: ((Hoja<T>) -> Unit)? = null
    /** Cuántas veces se encargó guardar algo. Con 0 está como en el disco. */
    var cambios = 0
        private set
    val puedeDeshacer get() = hechos.isNotEmpty()
    val puedeRehacer get() = deshechos.isNotEmpty()

    fun agregar(nuevos: List<T>, traslado: Traslado<T>? = null) {
        nuevos.forEach { ordenes[it.id] = siguienteOrden++ }
        registrar(historial.agregar(nuevos), traslado)
    }

    /** Queda encima de los demás objetos. */
    fun agregarObjeto(nuevo: Objeto) = registrarObjetos(historialObjetos.agregar(listOf(encimaDeTodos(nuevo))))

    internal fun encimaDeTodos(objeto: Objeto) = objeto.con(orden = siguienteOrdenObjetos++)

    /** Cambia un objeto por otra versión suya, con el mismo id. A uno bloqueado solo se le puede quitar el bloqueo. */
    fun cambiarObjeto(viejo: Objeto, nuevo: Objeto) {
        if (viejo.bloqueado && nuevo.bloqueado) return
        registrarObjetos(historialObjetos.reemplazar(mapOf(viejo to listOf(nuevo))))
    }

    fun traerAlFrente(objeto: Objeto) = cambiarObjeto(objeto, objeto.con(orden = siguienteOrdenObjetos++))
    fun enviarAtras(objeto: Objeto) = cambiarObjeto(objeto, objeto.con(orden = objetos.minOf { it.orden } - 1))
    fun borrarObjeto(objeto: Objeto) {
        if (!objeto.bloqueado) registrarObjetos(historialObjetos.borrar(setOf(objeto)))
    }

    /**
     * Cambia cada trazo por los de su lista, que deben ser nuevos: con otro id. Heredan su orden, así
     * que en el disco también quedan en su lugar.
     */
    fun reemplazar(cambios: Map<T, List<T>>) {
        cambios.forEach { (viejo, nuevos) -> nuevos.forEach { ordenes[it.id] = orden(viejo) } }
        registrar(historial.reemplazar(cambios))
    }

    /** Un cambio de tamaño es un paso más: antes de deshacerlo se deshace lo que se escribió después en lo ampliado. */
    fun anotarMargen(antes: Margen, despues: Margen) {
        margenesHechos.addLast(antes to despues)
        anotarPaso(ClasePaso.MARGEN)
    }

    /** No se pudo guardar: ese paso no llegó a ocurrir. Si después se hizo algo más, se queda: deshacerlo no hará nada. */
    fun olvidarMargen(antes: Margen, despues: Margen) {
        if (hechos.lastOrNull()?.clase != ClasePaso.MARGEN || margenesHechos.last() != antes to despues) return
        hechos.removeLast()
        margenesHechos.removeLast()
    }

    /** [despuesDe]: en el disco no se borran hasta que esa hoja, que los recibe, esté guardada. */
    fun borrar(quitar: Set<T>, traslado: Traslado<T>? = null, despuesDe: Hoja<T>? = null) =
        registrar(historial.borrar(quitar), traslado, despuesDe)

    // --- Lo que pasó a otra hoja, o vino de ella. Lo coordina Traslado.kt ---

    internal val trasladoHecho get() = hechos.lastOrNull()?.traslado
    internal val trasladoDeshecho get() = deshechos.lastOrNull()?.traslado

    /** Las hojas que hacen falta para deshacer o rehacer lo de esta. */
    internal val parejas get() = (hechos + deshechos).mapNotNullTo(HashSet()) { it.traslado?.otra(paginaId) }

    internal fun ponerObjeto(t: Traslado<T>) = registrarObjetos(historialObjetos.agregar(listOfNotNull(t.objetoDe(paginaId))), t)
    internal fun quitarObjeto(t: Traslado<T>, despuesDe: Hoja<T>?) =
        registrarObjetos(historialObjetos.borrar(setOfNotNull(t.objetoDe(paginaId))), t, despuesDe)

    internal fun tiene(t: Traslado<T>): Boolean {
        if (t.objeto != null) return objetos.any { it === t.objetoDe(paginaId) }
        val suyos = t.de(paginaId).toHashSet()
        return trazos.any { it in suyos }
    }

    /**
     * Pone o quita su parte de [t]. Si el paso del traslado es el que toca, se deshace o se rehace; si después se hizo
     * algo más, es un paso nuevo, enlazado también. Lo que se cambió por su cuenta mientras tanto no se toca.
     */
    internal fun alinear(t: Traslado<T>, poner: Boolean, despuesDe: Hoja<T>? = null) {
        val actuales = trazos.toHashSet()
        val mueve = t.de(paginaId).filter { (it in actuales) != poner }
        when {
            if (t.objeto != null) tiene(t) == poner else mueve.isEmpty() -> Unit
            trasladoHecho === t -> deshacer(despuesDe)
            trasladoDeshecho === t -> rehacer(despuesDe)
            t.objeto != null -> if (poner) ponerObjeto(t) else quitarObjeto(t, despuesDe)
            poner -> registrar(historial.agregar(mueve), t) // con el orden que tenían
            else -> registrar(historial.borrar(mueve.toSet()), t, despuesDe)
        }
    }

    fun deshacer(despuesDe: Hoja<T>? = null) {
        val paso = hechos.removeLastOrNull() ?: return
        deshechos.addLast(paso)
        when (paso.clase) {
            ClasePaso.TRAZOS -> guardar(historial.deshacer(), despuesDe)
            ClasePaso.OBJETOS -> guardarObjetos(historialObjetos.deshacer(), despuesDe)
            ClasePaso.MARGEN -> margenesHechos.removeLast().let {
                margenesDeshechos.addLast(it)
                alVolverMargen?.invoke(it.first)
            }
        }
    }

    fun rehacer(despuesDe: Hoja<T>? = null) {
        val paso = deshechos.removeLastOrNull() ?: return
        hechos.addLast(paso)
        when (paso.clase) {
            ClasePaso.TRAZOS -> guardar(historial.rehacer(), despuesDe)
            ClasePaso.OBJETOS -> guardarObjetos(historialObjetos.rehacer(), despuesDe)
            ClasePaso.MARGEN -> margenesDeshechos.removeLast().let {
                margenesHechos.addLast(it)
                alVolverMargen?.invoke(it.second)
            }
        }
    }
    fun consolidar() = sesion.consolidar()
    fun reintentar() = sesion.reintentar()

    private fun orden(trazo: T) = ordenes[trazo.id] ?: trazo.ordenGuardado ?: 0L

    private fun registrar(cambio: Cambio<T>?, traslado: Traslado<T>? = null, despuesDe: Hoja<T>? = null) {
        if (cambio != null) anotarPaso(ClasePaso.TRAZOS, traslado)
        guardar(cambio, despuesDe)
    }

    private fun registrarObjetos(cambio: Cambio<Objeto>?, traslado: Traslado<T>? = null, despuesDe: Hoja<T>? = null) {
        if (cambio != null) anotarPaso(ClasePaso.OBJETOS, traslado)
        guardarObjetos(cambio, despuesDe)
    }

    /** Lo que quede deshecho en el otro historial ya no se alcanza: manda esta lista. */
    private fun anotarPaso(clase: ClasePaso, traslado: Traslado<T>? = null) {
        hechos.addLast(Paso(clase, traslado))
        deshechos.clear()
    }

    private fun guardarObjetos(cambio: Cambio<Objeto>?, despuesDe: Hoja<T>? = null) {
        if (cambio == null) return
        // Un objeto cambiado conserva su id: se reemplaza, no se quita.
        cambios++
        val salen = cambio.salieron.map { it.id } - cambio.entraron.mapTo(HashSet()) { it.id }
        sesion.cambiar(salen, cambio.entraron, despuesDe?.sesion) { emptyList() }
        if (cambio.entraron.any { it.referencia != null } || cambio.salieron.any { it.referencia != null }) alCambiarEnlaces?.invoke(this)
    }

    private fun guardar(cambio: Cambio<T>?, despuesDe: Hoja<T>? = null) {
        if (cambio == null) return
        val salen = cambio.salieron.filter { it.seGuarda }.map { it.id }
        val entran = cambio.entraron.filter { it.seGuarda }.map { it to orden(it) }
        if (salen.isEmpty() && entran.isEmpty()) return
        cambios++
        sesion.cambiar(salen, despuesDe = despuesDe?.sesion) { entran.map { (trazo, orden) -> trazo.aGuardado(orden) } }
    }
}
