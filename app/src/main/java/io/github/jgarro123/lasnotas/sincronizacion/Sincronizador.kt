package io.github.jgarro123.lasnotas.sincronizacion

import io.github.jgarro123.lasnotas.almacen.AlmacenNotas
import io.github.jgarro123.lasnotas.almacen.ArchivoDanado
import io.github.jgarro123.lasnotas.almacen.Biblioteca
import io.github.jgarro123.lasnotas.almacen.ContenidoPagina
import io.github.jgarro123.lasnotas.almacen.ContornoSimple
import io.github.jgarro123.lasnotas.almacen.Contornos
import io.github.jgarro123.lasnotas.almacen.Formato
import io.github.jgarro123.lasnotas.almacen.Imagen
import io.github.jgarro123.lasnotas.almacen.Letras
import io.github.jgarro123.lasnotas.almacen.LetrasSimples
import io.github.jgarro123.lasnotas.almacen.Margen
import io.github.jgarro123.lasnotas.almacen.Papel
import io.github.jgarro123.lasnotas.almacen.Reducidas
import io.github.jgarro123.lasnotas.almacen.VersionMasNueva
import io.github.jgarro123.lasnotas.almacen.dibujarSvg
import io.github.jgarro123.lasnotas.almacen.huella
import java.io.File
import java.io.IOException

object Rutas {
    const val BIBLIOTECA = "biblioteca.json.gz"
    fun trazos(paginaId: String) = "paginas/$paginaId.json.gz"
    fun dibujo(paginaId: String) = "dibujos/$paginaId.svg"
    fun pdf(cuadernoId: String) = "pdf/$cuadernoId.pdf"
    fun documento(documentoId: String) = "documentos/$documentoId.pdf"

    private val TRAZOS = Regex("paginas/([A-Za-z0-9_-]{1,100})\\.json\\.gz")
    fun paginaDe(ruta: String) = TRAZOS.matchEntire(ruta)?.groupValues?.get(1)

    private val DOCUMENTO = Regex("documentos/([0-9a-f]{64})\\.pdf")
    fun documentoDe(ruta: String) = DOCUMENTO.matchEntire(ruta)?.groupValues?.get(1)

    /** [archivo] ya lleva su extensión. */
    fun imagen(archivo: String) = "$IMAGENES$archivo"
    fun imagenDe(ruta: String) = ruta.removePrefix(IMAGENES).takeIf { ruta.startsWith(IMAGENES) && Imagen.esNombre(it) }
    private const val IMAGENES = "imagenes/"
}

sealed interface Resultado {
    /** Ciclo completo. Lo que mencione [avisos] se reintenta en el siguiente. */
    data class Terminado(
        val subidos: Int,
        val avisos: List<String>,
        /** Qué pasó con la copia con fecha, que se hace después. Null si no se intentó. */
        val historial: Historial? = null,
    ) : Resultado

    /** Se detuvo para no estorbar al lápiz; el siguiente ciclo sigue donde quedó. */
    data class Pausado(val subidos: Int) : Resultado
    data class NoDisponible(val motivo: RemotoNoDisponible.Motivo) : Resultado

    /** Drive tiene notas que esta tableta no conoce, o escribe otra. No se tocó nada. */
    data object RequiereRecuperar : Resultado
    data object OtraCuenta : Resultado
    data object ActualizarApp : Resultado

    data class Recuperado(val paginas: Int, val conflictos: Int, val avisos: List<String>) : Resultado
}

/**
 * Lleva las notas de la tableta a Drive. La tableta es la única que escribe; los demás
 * dispositivos solo leen. Se ejecuta en un hilo de fondo, distinto del de guardado.
 */
