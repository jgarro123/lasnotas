package io.github.jgarro123.lasnotas

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.NoRouteToHostException
import java.net.URL
import java.net.UnknownHostException
import org.json.JSONException
import org.json.JSONObject

/*
 * Qué versión hay en GitHub y si toca preguntar. Nada de aquí depende de Android.
 * El recorrido completo está en docs/publicar-version.md.
 */

// Cada versión se publica en GitHub Releases con su APK.
private const val REPOSITORIO = "jgarro123/lasnotas"
private const val ULTIMA = "https://api.github.com/repos/$REPOSITORIO/releases/latest"

/** [sha256] es null si GitHub no lo da. */
data class Actualizacion(val version: String, val url: String, val tamano: Long, val sha256: String?, val notas: String)

sealed interface Consulta {
    data object AlDia : Consulta
    data class Nueva(val actualizacion: Actualizacion) : Consulta

    /** Hay una versión nueva, pero su APK no está o no es de fiar. */
    data class Incompleta(val version: String) : Consulta
    data object SinInternet : Consulta
    data object SinRespuesta : Consulta

    /** Se agotaron las consultas permitidas: no hay que insistir hasta [hasta], en milisegundos. */
    data class Esperar(val hasta: Long) : Consulta
}

// --- Conexión ---

class RespuestaHttp(val codigo: Int, val cabecera: (String) -> String?, val cuerpo: () -> InputStream, val cerrar: () -> Unit = {})

/** Las pruebas ponen otra en su lugar. Nunca sigue sola las redirecciones. */
fun interface Conexion {
    @Throws(IOException::class)
    fun abrir(url: String): RespuestaHttp
}

object ConexionGitHub : Conexion {
    override fun abrir(url: String): RespuestaHttp {
        if (!url.startsWith("https://")) throw IOException("Solo se admite HTTPS.")
        val conexion = URL(url).openConnection() as HttpURLConnection
        conexion.connectTimeout = 10_000
        conexion.readTimeout = 20_000
        conexion.instanceFollowRedirects = false
        // Sin esto Android enviaría el modelo de la tableta.
        conexion.setRequestProperty("User-Agent", "LasNotas")
        // Sin comprimir: así el avance y el tamaño son los del archivo.
        conexion.setRequestProperty("Accept-Encoding", "identity")
        try {
            return RespuestaHttp(conexion.responseCode, conexion::getHeaderField, conexion::getInputStream, conexion::disconnect)
        } catch (e: IOException) {
            conexion.disconnect()
            throw e
        }
    }
}

// --- Consulta ---

/** Lo que respondió GitHub y su texto, si sirve para no volver a preguntar enseguida. */
class Consultado(val consulta: Consulta, val texto: String? = null)

/** Pregunta a GitHub. Bloquea el hilo y nunca falla: sin internet también hay respuesta. */
fun consultarGitHub(instalada: String, ahora: Long, red: Conexion = ConexionGitHub): Consultado = try {
    val respuesta = red.abrir(ULTIMA)
    try {
        when (respuesta.codigo) {
            200 -> {
                val texto = leerTexto(respuesta.cuerpo())
                Consultado(elegirActualizacion(texto, instalada), texto)
            }
            404 -> Consultado(Consulta.AlDia) // todavía no hay versiones publicadas
            403, 429 -> Consultado(Consulta.Esperar(finDeLaEspera(respuesta.cabecera, ahora)))
            else -> Consultado(Consulta.SinRespuesta)
        }
    } finally {
        respuesta.cerrar()
    }
} catch (e: IOException) {
    Consultado(if (sinInternet(e)) Consulta.SinInternet else Consulta.SinRespuesta)
} catch (_: Exception) { // una respuesta que no se entiende
    Consultado(Consulta.SinRespuesta)
}

fun sinInternet(e: Throwable) = e is UnknownHostException || e is ConnectException || e is NoRouteToHostException

/** Una respuesta normal ocupa unos 4 KB. */
private const val MAXIMO_RESPUESTA = 1 shl 20

private fun leerTexto(entrada: InputStream): String {
    val datos = entrada.use { it.leerHasta(MAXIMO_RESPUESTA + 1) }
    if (datos.size > MAXIMO_RESPUESTA) throw IOException("La respuesta es demasiado grande.")
    return datos.toString(Charsets.UTF_8)
}

/** InputStream.readNBytes solo existe desde Android 13. */
private fun InputStream.leerHasta(maximo: Int): ByteArray {
    val salida = ByteArrayOutputStream()
    val parte = ByteArray(8192)
    while (salida.size() < maximo) {
        val n = read(parte, 0, minOf(parte.size, maximo - salida.size()))
        if (n < 0) break
        salida.write(parte, 0, n)
    }
    return salida.toByteArray()
}

private const val MINUTO = 60_000L
private const val HORA = 60 * MINUTO

/** GitHub dice hasta cuándo esperar. Entre un minuto y una hora, por si la fecha de la tableta está mal. */
private fun finDeLaEspera(cabecera: (String) -> String?, ahora: Long): Long {
    val segundos = cabecera("Retry-After")?.trim()?.toLongOrNull()
    val reinicio = cabecera("X-RateLimit-Reset")?.trim()?.toLongOrNull()?.takeIf { cabecera("X-RateLimit-Remaining")?.trim() == "0" }
    val hasta = when {
        segundos != null -> ahora + segundos.coerceIn(0, 3600) * 1000
        reinicio != null -> reinicio.coerceIn(0, Long.MAX_VALUE / 1000) * 1000
        else -> ahora
    }
    return hasta.coerceIn(ahora + MINUTO, ahora + HORA)
}

