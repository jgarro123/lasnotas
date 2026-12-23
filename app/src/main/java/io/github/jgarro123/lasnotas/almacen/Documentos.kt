package io.github.jgarro123.lasnotas.almacen

import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest
import java.util.UUID

/** Por qué no se pudo importar un PDF, dicho para el usuario. */
class PdfRechazado(val motivo: Motivo, causa: Throwable? = null) : IOException(motivo.mensaje, causa) {
    enum class Motivo(val mensaje: String) {
        NO_SE_LEE("No se pudo leer el archivo. Si está en la nube, descárgalo primero a la tablet."),
        DANADO("El archivo está dañado o no es un PDF."),
        CON_CLAVE("El PDF está protegido con contraseña. Guarda una copia sin contraseña e impórtala."),
        ENORME("El PDF es demasiado grande. El máximo es de ${MAXIMO_BYTES / MB} MB."),
        MUCHAS_PAGINAS("El PDF tiene demasiadas páginas. El máximo es de $MAXIMO_PAGINAS."),
        CUADERNO_LLENO("Este cuaderno pasaría de $MAXIMO_PAGINAS páginas. Inserta menos o importa el PDF como otro cuaderno."),
        SIN_ESPACIO("No hay espacio suficiente en la tablet para importar este PDF."),
        SIN_GUARDAR("No se pudo guardar el PDF. No se ha cambiado nada."),
        CANCELADA("Importación cancelada."),
    }
}

private const val MB = 1024L * 1024

/** Más que esto tardaría mucho en copiarse a Drive y dejaría poco sitio a las notas. */
const val MAXIMO_BYTES = 200 * MB

/** En un PDF, y en un cuaderno al insertar. La lista de páginas se guarda completa con cada cambio: así sigue siendo rápido. */
const val MAXIMO_PAGINAS = 2000

/** Una importación nunca puede dejar la tableta sin sitio para lo que se escriba después. */
private const val RESERVA = 100 * MB

internal fun File.espacioLibre(): Long = generateSequence(this) { it.parentFile }.first { it.exists() }.usableSpace

/** El tamaño de una página de PDF en puntos, ya girada como se ve. */
data class MedidaPdf(val ancho: Int, val alto: Int) {
    /** El lado corto mide 1000, igual que en una hoja en blanco: el lápiz se ve del mismo grosor. */
    fun enUnidades(): Pair<Float, Float> {
        val corto = minOf(ancho, alto).toFloat()
        return 1000f * ancho / corto to 1000f * alto / corto
    }
}

/**
 * Abre un PDF para saber cuántas páginas tiene y cuánto miden. Se puede reemplazar en las pruebas. Los dos
 * métodos lanzan [PdfRechazado] si está dañado, tiene contraseña o demasiadas páginas.
 */
interface LectorPdf {
    /** Solo abre el archivo: tarda lo mismo con una página que con dos mil. */
    fun cuantas(archivo: File): Int

    /** Las medidas de [cuales], en ese orden, o de todas. Las páginas se cuentan desde 0. */
    fun medidas(archivo: File, cuales: List<Int>? = null, alMedir: (hechas: Int, total: Int) -> Unit): List<MedidaPdf>
}

/**
 * Un PDF ya copiado a la tableta que todavía no está en ningún cuaderno, para elegir sus páginas. Hay que
 * cerrarlo siempre: si no se llegó a usar, borra la copia.
 */
class PdfPreparado internal constructor(internal val copia: Documentos.Copia, val paginas: Int) : Closeable {
    /** Para dibujar las miniaturas. Deja de existir al insertarlo o al cerrar. */
    val archivo: File get() = copia.archivo

    override fun close() {
        copia.archivo.delete()
    }
}

/** Cómo va una importación. Cualquiera de sus métodos puede lanzar [PdfRechazado] para cancelarla. */
open class AvanceImportacion {
    open fun alCopiar(bytes: Long) = Unit
    open fun alMedir(hechas: Int, total: Int) = Unit

    /** Último momento para cancelar: lo que sigue ya no se interrumpe. */
    open fun confirmar() = Unit
}

/**
 * Los PDF importados, cada uno una sola vez aunque se importe varias, y sin modificar.
 *
 * ```
 * {uuid}.tmp               se está copiando
 * {sha256}.importando      copia completa; falta que la biblioteca la mencione
 * {sha256}.pdf             definitivo: nunca se borra ni se cambia
 * ```
 *
 * Las imágenes insertadas se guardan igual, en otra carpeta y con su formato en el id: `{sha256}.jpg`.
 *
 * El nombre intermedio distingue, tras un corte, una importación sin terminar (se borra) de un
 * original cuya biblioteca se perdió (se rescata).
 */
