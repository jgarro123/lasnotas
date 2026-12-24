package io.github.jgarro123.lasnotas.sincronizacion

import io.github.jgarro123.lasnotas.sincronizacion.RemotoNoDisponible.Motivo
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID

class Respuesta(val codigo: Int, val cuerpo: ByteArray = ByteArray(0), val ubicacion: String? = null)

/** Una petición a internet. Se puede reemplazar en las pruebas. */
fun interface Red {
    @Throws(IOException::class)
    fun pedir(metodo: String, url: String, cabeceras: Map<String, String>, cuerpo: ByteArray?): Respuesta

    /** Envía un archivo entero. La red real lo hace sin cargarlo en la memoria. */
    @Throws(IOException::class)
    fun enviar(url: String, cabeceras: Map<String, String>, archivo: File): Respuesta =
        pedir("PUT", url, cabeceras, archivo.readBytes())

    /** Guarda en [destino] lo que responda, si responde bien. */
    @Throws(IOException::class)
    fun bajar(url: String, cabeceras: Map<String, String>, destino: File): Respuesta =
        pedir("GET", url, cabeceras, null).also { if (it.codigo in 200..299) destino.writeBytes(it.cuerpo) }
}

/** Da permiso para usar Drive durante un rato. Nunca se guarda en disco. */
interface Llave {
    fun obtener(): String

    /** Drive la rechazó: la próxima debe ser nueva. */
    fun descartar(token: String)
}

/**
 * Google Drive de verdad. Los archivos se reconocen por una propiedad privada de la app, no por su
 * nombre: se pueden mover o renombrar en Drive. Los de otras apps se ignoran.
 */
