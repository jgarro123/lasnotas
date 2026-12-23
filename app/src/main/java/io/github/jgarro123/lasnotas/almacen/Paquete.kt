package io.github.jgarro123.lasnotas.almacen

import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipInputStream

/** Todo cuaderno y carpeta que llega en un paquete lo lleva: nunca se confunde con uno creado aquí. */
const val IMPORTADO = "importado-"

/** Por qué no se puede importar un paquete, dicho para el usuario. */
class PaqueteRechazado(mensaje: String, causa: Throwable? = null) : IOException(mensaje, causa)

/** Lo que un cuaderno necesita del paquete. [archivos] incluye sus originales aunque los comparta con otros. */
class CuadernoDelPaquete(val cuaderno: Cuaderno, val paginas: List<PaginaGuardada>, val trazos: Int, val objetos: Int, val archivos: List<String>)

/**
 * Cuadernos preparados fuera de la app, por ejemplo con las notas de otra. Es un ZIP que se lee una sola vez y de
 * corrido, sin copiarlo antes. El formato está en docs/importar-notas.md.
 */
class Paquete private constructor(
    val nombre: String,
    val carpetas: Map<String, Carpeta>,
    /** En el orden en que llegan completos. */
    val cuadernos: List<CuadernoDelPaquete>,
    /** Lo que ocupa cada archivo. */
    val archivos: Map<String, Long>,
) {
    companion object {
        const val FORMATO_PAQUETE = 1
        private const val INDICE = "paquete.json"
        private const val MAXIMO_INDICE = 64 shl 20

        /** Lee el principio de [zip] y lo deja listo para sus archivos. */
        fun leer(zip: ZipInputStream): Paquete {
            val entrada = try {
                zip.nextEntry
            } catch (e: IOException) {
                throw PaqueteRechazado("No se pudo leer el archivo. Si está en la nube, descárgalo primero a la tablet.", e)
            }
            if (entrada?.name != INDICE) throw PaqueteRechazado("Ese archivo no es un paquete de Las notas.")
            val datos = zip.leerTodo(MAXIMO_INDICE) ?: throw PaqueteRechazado("La lista del paquete es demasiado grande.")
            try {
                val json = JSONObject(String(datos))
                if (json.getString("tipo") != "paquete") throw PaqueteRechazado("Ese archivo no es un paquete de Las notas.")
                if (json.getInt("formato") > FORMATO_PAQUETE) throw PaqueteRechazado("El paquete es de una versión más nueva de Las notas. Actualiza la app.")
                return leer(json)
            } catch (e: VersionMasNueva) {
                throw PaqueteRechazado(e.message.orEmpty(), e)
            } catch (e: JSONException) {
                throw PaqueteRechazado("La lista del paquete está dañada.", e)
            } catch (e: IllegalArgumentException) {
                throw PaqueteRechazado("La lista del paquete está dañada.", e)
            } catch (e: ArchivoDanado) {
                throw PaqueteRechazado("La lista del paquete está dañada.", e)
            }
        }

        private fun leer(json: JSONObject): Paquete {
            val b = Formato.leerBiblioteca(json.getJSONObject("biblioteca").toString().toByteArray()).biblioteca
            val paginas = b.paginas.values.groupBy { it.cuadernoId }
            val tamanos = json.getJSONObject("archivos").let { a -> a.keys().asSequence().associateWith { a.getLong(it) } }
            val cuadernos = with(Formato) {
                json.getJSONArray("cuadernos").objetos { c ->
                    val cuaderno = requireNotNull(b.cuadernos[c.getString("id")]) { "Falta un cuaderno" }
                    val archivos = c.getJSONArray("archivos").let { lista -> List(lista.length()) { lista.getString(it) } }
                    CuadernoDelPaquete(cuaderno, paginas[cuaderno.id].orEmpty(), c.getInt("trazos"), c.getInt("objetos"), archivos)
                }
            }
            require((b.carpetas.keys + b.cuadernos.keys).all { it.startsWith(IMPORTADO) }) { "Identificador ajeno" }
            require(cuadernos.size == b.cuadernos.size && cuadernos.sumOf { it.paginas.size } == b.paginas.size) { "Lista incompleta" }
            require(cuadernos.all { c -> c.cuaderno.carpetaId.let { it != null && it in b.carpetas } }) { "Falta una carpeta" }
            require(b.carpetas.values.all { it.carpetaId == null || it.carpetaId in b.carpetas }) { "Falta una carpeta" }
            require(cuadernos.all { c -> c.archivos.all { it in tamanos } && c.necesarios().all { it in c.archivos } }) { "Falta un archivo" }
            return Paquete(json.getString("nombre"), b.carpetas, cuadernos, tamanos)
        }

        private fun CuadernoDelPaquete.necesarios() = paginas.flatMap { p ->
            listOfNotNull(rutaPagina(p.id).takeIf { p.versionContenido > 0 }, p.fondo?.let { rutaDocumento(it.documentoId) }) + p.imagenes.map(::rutaImagen)
        }

        fun rutaPagina(id: String) = "paginas/$id.json.gz"
        fun rutaDocumento(id: String) = "documentos/$id.pdf"
        fun rutaImagen(archivo: String) = "imagenes/$archivo"
    }
}

/** El resto de lo que se está leyendo. Null si pasa de [maximo]: no debe llenar la memoria. */
internal fun InputStream.leerTodo(maximo: Int): ByteArray? {
    val salida = java.io.ByteArrayOutputStream()
    val bloque = ByteArray(BLOQUE)
    while (true) {
        val n = read(bloque)
        if (n < 0) return salida.toByteArray()
        if (salida.size() + n > maximo) return null
        salida.write(bloque, 0, n)
    }
}

/** Lee hasta el final sin guardar nada. */
internal fun InputStream.cabeEn(maximo: Long): Boolean {
    val bloque = ByteArray(BLOQUE)
    var total = 0L
    while (true) {
        val n = read(bloque)
        if (n < 0) return true
        total += n
        if (total > maximo) return false
    }
}
