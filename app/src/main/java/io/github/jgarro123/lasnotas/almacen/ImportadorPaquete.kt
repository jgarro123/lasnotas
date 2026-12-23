package io.github.jgarro123.lasnotas.almacen

import java.io.IOException
import java.io.InputStream
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream

/** Cómo va. Los tres se llaman desde el hilo que importa. */
interface AvancePaquete {
    /** Se llama a menudo: aquí se espera mientras alguien escribe. True para dejarlo donde va. */
    fun cancelar(): Boolean = false

    /** Ya se sabe qué trae y que cabe; todavía no ha cambiado nada. [nuevos]: los cuadernos que no estaban o están incompletos. */
    fun alEmpezar(nuevos: Set<String>) = Unit
    fun alAvanzar(bytes: Long, total: Long, cuadernos: Int) = Unit

    /** La biblioteca tiene cuadernos nuevos, ya completos. */
    fun alGuardar(biblioteca: Biblioteca, milisegundos: Long) = Unit

    /** Si ese cuaderno está abierto: sus hojas no se cambian por otras debajo de quien las mira. */
    fun enUso(cuadernoId: String): Boolean = false
}

/** El resultado, contado sobre lo que de verdad hay en la tableta al terminar. */
data class ResumenPaquete(
    val cuadernos: Int,
    val completos: Int,
    val hojas: Int,
    val hojasPresentes: Int,
    val trazos: Long,
    val trazosPresentes: Long,
    /** Cuadernos que no estaban antes. */
    val nuevos: Int,
    /** Hojas que ya se habían importado y ahora traían algo más nuevo, o a las que les faltaba el contenido. */
    val renovadas: Int,
    /** Hojas distintas en el paquete que no se tocaron porque aquí se cambiaron. Por cuaderno. */
    val editados: List<String>,
    val enPapelera: List<String>,
    /** Los que no entraron, con el motivo. */
    val fallidos: List<String>,
    /** Entró todo, pero algo no se va a ver bien. */
    val avisos: List<String>,
    /** Null si se llegó al final del paquete. */
    val interrumpido: String?,
) {
    val completo get() = completos == cuadernos
}

/**
 * Mete en la biblioteca los cuadernos de un paquete. Se puede repetir: lo que ya está no se duplica y lo que se
 * haya cambiado aquí no se toca.
 *
 * Trabaja en un hilo propio y solo detiene el almacén un instante por tanda. Un cuaderno entra entero o no entra; si se
 * corta, lo ya guardado se queda y la próxima vez sigue con el resto.
 */
class ImportadorPaquete(private val almacen: AlmacenNotas, private val avance: AvancePaquete = object : AvancePaquete {}) {
    private class Cancelada : Exception()
    private class SinGuardar(causa: IOException) : Exception(causa)

    private val fallidos = LinkedHashMap<String, String>()
    private val editados = LinkedHashSet<String>()
    private val abiertos = LinkedHashSet<String>()
    private val avisos = LinkedHashSet<String>()
    private var renovadas = 0

    /** No cierra [entrada]. @throws PaqueteRechazado si no se llega a empezar. */
    fun importar(entrada: InputStream): ResumenPaquete {
        val zip = ZipInputStream(entrada.buffered(BLOQUE))
        val paquete = Paquete.leer(zip)
        val antes = almacen.biblioteca
        val enPapelera = paquete.cuadernos.filter { almacen.enPapelera(it, paquete) }.mapTo(HashSet()) { it.cuaderno.id }
        val faltan = paquete.archivos.filterKeys { !almacen.tiene(it) }.values.sum()
        if (!almacen.cabe(faltan)) {
            throw PaqueteRechazado("Falta espacio en la tablet: hacen falta ${faltan / 1_000_000 + 100} MB libres, además del paquete. No se ha cambiado nada.")
        }
        val nuevos = paquete.cuadernos.map { it.cuaderno.id }.filterTo(HashSet()) { it !in antes.cuadernos && it !in enPapelera }
        avance.alEmpezar(nuevos + almacen.incompletos())
        val interrumpido = try {
            recorrer(zip, paquete, enPapelera)
            null
        } catch (_: Cancelada) {
            "Lo dejaste a medias."
        } catch (_: SinGuardar) {
            "No se pudo guardar en la tablet. Comprueba que haya espacio. Lo que ya había sigue igual."
        } catch (e: PdfRechazado) {
            e.motivo.mensaje
        } catch (e: IOException) {
            "El paquete no se pudo leer hasta el final: puede estar incompleto. ${e.message.orEmpty()}".trim()
        } finally {
            almacen.descartarPreparadas()
        }
        return resumen(paquete, enPapelera, nuevos.count { it in almacen.biblioteca.cuadernos }, interrumpido)
    }

