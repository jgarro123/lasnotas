package io.github.jgarro123.lasnotas.almacen

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption

const val TEMPORAL = ".tmp"

/**
 * Escribe al lado y luego reemplaza de un golpe. Si se apaga la tableta a mitad, queda el archivo
 * anterior completo o el nuevo completo, nunca uno a medias.
 */
fun escribirAtomico(destino: File, datos: ByteArray) {
    Files.createDirectories(destino.parentFile!!.toPath())
    val temporal = File(destino.path + TEMPORAL)
    FileOutputStream(temporal).use {
        it.write(datos)
        it.fd.sync()
    }
    Files.move(temporal.toPath(), destino.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
    asegurarCarpeta(destino.parentFile!!)
}

/** Aparta un archivo dañado sin borrarlo ni pisar otro apartado antes. */
fun apartar(archivo: File): File {
    var destino: File
    var n = 1
    do destino = File("${archivo.path}.danado-${n++}") while (destino.exists())
    Files.move(archivo.toPath(), destino.toPath(), ATOMIC_MOVE)
    return destino
}

/** En Android también hay que fijar el cambio de nombre. Windows no lo permite ni lo necesita. */
internal fun asegurarCarpeta(carpeta: File) {
    try {
        FileChannel.open(carpeta.toPath(), StandardOpenOption.READ).use { it.force(true) }
    } catch (_: IOException) {
    }
}

/** Cambia un archivo de sitio de un golpe. Quien llama asegura la carpeta al terminar. */
internal fun mover(de: File, a: File) {
    Files.createDirectories(a.parentFile!!.toPath())
    Files.move(de.toPath(), a.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
}
