package io.github.jgarro123.lasnotas.almacen

import java.io.File
import java.security.MessageDigest
import java.util.UUID

/** SHA-256 en hexadecimal, igual que el sha256Checksum que informa Drive. */
fun huella(datos: ByteArray): String =
    hexadecimal(MessageDigest.getInstance("SHA-256").digest(datos))

/** Lo mismo, sin cargar el archivo en la memoria. */
fun huella(archivo: File): String {
    val resumen = MessageDigest.getInstance("SHA-256")
    archivo.inputStream().use { entrada ->
        val bloque = ByteArray(BLOQUE)
        while (true) {
            val n = entrada.read(bloque)
            if (n < 0) break
            resumen.update(bloque, 0, n)
        }
    }
    return hexadecimal(resumen.digest())
}

internal const val BLOQUE = 1 shl 16

internal fun hexadecimal(bytes: ByteArray) =
    bytes.joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

/**
 * Identifica esta instalación. Debe vivir en `noBackupFilesDir`: si Android copiara el
 * identificador a otra tableta, las dos creerían ser la que escribe.
 */
fun leerOCrearDispositivoId(archivo: File): String {
    if (archivo.exists()) runCatching { return Formato.identificador(archivo.readText().trim()) }
    return UUID.randomUUID().toString().also { escribirAtomico(archivo, it.toByteArray()) }
}