class RemotoDrive(
    private val red: Red,
    private val llave: Llave,
    private val esperar: (Long) -> Unit = Thread::sleep,
) : AlmacenRemoto {
    private class Rechazo(val codigo: Int, razon: String) : ErrorRemoto("Drive respondió $codigo $razon".trim())
    class Persona(val id: String, val correo: String)

    /** Ids que ya existen en Drive, para no intentar crearlos. */
    private val existentes = HashSet<String>()
    private val carpetas = HashMap<String, String>()

    fun persona(): Persona = json("GET", "$API/about?fields=user(permissionId,emailAddress)").getJSONObject("user")
        .let { Persona(it.getString("permissionId"), it.getString("emailAddress")) }

    override fun cuenta() = persona().id

    override fun listar(): List<ArchivoRemoto> {
        existentes.clear()
        carpetas.clear()
        val archivos = ArrayList<ArchivoRemoto>()
        var siguiente: String? = null
        do {
            val pagina = json(
                "GET",
                "$API/files?spaces=drive&pageSize=1000&orderBy=createdTime&q=${codificar("trashed = false")}" +
                    "&fields=${codificar("nextPageToken,files(id,appProperties,sha256Checksum)")}" +
                    (siguiente?.let { "&pageToken=${codificar(it)}" } ?: ""),
            )
            val lista = pagina.getJSONArray("files")
            for (i in 0 until lista.length()) {
                val f = lista.getJSONObject(i)
                val ruta = f.optJSONObject("appProperties")?.optString(PROPIEDAD).orEmpty()
                val id = f.getString("id")
                when {
                    ruta.isEmpty() -> Unit // de otra app
                    ruta.startsWith(CARPETA) -> carpetas.putIfAbsent(ruta, id)
                    else -> {
                        existentes += id
                        archivos += ArchivoRemoto(id, ruta, f.optString("sha256Checksum"))
                    }
                }
            }
            siguiente = pagina.optString("nextPageToken").ifEmpty { null }
        } while (siguiente != null)
        return archivos
    }

    override fun leer(id: String): ByteArray = pedir("GET", "$API/files/${codificar(id)}?alt=media").cuerpo

    override fun bajar(id: String, destino: File) {
        intentar { red.bajar("$API/files/${codificar(id)}?alt=media", it, destino) }
    }

    override fun reservarIds(cantidad: Int): List<String> =
        json("GET", "$API/files/generateIds?count=$cantidad&space=drive&type=files").getJSONArray("ids")
            .let { ids -> List(ids.length()) { ids.getString(it) } }

    override fun guardar(id: String, ruta: String, nombre: String, datos: ByteArray) =
        guardar(id, ruta, nombre) { metodo, destino, ficha -> subir(metodo, destino, ficha, ruta, datos) }

    override fun guardar(id: String, ruta: String, nombre: String, archivo: File) =
        guardar(id, ruta, nombre) { metodo, destino, ficha ->
            val sesion = abrirSesion(metodo, "$SUBIDAS/files$destino?fields=sha256Checksum&uploadType=", ficha, ruta)
            interpretar(intentar { red.enviar(sesion, it + ("Content-Type" to tipo(ruta)), archivo) })
        }

    private fun guardar(
        id: String, ruta: String, nombre: String, subir: (metodo: String, destino: String, ficha: JSONObject) -> JSONObject,
    ): ArchivoRemoto {
        val respuesta = if (id in existentes) {
            subir("PATCH", "/${codificar(id)}", JSONObject().put("name", nombre))
        } else {
            val ficha = JSONObject()
                .put("id", id)
                .put("name", nombre)
                .put("mimeType", tipo(ruta))
                .put("parents", JSONArray().put(carpeta(carpetaDe(ruta))))
                .put("appProperties", JSONObject().put(PROPIEDAD, ruta))
            try {
                subir("POST", "", ficha)
            } catch (e: Rechazo) {
                if (e.codigo != 409) throw e
                // Una subida anterior sí llegó, pero se perdió la respuesta.
                subir("PATCH", "/${codificar(id)}", JSONObject().put("name", nombre))
            }
        }
        existentes += id
        val huella = respuesta.optString("sha256Checksum").ifEmpty {
            json("GET", "$API/files/${codificar(id)}?fields=sha256Checksum").optString("sha256Checksum")
        }
        return ArchivoRemoto(id, ruta, huella)
    }

    private fun carpetaDe(ruta: String) = when {
        ruta.startsWith("pdf/") -> PDF
        ruta.startsWith(RutasCopia.CONTENIDO) -> CONTENIDO
        ruta.startsWith(RutasCopia.PREFIJO) -> COPIAS
        else -> DATOS
    }

    private fun carpeta(clave: String): String = carpetas.getOrPut(clave) {
        val id = reservarIds(1).single()
        val ficha = JSONObject()
            .put("id", id)
            .put("name", NOMBRES.getValue(clave))
            .put("mimeType", "application/vnd.google-apps.folder")
            .put("appProperties", JSONObject().put(PROPIEDAD, clave))
        if (clave != RAIZ) ficha.put("parents", JSONArray().put(carpeta(if (clave == CONTENIDO) COPIAS else RAIZ)))
        try {
            pedir("POST", "$API/files?fields=id", JSON, ficha.toString().toByteArray())
        } catch (e: Rechazo) {
            if (e.codigo != 409) throw e // 409: ya se había creado con este id
        }
        id
    }

    /** Hasta 4 MB en una sola petición; lo mayor, con una sesión de subida, como pide Google. */
    private fun subir(metodo: String, destino: String, ficha: JSONObject, ruta: String, datos: ByteArray): JSONObject {
        val url = "$SUBIDAS/files$destino?fields=sha256Checksum&uploadType="
        if (datos.size <= 4_000_000) {
            val corte = "corte-${UUID.randomUUID()}"
            val cuerpo = "--$corte\r\nContent-Type: $JSON\r\n\r\n$ficha\r\n--$corte\r\nContent-Type: ${tipo(ruta)}\r\n\r\n"
                .toByteArray() + datos + "\r\n--$corte--\r\n".toByteArray()
            return interpretar(pedir(metodo, url + "multipart", "multipart/related; boundary=$corte", cuerpo))
        }
        return interpretar(pedir("PUT", abrirSesion(metodo, url, ficha, ruta), tipo(ruta), datos))
    }

    private fun abrirSesion(metodo: String, url: String, ficha: JSONObject, ruta: String): String {
        val sesion = pedir(
            metodo, url + "resumable", JSON, ficha.toString().toByteArray(), mapOf("X-Upload-Content-Type" to tipo(ruta)),
        ).ubicacion
        if (sesion == null || !sesion.startsWith("https://www.googleapis.com/")) throw ErrorRemoto("Drive no abrió la subida.")
        return sesion
    }

    private fun json(metodo: String, url: String) = interpretar(pedir(metodo, url))

    private fun interpretar(r: Respuesta) = try {
        JSONObject(String(r.cuerpo))
    } catch (_: JSONException) {
        throw ErrorRemoto("Drive dio una respuesta que no se entiende.")
    }

    private fun pedir(
        metodo: String, url: String, tipo: String? = null, cuerpo: ByteArray? = null, extra: Map<String, String> = emptyMap(),
    ): Respuesta = intentar { permiso ->
        red.pedir(metodo, url, extra + permiso + (tipo?.let { mapOf("Content-Type" to it) } ?: emptyMap()), cuerpo)
    }

    /** Repite el pedido si hace falta otra llave o si Drive está ocupado. */
    private fun intentar(pedido: (permiso: Map<String, String>) -> Respuesta): Respuesta {
        var renovada = false
        var intentos = 0
        while (true) {
            val token = llave.obtener()
            val r = try {
                pedido(mapOf("Authorization" to "Bearer $token"))
            } catch (e: ErrorRemoto) {
                throw e
            } catch (_: IOException) {
                throw RemotoNoDisponible(Motivo.SIN_CONEXION)
            }
            if (r.codigo in 200..299) return r
            val razon = razon(r)
            when {
                r.codigo == 401 && !renovada -> {
                    renovada = true
                    llave.descartar(token)
                }
                r.codigo == 401 || razon == "insufficientPermissions" -> throw RemotoNoDisponible(Motivo.SESION)
                razon == "storageQuotaExceeded" -> throw RemotoNoDisponible(Motivo.SIN_ESPACIO)
                razon == "accessNotConfigured" -> throw RemotoNoDisponible(Motivo.CONFIGURACION)
                r.codigo == 429 || r.codigo >= 500 || razon == "rateLimitExceeded" || razon == "userRateLimitExceeded" -> {
                    if (intentos == 3) throw RemotoNoDisponible(Motivo.OCUPADO)
                    esperar(1000L shl intentos++)
                }
                else -> throw Rechazo(r.codigo, razon)
            }
        }
    }

    private fun razon(r: Respuesta): String = try {
        JSONObject(String(r.cuerpo)).optJSONObject("error")?.optJSONArray("errors")?.optJSONObject(0)?.optString("reason").orEmpty()
    } catch (_: JSONException) {
        ""
    }

    private fun tipo(ruta: String) = when (ruta.substringAfterLast('.')) {
        "svg" -> "image/svg+xml"
        "pdf" -> "application/pdf"
        "gz" -> "application/gzip"
        "jpg" -> "image/jpeg"
        // Los demás son imágenes: su extensión es el nombre de su tipo.
        else -> "image/${ruta.substringAfterLast('.')}"
    }

    private fun codificar(texto: String) = URLEncoder.encode(texto, "UTF-8")

    private companion object {
        const val API = "https://www.googleapis.com/drive/v3"
        const val SUBIDAS = "https://www.googleapis.com/upload/drive/v3"
        const val JSON = "application/json; charset=UTF-8"

        /** Propia de esta app: MI lector usa «libroId» y puede compartir el mismo proyecto de Google. */
        const val PROPIEDAD = "lasnotas"
        const val CARPETA = "carpeta:"
        const val RAIZ = "carpeta:raiz"
        const val DATOS = "carpeta:datos"
        const val PDF = "carpeta:pdf"
        const val COPIAS = "carpeta:copias"
        const val CONTENIDO = "carpeta:copias/contenido"
        val NOMBRES = mapOf(RAIZ to "Las notas", DATOS to "datos", PDF to "PDF", COPIAS to "copias", CONTENIDO to "contenido")
    }
}

