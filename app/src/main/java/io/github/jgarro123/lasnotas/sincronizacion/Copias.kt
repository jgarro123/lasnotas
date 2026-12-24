package io.github.jgarro123.lasnotas.sincronizacion

import io.github.jgarro123.lasnotas.almacen.AlmacenNotas
import io.github.jgarro123.lasnotas.almacen.ArchivoDanado
import io.github.jgarro123.lasnotas.almacen.Biblioteca
import io.github.jgarro123.lasnotas.almacen.Cuaderno
import io.github.jgarro123.lasnotas.almacen.Formato
import io.github.jgarro123.lasnotas.almacen.PaginaGuardada
import io.github.jgarro123.lasnotas.almacen.VersionMasNueva
import io.github.jgarro123.lasnotas.almacen.huella
import java.io.File
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit

/** Qué pasó con la copia con fecha en un ciclo. */
sealed interface Historial {
    data class Hecha(val fecha: Instant, val alerta: Alerta?) : Historial

    /** Hay cambios, pero la última es de hace menos de una hora. */
    data class Reciente(val falta: Duration) : Historial
    data object Igual : Historial

    /** Se detuvo para no estorbar al lápiz. Lo ya subido no se repite, y sin su lista no cuenta como copia. */
    data object Pausada : Historial
    data class NoDisponible(val motivo: RemotoNoDisponible.Motivo) : Historial
    data class Fallida(val avisos: List<String>) : Historial
}

/** Entre una copia y la siguiente falta más de lo normal. No borra ni detiene nada: solo se avisa. */
data class Alerta(
    /** La última copia que lo tenía. */
    val buena: Instant,
    /** Tenían algo escrito y ahora están vacías, casi vacías o no se pueden leer. */
    val vaciadas: Int,
    /** Ya no están ni en la papelera. La app nunca hace eso: es un fallo. */
    val desaparecidas: Int,
    /** Cuántas menos se ven, si son muchas. */
    val menos: Int,
)

/**
 * Las copias con fecha: cómo eran las notas en un momento, sin que nada posterior las toque.
 *
 * ```
 * copias/contenido/{sha256}.json.gz   una página o la lista de páginas de un cuaderno, una sola vez
 * copias/lista/{fecha}….json.gz       qué contenidos forman una copia; sube al final
 * ```
 *
 * El nombre de un contenido es su huella, así que lo que no cambió no se vuelve a subir y nunca hace falta
 * reemplazar un archivo. Los PDF importados y las imágenes ya se guardan así y no cambian: aquí solo se mencionan.
 */