internal class Documentos(
    private val carpeta: File,
    private val espacioLibre: () -> Long,
    /** Lo que se añade al id para formar el nombre definitivo. */
    private val extension: String = PDF,
    private val maximo: Long = MAXIMO_BYTES,
) {
    /** Un PDF ya copiado y a salvo en el disco, todavía sin su nombre definitivo. */
    class Copia(val archivo: File, val id: String)

    /** Para [bytes] más, y que aún quede sitio para lo que se escriba. */
    fun hayEspacio(bytes: Long = 0) = espacioLibre() - RESERVA >= bytes

    fun archivo(id: String): File? = listOf(definitivo(id), pendiente(id)).firstOrNull { it.exists() }

    /** Los que están, con una sola lectura de la carpeta: preguntar de uno en uno por miles se nota al abrir la app. */
    fun presentes(): Set<String> = carpeta.list().orEmpty().mapNotNullTo(HashSet()) { n ->
        if (n.endsWith(PENDIENTE)) n.removeSuffix(PENDIENTE) else n.takeIf { it.endsWith(extension) }?.removeSuffix(extension)
    }

    fun ids(): List<String> = carpeta.list().orEmpty().filter { it.endsWith(PDF) }.map { it.removeSuffix(PDF) }
        .filter(Formato::esDocumentoId).sorted()

    fun recibir(entrada: InputStream, avance: AvanceImportacion): Copia {
        val destino = temporal()
        var completo = false
        try {
            val resumen = MessageDigest.getInstance("SHA-256")
            var total = 0L
            var revisarEn = 0L
            alEscribir { Files.createDirectories(carpeta.toPath()) }
            val salida = alEscribir { FileOutputStream(destino) }
            salida.use {
                val bloque = ByteArray(BLOQUE)
                while (true) {
                    // Una nube puede fallar con cualquier excepción, no solo con IOException.
                    val n = try {
                        entrada.read(bloque)
                    } catch (e: Exception) {
                        throw PdfRechazado(PdfRechazado.Motivo.NO_SE_LEE, e)
                    }
                    if (n < 0) break
                    if (total + n > maximo) throw PdfRechazado(PdfRechazado.Motivo.ENORME)
                    if (total >= revisarEn) {
                        if (!hayEspacio()) throw PdfRechazado(PdfRechazado.Motivo.SIN_ESPACIO)
                        revisarEn = total + 4 * MB
                    }
                    alEscribir { salida.write(bloque, 0, n) }
                    resumen.update(bloque, 0, n)
                    total += n
                    avance.alCopiar(total)
                }
                alEscribir { salida.fd.sync() }
            }
            if (total == 0L) throw PdfRechazado(PdfRechazado.Motivo.DANADO)
            completo = true
            return Copia(destino, hexadecimal(resumen.digest()))
        } finally {
            if (!completo) destino.delete()
        }
    }

    private fun <T> alEscribir(accion: () -> T): T = try {
        accion()
    } catch (e: IOException) {
        throw PdfRechazado(if (hayEspacio()) PdfRechazado.Motivo.SIN_GUARDAR else PdfRechazado.Motivo.SIN_ESPACIO, e)
    }

    /** Devuelve false si ese mismo PDF ya estaba guardado y en buen estado. */
    fun preparar(copia: Copia): Boolean {
        val existente = archivo(copia.id)
        if (existente != null) {
            if (intacto(existente, copia.id)) return false
            apartar(existente)
        }
        mover(copia.archivo, pendiente(copia.id))
        return true
    }

    /** Si falla no pasa nada: el archivo ya se puede usar y se terminará al abrir la app. */
    fun confirmar(id: String) {
        try {
            if (pendiente(id).exists()) mover(pendiente(id), definitivo(id))
        } catch (_: IOException) {
        }
    }

    fun deshacer(id: String) {
        pendiente(id).delete()
    }

    fun incorporar(id: String, descargar: (File) -> Unit) {
        val existente = archivo(id)
        if (existente != null) {
            if (intacto(existente, id)) return
            apartar(existente)
        }
        if (!hayEspacio()) throw PdfRechazado(PdfRechazado.Motivo.SIN_ESPACIO)
        Files.createDirectories(carpeta.toPath())
        val copia = temporal()
        try {
            descargar(copia)
            if (!intacto(copia, id)) throw ArchivoDanado("Un original de Drive")
            FileOutputStream(copia, true).use { it.fd.sync() }
            mover(copia, definitivo(id))
        } finally {
            copia.delete()
        }
    }

    /**
     * Al abrir la app: termina o deshace lo que un corte dejó a medias. Con [conservarTodo] no borra
     * copias completas, porque la biblioteca que las mencionaba puede ser la que se dañó.
     */
    fun ordenar(enUso: Set<String>, conservarTodo: Boolean) {
        for (archivo in carpeta.listFiles().orEmpty()) {
            when {
                archivo.name.endsWith(TEMPORAL) -> archivo.delete()
                archivo.name.endsWith(PENDIENTE) -> {
                    val id = archivo.name.removeSuffix(PENDIENTE)
                    if (id in enUso || conservarTodo) confirmar(id) else archivo.delete()
                }
            }
        }
    }

    private fun intacto(archivo: File, id: String) = huella(archivo) == id.substringBefore('.')

    private fun mover(de: File, a: File) {
        Files.move(de.toPath(), a.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        asegurarCarpeta(carpeta)
    }

    private fun temporal() = File(carpeta, "${UUID.randomUUID()}$TEMPORAL")
    private fun pendiente(id: String) = File(carpeta, "$id$PENDIENTE")
    private fun definitivo(id: String) = File(carpeta, "$id$extension")

    private companion object {
        const val PDF = ".pdf"
        const val PENDIENTE = ".importando"
    }
}