    private fun recorrer(zip: ZipInputStream, paquete: Paquete, enPapelera: Set<String>) {
        val deQuien = paquete.cuadernos.flatMap { c -> c.archivos.map { it to c } }.groupBy({ it.first }, { it.second })
        val fichas = paquete.cuadernos.flatMap { it.paginas }.associateBy { it.id }
        val total = paquete.archivos.values.sum()
        val trazos = HashMap<String, Int>()
        val sinContar = HashSet<String>() // alguna de sus hojas ya estaba, y no se ha vuelto a abrir
        val vistos = HashSet<String>()
        var siguiente = 0
        var hechos = 0L
        val tanda = Tanda(avance::enUso)
        try {
            fun cerrarLosCompletos() {
                while (siguiente < paquete.cuadernos.size && vistos.containsAll(paquete.cuadernos[siguiente].archivos)) {
                    val c = paquete.cuadernos[siguiente++]
                    val id = c.cuaderno.id
                    if (id !in fallidos && id !in enPapelera && id !in sinContar && (trazos[id] ?: 0) != c.trazos) fallidos[id] = "trae menos trazos de los que dice su lista"
                    if (id in fallidos || id in enPapelera) tanda.quitar(c) else tanda.cuadernos += c
                    if (tanda.cuadernos.size >= CUADERNOS_POR_TANDA || tanda.bytes >= BYTES_POR_TANDA || tanda.hojas >= HOJAS_POR_TANDA) {
                        if (avance.cancelar()) throw Cancelada() // aquí se espera al lápiz: se va a escribir la biblioteca
                        guardar(tanda, paquete)
                    }
                }
            }
            cerrarLosCompletos()
            while (true) {
                if (avance.cancelar()) throw Cancelada()
                val entrada = zip.nextEntry ?: break
                val duenos = deQuien[entrada.name] ?: continue // de una versión posterior, o no hace falta
                val sirve = duenos.any { it.cuaderno.id !in enPapelera && it.cuaderno.id !in fallidos }
                try {
                    val pagina = PAGINA.matchEntire(entrada.name)?.groupValues?.get(1)
                    if (pagina != null) {
                        val ficha = fichas.getValue(pagina)
                        if (sirve) {
                            val datos = zip.leerTodo(MAXIMO_PAGINA)
                            if (datos == null) fallidos.putIfAbsent(ficha.cuadernoId, NO_CABE)
                            else recibirPagina(ficha, datos, tanda).let { if (it == null) sinContar += ficha.cuadernoId else trazos.merge(ficha.cuadernoId, it, Int::plus) }
                        }
                    } else if (sirve && !almacen.tiene(entrada.name) && entrada.name !in tanda.originales) {
                        val copia = almacen.recibirOriginal(entrada.name, zip, Vigila())
                        if (copia == null) duenos.forEach { fallidos.putIfAbsent(it.cuaderno.id, "uno de sus archivos está dañado") }
                        else {
                            tanda.originales[entrada.name] = copia
                            tanda.bytes += copia.archivo.length()
                            if (!almacen.seAbre(copia, entrada.name)) duenos.forEach { avisos += "${it.cuaderno.nombre.trim()}: su PDF no se puede mostrar. Lo escrito sí." }
                        }
                    }
                } catch (e: PdfRechazado) {
                    // Sin sitio o sin poder leer no tiene sentido seguir; un archivo que nunca va a entrar no debe parar a los demás.
                    if (e.motivo != PdfRechazado.Motivo.ENORME && e.motivo != PdfRechazado.Motivo.DANADO) throw e
                    duenos.forEach { fallidos.putIfAbsent(it.cuaderno.id, if (e.motivo == PdfRechazado.Motivo.ENORME) NO_CABE else "uno de sus archivos está dañado") }
                } catch (_: OutOfMemoryError) {
                    duenos.forEach { fallidos.putIfAbsent(it.cuaderno.id, NO_CABE) }
                } catch (e: ArchivoDanado) {
                    duenos.forEach { fallidos.putIfAbsent(it.cuaderno.id, "una de sus hojas está dañada") }
                } catch (e: VersionMasNueva) {
                    duenos.forEach { fallidos.putIfAbsent(it.cuaderno.id, "es de una versión más nueva de la app") }
                }
                vistos += entrada.name
                hechos += paquete.archivos[entrada.name] ?: 0
                cerrarLosCompletos()
                avance.alAvanzar(hechos, total, siguiente)
            }
            if (siguiente < paquete.cuadernos.size) throw IOException("Faltan archivos.")
        } finally {
            // Lo que ya está completo se guarda aunque el resto no se pueda leer.
            try {
                guardar(tanda, paquete)
            } finally {
                tanda.originales.values.forEach { it.archivo.delete() }
            }
        }
        almacen.incorporarCarpetas(paquete.carpetas.values)
        avance.alGuardar(almacen.biblioteca, 0)
    }