/** Decide, a partir de la respuesta de GitHub, si hay algo que instalar. */
@Throws(JSONException::class)
fun elegirActualizacion(respuesta: String, instalada: String): Consulta {
    val publicada = JSONObject(respuesta)
    val version = publicada.getString("tag_name").removePrefix("v")
    if (!VERSION.matches(version)) throw JSONException("Versión inesperada")
    if (!esMasNueva(version, instalada)) return Consulta.AlDia

    // Solo se acepta el APK de esta versión, de este mismo repositorio.
    val url = "https://github.com/$REPOSITORIO/releases/download/v$version/lasnotas-$version.apk"
    val archivos = publicada.getJSONArray("assets")
    val apk = (0 until archivos.length()).map { archivos.getJSONObject(it) }
        .firstOrNull { it.optString("browser_download_url") == url && it.optString("state") == "uploaded" }
    val tamano = apk?.optLong("size") ?: 0
    if (apk == null || tamano !in 1..MAXIMO_APK) return Consulta.Incompleta(version)

    val digest = apk.texto("digest")
    val sha256 = digest?.takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")?.lowercase()
    if (sha256 != null && !SHA256.matches(sha256)) return Consulta.Incompleta(version)
    return Consulta.Nueva(Actualizacion(version, url, tamano, sha256, notasEnTextoPlano(publicada.texto("body").orEmpty())))
}

private fun JSONObject.texto(clave: String) = if (isNull(clave)) null else optString(clave)

private val VERSION = Regex("""\d{1,4}\.\d{1,3}\.\d{1,3}""")
private val SHA256 = Regex("[0-9a-f]{64}")
private const val MAXIMO_APK = 500L * 1024 * 1024

/** Compara números de versión: 0.10.0 es más nueva que 0.9.0. */
fun esMasNueva(a: String, b: String): Boolean {
    val partesA = a.split(".").map { it.toIntOrNull() ?: 0 }
    val partesB = b.split(".").map { it.toIntOrNull() ?: 0 }
    for (i in 0 until maxOf(partesA.size, partesB.size)) {
        val x = partesA.getOrElse(i) { 0 }
        val y = partesB.getOrElse(i) { 0 }
        if (x != y) return x > y
    }
    return false
}

private const val MAXIMO_NOTAS = 600

/** Las notas de la publicación sin las marcas de Markdown, para leerlas en un aviso. */
fun notasEnTextoPlano(notas: String): String {
    val limpio = notas.take(MAXIMO_NOTAS * 10)
        .replace("\r\n", "\n")
        .replace(Regex("""[\p{Cc}\u202A-\u202E\u2066-\u2069&&[^\n]]"""), " ")
        .replace(Regex("(?s)<!--.*?-->|</?[a-zA-Z][^>\n]*>"), "")
        .replace(Regex("""!?\[([^\]\n]*)\]\([^)\n]*\)"""), "$1")
        .replace(Regex("""(?m)^[ \t]*#{1,6}[ \t]+"""), "")
        .replace(Regex("""(?m)^[ \t]*[-*+][ \t]+"""), "• ")
        .replace(Regex("""\*\*|__|`"""), "")
        .replace(Regex("""\n\s*\n"""), "\n")
        .trim()
    if (limpio.length <= MAXIMO_NOTAS) return limpio
    val corte = limpio.take(MAXIMO_NOTAS)
    // Se corta entre palabras y sin partir un emoji.
    return corte.substring(0, corte.indexOfLast { it.isWhitespace() }.takeIf { it > MAXIMO_NOTAS / 2 } ?: (MAXIMO_NOTAS - 1)).trimEnd() + "…"
}

// --- Cuándo preguntar ---

/** Al abrir casi siempre se pregunta; al volver a la app, solo si ha pasado un buen rato. */
fun tocaConsultar(ahora: Long, ultima: Long, alAbrir: Boolean) =
    ahora - ultima !in 0 until (if (alAbrir) 5 * MINUTO else 4 * HORA)

/** Si aún hay que respetar la espera que pidió GitHub. */
fun hayQueEsperar(ahora: Long, hasta: Long) = hasta - ahora in 1..HORA

/** «Ahora no» calla el aviso de esa versión durante un día. */
fun estaPospuesta(version: String, pospuesta: String?, desde: Long, ahora: Long) =
    version == pospuesta && ahora - desde in 0 until 24 * HORA

/** La respuesta a «Buscar actualizaciones». Null si el propio aviso ya lo dice. */
fun textoDeConsulta(consulta: Consulta, ahora: Long): String? = when (consulta) {
    Consulta.AlDia -> "Estás al día."
    is Consulta.Nueva -> null
    is Consulta.Incompleta -> "La versión ${consulta.version} todavía no está lista para descargar. Prueba más tarde."
    Consulta.SinInternet -> "No hay conexión a internet."
    Consulta.SinRespuesta -> "GitHub no responde. Prueba más tarde."
    is Consulta.Esperar -> {
        val minutos = ((consulta.hasta - ahora + MINUTO - 1) / MINUTO).coerceAtLeast(1)
        "GitHub pide esperar antes de volver a buscar. Prueba en ${if (minutos == 1L) "1 minuto" else "$minutos minutos"}."
    }
}
