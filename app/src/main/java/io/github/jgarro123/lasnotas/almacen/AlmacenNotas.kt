package io.github.jgarro123.lasnotas.almacen

import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.UUID

/**
 * Las notas en el disco de la tableta. Es la copia principal: Drive es una copia de esta.
 *
 * ```
 * raiz/biblioteca.json            fichas de carpetas, cuadernos y páginas
 * raiz/biblioteca.anterior.json   el guardado previo, por si el actual se daña
 * raiz/paginas/{id}.json.gz       los trazos de una página
 * raiz/paginas/{id}.diario        cambios aún sin pasar al archivo anterior
 * raiz/conflictos/                contenidos que perdieron al combinar copias; nunca se borran
 * ```
 *
 * Todo aquí lee o escribe en disco: se llama siempre desde un hilo de fondo. La excepción es
 * [biblioteca], que está en memoria.
 */
class AlmacenNotas(
    private val raiz: File,
    val dispositivoId: String,
    private val reloj: () -> Instant = Instant::now,
    private val nuevoId: () -> String = { UUID.randomUUID().toString() },
) {
    private val archivoBiblioteca = File(raiz, "biblioteca.json")
    private val archivoAnterior = File(raiz, "biblioteca.anterior.json")
    private val carpetaPaginas = File(raiz, "paginas")

    @Volatile
    var biblioteca = Biblioteca()
        private set

    /** Problemas encontrados al abrir. Nada de lo que mencionan se ha borrado. */
    val avisos: List<String>

    init {
        Formato.identificador(dispositivoId)
        avisos = buildList {
            biblioteca = cargarBiblioteca(this)
            listOf(raiz, carpetaPaginas).flatMap { it.listFiles().orEmpty().toList() }
                .filter { it.name.endsWith(TEMPORAL) }.forEach { it.delete() }
            addAll(rescatarHuerfanas())
            terminarPendientes(this)
        }
    }

    // --- Carpetas y cuadernos ---

    @Synchronized
    fun crearCarpeta(nombre: String, en: String? = null): Carpeta {
        exigirCarpeta(en)
        val nueva = Carpeta(nuevoId(), limpiar(nombre), en, ahora())
        guardar(biblioteca.copy(carpetas = biblioteca.carpetas + (nueva.id to nueva)))
        return nueva
    }

    @Synchronized
    fun crearCuaderno(nombre: String, en: String? = null): Cuaderno {
        exigirCarpeta(en)
        val nuevo = Cuaderno(nuevoId(), limpiar(nombre), en, ahora())
        guardar(biblioteca.copy(cuadernos = biblioteca.cuadernos + (nuevo.id to nuevo)))
        return nuevo
    }

    @Synchronized
    fun renombrarCarpeta(id: String, nombre: String) = cambiarCarpeta(id) { it.copy(nombre = limpiar(nombre)) }

    @Synchronized
    fun renombrarCuaderno(id: String, nombre: String) = cambiarCuaderno(id) { it.copy(nombre = limpiar(nombre)) }

    @Synchronized
    fun moverCarpeta(id: String, a: String?) {
        exigirCarpeta(a)
        require(biblioteca.ruta(a).none { it.id == id }) { "Una carpeta no puede ir dentro de sí misma." }
        cambiarCarpeta(id) { it.copy(carpetaId = a) }
    }

    @Synchronized
    fun moverCuaderno(id: String, a: String?) {
        exigirCarpeta(a)
        cambiarCuaderno(id) { it.copy(carpetaId = a) }
    }

    @Synchronized
    fun borrarCarpeta(id: String) = cambiarCarpeta(id) { it.copy(borradoEn = it.borradoEn ?: ahora()) }

    @Synchronized
    fun borrarCuaderno(id: String) = cambiarCuaderno(id) { it.copy(borradoEn = it.borradoEn ?: ahora()) }

    /** Vuelve a su sitio o, si ese sitio también está en la papelera, a la raíz. */
    @Synchronized
    fun restaurarCarpeta(id: String) = cambiarCarpeta(id) { it.copy(borradoEn = null, carpetaId = sitio(it.carpetaId)) }

    @Synchronized
    fun restaurarCuaderno(id: String) = cambiarCuaderno(id) { it.copy(borradoEn = null, carpetaId = sitio(it.carpetaId)) }

    // --- Páginas ---

    /** Crea una página en [posicion], o al final si no se indica. */
    @Synchronized
    fun crearPagina(cuadernoId: String, posicion: Int = Int.MAX_VALUE): PaginaGuardada {
        exigirCuaderno(cuadernoId)
        val nueva = PaginaGuardada(nuevoId(), cuadernoId, orden = 0, creadoEn = ahora())
        guardar(biblioteca.copy(paginas = biblioteca.paginas + colocar(nueva, posicion)))
        return biblioteca.paginas.getValue(nueva.id)
    }

    @Synchronized
    fun moverPagina(id: String, cuadernoId: String, posicion: Int = Int.MAX_VALUE) {
        exigirCuaderno(cuadernoId)
        val movida = tocar(pagina(id)).copy(cuadernoId = cuadernoId)
        guardar(biblioteca.copy(paginas = biblioteca.paginas + colocar(movida, posicion)))
    }

    @Synchronized
    fun borrarPagina(id: String) = cambiarPagina(id) { it.copy(borradoEn = it.borradoEn ?: ahora()) }

    @Synchronized
    fun restaurarPagina(id: String) {
        exigirCuaderno(pagina(id).cuadernoId)
        cambiarPagina(id) { it.copy(borradoEn = null) }
    }

    // --- Trazos ---

    /** Los trazos al día, en orden de dibujo. */
    @Synchronized
    fun leerTrazos(paginaId: String): List<TrazoGuardado> {
        pagina(paginaId)
        val guardados = leerContenido(paginaId)?.trazos.orEmpty()
        return Diario.aplicar(guardados, diario(paginaId).leer().operaciones)
    }

    /** Guarda cambios de trazos. Al volver ya están a salvo en el disco. */
    @Synchronized
    fun anotar(paginaId: String, operaciones: List<Operacion>) {
        pagina(paginaId)
        diario(paginaId).anotar(operaciones)
    }

    /**
     * Pasa el diario al archivo de la página y la deja lista para sincronizar. Cuesta más que
     * [anotar]: conviene hacerlo en una pausa o al salir de la página, no después de cada trazo.
     */
    @Synchronized
    fun consolidar(paginaId: String) {
        val ficha = pagina(paginaId)
        val diario = diario(paginaId)
        if (!diario.hayCambios) return
        val lectura = diario.leer()
        val anterior = leerContenido(paginaId)
        if (lectura.operaciones.isNotEmpty()) {
            val version = maxOf(ficha.versionContenido, anterior?.version ?: 0) + 1
            val trazos = Diario.aplicar(anterior?.trazos.orEmpty(), lectura.operaciones)
            escribirAtomico(
                archivoPagina(paginaId),
                Formato.pagina(ContenidoPagina(paginaId, ficha.cuadernoId, version, ahora(), trazos)),
            )
            cambiarPagina(paginaId) { it.copy(versionContenido = version) }
        }
        // El diario se quita al final: si algo falla antes, al abrir la app se repite sin daño.
        val archivo = archivoDiario(paginaId)
        if (lectura.danadas > 0) apartar(archivo)
        else if (!archivo.delete()) throw IOException("No se pudo cerrar el diario de la página.")
    }

    // --- Para sincronizar ---

    class PaginaLista(val versionContenido: Int, val datos: ByteArray)

    /** El archivo de una página y su versión, leídos a la vez. Null si aún no tiene trazos. */
    @Synchronized
    fun paginaLista(paginaId: String): PaginaLista? {
        val archivo = archivoPagina(paginaId)
        return if (archivo.exists()) PaginaLista(pagina(paginaId).versionContenido, archivo.readBytes()) else null
    }

    /** Resultado de combinar los trazos de una página: qué versión quedó y si fue la remota. */
    class PaginaCombinada(val version: Int, val ganoRemota: Boolean, val hayConflicto: Boolean)

    /**
     * Trae los trazos de Drive al recuperar la biblioteca. Gana la versión más alta; si la otra
     * es distinta, se conserva en conflictos/. Repetirlo no cambia nada.
     */
    @Synchronized
    fun incorporarPagina(paginaId: String, datos: ByteArray): PaginaCombinada {
        val remota = Formato.leerPagina(datos)
        if (remota.paginaId != paginaId) throw ArchivoDanado("Una página de Drive")
        val archivo = archivoPagina(paginaId)
        val actuales = if (archivo.exists()) archivo.readBytes() else null
        if (actuales == null) {
            escribirAtomico(archivo, datos)
            return PaginaCombinada(remota.version, ganoRemota = true, hayConflicto = false)
        }
        if (actuales.contentEquals(datos)) return PaginaCombinada(remota.version, ganoRemota = true, hayConflicto = false)
        val local = try {
            Formato.leerPagina(actuales)
        } catch (_: ArchivoDanado) {
            apartar(archivo)
            escribirAtomico(archivo, datos)
            return PaginaCombinada(remota.version, ganoRemota = true, hayConflicto = false)
        }
        val gana = compareValuesBy(remota, local, { it.version }, { Instant.parse(it.escritoEn) }) > 0
        val perdedora = if (gana) actuales else datos
        escribirAtomico(File(raiz, "conflictos/$paginaId-${huella(perdedora).take(12)}.json.gz"), perdedora)
        if (gana) escribirAtomico(archivo, datos)
        return PaginaCombinada(maxOf(remota.version, local.version), gana, hayConflicto = true)
    }

    /** Une las fichas de Drive con las de aquí. [versiones]: lo que devolvió [incorporarPagina]. */
    @Synchronized
    fun incorporarBiblioteca(remota: Biblioteca, versiones: Map<String, Int>): List<String> {
        val local = biblioteca
        val paginas = combinar(local.paginas, remota.paginas).mapValues { (id, p) ->
            versiones[id]?.let { p.copy(versionContenido = it) } ?: p
        }
        val unida = Biblioteca(
            maxOf(local.revision, remota.revision),
            combinar(local.carpetas, remota.carpetas),
            combinar(local.cuadernos, remota.cuadernos),
            paginas,
        )
        // Dos copias que movieron carpetas por separado pueden formar un círculo: se abre por la raíz.
        var carpetas = unida.carpetas
        for (id in carpetas.keys) {
            if (Biblioteca(carpetas = carpetas).ruta(id).last().carpetaId == id) {
                carpetas = carpetas + (id to tocar(carpetas.getValue(id)).copy(carpetaId = null))
            }
        }
        guardar(unida.copy(carpetas = carpetas))
        return rescatarHuerfanas()
    }

    /** Deja consolidadas todas las páginas con cambios. */
    @Synchronized
    fun consolidarTodo() = buildList { terminarPendientes(this) }

    // --- Interior ---

    private fun archivoPagina(id: String) = File(carpetaPaginas, "${Formato.identificador(id)}$PAGINA")
    private fun archivoDiario(id: String) = File(carpetaPaginas, "${Formato.identificador(id)}$DIARIO")
    private fun diario(id: String) = Diario(archivoDiario(id))
    private fun ahora() = reloj().toString()

    private fun leerContenido(id: String) =
        archivoPagina(id).takeIf { it.exists() }?.let { Formato.leerPagina(it.readBytes()) }

    private fun cargarBiblioteca(avisos: MutableList<String>): Biblioteca {
        for (archivo in listOf(archivoBiblioteca, archivoAnterior)) {
            if (!archivo.exists()) continue
            try {
                return Formato.leerBiblioteca(archivo.readBytes()).biblioteca
            } catch (_: ArchivoDanado) {
                avisos += "La lista de cuadernos estaba dañada. Se apartó en ${apartar(archivo).name} y se recuperó lo posible."
            }
        }
        return Biblioteca()
    }

    /**
     * Páginas con trazos que no están en la biblioteca: van al cuaderno «Recuperadas». Sus fichas
     * llevan versión 0 para que la original gane si aparece en Drive.
     */
    private fun rescatarHuerfanas(): List<String> {
        val ids = carpetaPaginas.list().orEmpty()
            .mapNotNull { n -> listOf(PAGINA, DIARIO).firstOrNull(n::endsWith)?.let(n::removeSuffix) }
            .toSortedSet().filter { it !in biblioteca.paginas }
        if (ids.isEmpty()) return emptyList()
        val momento = ahora()
        val cuaderno = biblioteca.cuadernos[RECUPERADAS]?.copy(borradoEn = null, carpetaId = null)
            ?: Cuaderno(RECUPERADAS, "Recuperadas", null, momento, version = 0)
        val desde = biblioteca.paginas.values.count { it.cuadernoId == RECUPERADAS }
        val paginas = ids.mapIndexed { i, id ->
            // Una página ilegible también se anota: el aviso saldrá al abrirla y su archivo sigue ahí.
            val version = runCatching { leerContenido(id)?.version }.getOrDefault(1) ?: 0
            PaginaGuardada(id, RECUPERADAS, desde + i, version, momento, version = 0)
        }
        guardar(
            biblioteca.copy(
                cuadernos = biblioteca.cuadernos + (cuaderno.id to cuaderno),
                paginas = biblioteca.paginas + paginas.associateBy { it.id },
            ),
        )
        return listOf("Se recuperaron ${ids.size} páginas sueltas en el cuaderno «Recuperadas».")
    }

    private fun terminarPendientes(avisos: MutableList<String>) {
        carpetaPaginas.list().orEmpty().filter { it.endsWith(DIARIO) }.sorted().forEach { nombre ->
            // Una página con problemas no debe impedir abrir las demás. Su diario sigue en el disco.
            try {
                consolidar(nombre.removeSuffix(DIARIO))
            } catch (e: Exception) {
                avisos += "No se pudo terminar de guardar una página: ${e.message}"
            }
        }
    }

    /** Primero el disco y después la memoria: lo que muestra la interfaz ya está a salvo. */
    private fun guardar(nueva: Biblioteca) {
        val conRevision = nueva.copy(revision = nueva.revision + 1)
        if (archivoBiblioteca.exists()) escribirAtomico(archivoAnterior, archivoBiblioteca.readBytes())
        escribirAtomico(archivoBiblioteca, Formato.biblioteca(conRevision, dispositivoId))
        biblioteca = conRevision
    }

    private fun pagina(id: String) = requireNotNull(biblioteca.paginas[id]) { "La página no existe." }

    private fun tocar(c: Carpeta) = c.copy(version = c.version + 1, actualizadoEn = ahora())
    private fun tocar(c: Cuaderno) = c.copy(version = c.version + 1, actualizadoEn = ahora())
    private fun tocar(p: PaginaGuardada) = p.copy(version = p.version + 1, actualizadoEn = ahora())

    private fun cambiarCarpeta(id: String, cambio: (Carpeta) -> Carpeta) {
        val actual = requireNotNull(biblioteca.carpetas[id]) { "La carpeta no existe." }
        val nueva = cambio(actual)
        if (nueva != actual) guardar(biblioteca.copy(carpetas = biblioteca.carpetas + (id to tocar(nueva))))
    }

    private fun cambiarCuaderno(id: String, cambio: (Cuaderno) -> Cuaderno) {
        val actual = requireNotNull(biblioteca.cuadernos[id]) { "El cuaderno no existe." }
        val nuevo = cambio(actual)
        if (nuevo != actual) guardar(biblioteca.copy(cuadernos = biblioteca.cuadernos + (id to tocar(nuevo))))
    }

    private fun cambiarPagina(id: String, cambio: (PaginaGuardada) -> PaginaGuardada) {
        val actual = pagina(id)
        val nueva = cambio(actual)
        if (nueva != actual) guardar(biblioteca.copy(paginas = biblioteca.paginas + (id to tocar(nueva))))
    }

    /** Inserta la página y renumera solo las que cambian de lugar. */
    private fun colocar(p: PaginaGuardada, posicion: Int): Map<String, PaginaGuardada> {
        val otras = biblioteca.paginasDe(p.cuadernoId).filter { it.id != p.id }.toMutableList()
        otras.add(posicion.coerceIn(0, otras.size), p)
        return otras.mapIndexedNotNull { i, q ->
            when {
                q.id == p.id -> p.copy(orden = i)
                q.orden != i -> tocar(q).copy(orden = i)
                else -> null
            }
        }.associateBy { it.id }
    }

    private fun sitio(carpetaId: String?) =
        carpetaId.takeIf { it in biblioteca.carpetas && biblioteca.carpetaVisible(it) }

    private fun exigirCarpeta(id: String?) =
        require(id == null || sitio(id) != null) { "La carpeta no existe o está en la papelera." }

    private fun exigirCuaderno(id: String) =
        require(biblioteca.cuadernos[id]?.let(biblioteca::visible) == true) { "El cuaderno no existe o está en la papelera." }

    private fun limpiar(nombre: String) =
        nombre.trim().take(200).also { require(it.isNotEmpty()) { "Falta el nombre." } }

    private fun <T : Ficha> combinar(local: Map<String, T>, remota: Map<String, T>): Map<String, T> =
        (local.keys + remota.keys).associateWith { id ->
            val a = local[id]
            val b = remota[id]
            if (a == null || b == null) return@associateWith (a ?: b)!!
            if (compareValuesBy(b, a, { it.version }, { Instant.parse(it.actualizadoEn) }) > 0) b else a
        }

    private companion object {
        const val PAGINA = ".json.gz"
        const val DIARIO = ".diario"
        const val RECUPERADAS = "recuperadas"
    }
}
