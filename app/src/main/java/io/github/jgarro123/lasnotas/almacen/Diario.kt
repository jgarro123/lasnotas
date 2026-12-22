package io.github.jgarro123.lasnotas.almacen

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.util.zip.CRC32

sealed interface Operacion {
    class Agregar(val trazos: List<TrazoGuardado>) : Operacion

    /** De trazos o de objetos: los id no se repiten entre unos y otros. */
    class Quitar(val ids: Collection<String>) : Operacion

    /** Pone cada objeto o reemplaza al que tenía su id. Mover uno es una sola línea del diario. */
    class Poner(val objetos: List<Objeto>) : Operacion
}

/**
 * Los cambios recientes de una página, uno por línea y siempre al final del archivo. Guardar un
 * trazo cuesta lo mismo en una página vacía que en una llena. Cada línea lleva su comprobación,
 * así que un corte de energía solo puede estropear la última.
 */
class Diario(private val archivo: File) {
    class Lectura(val operaciones: List<Operacion>, val danadas: Int)

    val hayCambios get() = archivo.length() > 0

    fun anotar(operaciones: List<Operacion>) {
        if (operaciones.isEmpty()) return
        val lineas = operaciones.joinToString("") { op ->
            val json = when (op) {
                is Operacion.Agregar -> JSONObject().put("op", "agregar").put("trazos", Formato.lista(op.trazos, Formato::trazo))
                is Operacion.Quitar -> JSONObject().put("op", "quitar").put("ids", Formato.lista(op.ids) { it })
                is Operacion.Poner -> JSONObject().put("op", "objetos").put("objetos", Formato.objetos(op.objetos))
            }.toString()
            "${comprobacion(json)} $json\n"
        }
        archivo.parentFile!!.mkdirs()
        RandomAccessFile(archivo, "rw").use { f ->
            val fin = f.length()
            var texto = lineas
            if (fin > 0) {
                f.seek(fin - 1)
                // Quedó una línea a medias: se cierra para que no estropee la que viene.
                if (f.read() != '\n'.code) texto = "\n" + lineas
            }
            f.seek(fin)
            f.write(texto.toByteArray())
            f.fd.sync()
        }
    }

    fun leer(): Lectura {
        if (!archivo.exists()) return Lectura(emptyList(), 0)
        var danadas = 0
        val operaciones = archivo.readLines().filter { it.isNotEmpty() }.mapNotNull { linea ->
            interpretar(linea).also { if (it == null) danadas++ }
        }
        return Lectura(operaciones, danadas)
    }

    private fun interpretar(linea: String): Operacion? = runCatching {
        val json = linea.substringAfter(' ')
        require(linea.substringBefore(' ') == comprobacion(json))
        val datos = JSONObject(json)
        when (datos.getString("op")) {
            "agregar" -> with(Formato) { Operacion.Agregar(datos.getJSONArray("trazos").objetos(::leerTrazo)) }
            "quitar" -> Operacion.Quitar(datos.getJSONArray("ids").textos())
            "objetos" -> Operacion.Poner(Formato.leerObjetos(datos))
            else -> null
        }
    }.getOrNull()

    private fun JSONArray.textos() = List(length()) { getString(it) }

    private fun comprobacion(texto: String) =
        CRC32().apply { update(texto.toByteArray()) }.value.toString(16).padStart(8, '0')

    companion object {
        /** Repetir operaciones ya aplicadas deja el mismo resultado. */
        fun aplicar(trazos: List<TrazoGuardado>, operaciones: List<Operacion>): List<TrazoGuardado> {
            val porId = LinkedHashMap<String, TrazoGuardado>()
            trazos.associateByTo(porId) { it.id }
            for (op in operaciones) when (op) {
                is Operacion.Agregar -> op.trazos.associateByTo(porId) { it.id }
                is Operacion.Quitar -> porId.keys.removeAll(op.ids.toSet())
                is Operacion.Poner -> Unit
            }
            return porId.values.sortedBy { it.orden }
        }

        /** Lo mismo que [aplicar], para los objetos. */
        fun aplicarObjetos(objetos: List<Objeto>, operaciones: List<Operacion>): List<Objeto> {
            val porId = LinkedHashMap<String, Objeto>()
            objetos.associateByTo(porId) { it.id }
            for (op in operaciones) when (op) {
                is Operacion.Poner -> op.objetos.associateByTo(porId) { it.id }
                is Operacion.Quitar -> porId.keys.removeAll(op.ids.toSet())
                is Operacion.Agregar -> Unit
            }
            return porId.values.sortedBy { it.orden }
        }
    }
}
