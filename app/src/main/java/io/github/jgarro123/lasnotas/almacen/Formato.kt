package io.github.jgarro123.lasnotas.almacen

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.math.roundToInt

/** Convierte el modelo en JSON y al revés. El formato está descrito en docs/almacenamiento-y-drive.md. */
object Formato {
    /** La biblioteca y quién la escribió. */
    class CopiaBiblioteca(val dispositivoId: String, val biblioteca: Biblioteca)

    fun biblioteca(b: Biblioteca, dispositivoId: String): ByteArray = JSONObject()
        .put("formato", FORMATO)
        .put("tipo", "biblioteca")
        .put("dispositivoId", dispositivoId)
        .put("revision", b.revision)
        .put("carpetas", lista(b.carpetas.values) { ficha(it).put("nombre", it.nombre).putOpt("carpetaId", it.carpetaId) })
        .put("cuadernos", lista(b.cuadernos.values) { ficha(it).put("nombre", it.nombre).putOpt("carpetaId", it.carpetaId) })
        .put("paginas", lista(b.paginas.values) {
            ficha(it).put("cuadernoId", it.cuadernoId).put("orden", it.orden).put("versionContenido", it.versionContenido)
        })
        .toString().toByteArray()

    /** En Drive va comprimida; en la tableta, no. */
    fun leerBiblioteca(datos: ByteArray, comprimida: Boolean = false): CopiaBiblioteca = leer("La biblioteca", "biblioteca", datos, comprimida) { json ->
        CopiaBiblioteca(
            identificador(json.getString("dispositivoId")),
            Biblioteca(
                json.getLong("revision"),
                json.getJSONArray("carpetas").objetos {
                    Carpeta(
                        id(it), it.getString("nombre"), carpetaId(it), it.getString("creadoEn"),
                        it.getString("actualizadoEn"), it.getInt("version"), it.texto("borradoEn"),
                    )
                }.associateBy { it.id },
                json.getJSONArray("cuadernos").objetos {
                    Cuaderno(
                        id(it), it.getString("nombre"), carpetaId(it), it.getString("creadoEn"),
                        it.getString("actualizadoEn"), it.getInt("version"), it.texto("borradoEn"),
                    )
                }.associateBy { it.id },
                json.getJSONArray("paginas").objetos {
                    PaginaGuardada(
                        id(it), identificador(it.getString("cuadernoId")), it.getInt("orden"),
                        it.getInt("versionContenido"), it.getString("creadoEn"),
                        it.getString("actualizadoEn"), it.getInt("version"), it.texto("borradoEn"),
                    )
                }.associateBy { it.id },
            ),
        )
    }

    /** Comprimido con gzip: los navegadores también lo saben abrir. */
    fun pagina(c: ContenidoPagina): ByteArray = comprimir(
        JSONObject()
            .put("formato", FORMATO)
            .put("tipo", "pagina")
            .put("paginaId", c.paginaId)
            .put("cuadernoId", c.cuadernoId)
            .put("version", c.version)
            .put("escritoEn", c.escritoEn)
            .put("ancho", decimal(c.ancho))
            .put("alto", decimal(c.alto))
            .put("trazos", lista(c.trazos, ::trazo))
            .toString().toByteArray(),
    )

    fun leerPagina(datos: ByteArray): ContenidoPagina = leer("Una página", "pagina", datos, comprimido = true) { json ->
        ContenidoPagina(
            identificador(json.getString("paginaId")),
            identificador(json.getString("cuadernoId")),
            json.getInt("version"),
            json.getString("escritoEn"),
            json.getJSONArray("trazos").objetos(::leerTrazo),
            json.getDouble("ancho").toFloat(),
            json.getDouble("alto").toFloat(),
        )
    }

    fun trazo(t: TrazoGuardado): JSONObject = JSONObject()
        .put("id", t.id)
        .put("orden", t.orden)
        .put("creadoEn", t.creadoEn)
        .put("entrada", t.entrada.clave)
        .put("semilla", t.semilla)
        .putOpt("cmPorUnidad", t.cmPorUnidad?.let(::decimal))
        .put("pincel", pincel(t.pincel))
        .put("x", serie(t.puntos.x, ESCALA_POSICION))
        .put("y", serie(t.puntos.y, ESCALA_POSICION))
        .put("t", serie(t.puntos.tiempo))
        .putOpt("presion", t.puntos.presion?.let { serie(it, ESCALA_LAPIZ) })
        .putOpt("inclinacion", t.puntos.inclinacion?.let { serie(it, ESCALA_LAPIZ) })
        .putOpt("orientacion", t.puntos.orientacion?.let { serie(it, ESCALA_LAPIZ) })

    fun leerTrazo(j: JSONObject): TrazoGuardado {
        val entrada = j.getString("entrada")
        return TrazoGuardado(
            id = id(j),
            orden = j.getLong("orden"),
            creadoEn = j.getString("creadoEn"),
            pincel = leerPincel(j.getJSONObject("pincel")),
            puntos = Puntos(
                decimales(j.getString("x"), ESCALA_POSICION),
                decimales(j.getString("y"), ESCALA_POSICION),
                enteros(j.getString("t")),
                j.texto("presion")?.let { decimales(it, ESCALA_LAPIZ) },
                j.texto("inclinacion")?.let { decimales(it, ESCALA_LAPIZ) },
                j.texto("orientacion")?.let { decimales(it, ESCALA_LAPIZ) },
            ),
            entrada = Entrada.entries.find { it.clave == entrada } ?: Entrada.OTRA,
            semilla = j.getInt("semilla"),
            cmPorUnidad = if (j.has("cmPorUnidad")) j.getDouble("cmPorUnidad").toFloat() else null,
        )
    }

