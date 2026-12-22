package io.github.jgarro123.lasnotas

import android.content.pm.PackageInstaller
import java.io.File
import java.io.IOException
import java.net.URI
import java.net.URISyntaxException
import java.security.MessageDigest

/* Descargar el APK y decidir si es de fiar. No depende de Android, salvo por los números de su instalador. */

/** Un fallo cuyo mensaje ya está escrito para el usuario. */
class FalloAlActualizar(mensaje: String, causa: Throwable? = null) : Exception(mensaje, causa)

private const val REDIRECCIONES = 5

/**
 * Deja el APK completo y comprobado en [carpeta]. Si ya estaba, no lo baja otra vez. Un corte, un fallo
 * o una cancelación no dejan nada: el archivo solo recibe su nombre al final.
 *
 * [comprobar] se llama a menudo y puede lanzar una excepción para cancelar.
 */
fun descargarApk(
    nueva: Actualizacion,
    carpeta: File,
    red: Conexion = ConexionGitHub,
    espacio: (File) -> Long = File::getUsableSpace,
    avance: (Long) -> Unit = {},
    comprobar: () -> Unit = {},
): File {
    if (!carpeta.isDirectory && !carpeta.mkdirs()) throw FalloAlActualizar("No se pudo preparar la descarga.")
    val final = File(carpeta, "lasnotas-${nueva.version}.apk")
    if (final.isFile) {
        if (nueva.sha256 != null && final.length() == nueva.tamano && huella(final, comprobar) == nueva.sha256) return final
        final.delete()
    }
    // El archivo, la copia que se queda el instalador y la app ya instalada.
    if (espacio(carpeta) < nueva.tamano * 3) throw FalloAlActualizar(sinEspacio(nueva.tamano * 3))

    val parcial = File.createTempFile("descarga", ".parcial", carpeta)
    var completo = false
    try {
        val respuesta = abrirDescarga(nueva.url, red)
        try {
            bajar(nueva, respuesta, parcial, avance, comprobar)
        } finally {
            respuesta.cerrar()
        }
        comprobar()
        if (!parcial.renameTo(final)) throw FalloAlActualizar("No se pudo terminar la descarga.")
        completo = true
        return final
    } catch (e: IOException) {
        throw FalloAlActualizar(
            when {
                faltaEspacio(e) -> sinEspacio(nueva.tamano * 3)
                sinInternet(e) -> "No hay conexión a internet."
                else -> "La descarga se cortó. Comprueba la conexión y vuelve a intentarlo."
            },
            e,
        )
    } finally {
        if (!completo) parcial.delete()
    }
}

private fun sinEspacio(hacenFalta: Long) =
    "No hay espacio suficiente: hacen falta unos ${hacenFalta / 1_000_000 + 1} MB libres. Libera algo de espacio y vuelve a intentarlo."

private fun bajar(nueva: Actualizacion, respuesta: RespuestaHttp, parcial: File, avance: (Long) -> Unit, comprobar: () -> Unit) {
    val anunciado = respuesta.cabecera("Content-Length")?.trim()?.toLongOrNull()
    if (anunciado != null && anunciado != nueva.tamano) throw noCoincide()
    val resumen = MessageDigest.getInstance("SHA-256")
    var bajados = 0L
    respuesta.cuerpo().use { entrada ->
        parcial.outputStream().use { salida ->
            val parte = ByteArray(1 shl 16)
            while (true) {
                comprobar()
                val n = entrada.read(parte)
                if (n < 0) break
                bajados += n
                if (bajados > nueva.tamano) throw noCoincide()
                salida.write(parte, 0, n)
                resumen.update(parte, 0, n)
                avance(bajados)
            }
            salida.fd.sync()
        }
    }
    if (bajados < nueva.tamano) throw IOException("Faltan ${nueva.tamano - bajados} bytes")
    if (nueva.sha256 != null && resumen.digest().enHex() != nueva.sha256) throw noCoincide()
}

private fun noCoincide() =
    FalloAlActualizar("El archivo descargado no es el que publicó GitHub, así que se borró. Vuelve a intentarlo más tarde.")