class Copias(
    private val almacen: AlmacenNotas,
    private val remoto: AlmacenRemoto,
    private val archivoIndice: File,
    private val reloj: () -> Instant = Instant::now,
    private val puedeSeguir: () -> Boolean = { true },
    /** Se llama antes de traer unas páginas: ver [Sincronizador.olvidar]. */
    private val olvidar: (Collection<String>) -> Unit = {},
) {
    private class Interrumpida : Exception()

    /** Pocos la primera vez: casi siempre cambian dos o tres páginas. Los que sobran no cuestan nada. */
    private val libres = ArrayDeque<String>()
    private var tanda = 10

    /** Los contenidos que ya están en Drive e intactos, por su huella. */
    private class Guardados(existentes: List<ArchivoRemoto>) {
        val ids = HashMap<String, String>()

        init {
            for (a in existentes) RutasCopia.huellaDe(a.ruta)?.let { if (it == a.huella) ids.putIfAbsent(it, a.id) }
        }
    }

    // --- Hacerlas ---

    /**
     * Hace una copia si algo cambió y la última tiene más de una hora.
     *
     * @param conocida la huella de una página que ya se sabe, para no leerlas todas del disco.
     */
    fun hacer(biblioteca: Biblioteca, existentes: List<ArchivoRemoto>, conocida: (PaginaGuardada) -> String?): Historial {
        val anterior = existentes.mapNotNull(RutasCopia::listaDe).maxByOrNull { it.fecha }
        if (anterior == null && biblioteca.cuadernos.isEmpty() && biblioteca.paginas.isEmpty()) return Historial.Igual
        val indice = IndiceCopias(archivoIndice)
        val marca = EstadoCopia.marcaDe(biblioteca, emptySet())
        val guardados = Guardados(existentes)
        // Si alguien borró o alteró un contenido en Drive, se repone aunque aquí no haya cambiado nada.
        val enteros = indice.paginas.values.all { it in guardados.ids }
        if (anterior != null && anterior.raiz == indice.raiz && marca == indice.marca && enteros) return Historial.Igual
        val ahora = reloj().truncatedTo(ChronoUnit.SECONDS)
        if (anterior != null) {
            // Una con fecha futura, por un reloj mal puesto, no debe detener las siguientes.
            val pasado = Duration.between(anterior.fecha, ahora)
            if (!pasado.isNegative && pasado < CADA) return Historial.Reciente(CADA - pasado)
        }
        return try {
            hacer(biblioteca, guardados, conocida, indice, marca, ahora, anterior)
        } catch (_: Interrumpida) {
            Historial.Pausada
        } catch (e: RemotoNoDisponible) {
            Historial.NoDisponible(e.motivo)
        } catch (e: IOException) {
            Historial.Fallida(listOf("La copia con fecha no se pudo completar: ${e.message}"))
        }
    }

    private fun hacer(
        biblioteca: Biblioteca,
        guardados: Guardados,
        conocida: (PaginaGuardada) -> String?,
        indice: IndiceCopias,
        marca: String?,
        ahora: Instant,
        anterior: CopiaFechada?,
    ): Historial {
        val huellas = HashMap<String, String>()
        val conflictos = HashMap<String, String>()
        val cuadernos = try {
            for (p in biblioteca.paginas.values) if (p.versionContenido > 0) subirPagina(p, guardados, conocida(p), indice)?.let { huellas[p.id] = it }
            for ((nombre, archivo) in almacen.conflictos()) {
                val datos = archivo.readBytes()
                conflictos[nombre] = subir(huella(datos), guardados) { datos }
            }
            cuadernosDe(biblioteca, huellas) { if (!puedeSeguir()) throw Interrumpida() }.map { (enLista, datos) ->
                subir(enLista.huella, guardados) { datos }
                enLista
            }
        } finally {
            // Contar lo escrito exige abrir cada página: si se corta, que no haya que repetirlo.
            indice.guardar()
        }
        val lista = ListaCopia(ahora, Biblioteca(carpetas = biblioteca.carpetas), cuadernos, conflictos)
        val raiz = raizDe(lista)
        val visibles = biblioteca.cuadernos.values.filter(biblioteca::visible)
        val paginas = visibles.sumOf { biblioteca.paginasDe(it.id).size }
        val alerta = anterior?.let { alerta(biblioteca, huellas, indice, it, paginas) }
        if (anterior?.raiz != raiz) {
            if (!puedeSeguir()) throw Interrumpida()
            val ruta = RutasCopia.lista(ahora, raiz, visibles.size, paginas)
            enviar(ruta, "Copia ${ruta.substringAfterLast('/').take(16).replace('T', ' ')} UTC.json.gz", FormatoCopia.lista(lista))
        }
        indice.raiz = raiz
        indice.marca = marca
        indice.paginas = huellas
        indice.cuantos.keys.retainAll(huellas.values.toSet())
        indice.guardar()
        return if (anterior?.raiz == raiz) Historial.Igual else Historial.Hecha(ahora, alerta)
    }

    /** Null si la página debería tener contenido y no está en la tableta. */
    private fun subirPagina(p: PaginaGuardada, guardados: Guardados, conocida: String?, indice: IndiceCopias): String? {
        if (conocida != null && conocida in guardados.ids) return conocida
        if (!puedeSeguir()) throw Interrumpida()
        // Se copian los bytes tal como están, aunque no se entiendan: una página dañada no debe impedir las demás copias.
        val datos = almacen.paginaLista(p.id)?.datos ?: return null
        val huella = huella(datos)
        try {
            indice.cuantos[huella] = Formato.leerPagina(datos).let { it.trazos.size + it.objetos.size }
        } catch (_: ArchivoDanado) {
            indice.cuantos[huella] = IndiceCopias.DANADA
        } catch (_: VersionMasNueva) {
        }
        return subir(huella, guardados) { datos }
    }

    private fun subir(huella: String, guardados: Guardados, datos: () -> ByteArray): String {
        if (huella in guardados.ids) return huella
        if (!puedeSeguir()) throw Interrumpida()
        guardados.ids[huella] = enviar(RutasCopia.contenido(huella), "$huella.json.gz", datos())
        return huella
    }

    /** Siempre con un id nuevo: aquí nunca se reemplaza nada. */
    private fun enviar(ruta: String, nombre: String, datos: ByteArray): String {
        if (libres.isEmpty()) libres += remoto.reservarIds(tanda).also { tanda = 100 }
        val id = libres.removeFirst()
        if (remoto.guardar(id, ruta, nombre, datos).huella != huella(datos)) throw ErrorRemoto("Drive no confirmó un archivo.")
        return id
    }

    private fun cuadernosDe(b: Biblioteca, huellas: Map<String, String>, antesDeCada: () -> Unit = {}): List<Pair<CuadernoEnLista, ByteArray>> {
        val paginas = b.paginas.values.groupBy { it.cuadernoId }
        return (b.cuadernos.keys + paginas.keys).sorted().map { id ->
            antesDeCada()
            // Una página sin cuaderno no debería existir. Si existe, también se copia.
            val cuaderno = b.cuadernos[id] ?: Cuaderno(id, "Sin cuaderno", null, paginas.getValue(id).first().creadoEn)
            val suyas = paginas[id].orEmpty().sortedBy { it.id }
            val datos = FormatoCopia.cuaderno(
                CuadernoCopiado(
                    Biblioteca(cuadernos = mapOf(id to cuaderno), paginas = suyas.associateBy { it.id }),
                    suyas.mapNotNull { p -> huellas[p.id]?.let { p.id to it } }.toMap(),
                ),
            )
            CuadernoEnLista(id, cuaderno.nombre, suyas.count { it.borradoEn == null }, !b.visible(cuaderno), huella(datos)) to datos
        }
    }

    /** No cuenta la fecha: dos copias con lo mismo son la misma. */
    private fun raizDe(l: ListaCopia) =
        huella(FormatoCopia.lista(ListaCopia(Instant.EPOCH, l.carpetas, l.cuadernos, l.conflictos))).take(12)

    private fun alerta(b: Biblioteca, huellas: Map<String, String>, indice: IndiceCopias, anterior: CopiaFechada, visibles: Int): Alerta? {
        var vaciadas = 0
        var desaparecidas = 0
        for ((id, antes) in indice.paginas) {
            val ficha = b.paginas[id]
            val ahora = huellas[id]
            if (ficha == null || ahora == null) {
                desaparecidas++
                continue
            }
            if (ahora == antes || ficha.borradoEn != null) continue
            val tenia = indice.cuantos[antes] ?: continue
            val tiene = indice.cuantos[ahora] ?: continue
            if (tenia >= MINIMO && tiene * 10 <= tenia || tenia >= 0 && tiene == IndiceCopias.DANADA) vaciadas++
        }
        // Lo que se manda a la papelera es normal; que de una vez falte una cuarta parte, no.
        val menos = (anterior.paginas - visibles).takeIf { it >= 10 && it * 4 >= anterior.paginas } ?: 0
        return if (vaciadas + desaparecidas + menos == 0) null else Alerta(anterior.fecha, vaciadas, desaparecidas, menos)
    }

    // --- Volver a una ---

    /** Un cuaderno de una copia, comparado con el de ahora. */
    data class Opcion(val cuaderno: CuadernoEnLista, val estado: Estado) {
        enum class Estado { IGUAL, DISTINTO, NO_ESTA }
    }

    class Vista internal constructor(val copia: CopiaFechada, internal val lista: ListaCopia, val opciones: List<Opcion>)

    /** De la más reciente a la más antigua. */
    fun lista(): List<CopiaFechada> = remoto.listar().mapNotNull(RutasCopia::listaDe).sortedByDescending { it.fecha }

    /** Qué había en una copia. Solo baja su lista. */
    fun mirar(copia: CopiaFechada): Vista {
        val lista = FormatoCopia.leerLista(remoto.leer(copia.id))
        almacen.consolidarTodo()
        val ahora = almacen.biblioteca
        // Se escribe lo de ahora igual que en una copia: si la huella coincide, no hay nada que traer.
        val ids = lista.cuadernos.mapTo(HashSet()) { it.id }
        val actuales = Biblioteca(
            carpetas = ahora.carpetas, cuadernos = ahora.cuadernos.filterKeys { it in ids }, paginas = ahora.paginas.filterValues { it.cuadernoId in ids },
        )
        val huellas = actuales.paginas.values.filter { it.versionContenido > 0 }.associate { it.id to almacen.huellaPagina(it.id) }.filterValues { it.isNotEmpty() }
        val deAhora = cuadernosDe(actuales, huellas).associate { (c, _) -> c.id to c.huella }
        return Vista(
            copia, lista,
            lista.cuadernos.sortedBy { it.nombre.lowercase() }.map {
                val estado = when (deAhora[it.id]) {
                    null -> Opcion.Estado.NO_ESTA
                    // El mismo, pero hoy está en la papelera o dentro de una carpeta que lo está.
                    it.huella -> if (!it.enPapelera && ahora.cuadernos[it.id]?.let(ahora::visible) != true) Opcion.Estado.DISTINTO else Opcion.Estado.IGUAL
                    else -> Opcion.Estado.DISTINTO
                }
                Opcion(it, estado)
            },
        )
    }

    /** [carpetaId]: donde quedó todo. [faltan]: hojas cuyo contenido no se pudo bajar. */
    class Traida(val carpetaId: String, val cuadernos: Int, val paginas: Int, val faltan: Int, val avisos: List<String>)

    /**
     * Trae unos cuadernos de una copia a una carpeta nueva. No cambia ni tapa nada de lo que hay: lo que todavía
     * existe entra como un cuaderno aparte. Si se corta, no queda nada a medias.
     *
     * @throws RemotoNoDisponible sin haber cambiado nada.
     */
    fun traer(vista: Vista, elegidos: Set<String>, nombreCarpeta: String): Traida {
        val existentes = remoto.listar()
        val guardados = Guardados(existentes)
        fun bajar(huella: String?): ByteArray? {
            val id = guardados.ids[huella ?: return null] ?: return null
            return try {
                remoto.leer(id).takeIf { huella(it) == huella }
            } catch (_: ErrorRemoto) {
                null
            }
        }

        val avisos = ArrayList<String>()
        val huellas = HashMap<String, String>()
        val cuadernos = vista.lista.cuadernos.filter { it.id in elegidos }.mapNotNull { c ->
            val datos = bajar(c.huella)
            if (datos == null) {
                avisos += "Falta la lista de páginas de «${c.nombre}» en Drive. No se pudo traer."
                return@mapNotNull null
            }
            val copiado = FormatoCopia.leerCuaderno(datos)
            huellas += copiado.huellas
            copiado.biblioteca
        }
        if (cuadernos.isEmpty()) throw ErrorRemoto(avisos.firstOrNull() ?: "No hay ningún cuaderno elegido.")

        val porRuta = existentes.groupBy { it.ruta }
        // Una página que aquí ya no existe vuelve con su id, y al sincronizar reemplazará a la que Drive tenga ahora.
        // Si esa es otra y no está en ninguna copia, se guarda antes con las que pierden al combinar.
        val ausentes = cuadernos.flatMap { it.paginas.keys }.filter { it !in almacen.biblioteca.paginas }
        for (id in ausentes) {
            val actual = porRuta[Rutas.trazos(id)]?.firstOrNull() ?: continue
            if (actual.huella != huellas[id] && actual.huella !in guardados.ids) {
                almacen.guardarConflicto("$id-${actual.huella.take(12)}.json.gz", remoto.leer(actual.id))
            }
        }
        olvidar(ausentes)
        val traido = almacen.incorporarCopia(nombreCarpeta, vista.lista.carpetas.carpetas, cuadernos) { bajar(huellas[it.id]) }

        // Después de la biblioteca, como al recuperar: si se corta aquí, los originales ya tienen quien los mencione.
        fun original(ruta: String, huella: String, incorporar: ((File) -> Unit) -> Unit): Boolean {
            val archivo = porRuta[ruta]?.find { it.huella == huella } ?: return false
            return try {
                incorporar { remoto.bajar(archivo.id, it) }
                true
            } catch (_: IOException) {
                false
            } catch (_: ArchivoDanado) {
                false
            }
        }
        val pdf = traido.paginas.mapNotNullTo(HashSet()) { it.fondo?.documentoId }.filter { almacen.documento(it) == null }
        val fotos = traido.imagenes.filter { almacen.imagen(it) == null }
        val sinPdf = pdf.count { id -> !original(Rutas.documento(id), id) { almacen.incorporarDocumento(id, it) } }
        val sinFoto = fotos.count { n -> !original(Rutas.imagen(n), n.substringBefore('.')) { almacen.incorporarImagen(n, it) } }
        if (sinPdf > 0) avisos += "Faltan $sinPdf PDF originales. Al importar de nuevo el mismo PDF, reaparecen."
        if (sinFoto > 0) avisos += "Faltan $sinFoto imágenes. Al insertar de nuevo la misma foto, reaparecen."
        try {
            for ((nombre, huella) in vista.lista.conflictos) {
                if (!almacen.tieneConflicto(nombre)) bajar(huella)?.let { almacen.guardarConflicto(nombre, it) }
            }
        } catch (_: IOException) { // lo elegido ya está a salvo; esto sigue en Drive
        }
        return Traida(traido.carpetaId, cuadernos.size, traido.paginas.size, traido.faltan, avisos)
    }

    private companion object {
        val CADA: Duration = Duration.ofHours(1)

        /** Con menos trazos que esto, vaciar una hoja no llama la atención. */
        const val MINIMO = 20
    }
}