    private fun pincel(p: PincelGuardado): JSONObject {
        val parametros = JSONObject()
        p.parametros.toSortedMap().forEach { (clave, valor) -> parametros.put(clave, valor) }
        return JSONObject()
            .put("tipo", p.tipo)
            .put("revision", p.revision)
            .put("color", colorCss(p.color))
            .put("grosor", decimal(p.grosor))
            .put("parametros", parametros)
    }

    private fun leerPincel(j: JSONObject): PincelGuardado {
        val parametros = j.getJSONObject("parametros")
        val valores = HashMap<String, Any>()
        for (clave in parametros.keys()) {
            val valor = parametros.get(clave)
            valores[clave] = if (valor is Number) valor.toDouble() else valor
        }
        val rgba = j.getString("color").removePrefix("#").toLong(16)
        val argb = (rgba shr 8) or ((rgba and 0xFF) shl 24)
        return PincelGuardado(j.getString("tipo"), argb.toInt(), j.getDouble("grosor").toFloat(), j.getInt("revision"), valores)
    }

    /** #rrggbbaa, el orden que usan las páginas web. */
    private fun colorCss(argb: Int): String {
        val rgba = ((argb.toLong() and 0xFFFFFF) shl 8) or (argb ushr 24).toLong()
        return "#" + rgba.toString(16).padStart(8, '0')
    }

    // --- Series de números ---
    // Cada canal es un texto de enteros: el primero completo y los demás como diferencia con el
    // anterior ("40000 13 12"). Ocupa poco, se lee rápido y en JavaScript basta un split(" ").

    private const val ESCALA_POSICION = 1000f
    private const val ESCALA_LAPIZ = 10_000f

    private fun serie(valores: FloatArray, escala: Float): String {
        // Un valor imposible repite el anterior: nunca debe impedir que se guarde el resto del trazo.
        var ultimo = 0
        return serie(IntArray(valores.size) { i ->
            val v = valores[i]
            if (v.isFinite()) ultimo = (v * escala).roundToInt()
            ultimo
        })
    }

    private fun serie(valores: IntArray) = buildString(valores.size * 4) {
        var anterior = 0
        valores.forEachIndexed { i, v ->
            if (i > 0) append(' ')
            append(v - anterior)
            anterior = v
        }
    }

    private fun enteros(serie: String): IntArray {
        if (serie.isEmpty()) return IntArray(0)
        var suma = 0
        return serie.split(' ').let { partes -> IntArray(partes.size) { suma += partes[it].toInt(); suma } }
    }

    private fun decimales(serie: String, escala: Float): FloatArray =
        enteros(serie).let { e -> FloatArray(e.size) { e[it] / escala } }

    // --- Ayudas ---

    private val IDENTIFICADOR = Regex("[A-Za-z0-9_-]{1,100}")

    /** Los id forman nombres de archivo: uno manipulado no debe poder salir de la carpeta. */
    fun identificador(id: String): String {
        require(IDENTIFICADOR.matches(id)) { "Identificador inválido" }
        return id
    }

    private fun id(j: JSONObject) = identificador(j.getString("id"))
    private fun carpetaId(j: JSONObject) = j.texto("carpetaId")?.let(::identificador)
    private fun JSONObject.texto(clave: String): String? = if (isNull(clave)) null else getString(clave)

    /** 0.05f se escribe 0.05, no 0.05000000074505806. */
    private fun decimal(v: Float) = v.toString().toDouble()

    private fun ficha(f: Ficha): JSONObject = JSONObject()
        .put("id", f.id)
        .put("creadoEn", f.creadoEn)
        .put("actualizadoEn", f.actualizadoEn)
        .put("version", f.version)
        .putOpt("borradoEn", f.borradoEn)

    fun <T> lista(elementos: Iterable<T>, convertir: (T) -> Any) =
        JSONArray().also { json -> elementos.forEach { json.put(convertir(it)) } }

    fun <T> JSONArray.objetos(leer: (JSONObject) -> T): List<T> = List(length()) { leer(getJSONObject(it)) }

    fun comprimir(datos: ByteArray): ByteArray =
        ByteArrayOutputStream().also { salida -> GZIPOutputStream(salida).use { it.write(datos) } }.toByteArray()

    fun descomprimir(datos: ByteArray): ByteArray = GZIPInputStream(datos.inputStream()).use { it.readBytes() }

    private fun <T> leer(que: String, tipo: String, datos: ByteArray, comprimido: Boolean = false, convertir: (JSONObject) -> T): T =
        try {
            val json = JSONObject(String(if (comprimido) descomprimir(datos) else datos))
            if (json.getInt("formato") > FORMATO) throw VersionMasNueva(que)
            require(json.getString("tipo") == tipo) { "Tipo inesperado" }
            convertir(json)
        } catch (e: JSONException) {
            throw ArchivoDanado(que, e)
        } catch (e: IllegalArgumentException) {
            throw ArchivoDanado(que, e)
        } catch (e: IOException) { // gzip incompleto o alterado
            throw ArchivoDanado(que, e)
        }
}