class Sincronizador(
    private val almacen: AlmacenNotas,
    private val remoto: AlmacenRemoto,
    archivoEstado: File,
    private val contornos: Contornos = ContornoSimple,
    /** Cambiarla vuelve a subir los dibujos cuando mejore la forma de generarlos. */
    private val versionDibujo: Int = 2,
    /** Se consulta entre archivo y archivo: false mientras se esté escribiendo. */
    private val puedeSeguir: () -> Boolean = { true },
    /** Crea el PDF de un cuaderno. Las páginas se leen de una en una, según se piden. */
    private val pdf: ((Sequence<ContenidoPagina>) -> ByteArray)? = null,
    private val letras: Letras = LetrasSimples,
    private val reducidas: Reducidas = Reducidas { null },
    /** Cuadernos que esperan permiso para subir. Mientras sigan intactos, para Drive no existen. */
    private val retenidos: () -> Set<String> = { emptySet() },
    /** Las copias con fecha. Sin ellas solo se tiene lo último. */
    private val copias: Copias? = null,
) {
    private val estado = EstadoSync(archivoEstado)

    private class Subida(
        val ruta: String,
        val marca: String,
        val nombre: String = ruta.substringAfterLast('/'),
        val datos: () -> Preparada?,
    )

    /** Se volvió a escribir a mitad de un PDF. */
    private class Interrumpida : Exception()
    private class Preparada(val marca: String, val datos: ByteArray, val archivo: File? = null) {
        constructor(marca: String, archivo: File) : this(marca, ByteArray(0), archivo)
    }

    @Synchronized
    fun sincronizar(): Resultado = proteger {
        val existentes = remoto.listar()
        if (hayQueRecuperar(existentes)) return@proteger Resultado.RequiereRecuperar

        // Los cambios que lleguen durante la subida quedan para el siguiente ciclo.
        val completa = almacen.biblioteca
        val biblioteca = completa.sinIntactos(retenidos())
        val porId = existentes.associateBy { it.id }
        val pendientes = subidasDe(biblioteca, completa.cuadernos.size - biblioteca.cuadernos.size).filter { s ->
            val e = estado.entradas[s.ruta]
            e?.marca != s.marca || porId[e.id]?.huella != e.huella
        }
        reservar(pendientes, porId.keys)
        val r = subir(pendientes)
        if (r !is Resultado.Terminado || copias == null) return@proteger r
        r.copy(
            historial = copias.hacer(biblioteca, existentes) { p ->
                // Lo que se acaba de subir ya tiene su huella. Lo que falló se lee del disco.
                estado.entradas[Rutas.trazos(p.id)]?.takeIf { it.marca == marca(p.versionContenido) }?.huella
            },
        )
    }

    /**
     * Trae a esta tableta lo que hay en Drive y pasa a ser la que escribe. Une por id sin borrar
     * nada de ningún lado. Hacen falta la confirmación del usuario y ninguna página abierta.
     */
    @Synchronized
    fun recuperar(): Resultado = proteger {
        val avisos = almacen.consolidarTodo().toMutableList()
        val existentes = remoto.listar()
        val bibliotecas = existentes.filter { it.ruta == Rutas.BIBLIOTECA }.mapNotNull {
            try {
                it to Formato.leerBiblioteca(remoto.leer(it.id), comprimida = true).biblioteca
            } catch (_: ArchivoDanado) {
                avisos += "La lista de cuadernos de Drive está dañada. Sus páginas irán a «Recuperadas»."
                null
            }
        }
        val principal = bibliotecas.maxByOrNull { (_, b) -> b.revision }

        val contenidos = HashMap<String, AlmacenNotas.PaginaCombinada>()
        val entradas = HashMap<String, EstadoSync.Entrada>()
        // Anotar su huella es lo que nos permite escribir encima: ya sabemos lo que contiene. Si
        // la otra tableta la cambia después, la huella será distinta y habrá que recuperar de nuevo.
        for ((archivo, _) in bibliotecas) {
            val ruta = if (archivo === principal?.first) archivo.ruta else "vista/${archivo.id}"
            entradas[ruta] = EstadoSync.Entrada(archivo.id, "recuperada", archivo.huella)
        }
        var conflictos = 0
        for (archivo in existentes) {
            val id = Rutas.paginaDe(archivo.ruta) ?: continue
            try {
                val combinada = almacen.incorporarPagina(id, remoto.leer(archivo.id))
                contenidos[id] = combinada
                if (combinada.hayConflicto) conflictos++
                entradas[archivo.ruta] =
                    if (combinada.ganoRemota) EstadoSync.Entrada(archivo.id, marca(combinada.version), archivo.huella)
                    else EstadoSync.Entrada(archivo.id)
            } catch (e: ArchivoDanado) {
                avisos += "Una página de Drive no se pudo leer: ${e.message}"
            } catch (e: ErrorRemoto) {
                avisos += "Una página de Drive no se pudo descargar: ${e.message}"
            }
        }
        // Los dibujos y los PDF se vuelven a generar sobre los mismos archivos.
        existentes.filter { it.ruta.startsWith("dibujos/") || it.ruta.startsWith("pdf/") }.forEach { entradas[it.ruta] = EstadoSync.Entrada(it.id) }

        avisos += almacen.incorporarBiblioteca(principal?.second ?: Biblioteca(), contenidos)
        // Después de la biblioteca: si se corta aquí, los originales ya tienen quien los mencione.
        for (archivo in existentes) {
            val imagen = Rutas.imagenDe(archivo.ruta)
            if (imagen != null) {
                entradas[archivo.ruta] = traer(archivo, imagen.substringBefore('.'), "Una imagen", almacen.imagen(imagen), avisos) {
                    almacen.incorporarImagen(imagen, it)
                }
            }
            val id = Rutas.documentoDe(archivo.ruta) ?: continue
            entradas[archivo.ruta] = traer(archivo, id, "Un PDF original", almacen.documento(id), avisos) {
                almacen.incorporarDocumento(id, it)
            }
        }
        avisos += almacen.revisarDocumentos()
        val faltan = almacen.documentosEnUso().count { almacen.documento(it) == null }
        if (faltan > 0) avisos += "Faltan $faltan PDF originales. Lo escrito encima está a salvo; al importar de nuevo el mismo PDF, reaparecen."
        val sinImagen = almacen.imagenesEnUso().count { almacen.imagen(it) == null }
        if (sinImagen > 0) avisos += "Faltan $sinImagen imágenes. Lo escrito está a salvo; al insertar de nuevo la misma foto, reaparecen."
        estado.entradas.clear()
        estado.entradas.putAll(entradas)
        estado.guardar()
        Resultado.Recuperado(contenidos.size, conflictos, avisos)
    }

    /** Baja un original, que nunca cambia: su [huella] es la de su contenido. Devuelve lo que hay que anotar de él. */
    private fun traer(
        archivo: ArchivoRemoto,
        huella: String,
        que: String,
        local: File?,
        avisos: MutableList<String>,
        incorporar: (descargar: (File) -> Unit) -> Unit,
    ): EstadoSync.Entrada = try {
        if (archivo.huella == huella) {
            incorporar { remoto.bajar(archivo.id, it) }
            EstadoSync.Entrada(archivo.id, ORIGINAL, huella)
        } else {
            // La copia de Drive no es el original. Si esta tableta lo tiene, lo repondrá.
            if (local == null) avisos += "$que: la copia de Drive está dañada."
            EstadoSync.Entrada(archivo.id)
        }
    } catch (e: RemotoNoDisponible) {
        throw e
    } catch (e: IOException) {
        avisos += "$que no se pudo recuperar: ${e.message}"
        EstadoSync.Entrada(archivo.id)
    } catch (e: ArchivoDanado) {
        avisos += e.message.orEmpty()
        EstadoSync.Entrada(archivo.id)
    }

    /**
     * Estas páginas van a entrar con el contenido de otro día y quizá con un número de versión que ya se subió.
     * Se olvida lo que se sabía de ellas, para que se vuelvan a subir sobre los mismos archivos.
     */
    @Synchronized
    fun olvidar(paginas: Collection<String>) {
        for (ruta in paginas.flatMap { listOf(Rutas.trazos(it), Rutas.dibujo(it)) }) {
            estado.entradas[ruta]?.let { estado.entradas[ruta] = EstadoSync.Entrada(it.id) }
        }
        estado.guardar()
    }

    private fun proteger(ciclo: () -> Resultado): Resultado = try {
        val cuenta = remoto.cuenta()
        if (estado.cuenta != null && estado.cuenta != cuenta) {
            // Como en el lector: una biblioteca nunca se envía por descuido a otra cuenta.
            Resultado.OtraCuenta
        } else {
            estado.cuenta = cuenta
            ciclo()
        }
    } catch (e: RemotoNoDisponible) {
        Resultado.NoDisponible(e.motivo)
    } catch (_: VersionMasNueva) {
        Resultado.ActualizarApp
    }

    private fun hayQueRecuperar(existentes: List<ArchivoRemoto>): Boolean {
        // Instalación nueva y Drive con notas: subir ahora podría tapar las que ya había.
        // Las copias con fecha no cuentan: nunca se tapan, y si solo quedan ellas no hay nada que combinar.
        if (estado.entradas.isEmpty()) return existentes.any { !it.ruta.startsWith(RutasCopia.PREFIJO) }
        val conocidas = estado.entradas.values.mapNotNullTo(HashSet()) { it.huella }
        return existentes.filter { it.ruta == Rutas.BIBLIOTECA && it.huella !in conocidas }.any { archivo ->
            val copia = try {
                Formato.leerBiblioteca(remoto.leer(archivo.id), comprimida = true)
            } catch (_: ArchivoDanado) {
                return@any false // la tableta tiene la buena y la vuelve a subir
            }
            copia.dispositivoId != almacen.dispositivoId || copia.biblioteca.revision > almacen.biblioteca.revision
        }
    }

    /** Primero las páginas y al final la biblioteca, para que no anuncie algo que aún no está. */
    private fun subidasDe(biblioteca: Biblioteca, sinSubir: Int): List<Subida> {
        val paginas = biblioteca.paginas.values.filter { it.versionContenido > 0 }.sortedBy { it.id }.flatMap { p ->
            listOf(
                Subida(Rutas.trazos(p.id), marca(p.versionContenido)) {
                    almacen.paginaLista(p.id)?.let { Preparada(marca(it.versionContenido), it.datos) }
                },
                biblioteca.papelDe(p).let { papel ->
                    // Si faltaba una imagen, el dibujo se rehace cuando aparezca.
                    val faltan = p.imagenes.count { almacen.imagen(it) == null }
                    Subida(Rutas.dibujo(p.id), marcaDibujo(p.versionContenido, papel, p.margen, faltan)) {
                        almacen.paginaLista(p.id)?.let {
                            // Manda la biblioteca: el archivo de la página puede tener la hoja anterior.
                            val svg = dibujarSvg(Formato.leerPagina(it.datos).con(papel, p.margen), contornos, letras, reducidas)
                            Preparada(marcaDibujo(it.versionContenido, papel, p.margen, faltan), svg.toByteArray())
                        }
                    }
                },
            )
        }
        // Dar el permiso no cambia la revisión, pero sí lo que hay que contar.
        val marca = "r${biblioteca.revision}" + if (sinSubir == 0) "" else "-sin$sinSubir"
        return paginas + Subida(Rutas.BIBLIOTECA, marca) {
            Preparada(marca, Formato.comprimir(Formato.biblioteca(biblioteca, almacen.dispositivoId)))
        } + imagenesDe(biblioteca) + originalesDe(biblioteca) + pdfDe(biblioteca)
    }

    /** Las imágenes insertadas y las elegidas para carpetas y cuadernos, sin modificar y una vez cada una, como los PDF importados. */
    private fun imagenesDe(biblioteca: Biblioteca): List<Subida> =
        biblioteca.imagenes.toSortedSet().mapNotNull { nombre ->
            val archivo = almacen.imagen(nombre) ?: return@mapNotNull null
            Subida(Rutas.imagen(nombre), ORIGINAL) {
                if (huella(archivo) != nombre.substringBefore('.')) throw ArchivoDanado("Una imagen")
                Preparada(ORIGINAL, archivo)
            }
        }

    /**
     * Los PDF importados. Van después de la biblioteca aunque ella los mencione: son lo más pesado, y
     * una red mala no debe retrasar lo escrito a mano. Nunca cambian, así que se suben una vez.
     */
    private fun originalesDe(biblioteca: Biblioteca): List<Subida> {
        val primera = biblioteca.paginas.values.filter { it.fondo != null }.groupBy { it.fondo!!.documentoId }
            .mapValues { (_, paginas) -> biblioteca.cuadernos[paginas.first().cuadernoId]?.nombre ?: "PDF" }
        return primera.toSortedMap().mapNotNull { (id, nombre) ->
            val archivo = almacen.documento(id) ?: return@mapNotNull null
            Subida(Rutas.documento(id), ORIGINAL, "$nombre (original).pdf") {
                if (huella(archivo) != id) throw ArchivoDanado("El PDF original de «$nombre»")
                Preparada(ORIGINAL, archivo)
            }
        }
    }

    /** Un PDF por cuaderno a la vista. Al final: es una comodidad, y lo importante ya está a salvo. */
    private fun pdfDe(biblioteca: Biblioteca): List<Subida> {
        val crear = pdf ?: return emptyList()
        return biblioteca.cuadernos.values.filter(biblioteca::visible).sortedBy { it.id }.mapNotNull { cuaderno ->
            val paginas = biblioteca.paginasDe(cuaderno.id).filter { it.versionContenido > 0 }
            if (paginas.isEmpty()) return@mapNotNull null
            // Todavía no se sabe dibujar aquí el fondo, y un PDF con las notas flotando sin él engaña.
            // Lo mismo con las imágenes y los textos. Ver docs/almacenamiento-y-drive.md, sección 13.
            if (paginas.any { it.fondo != null || it.objetos > 0 }) return@mapNotNull null
            val contenido = paginas.joinToString(prefix = "$versionDibujo ${cuaderno.nombre} ") { "${it.id}:${it.versionContenido}${marca(biblioteca.papelDe(it))}${marca(it.margen)}" }
            val marca = huella(contenido.toByteArray())
            Subida(Rutas.pdf(cuaderno.id), marca, "${cuaderno.nombre}.pdf") {
                Preparada(marca, crear(paginas.asSequence().mapNotNull { p ->
                    if (!puedeSeguir()) throw Interrumpida()
                    almacen.paginaLista(p.id)?.let { Formato.leerPagina(it.datos).con(biblioteca.papelDe(p), p.margen) }
                }))
            }
        }
    }

    private companion object {
        const val ORIGINAL = "original"
    }

    private fun marca(version: Int) = "v$version"

    /** Cambiar el tipo de hoja o ampliarla rehace el dibujo aunque no cambie lo escrito. */
    private fun marcaDibujo(version: Int, papel: Papel, margen: Margen, faltan: Int) = "v$version-d$versionDibujo" +
        marca(papel) + marca(margen) + if (faltan == 0) "" else "-faltan$faltan"

    private fun marca(m: Margen) = if (m.esNada) "" else "-m${m.izquierda},${m.arriba},${m.derecha},${m.abajo}"

    /** Vacía en una hoja blanca, y sin lo que sea como siempre: así no se rehace lo que ya está en Drive. */
    private fun marca(papel: Papel) = if (papel.esBlanca) "" else papel.visible.run {
        "-$clave,$separacion,$color" + (if (grosor == Papel.GROSOR) "" else ",g$grosor") + if (colorHoja == Papel.BLANCO) "" else ",h$colorHoja"
    }

    /** Los id se anotan antes de subir: si se corta la red, se repite sobre el mismo archivo. */
    private fun reservar(pendientes: List<Subida>, existentes: Set<String>) {
        val sinId = pendientes.filter { s ->
            val e = estado.entradas[s.ruta]
            // Confirmado antes y ausente ahora: alguien lo borró en Drive, se crea de nuevo.
            e == null || (e.marca != null && e.id !in existentes)
        }
        for (grupo in sinId.chunked(1000)) {
            val ids = remoto.reservarIds(grupo.size)
            grupo.forEachIndexed { i, s -> estado.entradas[s.ruta] = EstadoSync.Entrada(ids[i]) }
        }
        estado.guardar()
    }

    private fun subir(pendientes: List<Subida>): Resultado {
        var subidos = 0
        val avisos = ArrayList<String>()
        try {
            for (s in pendientes) {
                if (!puedeSeguir()) return Resultado.Pausado(subidos)
                try {
                    val lista = s.datos() ?: throw ArchivoDanado("${s.ruta} no está en la tableta o")
                    val id = estado.entradas.getValue(s.ruta).id
                    val esperada = if (lista.archivo == null) huella(lista.datos) else huella(lista.archivo)
                    val guardado = if (lista.archivo == null) remoto.guardar(id, s.ruta, s.nombre, lista.datos)
                    else remoto.guardar(id, s.ruta, s.nombre, lista.archivo)
                    if (guardado.huella != esperada) {
                        throw ErrorRemoto("Drive no confirmó ${s.ruta}.")
                    }
                    estado.entradas[s.ruta] = EstadoSync.Entrada(id, lista.marca, esperada)
                    if (++subidos % 20 == 0) estado.guardar()
                } catch (_: Interrumpida) {
                    return Resultado.Pausado(subidos)
                } catch (e: ErrorRemoto) {
                    avisos += e.message.orEmpty()
                } catch (e: ArchivoDanado) {
                    avisos += e.message.orEmpty()
                }
            }
        } finally {
            // Si esto no llega a guardarse, lo peor que pasa es repetir algunas subidas.
            estado.guardar()
        }
        return Resultado.Terminado(subidos, avisos)
    }
}
