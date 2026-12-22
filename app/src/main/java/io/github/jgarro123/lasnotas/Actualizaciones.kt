package io.github.jgarro123.lasnotas

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject

// Cada versión se publica en GitHub Releases con su APK. La app pregunta cuál es la última
// y, si es más nueva que la instalada, ofrece descargarla.
private const val REPOSITORIO = "jgarro123/lasnotas"

data class Actualizacion(val version: String, val url: String)

/** Consulta GitHub. Bloquea el hilo: se llama siempre fuera del hilo de la interfaz. */
@Throws(IOException::class)
fun buscarActualizacion(versionInstalada: String): Actualizacion? {
    val conexion = URL("https://api.github.com/repos/$REPOSITORIO/releases/latest")
        .openConnection() as HttpURLConnection
    try {
        conexion.connectTimeout = 10_000
        conexion.readTimeout = 10_000
        conexion.setRequestProperty("Accept", "application/vnd.github+json")
        return when (val codigo = conexion.responseCode) {
            200 -> elegirActualizacion(
                conexion.inputStream.bufferedReader().use { it.readText() },
                versionInstalada,
            )
            404 -> null // todavía no hay versiones publicadas
            else -> throw IOException("GitHub respondió $codigo")
        }
    } finally {
        conexion.disconnect()
    }
}

/** Decide, a partir de la respuesta de GitHub, si hay algo que instalar. */
fun elegirActualizacion(respuesta: String, versionInstalada: String): Actualizacion? {
    val publicada = JSONObject(respuesta)
    val version = publicada.getString("tag_name").removePrefix("v")
    if (!esMasNueva(version, versionInstalada)) return null

    val archivos = publicada.getJSONArray("assets")
    val url = (0 until archivos.length())
        .map { archivos.getJSONObject(it).getString("browser_download_url") }
        .firstOrNull {
            // Solo se acepta un APK de este mismo repositorio.
            it.startsWith("https://github.com/$REPOSITORIO/releases/download/") && it.endsWith(".apk")
        }
    return url?.let { Actualizacion(version, it) }
}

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
