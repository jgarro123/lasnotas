package io.github.jgarro123.lasnotas.almacen

import java.io.File
import java.io.IOException
import java.io.InputStream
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
 * raiz/importadas/{id}.json.gz    las que llegaron en un paquete y siguen igual; no van en la copia de Android
 * raiz/documentos/{sha256}.pdf    los PDF importados, sin modificar (ver [Documentos])
 * raiz/imagenes/{sha256}.jpg      las imágenes insertadas, sin modificar (o .png, .webp…)
 * raiz/conflictos/                contenidos que perdieron al combinar copias; nunca se borran
 * raiz/importacion/               hojas de un paquete todavía sin cuaderno (ver [ImportadorPaquete])
 * raiz/restauracion/              hojas de una copia con fecha todavía sin cuaderno (ver [incorporarCopia])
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
    /** Mide las páginas de un PDF. Sin él no se puede importar. */
    private val lectorPdf: LectorPdf? = null,
    espacioLibre: () -> Long = raiz::espacioLibre,
    /** Comprueba las imágenes. Sin él no se pueden insertar. */
    private val lectorImagen: LectorImagen? = null,
) {
    private val archivoBiblioteca = File(raiz, "biblioteca.json")
    private val archivoAnterior = File(raiz, "biblioteca.anterior.json")
    private val carpetaPaginas = File(raiz, "paginas")
    private val carpetaImportadas = File(raiz, "importadas")
    private val carpetaImportacion = File(raiz, "importacion")
    private val tandaEnCurso = File(carpetaImportacion, "en-curso")
    private val carpetaRestauracion = File(raiz, "restauracion")
    private val copiaEnCurso = File(carpetaRestauracion, "en-curso")
    private val carpetaConflictos = File(raiz, "conflictos")
    private val documentos = Documentos(File(raiz, "documentos"), espacioLibre)

    private val imagenes = Documentos(File(raiz, "imagenes"), espacioLibre, extension = "", maximo = MAXIMO_IMAGEN)

    /** Para las pruebas: se llama después de cada paso de [incorporarTanda] y de guardar una hoja, donde se podría apagar la tableta. */
    internal var alDarPaso: () -> Unit = {}

    /** Páginas cuyo archivo ya avisa de que tienen objetos: ver [anotar]. */
    private val marcadas = HashSet<String>()

    /** Alguna biblioteca estaba dañada: puede faltar en ella algo que sí se llegó a guardar. */
    private var bibliotecaDanada = false

    /** Originales con páginas rescatadas: pueden faltar las demás. */
    private val porCompletar = HashSet<String>()

    @Volatile
    var biblioteca = Biblioteca()
        private set

    /** Problemas encontrados al abrir. Nada de lo que mencionan se ha borrado. */
    val avisos: List<String>

    init {
        Formato.identificador(dispositivoId)
        avisos = buildList {
            biblioteca = cargarBiblioteca(this).preparada()
            listOf(raiz, carpetaPaginas, carpetaImportadas).flatMap { it.listFiles().orEmpty().toList() }
                .filter { it.name.endsWith(TEMPORAL) }.forEach { it.delete() }
            deshacerTanda()
            deshacerCopia()
            documentos.ordenar(documentosEnUso(), conservarTodo = bibliotecaDanada)
            addAll(rescatarHuerfanas())
            addAll(revisarDocumentos())
            avisarSinContenido()?.let(::add)
            terminarPendientes(this)
            // Al final: una imagen recién insertada puede estar mencionada solo en un diario.
            imagenes.ordenar(imagenesEnUso(), conservarTodo = bibliotecaDanada || hayDiariosSinLeer())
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
    fun crearCuaderno(nombre: String, en: String? = null, papel: Papel = Papel.BLANCA): Cuaderno {
        exigirCarpeta(en)
        val nuevo = Cuaderno(nuevoId(), limpiar(nombre), en, ahora(), papel = papel.visible.takeUnless { it.esBlanca })
        guardar(biblioteca.copy(cuadernos = biblioteca.cuadernos + (nuevo.id to nuevo)))
        return nuevo
    }

    @Synchronized
    fun renombrarCarpeta(id: String, nombre: String) = cambiarCarpeta(id) { it.copy(nombre = limpiar(nombre)) }

    @Synchronized
    fun renombrarCuaderno(id: String, nombre: String) = cambiarCuaderno(id) { it.copy(nombre = limpiar(nombre)) }

    fun moverCarpeta(id: String, a: String?) {
        mover(mapOf(id to a))
    }

    fun moverCuaderno(id: String, a: String?) {
        mover(mapOf(id to a))
    }

    /**
     * Lleva cada carpeta o cuaderno a la carpeta que se indica (null: la raíz). Es un solo guardado: se mueven todos o
     * ninguno. Lo que ya estaba en su sitio no cambia.
     *
     * @return dónde estaba lo que se movió. Con eso mismo se deshace.
     */
    @Synchronized
    fun mover(destinos: Map<String, String?>): Map<String, String?> {
        val b = biblioteca
        val antes = LinkedHashMap<String, String?>()
        val carpetas = HashMap<String, Carpeta>()
        val cuadernos = HashMap<String, Cuaderno>()
        for ((id, a) in destinos) {
            exigirCarpeta(a)
            val carpeta = b.carpetas[id]
            val cuaderno = b.cuadernos[id]
            require((carpeta ?: cuaderno)?.let { it.borradoEn == null } == true) { "Algo de lo elegido ya no está. No se movió nada." }
            val desde = if (carpeta != null) carpeta.carpetaId else cuaderno?.carpetaId
            if (desde == a) continue
            antes[id] = desde
            if (carpeta != null) carpetas[id] = tocar(carpeta).copy(carpetaId = a)
            else if (cuaderno != null) cuadernos[id] = tocar(cuaderno).copy(carpetaId = a)
        }
        if (antes.isEmpty()) return antes
        val nueva = b.copy(carpetas = b.carpetas + carpetas, cuadernos = b.cuadernos + cuadernos)
        // El camino hasta la raíz se detiene al repetirse: si aún queda carpeta por encima, es un círculo.
        require(carpetas.keys.none { nueva.ruta(it).last().carpetaId in nueva.carpetas }) { "Una carpeta no puede ir dentro de sí misma." }
        guardar(nueva)
        return antes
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

    /**
     * Abre la hoja que pide MI lector o la crea. Las carpetas que falten, el cuaderno y su primera página
     * se guardan de una sola vez: un corte no puede dejar un cuaderno sin páginas. Si ya existe, no
     * cambia su nombre ni su carpeta.
     *
     * @param crear aunque MI lector diga que ya la había visto.
     * @param restaurar lo que haga falta de la papelera. Nunca se crea otra en su lugar.
     */
    @Synchronized
    fun abrirNota(p: PeticionNota, crear: Boolean = false, restaurar: Boolean = false): NotaPedida {
        val b = biblioteca
        val cuaderno = b.cuadernos[p.cuadernoId]
        if (cuaderno == null && p.yaVista && !crear) return NotaPedida.Desaparecida

        val faltan = if (cuaderno == null) p.carpetas.takeWhile { it.first !in b.carpetas } else emptyList()
        val ruta = b.ruta(if (cuaderno == null) p.carpetas.getOrNull(faltan.size)?.first else cuaderno.carpetaId)
        val activas = b.paginasDe(p.cuadernoId)
        val borradas = b.paginas.values.filter { it.cuadernoId == p.cuadernoId && it.borradoEn != null }
        val sinHojas = activas.isEmpty() && borradas.isNotEmpty()
        val oculta = cuaderno?.borradoEn != null || ruta.any { it.borradoEn != null }
        if ((oculta || sinHojas) && !restaurar) return NotaPedida.EnPapelera(nueva = cuaderno == null)
        if (!oculta && activas.isNotEmpty()) return NotaPedida.Lista(activas.last().id)

        val momento = ahora()
        val nuevas = faltan.mapIndexed { i, (id, nombre) -> Carpeta(id, limpiar(nombre), p.carpetas.getOrNull(i + 1)?.first, momento) }
        val devueltas = ruta.filter { it.borradoEn != null }.map { tocar(it).copy(borradoEn = null) }
        val abierto = when {
            cuaderno == null -> Cuaderno(p.cuadernoId, limpiar(p.nombre), p.carpetas.first().first, momento)
            cuaderno.borradoEn != null -> tocar(cuaderno).copy(borradoEn = null)
            else -> cuaderno
        }
        val paginas = when {
            sinHojas -> borradas.map { tocar(it).copy(borradoEn = null) }
            activas.isEmpty() -> listOf(PaginaGuardada(nuevoId(), p.cuadernoId, orden = 0, creadoEn = momento))
            else -> emptyList()
        }
        guardar(
            b.copy(
                carpetas = b.carpetas + (nuevas + devueltas).associateBy { it.id },
                cuadernos = b.cuadernos + (abierto.id to abierto),
                paginas = b.paginas + paginas.associateBy { it.id },
            ),
        )
        return NotaPedida.Lista(biblioteca.paginasDe(p.cuadernoId).last().id)
    }

    // --- Páginas ---

    /** Crea una página en [posicion], o al final si no se indica. Con [papel] null usa el de su cuaderno. */
    @Synchronized
    fun crearPagina(cuadernoId: String, posicion: Int = Int.MAX_VALUE, papel: Papel? = null): PaginaGuardada =
        crear(nuevoId(), cuadernoId, posicion, papel)

    /** Crea al final la página que ya se estaba viendo con ese [id]. Si ya existe, no hace nada. */
    @Synchronized
    fun estrenarPagina(id: String, cuadernoId: String, papel: Papel) {
        if (id !in biblioteca.paginas) crear(Formato.identificador(id), cuadernoId, Int.MAX_VALUE, papel)
    }

    private fun crear(id: String, cuadernoId: String, posicion: Int, papel: Papel?): PaginaGuardada {
        exigirCuaderno(cuadernoId)
        val nueva = PaginaGuardada(id, cuadernoId, orden = 0, creadoEn = ahora(), papel = papel?.let { excepcion(it, cuadernoId) })
        guardar(biblioteca.copy(cuadernos = conHojasPropias(cuadernoId), paginas = biblioteca.paginas + colocar(nueva, posicion)))
        return biblioteca.paginas.getValue(nueva.id)
    }

    @Synchronized
    fun moverPagina(id: String, cuadernoId: String, posicion: Int = Int.MAX_VALUE) {
        exigirCuaderno(cuadernoId)
        val actual = pagina(id)
        // Conserva su aspecto aunque el cuaderno nuevo tenga otro tipo de hoja.
        exigirContenido(actual)
        traer(id) // fuera de su cuaderno ya no se sabría que se puede reponer
        guardar(biblioteca.copy(paginas = biblioteca.paginas + colocar(enCuaderno(actual, cuadernoId), posicion)))
    }

    private fun enCuaderno(p: PaginaGuardada, cuadernoId: String) =
        tocar(p).copy(cuadernoId = cuadernoId, papel = excepcion(biblioteca.papelDe(p), cuadernoId))

    /** Dónde estaba una hoja que se pasó a otro cuaderno: lo que hace falta para devolverla. */
    class LugarDePagina(val paginaId: String, val cuadernoId: String, val orden: Int)

    /**
     * Pasa una hoja al final de otro cuaderno. Solo cambia su ficha: las demás hojas de los dos cuadernos no se tocan.
     * Las de MI lector no salen ni entra ninguna: el libro busca sus enlaces en su cuaderno y ve todo lo que hay en él.
     */
    @Synchronized
    fun pasarPagina(id: String, cuadernoId: String): LugarDePagina {
        exigirCuaderno(cuadernoId)
        val actual = pagina(id)
        require(actual.borradoEn == null) { "La página está en la papelera." }
        require(actual.cuadernoId != cuadernoId) { "La página ya está en ese cuaderno." }
        require(!esEnlazado(actual.cuadernoId) && !esEnlazado(cuadernoId)) { "Las hojas de MI lector se quedan en su cuaderno." }
        exigirContenido(actual)
        traer(id)
        // Detrás también de las de la papelera: si vuelven, no se mezclan con ella.
        val orden = (biblioteca.paginas.values.filter { it.cuadernoId == cuadernoId }.maxOfOrNull { it.orden } ?: -1) + 1
        guardar(biblioteca.copy(paginas = biblioteca.paginas + (id to enCuaderno(actual, cuadernoId).copy(orden = orden))))
        return LugarDePagina(id, actual.cuadernoId, actual.orden)
    }

    /** Deshace [pasarPagina]. Si entre tanto otra hoja ocupó su número, entra justo antes que ella. */
    @Synchronized
    fun devolverPagina(lugar: LugarDePagina) {
        exigirCuaderno(lugar.cuadernoId)
        val actual = pagina(lugar.paginaId)
        exigirContenido(actual)
        val vuelta = enCuaderno(actual, lugar.cuadernoId)
        val hojas = biblioteca.paginasDe(lugar.cuadernoId).filter { it.id != actual.id }
        val cambios = if (hojas.none { it.orden == lugar.orden }) mapOf(actual.id to vuelta.copy(orden = lugar.orden))
        else colocar(vuelta, hojas.count { it.orden < lugar.orden })
        guardar(biblioteca.copy(paginas = biblioteca.paginas + cambios))
    }

    @Synchronized
    fun borrarPagina(id: String) = cambiarPagina(id) { it.copy(borradoEn = it.borradoEn ?: ahora()) }

    /** Una sola escritura de la biblioteca. No se abren ni se vuelven a guardar los archivos de las hojas. */
    @Synchronized
    internal fun organizarPaginas(cuadernoId: String, inicial: List<String>, orden: List<String>, quitar: Set<String>) {
        exigirCuaderno(cuadernoId)
        val hojas = biblioteca.paginasDe(cuadernoId)
        require(hojas.map { it.id } == inicial) { "El cuaderno cambió. Vuelve a abrir Organizar páginas." }
        val ids = orden.toSet()
        require(ids.size == orden.size && ids.none { it in quitar } && ids + quitar == inicial.toSet()) {
            "El orden no coincide con las páginas de este cuaderno."
        }
        if (orden == inicial) return
        // Conserva los huecos de las eliminadas para que restaurarlas no desplace las demás.
        val huecos = hojas.filterNot { it.id in quitar }
        var anterior = -1
        val cambios = mutableMapOf<String, PaginaGuardada>()
        for ((i, id) in orden.withIndex()) {
            val hoja = pagina(id)
            val puesto = maxOf(huecos[i].orden, anterior + 1)
            if (hoja.orden != puesto) cambios[id] = tocar(hoja).copy(orden = puesto)
            anterior = puesto
        }
        for (id in quitar) cambios[id] = tocar(pagina(id)).copy(borradoEn = ahora())
        guardar(biblioteca.copy(paginas = biblioteca.paginas + cambios))
    }

    @Synchronized
    fun restaurarPagina(id: String) {
        exigirCuaderno(pagina(id).cuadernoId)
        cambiarPagina(id) { it.copy(borradoEn = null) }
    }

    // --- Tipo de hoja ---

    @Synchronized
    fun cambiarPapel(paginaId: String, papel: Papel) =
        cambiarPagina(paginaId) { it.copy(papel = excepcion(papel, it.cuadernoId)) }

    /** Lo cambia en todas sus páginas, también en las que tenían otro y en las de la papelera. */
    @Synchronized
    fun cambiarPapelDelCuaderno(cuadernoId: String, papel: Papel) {
        val actual = requireNotNull(biblioteca.cuadernos[cuadernoId]) { "El cuaderno no existe." }
        val nuevo = actual.copy(papel = papel.visible.takeUnless { it.esBlanca })
        val excepciones = biblioteca.paginas.values.filter { it.cuadernoId == cuadernoId && it.papel != null }
        if (nuevo == actual && excepciones.isEmpty()) return
        guardar(
            biblioteca.copy(
                cuadernos = if (nuevo == actual) biblioteca.cuadernos else biblioteca.cuadernos + (cuadernoId to tocar(nuevo)),
                paginas = biblioteca.paginas + excepciones.associate { it.id to tocar(it).copy(papel = null) },
            ),
        )
    }

    /** Lo que debe guardar una página para verse así: nada, si su cuaderno ya es igual. */
    private fun excepcion(papel: Papel, cuadernoId: String): Papel? {
        val delCuaderno = biblioteca.cuadernos[cuadernoId]?.papel ?: Papel.BLANCA
        return papel.visible.takeUnless { it == delCuaderno.visible }
    }

    // --- Ampliar ---

    /**
     * Cambia el espacio añadido a unas páginas, todas en una sola escritura y sin abrir ninguna. Quien achique
     * tiene que haber mirado antes que no quede nada fuera.
     */
    @Synchronized
    fun cambiarMargenes(margenes: Map<String, Margen>) {
        val cambian = margenes.mapNotNull { (id, margen) ->
            biblioteca.paginas[id]?.takeIf { it.margen != margen }?.let { id to tocar(it).copy(margen = margen) }
        }
        if (cambian.isNotEmpty()) guardar(biblioteca.copy(paginas = biblioteca.paginas + cambian))
    }

    /** Falso solo si es seguro que no hay nada: así no se abre una página de un PDF en la que nunca se escribió. */
    @Synchronized
    fun puedeTenerAlgo(paginaId: String) = estaEnDisco(paginaId) || biblioteca.paginas[paginaId]?.let(::sinContenido) == true

    private fun estaEnDisco(paginaId: String) = archivoPagina(paginaId).exists() || archivoDiario(paginaId).exists()

    // --- PDF importados ---

    /**
     * Crea un cuaderno con una página por cada página del PDF. Se puede llamar sin detener lo demás:
     * copiar y medir no bloquean el almacén, solo el paso final. Hasta ese paso no existe el
     * cuaderno; si algo falla o se cancela, no queda nada.
     *
     * No cierra [entrada]. Si no se puede importar, lanza [PdfRechazado].
     */
    fun importarPdf(nombre: String, en: String?, entrada: InputStream, avance: AvanceImportacion = AvanceImportacion()): Cuaderno {
        val copia = documentos.recibir(entrada, avance)
        try {
            return confirmar(copia, null, avance) { medidas -> registrar(nombre, en, copia, medidas) }
        } finally {
            copia.archivo.delete()
        }
    }

    /**
     * Copia un PDF para elegir sus páginas. No cambia ningún cuaderno: eso lo hace [insertarPdf]. Tampoco
     * bloquea el almacén ni cierra [entrada]. Lo devuelto hay que cerrarlo.
     */
    fun prepararPdf(entrada: InputStream, avance: AvanceImportacion = AvanceImportacion()): PdfPreparado {
        val lector = requireNotNull(lectorPdf) { "Falta el lector de PDF." }
        val copia = documentos.recibir(entrada, avance)
        var lista = false
        try {
            val paginas = lector.cuantas(copia.archivo)
            avance.confirmar()
            lista = true
            return PdfPreparado(copia, paginas)
        } finally {
            if (!lista) copia.archivo.delete()
        }
    }

    /**
     * Mete páginas de [pdf] en un cuaderno, seguidas y de una sola vez: si algo falla, no entra ninguna. Van
     * después de la hoja [tras]; si está vacía, ocupan su sitio y ella queda detrás. Si [tras] aún no existe,
     * porque es la hoja nueva del final, van al final. No borra ni cambia el contenido de ninguna otra.
     *
     * Antes hay que guardar lo escrito en [tras]. Las páginas de [cuales] se cuentan desde 0.
     *
     * @return el id de la primera página insertada.
     */
    fun insertarPdf(
        pdf: PdfPreparado, cuadernoId: String, tras: String, cuales: List<Int>, avance: AvanceImportacion = AvanceImportacion(),
    ): String {
        require(cuales.isNotEmpty() && cuales.all { it in 0 until pdf.paginas }) { "Elige al menos una página." }
        if (biblioteca.paginasDe(cuadernoId).size + cuales.size > MAXIMO_PAGINAS) throw PdfRechazado(PdfRechazado.Motivo.CUADERNO_LLENO)
        return confirmar(pdf.copia, cuales, avance) { medidas -> insertar(pdf.copia, cuadernoId, tras, cuales, medidas) }
    }

    /** Mide las páginas y, si no se cancela, las guarda con [guardar]. Lo que mide no bloquea el almacén. */
    private fun <R> confirmar(copia: Documentos.Copia, cuales: List<Int>?, avance: AvanceImportacion, guardar: (List<MedidaPdf>) -> R): R {
        val lector = requireNotNull(lectorPdf) { "Falta el lector de PDF." }
        try {
            val medidas = lector.medidas(copia.archivo, cuales, avance::alMedir)
            avance.confirmar()
            return guardar(medidas)
        } catch (e: IOException) {
            if (e is PdfRechazado) throw e
            throw PdfRechazado(if (documentos.hayEspacio()) PdfRechazado.Motivo.SIN_GUARDAR else PdfRechazado.Motivo.SIN_ESPACIO, e)
        }
    }

    @Synchronized
    private fun insertar(copia: Documentos.Copia, cuadernoId: String, tras: String, cuales: List<Int>, medidas: List<MedidaPdf>): String {
        exigirCuaderno(cuadernoId)
        val i = biblioteca.paginasDe(cuadernoId).indexOfFirst { it.id == tras }
        val posicion = if (i < 0) Int.MAX_VALUE else if (estaVacia(tras)) i else i + 1
        val nuevas = paginasDe(copia, cuales, medidas, cuadernoId, ahora())
        guardarConPdf(copia, biblioteca.copy(cuadernos = conHojasPropias(cuadernoId), paginas = biblioteca.paginas + colocar(nuevas, posicion)))
        return nuevas.first().id
    }

    /** Una hoja nueva también nace con la versión 1. En un cuaderno importado, el cambio se anota en él: ya no está intacto. */
    private fun conHojasPropias(cuadernoId: String): Map<String, Cuaderno> {
        val cuaderno = biblioteca.cuadernos.getValue(cuadernoId)
        return if (cuadernoId.startsWith(IMPORTADO) && cuaderno.version <= 1) biblioteca.cuadernos + (cuadernoId to tocar(cuaderno).copy(version = 2)) else biblioteca.cuadernos
    }

    /** Si no se puede leer, no lo está: ante la duda se trata como escrita. */
    private fun estaVacia(paginaId: String): Boolean = try {
        val p = leerPagina(paginaId)
        p.fondo == null && p.trazos.isEmpty() && p.objetos.isEmpty() && diario(paginaId).leer().danadas == 0
    } catch (_: IOException) {
        false
    } catch (_: ArchivoDanado) {
        false
    } catch (_: VersionMasNueva) {
        false
    } catch (_: SinContenido) {
        false
    }

    private fun paginasDe(copia: Documentos.Copia, cuales: List<Int>, medidas: List<MedidaPdf>, cuadernoId: String, momento: String) =
        cuales.mapIndexed { i, numero ->
            val (ancho, alto) = medidas[i].enUnidades()
            PaginaGuardada(nuevoId(), cuadernoId, i, creadoEn = momento, ancho = ancho, alto = alto, fondo = Fondo(copia.id, numero))
        }

    /** Guarda el original y la biblioteca que lo menciona, o ninguno de los dos. */
    private fun guardarConPdf(copia: Documentos.Copia, nueva: Biblioteca) {
        val esNuevo = documentos.preparar(copia)
        try {
            guardar(nueva)
        } catch (e: Exception) {
            if (esNuevo) documentos.deshacer(copia.id)
            throw e
        }
        documentos.confirmar(copia.id)
    }

    /** Guardar la biblioteca es lo que confirma la importación: antes no hay cuaderno, después está completo. */
    @Synchronized
    private fun registrar(nombre: String, en: String?, copia: Documentos.Copia, medidas: List<MedidaPdf>): Cuaderno {
        val cuaderno = Cuaderno(nuevoId(), limpiar(nombre.ifBlank { "PDF importado" }), sitio(en), ahora())
        val paginas = paginasDe(copia, medidas.indices.toList(), medidas, cuaderno.id, cuaderno.creadoEn)
        guardarConPdf(
            copia,
            biblioteca.copy(
                cuadernos = biblioteca.cuadernos + (cuaderno.id to cuaderno),
                paginas = biblioteca.paginas + paginas.associateBy { it.id },
            ),
        )
        return cuaderno
    }

    /** El PDF original, solo para leer, o null si no está en esta tableta. */
    fun documento(documentoId: String): File? = documentos.archivo(documentoId)

    /** Los originales que usa alguna página, también desde la papelera: ninguno de estos sobra. */
    fun documentosEnUso(): Set<String> = biblioteca.paginas.values.mapNotNullTo(HashSet()) { it.fondo?.documentoId }

    /**
     * Trae un original de Drive. [descargar] lo escribe en el archivo que recibe; solo se acepta si
     * su contenido corresponde al identificador. Si se corta, no queda nada a medias.
     */
    fun incorporarDocumento(documentoId: String, descargar: (File) -> Unit) = documentos.incorporar(documentoId, descargar)

    /**
     * Un original sin ninguna página que lo use significa que se perdió la biblioteca: se vuelven a
     * crear sus páginas en un cuaderno «PDF recuperado».
     */
    @Synchronized
    fun revisarDocumentos(): List<String> {
        val lector = lectorPdf ?: return emptyList()
        val usadas = biblioteca.paginas.values.mapNotNull { it.fondo }.groupBy({ it.documentoId }, { it.pagina })
        return documentos.ids().filter { it !in usadas || it in porCompletar }.mapNotNull { id ->
            val medidas = try {
                lector.medidas(documentos.archivo(id)!!) { _, _ -> }
            } catch (e: IOException) {
                return@mapNotNull "No se pudo recuperar un PDF importado. Su archivo sigue guardado. ${e.message.orEmpty()}"
            }
            val momento = ahora()
            val nuevas = (medidas.indices - usadas[id].orEmpty().toSet()).map { i ->
                val (ancho, alto) = medidas[i].enUnidades()
                PaginaGuardada(
                    "recuperada-${id.take(16)}-$i", cuadernoRecuperado(id), i, creadoEn = momento, version = 0,
                    ancho = ancho, alto = alto, fondo = Fondo(id, i),
                )
            }
            if (nuevas.isNotEmpty()) guardarRecuperadas(nuevas, momento)
            porCompletar -= id
            if (id in usadas) null else "Se recuperó un PDF importado en el cuaderno «PDF recuperado»."
        }
    }

    // --- Imágenes ---

    /**
     * Copia una imagen y comprueba que se pueda mostrar. Todavía no está en ninguna página: [anotar]
     * un objeto que la use es lo que la confirma. Si no se llega a usar, hay que [descartarImagen].
     *
     * No cierra [entrada] y no bloquea el almacén mientras copia.
     *
     * @throws ImagenRechazada sin dejar nada en el disco.
     */
    fun recibirImagen(entrada: InputStream, avance: AvanceImportacion = AvanceImportacion()): ImagenRecibida {
        val lector = requireNotNull(lectorImagen) { "Falta el lector de imágenes." }
        try {
            val copia = imagenes.recibir(entrada, avance)
            try {
                val formato = formatoDeImagen(copia.archivo) ?: throw ImagenRechazada(ImagenRechazada.Motivo.NO_ES_IMAGEN)
                val medida = lector.medida(copia.archivo)
                avance.confirmar()
                val nombre = "${copia.id}.$formato"
                synchronized(this) { imagenes.preparar(Documentos.Copia(copia.archivo, nombre)) }
                return ImagenRecibida(nombre, medida)
            } finally {
                copia.archivo.delete()
            }
        } catch (e: ImagenRechazada) {
            throw e
        } catch (e: PdfRechazado) {
            throw ImagenRechazada(
                when (e.motivo) {
                    PdfRechazado.Motivo.NO_SE_LEE -> ImagenRechazada.Motivo.NO_SE_LEE
                    PdfRechazado.Motivo.ENORME -> ImagenRechazada.Motivo.ENORME
                    PdfRechazado.Motivo.SIN_ESPACIO -> ImagenRechazada.Motivo.SIN_ESPACIO
                    PdfRechazado.Motivo.CANCELADA -> ImagenRechazada.Motivo.CANCELADA
                    PdfRechazado.Motivo.SIN_GUARDAR -> ImagenRechazada.Motivo.SIN_GUARDAR
                    else -> ImagenRechazada.Motivo.NO_ES_IMAGEN
                },
                e,
            )
        } catch (e: IOException) {
            throw ImagenRechazada(if (imagenes.hayEspacio()) ImagenRechazada.Motivo.SIN_GUARDAR else ImagenRechazada.Motivo.SIN_ESPACIO, e)
        }
    }

    /** Olvida una imagen recibida que al final no se usó. Las que usa o usó alguna página no se tocan. */
    @Synchronized
    fun descartarImagen(archivo: String) = imagenes.deshacer(archivo)

    /** El original, solo para leer, o null si no está en esta tableta. */
    fun imagen(archivo: String): File? = if (Imagen.esNombre(archivo)) imagenes.archivo(archivo) else null

    /** Las que usa alguna página, carpeta o cuaderno, también desde la papelera. */
    fun imagenesEnUso(): Set<String> = biblioteca.imagenes

    /** Elige la imagen de una carpeta o de un cuaderno, ya recibida, o vuelve a la de siempre con null. */
    @Synchronized
    fun cambiarImagen(id: String, archivo: String?) {
        require(archivo == null || imagen(archivo) != null) { "La imagen no está en la tablet." }
        try {
            if (id in biblioteca.carpetas) cambiarCarpeta(id) { it.copy(imagen = archivo) }
            else cambiarCuaderno(id) { it.copy(imagen = archivo) }
        } catch (e: Exception) {
            if (archivo != null && archivo !in imagenesEnUso()) descartarImagen(archivo)
            throw e
        }
        archivo?.let(imagenes::confirmar)
    }

    /** Como [incorporarDocumento], para una imagen. */
    fun incorporarImagen(archivo: String, descargar: (File) -> Unit) {
        require(Imagen.esNombre(archivo)) { "Imagen inválida" }
        imagenes.incorporar(archivo, descargar)
    }

    // --- Paquetes de cuadernos ---
    // Lo que puede tardar va sin bloquear el almacén; solo se detiene para comparar una hoja y para cada tanda.

    fun cabe(bytes: Long) = documentos.hayEspacio(bytes)

    /** Si ya está ese original o esa página, por su ruta dentro del paquete. */
    fun tiene(ruta: String): Boolean {
        val nombre = ruta.substringAfter('/')
        return when (ruta.substringBefore('/')) {
            "documentos" -> documento(nombre.removeSuffix(".pdf")) != null
            "imagenes" -> imagen(nombre) != null
            else -> nombre.removeSuffix(PAGINA).let { it in biblioteca.paginas && archivoPagina(it).exists() }
        }
    }

    /** Él o, si es nuevo, la carpeta donde iría. Lo que se tiró no vuelve por importar otra vez. */
    fun enPapelera(c: CuadernoDelPaquete, paquete: Paquete): Boolean {
        val b = biblioteca
        b.cuadernos[c.cuaderno.id]?.let { return !b.visible(it) }
        var id = c.cuaderno.carpetaId
        while (id != null && id !in b.carpetas) id = paquete.carpetas.getValue(id).carpetaId
        return !b.carpetaVisible(id)
    }

    @Synchronized
    fun compararImportada(nueva: PaginaGuardada, datos: ByteArray): ComoEsta {
        val actual = biblioteca.paginas[nueva.id] ?: return ComoEsta.NUEVA
        val archivo = archivoPagina(nueva.id)
        if (sinContenido(actual)) return ComoEsta.REPONER
        if (!archivo.exists() && !archivoDiario(nueva.id).exists()) return if (sinCambios(actual, nueva)) ComoEsta.RENOVAR else ComoEsta.EDITADA
        val guardados = archivo.takeIf { it.exists() }?.readBytes()
        if (guardados.contentEquals(datos) && !archivoDiario(nueva.id).exists()) {
            return if (actual.versionContenido == nueva.versionContenido || !sinCambios(actual, nueva)) ComoEsta.IGUAL else ComoEsta.RENOVAR
        }
        val intacta = guardados != null && sinCambios(actual, nueva) && Formato.sinTocar(guardados) && !archivoDiario(nueva.id).exists()
        return if (intacta) ComoEsta.RENOVAR else ComoEsta.EDITADA
    }

    /** Toda ficha que se cambia aquí sube de versión. Las de un paquete llegan con la 1 y las rescatadas, con la 0. */
    private fun sinCambios(actual: PaginaGuardada, nueva: PaginaGuardada) = actual.version <= 1 && actual.cuadernoId == nueva.cuadernoId

    /** La biblioteca dice que tiene algo y no está. Pasa al restaurar la copia de Android, que no lleva las importadas. */
    private fun sinContenido(p: PaginaGuardada) = p.versionContenido > 0 && p.cuadernoId.startsWith(IMPORTADO) && !estaEnDisco(p.id)

    /** Verla vacía haría creer que se perdió, y escribir en ella impediría reponerla. */
    private fun exigirContenido(p: PaginaGuardada) {
        if (sinContenido(p)) throw SinContenido()
    }

    /** Los cuadernos importados a los que les falta alguna hoja o algún original. */
    @Synchronized
    fun incompletos(): Set<String> {
        val importadas = biblioteca.paginas.values.filter { it.cuadernoId.startsWith(IMPORTADO) }
        if (importadas.isEmpty()) return emptySet()
        // Se lee una vez cada carpeta. Preguntar hoja por hoja serían miles de consultas cada vez que se abre la app.
        val hojas = listOf(carpetaPaginas, carpetaImportadas).flatMapTo(HashSet()) { it.list().orEmpty().toList() }
        val pdf = documentos.presentes()
        val fotos = imagenes.presentes()
        return importadas.filter { p ->
            p.versionContenido > 0 && "${p.id}$PAGINA" !in hojas && "${p.id}$DIARIO" !in hojas ||
                p.fondo?.let { it.documentoId !in pdf } == true || p.imagenes.any { it !in fotos }
        }.mapTo(HashSet()) { it.cuadernoId }
    }

    private fun avisarSinContenido(): String? {
        val cuantos = incompletos().size
        if (cuantos == 0) return null
        return (if (cuantos == 1) "A 1 cuaderno importado le falta" else "A $cuantos cuadernos importados les falta") +
            " su contenido: no va en la copia automática de Android. No está dañado. Toca «Importar notas» y elige otra vez el paquete: vuelve sin duplicarse. " +
            "Lo que hayas cambiado en ellos sigue aquí."
    }

    /**
     * Una hoja importada pasa con las demás antes de escribir en ella, para que entre en la copia de Android. Es un solo
     * cambio de nombre: nunca hay dos, ni un momento sin ninguna. Si las hubiera, manda la de `paginas/`.
     */
    private fun traer(id: String) {
        if (archivoPropio(id).exists() || !archivoImportada(id).exists()) return
        mover(archivoImportada(id), archivoPropio(id))
        alDarPaso()
        asegurarCarpeta(carpetaPaginas)
        asegurarCarpeta(carpetaImportadas)
    }

    /** Copia un original del paquete, aún sin nombre definitivo. Null si no es lo que dice ser. */
    internal fun recibirOriginal(ruta: String, entrada: InputStream, avance: AvanceImportacion): Documentos.Copia? {
        val nombre = ruta.substringAfter('/')
        val esPdf = ruta.startsWith("documentos/")
        val copia = (if (esPdf) documentos else imagenes).recibir(entrada, avance)
        val correcta = copia.id == nombre.substringBefore('.') &&
            (esPdf || Imagen.esNombre(nombre) && formatoDeImagen(copia.archivo) == nombre.substringAfter('.'))
        if (correcta) return if (esPdf) copia else Documentos.Copia(copia.archivo, nombre)
        copia.archivo.delete()
        return null
    }

    internal fun seAbre(copia: Documentos.Copia, ruta: String): Boolean = try {
        if (ruta.startsWith("documentos/")) lectorPdf?.cuantas(copia.archivo) else lectorImagen?.medida(copia.archivo)
        true
    } catch (_: IOException) {
        false
    }

    /** Todavía no es de ningún cuaderno. La carpeta aparte evita que, tras un corte, parezca una hoja perdida. */
    fun prepararPagina(id: String, datos: ByteArray) = escribirAtomico(preparada(id), datos)

    private fun preparada(id: String) = File(carpetaImportacion, "${Formato.identificador(id)}$PAGINA")

    /**
     * Pone en la biblioteca una tanda de cuadernos completos, con una sola escritura, o no pone nada.
     *
     * @return cuántas hojas que ya estaban se pusieron al día o se repusieron. Las anteriores quedan en
     * importadas/anteriores: no son de nadie más que del paquete, y no deben llenar la copia de Android.
     */
    @Synchronized
    internal fun incorporarTanda(tanda: ImportadorPaquete.Tanda, carpetas: Map<String, Carpeta>): Int {
        val b = biblioteca
        val listas = tanda.cuadernos.filter { c -> c.cuaderno.id !in b.cuadernos || b.visible(b.cuadernos.getValue(c.cuaderno.id)) }
        val fichas = HashMap<String, PaginaGuardada>()
        val poner = LinkedHashSet<String>()
        for (c in listas) {
            for (p in c.paginas) {
                val actual = b.paginas[p.id]
                // Se vuelve a mirar: entre que se preparó y ahora se pudo escribir en ella.
                val como = if (p.id in tanda.paginas) compararImportada(p, preparada(p.id).readBytes()) else null
                when {
                    actual == null -> {
                        fichas[p.id] = p
                        if (p.versionContenido > 0) poner += p.id
                    }
                    como == ComoEsta.RENOVAR && !tanda.enUso(p.cuadernoId) || como == ComoEsta.REPONER -> {
                        poner += p.id
                        // Si aquí se cambió su lugar o su papel, eso se queda.
                        fichas[p.id] = if (sinCambios(actual, p)) p else actual.copy(
                            versionContenido = maxOf(actual.versionContenido, p.versionContenido), objetos = p.objetos, imagenes = p.imagenes, enlaces = p.enlaces,
                        )
                    }
                    actual.version == 0 && actual.cuadernoId == p.cuadernoId -> fichas[p.id] = p.conLoDe(actual)
                    p.versionContenido == 0 && sinCambios(actual, p) && actual.versionContenido == 0 && !puedeTenerAlgo(p.id) -> fichas[p.id] = p
                }
                if (fichas[p.id] == actual) fichas -= p.id
            }
            fichas += alFinal(c, fichas)
        }
        val nuevos = listas.map { it.cuaderno }.filter { (b.cuadernos[it.id]?.version ?: 0) == 0 }
        val ruta = nuevos.flatMap { rutaNueva(it.carpetaId, carpetas) }.associateBy { it.id }
        val originales = tanda.originales.filterKeys { nombre -> listas.any { nombre in it.archivos } }
        if (fichas.isEmpty() && poner.isEmpty() && nuevos.isEmpty() && originales.isEmpty()) return 0

        // Casi siempre en importadas/. Una intacta que ya estuviera en paginas/ se cambia allí: es la que manda.
        val destinos = poner.associateWith { id -> archivoPropio(id).takeIf { it.exists() } ?: archivoImportada(id) }
        val anteriores = destinos.mapValues { (_, archivo) -> archivo.takeIf { it.exists() }?.readBytes() }
        for ((id, datos) in anteriores) if (datos != null) escribirAtomico(File(carpetaImportadas, "anteriores/$id-${huella(datos).take(12)}$PAGINA"), datos)
        // Si una anterior no se pudo ni deshacer, sus hojas siguen anotadas: al abrir la app se quitan las que sobren.
        val anotadas = if (tandaEnCurso.exists()) tandaEnCurso.readLines() else emptyList()
        escribirAtomico(tandaEnCurso, (anotadas + poner).distinct().joinToString("\n").toByteArray())
        alDarPaso()
        val estrenados = ArrayList<Pair<Documentos, String>>()
        try {
            for ((nombre, copia) in originales) {
                val sitio = if (nombre.startsWith("documentos/")) documentos else imagenes
                if (sitio.archivo(copia.id) == null && sitio.preparar(copia)) estrenados += sitio to copia.id
                alDarPaso()
            }
            for ((id, destino) in destinos) {
                mover(preparada(id), destino)
                alDarPaso()
            }
            asegurarCarpeta(carpetaPaginas)
            asegurarCarpeta(carpetaImportadas)
            guardar(
                b.copy(
                    carpetas = b.carpetas + ruta,
                    cuadernos = b.cuadernos + nuevos.associate { it.id to it.copy(nombre = it.nombre.trim().take(200).ifEmpty { "Sin nombre" }) },
                    paginas = b.paginas + fichas,
                ),
            )
        } catch (e: Throwable) { // también si falta memoria: a medias, esas hojas parecerían perdidas
            for ((id, datos) in anteriores) destinos.getValue(id).let { if (datos != null) escribirAtomico(it, datos) else it.delete() }
            estrenados.forEach { (sitio, id) -> sitio.deshacer(id) }
            tandaEnCurso.delete()
            throw e
        }
        alDarPaso()
        tandaEnCurso.delete()
        alDarPaso()
        estrenados.forEach { (sitio, id) ->
            sitio.confirmar(id)
            alDarPaso()
        }
        originales.forEach { (nombre, copia) ->
            copia.archivo.delete()
            tanda.originales -= nombre
        }
        conSuMargen -= poner
        marcadas -= poner
        return poner.count { it in b.paginas }
    }

    /** La ficha del paquete para una hoja que se rescató al perderse la biblioteca, con el contenido que tenga aquí. */
    private fun PaginaGuardada.conLoDe(rescatada: PaginaGuardada): PaginaGuardada {
        val intacta = !archivoPropio(id).exists() || Formato.sinTocar(archivoPropio(id).readBytes()) && !archivoDiario(id).exists()
        return copy(
            version = if (intacta) 1 else 2, versionContenido = maxOf(rescatada.versionContenido, versionContenido),
            objetos = rescatada.objetos, imagenes = rescatada.imagenes, enlaces = rescatada.enlaces, papel = rescatada.papel ?: papel, margen = rescatada.margen,
        )
    }

    /** Las hojas que se añadieron aquí a un cuaderno importado van detrás de las que trae el paquete. */
    private fun alFinal(c: CuadernoDelPaquete, fichas: Map<String, PaginaGuardada>): Map<String, PaginaGuardada> {
        val suyas = c.paginas.mapTo(HashSet()) { it.id }
        if (suyas.none { it in fichas && it !in biblioteca.paginas }) return emptyMap()
        val propias = biblioteca.paginasDe(c.cuaderno.id).filter { it.id !in suyas }
        val desde = c.paginas.maxOf { it.orden } + 1
        return propias.withIndex().filter { (i, p) -> p.orden != desde + i }.associate { (i, p) -> p.id to tocar(p).copy(orden = desde + i) }
    }

    private fun rutaNueva(carpetaId: String?, delPaquete: Map<String, Carpeta>) =
        Biblioteca(carpetas = delPaquete).ruta(carpetaId).filter { it.id !in biblioteca.carpetas }

    /** Al terminar: también las carpetas en las que no hay nada. */
    @Synchronized
    fun incorporarCarpetas(carpetas: Collection<Carpeta>) {
        val faltan = carpetas.filter { it.id !in biblioteca.carpetas }.associateBy { it.id }
        if (faltan.isNotEmpty()) guardar(biblioteca.copy(carpetas = biblioteca.carpetas + faltan))
    }

    fun descartarPreparadas() {
        carpetaImportacion.listFiles().orEmpty().filter { it != tandaEnCurso }.forEach { it.delete() }
    }

    /**
     * Al abrir la app: si se cortó entre poner las hojas y guardar la biblioteca, esas hojas no son de ningún
     * cuaderno. Se quitan, porque siguen en el paquete; si no, aparecerían como «Recuperadas».
     */
    private fun deshacerTanda() {
        if (tandaEnCurso.exists() && !bibliotecaDanada) {
            tandaEnCurso.readText().split('\n').filter { Formato.esIdentificador(it) && it !in biblioteca.paginas && !archivoDiario(it).exists() }
                .forEach { archivoImportada(it).delete() }
        }
        carpetaImportacion.deleteRecursively()
    }

    /** Cuánto ocupan unos cuadernos, con sus originales. */
    fun peso(cuadernos: Set<String>): Long {
        val suyas = biblioteca.paginas.values.filter { it.cuadernoId in cuadernos }
        val archivos = suyas.map { archivoPagina(it.id) } +
            suyas.mapNotNull { it.fondo?.documentoId }.distinct().mapNotNull(::documento) + suyas.flatMap { it.imagenes }.distinct().mapNotNull(::imagen)
        return archivos.sumOf { it.length() }
    }

    // --- Trazos ---

    /**
     * La página al día: su tamaño, su fondo, sus objetos y sus trazos en orden de dibujo. Sirve también para una
     * página de un PDF en la que todavía no se ha escrito.
     */
    @Synchronized
    fun leerPagina(paginaId: String): ContenidoPagina {
        val ficha = pagina(paginaId)
        exigirContenido(ficha)
        val guardada = leerContenido(paginaId)
        val operaciones = diario(paginaId).leer().operaciones
        return ContenidoPagina(
            paginaId,
            ficha.cuadernoId,
            guardada?.version ?: 0,
            guardada?.escritoEn ?: ficha.creadoEn,
            Diario.aplicar(guardada?.trazos.orEmpty(), operaciones),
            ficha.ancho,
            ficha.alto,
            ficha.fondo,
            biblioteca.papelDe(ficha),
            Diario.aplicarObjetos(guardada?.objetos.orEmpty(), operaciones),
            ficha.margen,
        )
    }

    fun leerTrazos(paginaId: String): List<TrazoGuardado> = leerPagina(paginaId).trazos

    /** Guarda cambios de trazos y objetos. Al volver ya están a salvo en el disco. */
    @Synchronized
    fun anotar(paginaId: String, operaciones: List<Operacion>) {
        val ficha = pagina(paginaId)
        exigirContenido(ficha)
        if (operaciones.isNotEmpty()) traer(paginaId)
        // El diario no dice sobre qué se escribe. Con el archivo ya creado, si se perdiera la
        // biblioteca antes de consolidar, lo escrito volvería a aparecer encima de su PDF o en su nota.
        if ((ficha.fondo != null || ficha.otroTamano || esEnlazado(ficha.cuadernoId)) && operaciones.isNotEmpty() && !archivoPagina(paginaId).exists()) {
            escribirAtomico(archivoPagina(paginaId), Formato.pagina(contenido(ficha, 0, emptyList(), emptyList())))
        }
        val objetos = operaciones.filterIsInstance<Operacion.Poner>().flatMap { it.objetos }
        if (objetos.isNotEmpty() && paginaId !in marcadas) marcar(ficha)
        if (operaciones.isNotEmpty() && !ficha.margen.esNada && conSuMargen[paginaId] != ficha.margen) apuntarMargen(ficha)
        diario(paginaId).anotar(operaciones)
        alDarPaso()
        objetos.mapNotNull { it.imagen }.distinct().forEach(imagenes::confirmar)
    }

    /**
     * Pone en el archivo de la página el formato de los objetos antes de anotar el primero. Una versión
     * anterior que encuentre el diario se detiene, en vez de saltarse las líneas que no entiende.
     */
    private fun marcar(ficha: PaginaGuardada) {
        val actual = leerContenido(ficha.id)
        if (actual?.objetos.isNullOrEmpty()) {
            val contenido = contenido(ficha, actual?.version ?: 0, actual?.trazos.orEmpty(), emptyList())
            escribirAtomico(archivoPagina(ficha.id), Formato.pagina(contenido, aunqueNoLoUse = true))
        }
        marcadas += ficha.id
    }

    /** El margen que ya consta en el archivo de cada página en la que se ha escrito. */
    private val conSuMargen = HashMap<String, Margen>()

    /**
     * Antes de escribir en una página recién ampliada, su archivo dice cuánto: si se perdiera la biblioteca, lo
     * escrito en la extensión no quedaría fuera de la hoja. Al ampliar no se hace, para no abrir cientos.
     */
    private fun apuntarMargen(ficha: PaginaGuardada) {
        val actual = leerContenido(ficha.id)
        if (actual?.margen != ficha.margen) {
            val contenido = contenido(ficha, actual?.version ?: 0, actual?.trazos.orEmpty(), actual?.objetos.orEmpty())
            escribirAtomico(archivoPagina(ficha.id), Formato.pagina(contenido))
        }
        conSuMargen[ficha.id] = ficha.margen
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
            traer(paginaId)
            val version = maxOf(ficha.versionContenido, anterior?.version ?: 0) + 1
            val trazos = Diario.aplicar(anterior?.trazos.orEmpty(), lectura.operaciones)
            val objetos = Diario.aplicarObjetos(anterior?.objetos.orEmpty(), lectura.operaciones)
            escribirAtomico(
                archivoPagina(paginaId),
                Formato.pagina(contenido(ficha, version, trazos, objetos)),
            )
            alDarPaso()
            if (objetos.isEmpty()) marcadas -= paginaId
            cambiarPagina(paginaId) { it.con(objetos).copy(versionContenido = version) }
            alDarPaso()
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

    private class Medida(val modificado: Long, val largo: Long, val huella: String)

    private val medidas = HashMap<String, Medida>()

    /** Cambia cada vez que se vuelve a escribir el archivo de una página. Vacía si aún no lo tiene. */
    @Synchronized
    fun huellaPagina(paginaId: String): String {
        val archivo = archivoPagina(paginaId)
        if (!archivo.exists()) return ""
        medidas[paginaId]?.let { if (it.modificado == archivo.lastModified() && it.largo == archivo.length()) return it.huella }
        return huella(archivo.readBytes()).also { medidas[paginaId] = Medida(archivo.lastModified(), archivo.length(), it) }
    }

    /** Resultado de combinar el contenido de una página: qué versión quedó, si fue la remota y sus objetos. */
    class PaginaCombinada(val version: Int, val ganoRemota: Boolean, val hayConflicto: Boolean, val objetos: List<Objeto>)

    /**
     * Trae los trazos de Drive al recuperar la biblioteca. Gana la versión más alta; si la otra
     * es distinta, se conserva en conflictos/. Repetirlo no cambia nada.
     */
    @Synchronized
    fun incorporarPagina(paginaId: String, datos: ByteArray): PaginaCombinada {
        val remota = Formato.leerPagina(datos)
        if (remota.paginaId != paginaId) throw ArchivoDanado("Una página de Drive")
        // Una importada intacta también vuelve de Drive a su carpeta.
        val archivo = if (Formato.sinTocar(datos)) archivoPagina(paginaId, siNoEsta = archivoImportada(paginaId)) else archivoPropio(paginaId).also { traer(paginaId) }
        val actuales = if (archivo.exists()) archivo.readBytes() else null
        val soloRemota = PaginaCombinada(remota.version, ganoRemota = true, hayConflicto = false, remota.objetos)
        if (actuales == null) {
            escribirAtomico(archivo, datos)
            conSuMargen -= paginaId
            return soloRemota
        }
        if (actuales.contentEquals(datos)) return soloRemota
        val local = try {
            Formato.leerPagina(actuales)
        } catch (_: ArchivoDanado) {
            apartar(archivo)
            escribirAtomico(archivo, datos)
            return soloRemota
        }
        val gana = compareValuesBy(remota, local, { it.version }, { Instant.parse(it.escritoEn) }) > 0
        val perdedora = if (gana) actuales else datos
        escribirAtomico(File(raiz, "conflictos/$paginaId-${huella(perdedora).take(12)}.json.gz"), perdedora)
        if (gana) escribirAtomico(archivo, datos)
        marcadas -= paginaId
        conSuMargen -= paginaId
        return PaginaCombinada(maxOf(remota.version, local.version), gana, true, if (gana) remota.objetos else local.objetos)
    }

    /** Une las fichas de Drive con las de aquí. [contenidos]: lo que devolvió [incorporarPagina]. */
    @Synchronized
    fun incorporarBiblioteca(remota: Biblioteca, contenidos: Map<String, PaginaCombinada>): List<String> {
        val local = biblioteca
        val paginas = combinar(local.paginas, remota.paginas).mapValues { (id, p) ->
            contenidos[id]?.let { p.con(it.objetos).copy(versionContenido = it.version) } ?: p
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

    // --- Copias con fecha ---

    /** Lo que perdió al combinar, por su nombre. */
    fun conflictos(): Map<String, File> =
        carpetaConflictos.listFiles().orEmpty().filter { CONFLICTO.matches(it.name) }.sortedBy { it.name }.associateBy { it.name }

    fun tieneConflicto(nombre: String) = File(carpetaConflictos, nombre).exists()

    fun guardarConflicto(nombre: String, datos: ByteArray) {
        if (CONFLICTO.matches(nombre)) escribirAtomico(File(carpetaConflictos, nombre), datos)
    }

    /** [faltan]: hojas que deberían tener algo escrito y cuyo contenido no se pudo conseguir. */
    class CopiaIncorporada(val carpetaId: String, val paginas: List<PaginaGuardada>, val imagenes: Set<String>, val faltan: Int)

    /**
     * Pone unos cuadernos de otro día en una carpeta nueva llamada [nombre]. **No cambia ni una ficha de las que hay.**
     *
     * Un cuaderno que ya no existe vuelve con sus mismos ids, y así las notas de MI lector lo encuentran. Si todavía
     * existe algo de él, entra como uno nuevo, sin lo que ese día estuviera en la papelera. Todo se prepara aparte y
     * entra con una sola escritura: si se corta o falla, no queda nada.
     *
     * @param cuadernos cada uno con sus páginas.
     * @param contenido el archivo de una página, o null si no se consigue. Puede tardar: no bloquea el almacén.
     */
    fun incorporarCopia(
        nombre: String, carpetas: Map<String, Carpeta>, cuadernos: List<Biblioteca>, contenido: (PaginaGuardada) -> ByteArray?,
    ): CopiaIncorporada {
        carpetaRestauracion.deleteRecursively()
        try {
            val momento = ahora()
            val raizNueva = Carpeta(nuevoId(), limpiar(nombre), null, momento)
            val nuevas = LinkedHashMap<String, Carpeta>() // por su id de entonces
            val deEntonces = Biblioteca(carpetas = carpetas)
            fun carpetaNueva(id: String?): String {
                var en = raizNueva.id
                for (c in deEntonces.ruta(id).asReversed()) {
                    en = nuevas.getOrPut(c.id) { Carpeta(nuevoId(), limpiar(c.nombre.ifBlank { "Sin nombre" }), en, momento, imagen = c.imagen) }.id
                }
                return en
            }

            val traidos = ArrayList<Cuaderno>()
            val paginas = ArrayList<PaginaGuardada>()
            val preparadas = ArrayList<String>()
            // Una hoja puede apuntar a otra que se trae después, incluso de otro cuaderno.
            val libres = cuadernos.filter(::estaLibre).mapTo(HashSet()) { it.cuadernos.keys.single() }
            val nuevosIds = cuadernos.filter { it.cuadernos.keys.single() !in libres }
                .flatMap { it.paginas.values }.filter { it.borradoEn == null }.associate { it.id to nuevoId() }
            var faltan = 0
            for (copia in cuadernos) {
                val cuaderno = copia.cuadernos.values.single()
                val libre = cuaderno.id in libres
                val tirado = cuaderno.borradoEn ?: deEntonces.ruta(cuaderno.carpetaId).firstNotNullOfOrNull { it.borradoEn }
                val nuevo = cuaderno.copy(
                    id = if (libre) cuaderno.id else nuevoId(), nombre = limpiar(cuaderno.nombre.ifBlank { "Sin nombre" }),
                    carpetaId = carpetaNueva(cuaderno.carpetaId),
                    // Si se eligió un cuaderno tirado que aquí existe, es para verlo.
                    borradoEn = if (libre) tirado else null,
                    version = if (libre) cuaderno.version else 1, actualizadoEn = momento,
                )
                traidos += nuevo
                for (p in copia.paginas.values.sortedWith(compareBy({ it.orden }, { it.id }))) {
                    if (!libre && p.borradoEn != null) continue
                    val id = if (libre) p.id else nuevosIds.getValue(p.id)
                    var version = 0
                    var enlaces = emptyList<Referencia>()
                    if (p.versionContenido > 0) {
                        val datos = contenido(p)
                        val listos = try {
                            datos?.let {
                                val pagina = Formato.leerPagina(it)
                                val referencias = pagina.objetos.mapNotNull { o -> o.referencia }
                                enlaces = referencias.map { r ->
                                    nuevosIds[r.enlace.destino]?.let { otro -> r.copy(enlace = r.enlace.copy(destino = otro)) } ?: r
                                }
                                if (libre && enlaces == referencias) it else Formato.conOtroId(it, id, nuevo.id, nuevosIds)
                            }
                        } catch (_: ArchivoDanado) {
                            null
                        }
                        if (listos == null) faltan++
                        else {
                            if (!cabe(listos.size.toLong())) throw IOException("No hay espacio suficiente en la tablet. No se ha cambiado nada.")
                            escribirAtomico(restaurada(id), listos)
                            preparadas += id
                            version = p.versionContenido
                        }
                    }
                    paginas += p.copy(
                        id = id, cuadernoId = nuevo.id, versionContenido = version, version = if (libre) p.version else 1, actualizadoEn = momento,
                        objetos = if (version == 0) 0 else p.objetos, imagenes = if (version == 0) emptyList() else p.imagenes,
                        enlaces = enlaces,
                    )
                }
            }
            ponerCopia(raizNueva, nuevas.values, traidos, paginas, preparadas)
            val imagenes = Biblioteca(carpetas = nuevas, cuadernos = traidos.associateBy { it.id }, paginas = paginas.associateBy { it.id }).imagenes
            return CopiaIncorporada(raizNueva.id, paginas, imagenes, faltan)
        } finally {
            // Si la app se cierra antes de llegar aquí, lo hace [deshacerCopia] al abrirla.
            carpetaRestauracion.deleteRecursively()
        }
    }

    /** No queda nada suyo: ni el cuaderno, ni una página, ni un archivo. */
    @Synchronized
    private fun estaLibre(copia: Biblioteca) =
        copia.cuadernos.keys.none { it in biblioteca.cuadernos } && copia.paginas.keys.none { it in biblioteca.paginas || estaEnDisco(it) }

    @Synchronized
    private fun ponerCopia(
        raizNueva: Carpeta, nuevas: Collection<Carpeta>, cuadernos: List<Cuaderno>, paginas: List<PaginaGuardada>, preparadas: List<String>,
    ) {
        val b = biblioteca
        // Mientras se bajaba pudo entrar algo con esos ids, por ejemplo de un paquete. Nunca se pisa.
        if (cuadernos.any { it.id in b.cuadernos } || paginas.any { it.id in b.paginas || estaEnDisco(it.id) }) {
            throw IOException("Las notas cambiaron mientras se traía la copia. No se ha cambiado nada: inténtalo de nuevo.")
        }
        escribirAtomico(copiaEnCurso, preparadas.joinToString("\n").toByteArray())
        alDarPaso()
        try {
            for (id in preparadas) {
                mover(restaurada(id), archivoPropio(id))
                alDarPaso()
            }
            asegurarCarpeta(carpetaPaginas)
            guardar(
                b.copy(
                    carpetas = b.carpetas + (raizNueva.id to raizNueva) + nuevas.associateBy { it.id },
                    cuadernos = b.cuadernos + cuadernos.associateBy { it.id },
                    paginas = b.paginas + paginas.associateBy { it.id },
                ),
            )
        } catch (e: Throwable) { // se acaba de comprobar que ninguno de estos archivos existía
            preparadas.forEach { archivoPropio(it).delete() }
            throw e
        }
        alDarPaso()
        copiaEnCurso.delete()
    }

    private fun restaurada(id: String) = File(carpetaRestauracion, "${Formato.identificador(id)}$PAGINA")

    /** Como [deshacerTanda]: hojas puestas cuya biblioteca no se llegó a guardar. Siguen en Drive. */
    private fun deshacerCopia() {
        if (copiaEnCurso.exists() && !bibliotecaDanada) {
            copiaEnCurso.readText().split('\n').filter { Formato.esIdentificador(it) && it !in biblioteca.paginas && !archivoDiario(it).exists() }
                .forEach { archivoPropio(it).delete() }
        }
        carpetaRestauracion.deleteRecursively()
    }

    // --- Interior ---

    private fun archivoPropio(id: String) = File(carpetaPaginas, "${Formato.identificador(id)}$PAGINA")
    private fun archivoImportada(id: String) = File(carpetaImportadas, "${Formato.identificador(id)}$PAGINA")

    /** Dónde está una página, en cualquiera de las dos carpetas. Para escribir en ella hay que [traer]la antes. */
    private fun archivoPagina(id: String, siNoEsta: File = archivoPropio(id)): File =
        listOf(archivoPropio(id), archivoImportada(id)).firstOrNull { it.exists() } ?: siNoEsta

    private fun archivoDiario(id: String) = File(carpetaPaginas, "${Formato.identificador(id)}$DIARIO")
    private fun diario(id: String) = Diario(archivoDiario(id))
    private fun ahora() = reloj().toString()

    private fun hayDiariosSinLeer() = carpetaPaginas.list().orEmpty().any { DIARIO in it }

    private fun contenido(p: PaginaGuardada, version: Int, trazos: List<TrazoGuardado>, objetos: List<Objeto>) =
        ContenidoPagina(p.id, p.cuadernoId, version, ahora(), trazos, p.ancho, p.alto, p.fondo, biblioteca.papelDe(p), objetos, p.margen)

    private fun leerContenido(id: String) =
        archivoPagina(id).takeIf { it.exists() }?.let { Formato.leerPagina(it.readBytes()) }

    private fun cargarBiblioteca(avisos: MutableList<String>): Biblioteca {
        for (archivo in listOf(archivoBiblioteca, archivoAnterior)) {
            if (!archivo.exists()) continue
            try {
                return Formato.leerBiblioteca(archivo.readBytes()).biblioteca
            } catch (_: ArchivoDanado) {
                bibliotecaDanada = true
                avisos += "La lista de cuadernos estaba dañada. Se apartó en ${apartar(archivo).name} y se recuperó lo posible."
            }
        }
        return Biblioteca()
    }

    /**
     * Páginas con trazos que no están en la biblioteca: van al cuaderno «Recuperadas» o, si se
     * escribieron sobre un PDF, a uno propio con las demás páginas de ese PDF. Las de MI lector
     * vuelven al suyo, con el mismo id: así las sigue encontrando desde el libro. Las importadas, también: al
     * importar otra vez el paquete recuperan su nombre, su carpeta y su orden. Sus fichas llevan versión 0 para que
     * la original gane si aparece en Drive o en el paquete.
     */
    private fun rescatarHuerfanas(): List<String> {
        val ids = listOf(carpetaPaginas, carpetaImportadas).flatMap { it.list().orEmpty().toList() }
            .mapNotNull { n -> listOf(PAGINA, DIARIO).firstOrNull(n::endsWith)?.let(n::removeSuffix) }
            .toSortedSet().filter { it !in biblioteca.paginas }
        if (ids.isEmpty()) return emptyList()
        val momento = ahora()
        val desde = biblioteca.paginas.values.groupingBy { it.cuadernoId }.eachCount()
        val paginas = ids.mapIndexed { i, id ->
            // Una página ilegible también se anota: el aviso saldrá al abrirla y su archivo sigue ahí.
            val leido = runCatching { leerContenido(id) }
            val version = leido.fold({ it?.version ?: 0 }, { 1 })
            val contenido = leido.getOrNull()
            val papel = contenido?.papel?.takeUnless { it.esBlanca }
            val enlazado = contenido?.cuadernoId?.takeIf(::conSitio)
            val margen = contenido?.margen ?: Margen.NADA
            val fondo = contenido?.fondo
            if (fondo == null) {
                val cuaderno = enlazado ?: RECUPERADAS
                return@mapIndexed PaginaGuardada(id, cuaderno, (desde[cuaderno] ?: 0) + i, version, momento, version = 0, papel = papel, margen = margen)
                    .let { p ->
                        val sirve = contenido != null && Formato.sirveDeLado(contenido.ancho) && Formato.sirveDeLado(contenido.alto)
                        if (sirve) p.copy(ancho = contenido.ancho, alto = contenido.alto) else p
                    }
                    .con(contenido?.objetos.orEmpty())
            }
            // Las demás hojas del PDF de un cuaderno importado las trae su paquete.
            if (enlazado?.startsWith(IMPORTADO) != true) porCompletar += fondo.documentoId
            PaginaGuardada(
                id, enlazado ?: cuadernoRecuperado(fondo.documentoId), fondo.pagina, version, momento, version = 0,
                ancho = contenido.ancho, alto = contenido.alto, fondo = fondo, papel = papel, margen = margen,
            ).con(contenido.objetos)
        }
        guardarRecuperadas(paginas, momento)
        val enlazadas = paginas.count { esEnlazado(it.cuadernoId) }
        val importadas = paginas.count { it.cuadernoId.startsWith(IMPORTADO) }
        val sueltas = ids.size - enlazadas - importadas
        return buildList {
            if (importadas > 0) add("Se recuperaron $importadas hojas de cuadernos importados. Importa otra vez el paquete y volverán a su carpeta, con su nombre y en orden.")
            if (sueltas > 0) add("Se recuperaron $sueltas páginas sueltas en el cuaderno «Recuperadas».")
            if (enlazadas > 0) add("Se recuperaron $enlazadas páginas de notas de MI lector. Puedes abrirlas desde su libro.")
        }
    }

    /** Su id dice de dónde es: no hace falta mandarla a «Recuperadas». */
    private fun conSitio(cuadernoId: String) = esEnlazado(cuadernoId) || cuadernoId.startsWith(IMPORTADO)

    private fun cuadernoRecuperado(documentoId: String) = "recuperado-${documentoId.take(16)}"

    private fun guardarRecuperadas(paginas: List<PaginaGuardada>, momento: String) {
        val cuadernos = paginas.map { it.cuadernoId }.distinct().associateWith { id ->
            val actual = biblioteca.cuadernos[id]
            if (actual != null && conSitio(id) && biblioteca.visible(actual)) return@associateWith actual
            actual?.copy(borradoEn = null, carpetaId = null) ?: Cuaderno(
                id,
                if (id == RECUPERADAS) "Recuperadas" else if (esEnlazado(id)) "Nota de MI lector recuperada" else if (conSitio(id)) "Cuaderno importado recuperado" else "PDF recuperado",
                null, momento, version = 0,
            )
        }
        guardar(
            biblioteca.copy(
                cuadernos = biblioteca.cuadernos + cuadernos,
                paginas = biblioteca.paginas + paginas.associateBy { it.id },
            ),
        )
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
        biblioteca = conRevision.preparada()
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
    private fun colocar(p: PaginaGuardada, posicion: Int) = colocar(listOf(p), posicion)

    /** Lo mismo con varias seguidas, todas del mismo cuaderno. */
    private fun colocar(nuevas: List<PaginaGuardada>, posicion: Int): Map<String, PaginaGuardada> {
        val ids = nuevas.mapTo(HashSet()) { it.id }
        val todas = biblioteca.paginasDe(nuevas.first().cuadernoId).filter { it.id !in ids }.toMutableList()
        todas.addAll(posicion.coerceIn(0, todas.size), nuevas)
        return todas.mapIndexedNotNull { i, q ->
            when {
                q.id in ids -> q.copy(orden = i)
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
        val CONFLICTO = Regex("[A-Za-z0-9_-]{1,120}\\.json\\.gz")
    }
}