/** La red real. No sigue redirecciones: la llave solo viaja a Google. */
object RedHttp : Red {
    override fun pedir(metodo: String, url: String, cabeceras: Map<String, String>, cuerpo: ByteArray?): Respuesta =
        conectar(metodo, url, cabeceras, cuerpo?.size?.toLong(), { it.write(cuerpo!!) }) { it.readBytes() }

    override fun enviar(url: String, cabeceras: Map<String, String>, archivo: File): Respuesta =
        conectar("PUT", url, cabeceras, archivo.length(), { salida -> archivo.inputStream().use { it.copyTo(salida) } }) { it.readBytes() }

    override fun bajar(url: String, cabeceras: Map<String, String>, destino: File): Respuesta =
        conectar("GET", url, cabeceras, null, {}) { entrada ->
            try {
                destino.outputStream()
            } catch (_: IOException) {
                throw ErrorRemoto("no se pudo guardar en la tableta.")
            }.use { salida ->
                val bloque = ByteArray(1 shl 16)
                while (true) {
                    val n = entrada.read(bloque)
                    if (n < 0) break
                    try {
                        salida.write(bloque, 0, n)
                    } catch (_: IOException) {
                        throw ErrorRemoto("no hay espacio en la tableta.")
                    }
                }
            }
            ByteArray(0)
        }

    /** [recibir] solo lee las respuestas buenas; las demás traen el motivo del rechazo. */
    private fun conectar(
        metodo: String,
        url: String,
        cabeceras: Map<String, String>,
        tamano: Long?,
        enviar: (OutputStream) -> Unit,
        recibir: (InputStream) -> ByteArray,
    ): Respuesta {
        val conexion = URL(url).openConnection() as HttpURLConnection
        try {
            conexion.connectTimeout = 15_000
            conexion.readTimeout = 60_000
            conexion.instanceFollowRedirects = false
            // Java no permite PATCH aquí; Google acepta esta cabecera en su lugar.
            conexion.requestMethod = if (metodo == "PATCH") "POST" else metodo
            if (metodo == "PATCH") conexion.setRequestProperty("X-HTTP-Method-Override", "PATCH")
            cabeceras.forEach(conexion::setRequestProperty)
            if (tamano != null) {
                conexion.doOutput = true
                conexion.setFixedLengthStreamingMode(tamano)
                conexion.outputStream.use(enviar)
            }
            val codigo = conexion.responseCode
            val cuerpo = if (codigo in 200..299) conexion.inputStream.use(recibir) else conexion.errorStream?.use { it.readBytes() }
            return Respuesta(codigo, cuerpo ?: ByteArray(0), conexion.getHeaderField("Location"))
        } finally {
            conexion.disconnect()
        }
    }
}