    /** Comprueba la hoja, la deja preparada y dice cuántos trazos trae. Null si no hace falta: no se abre. */
    private fun recibirPagina(ficha: PaginaGuardada, datos: ByteArray, tanda: Tanda): Int? {
        // Antes que nada: al seguir o repetir, casi todas están ya y se comprobaron al entrar.
        when (almacen.compararImportada(ficha, datos)) {
            ComoEsta.IGUAL -> return null
            ComoEsta.EDITADA -> {
                editados += ficha.cuadernoId
                return null
            }
            ComoEsta.RENOVAR -> if (tanda.enUso(ficha.cuadernoId)) {
                abiertos += ficha.cuadernoId
                return null
            }
            ComoEsta.NUEVA, ComoEsta.REPONER -> Unit
        }
        // Comprimido puede parecer pequeño y no caber en la memoria.
        val cabe = try {
            GZIPInputStream(datos.inputStream()).use { it.cabeEn(MAXIMO_PAGINA_ABIERTA) }
        } catch (e: IOException) {
            throw ArchivoDanado("Una página", e)
        }
        if (!cabe) {
            fallidos.putIfAbsent(ficha.cuadernoId, NO_CABE)
            return null
        }
        val leida = Formato.leerPagina(datos)
        if (leida.paginaId != ficha.id || leida.cuadernoId != ficha.cuadernoId) throw ArchivoDanado("Una página")
        almacen.prepararPagina(ficha.id, datos)
        tanda.paginas += ficha.id
        tanda.bytes += datos.size
        return leida.trazos.size
    }

    private fun guardar(tanda: Tanda, paquete: Paquete) {
        if (tanda.cuadernos.isEmpty()) return
        val desde = System.nanoTime()
        try {
            renovadas += almacen.incorporarTanda(tanda, paquete.carpetas)
        } catch (e: IOException) {
            throw SinGuardar(e)
        } finally {
            tanda.vaciar() // si falló, no se intenta otra vez: esas hojas vuelven a salir del paquete
        }
        avance.alGuardar(almacen.biblioteca, (System.nanoTime() - desde) / 1_000_000)
    }

    private inner class Vigila : AvanceImportacion() {
        override fun alCopiar(bytes: Long) {
            if (avance.cancelar()) throw Cancelada()
        }
    }

    private fun resumen(paquete: Paquete, enPapelera: Set<String>, nuevos: Int, interrumpido: String?): ResumenPaquete {
        val b = almacen.biblioteca
        fun estan(c: CuadernoDelPaquete) = c.paginas.count { p -> p.id in b.paginas && (p.versionContenido == 0 || almacen.puedeTenerAlgo(p.id)) }
        val completos = paquete.cuadernos.filter { c ->
            c.cuaderno.id in b.cuadernos && estan(c) == c.paginas.size && c.archivos.all { it.startsWith("paginas/") || almacen.tiene(it) }
        }
        fun nombres(ids: Collection<String>) = paquete.cuadernos.filter { it.cuaderno.id in ids }.map { it.cuaderno.nombre.trim() }
        return ResumenPaquete(
            paquete.cuadernos.size, completos.size,
            paquete.cuadernos.sumOf { it.paginas.size }, paquete.cuadernos.sumOf(::estan),
            paquete.cuadernos.sumOf { it.trazos.toLong() }, completos.sumOf { it.trazos.toLong() },
            nuevos, renovadas, nombres(editados), nombres(enPapelera),
            paquete.cuadernos.mapNotNull { c -> fallidos[c.cuaderno.id]?.let { "${c.cuaderno.nombre.trim()}: $it" } },
            avisos.toList() + nombres(abiertos).map { "$it: estaba abierto y no se puso al día. Ciérralo e importa otra vez." }, interrumpido,
        )
    }

    /** Lo que se va a guardar de una vez. */
    internal class Tanda(val enUso: (String) -> Boolean = { false }) {
        val cuadernos = ArrayList<CuadernoDelPaquete>()

        /** Hojas ya preparadas en el disco. */
        val paginas = HashSet<String>()
        val originales = LinkedHashMap<String, Documentos.Copia>()
        var bytes = 0L
        val hojas get() = cuadernos.sumOf { it.paginas.size }

        fun quitar(c: CuadernoDelPaquete) {
            paginas -= c.paginas.mapTo(HashSet()) { it.id }
        }

        fun vaciar() {
            cuadernos.forEach(::quitar)
            cuadernos.clear()
            bytes = 0
        }
    }

    private companion object {
        val PAGINA = Regex("paginas/([A-Za-z0-9_-]{1,100})\\.json\\.gz")
        // Abrirla ocupa varias veces eso en la memoria.
        const val MAXIMO_PAGINA = 48 shl 20
        const val MAXIMO_PAGINA_ABIERTA = 48L shl 20
        const val NO_CABE = "uno de sus archivos es demasiado grande para esta tablet"

        // La biblioteca se escribe entera en cada tanda: con una por cuaderno serían cientos de escrituras.
        const val CUADERNOS_POR_TANDA = 20
        const val HOJAS_POR_TANDA = 400
        const val BYTES_POR_TANDA = 40L shl 20
    }
}

/** Una hoja del paquete frente a la de aquí. REPONER: aquí está su ficha, pero falta su contenido. */
enum class ComoEsta { NUEVA, IGUAL, RENOVAR, REPONER, EDITADA }