/** Sigue las redirecciones una a una, sin salir nunca de GitHub ni de HTTPS. */
private fun abrirDescarga(inicial: String, red: Conexion): RespuestaHttp {
    var url = inicial
    repeat(REDIRECCIONES + 1) {
        val respuesta = red.abrir(url)
        if (respuesta.codigo == 200) return respuesta
        val destino = respuesta.cabecera("Location")
        respuesta.cerrar()
        if (respuesta.codigo !in listOf(301, 302, 303, 307, 308)) {
            throw FalloAlActualizar("GitHub no entregó el archivo (respuesta ${respuesta.codigo}). Vuelve a intentarlo más tarde.")
        }
        url = destino?.let { siguiente(url, it) }
            ?: throw FalloAlActualizar("La descarga llevaba a un sitio que no es de GitHub, así que se detuvo.")
    }
    throw FalloAlActualizar("GitHub no entregó el archivo. Vuelve a intentarlo más tarde.")
}

/** GitHub guarda los archivos en subdominios de githubusercontent.com. Null si lleva a otro sitio. */
private fun siguiente(actual: String, destino: String): String? = try {
    val uri = URI(actual).resolve(URI(destino))
    val sitio = uri.host?.lowercase()
    uri.toString().takeIf {
        uri.scheme == "https" && uri.userInfo == null && uri.port in listOf(-1, 443) &&
            sitio != null && sitio.endsWith(".githubusercontent.com")
    }
} catch (_: URISyntaxException) {
    null
}

private fun huella(archivo: File, comprobar: () -> Unit): String {
    val resumen = MessageDigest.getInstance("SHA-256")
    archivo.inputStream().use { entrada ->
        val parte = ByteArray(1 shl 16)
        while (true) {
            comprobar()
            val n = entrada.read(parte)
            if (n < 0) break
            resumen.update(parte, 0, n)
        }
    }
    return resumen.digest().enHex()
}

fun ByteArray.enHex() = joinToString("") { "%02x".format(it) }

// --- Comprobar el APK ---

/** Lo que importa de una app: [firmas] son los SHA-256 de los certificados con que está firmada. */
data class FichaApk(val paquete: String, val codigo: Long, val firmas: Set<String>)

/** Lanza [FalloAlActualizar] si [descargada] no puede reemplazar a [instalada]. Null: Android no pudo leerla. */
fun comprobarFicha(instalada: FichaApk, descargada: FichaApk?) {
    val motivo = when {
        descargada == null -> "está dañado"
        descargada.paquete != instalada.paquete -> "es de otra aplicación"
        // Sin firmas legibles tampoco: dos listas vacías no son «la misma firma».
        descargada.firmas.isEmpty() || descargada.firmas != instalada.firmas -> "no está firmado con la misma clave que esta app"
        descargada.codigo <= instalada.codigo -> "no es más nuevo que la versión instalada"
        else -> return
    }
    throw FalloAlActualizar("No se instaló nada: el archivo descargado $motivo. Se borró, y tus notas no han cambiado.")
}

/** Qué decir cuando Android termina sin instalar. Null si fue la persona quien dijo que no. */
fun textoDelInstalador(estado: Int, sinVerificar: Boolean): String? = when (estado) {
    PackageInstaller.STATUS_FAILURE_ABORTED ->
        if (sinVerificar) "Android no pudo verificar quién publica esta app y no la instaló. Comprueba la conexión y vuelve a intentarlo." else null
    PackageInstaller.STATUS_FAILURE_BLOCKED ->
        "La tableta bloqueó la instalación. Puede ser Play Protect o un bloqueador de apps en los ajustes de seguridad."
    PackageInstaller.STATUS_FAILURE_STORAGE -> "No hay espacio suficiente para instalar. Libera algo de espacio y vuelve a intentarlo."
    PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "Esta versión no es compatible con tu tableta."
    PackageInstaller.STATUS_FAILURE_CONFLICT -> "Android no pudo instalarla encima de la que tienes. No desinstales la app: perderías las notas que no estén en Drive."
    PackageInstaller.STATUS_FAILURE_INVALID -> "Android dice que el archivo no es válido. Vuelve a intentarlo más tarde."
    else -> "Android no pudo instalar la versión nueva. Vuelve a intentarlo."
}
