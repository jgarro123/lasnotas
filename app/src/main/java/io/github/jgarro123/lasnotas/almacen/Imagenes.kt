package io.github.jgarro123.lasnotas.almacen

import java.io.DataInputStream
import java.io.File
import java.io.IOException

/** Más que esto no es una foto: solo ocuparía sitio en la tableta y en Drive. */
const val MAXIMO_IMAGEN = 50L * 1024 * 1024

/** Por qué no se pudo insertar una imagen, dicho para el usuario. */
class ImagenRechazada(val motivo: Motivo, causa: Throwable? = null) : IOException(motivo.mensaje, causa) {
    enum class Motivo(val mensaje: String) {
        NO_SE_LEE("No se pudo leer la imagen. Si está en la nube, descárgala primero a la tablet."),
        NO_ES_IMAGEN("La imagen está dañada o es de un tipo que esta tablet no sabe mostrar."),
        ENORME("La imagen es demasiado grande. El máximo es de ${MAXIMO_IMAGEN / 1024 / 1024} MB."),
        SIN_ESPACIO("No hay espacio suficiente en la tablet para esta imagen."),
        SIN_GUARDAR("No se pudo guardar la imagen. No se ha cambiado nada."),
        CANCELADA("Imagen cancelada."),
    }
}

/** En píxeles, ya girada como se ve. */
data class MedidaImagen(val ancho: Int, val alto: Int)

/** Comprueba que una imagen se pueda dibujar y dice cuánto mide. Se puede reemplazar en las pruebas. */
fun interface LectorImagen {
    /** @throws ImagenRechazada si no se puede mostrar. */
    fun medida(archivo: File): MedidaImagen
}

/** Una imagen ya copiada que todavía no está en ninguna página. */
class ImagenRecibida(val archivo: String, val medida: MedidaImagen)

/**
 * La extensión que corresponde a los primeros bytes del archivo, o null si no es una imagen conocida.
 * El nombre y el tipo que declare la app de origen no cuentan: pueden estar mal.
 */
internal fun formatoDeImagen(archivo: File): String? {
    if (archivo.length() < 12) return null
    val inicio = ByteArray(12)
    DataInputStream(archivo.inputStream()).use { it.readFully(inicio) }
    return formatoDeImagen(inicio)
}

internal fun formatoDeImagen(datos: ByteArray): String? {
    if (datos.size < 12) return null
    val letras = String(datos, 0, 12, Charsets.ISO_8859_1)
    return when {
        letras.startsWith("\u00FF\u00D8\u00FF") -> "jpg"
        letras.startsWith("\u0089PNG\r\n\u001A\n") -> "png"
        letras.startsWith("GIF8") -> "gif"
        letras.startsWith("BM") -> "bmp"
        letras.startsWith("RIFF") && letras.endsWith("WEBP") -> "webp"
        letras.substring(4, 8) == "ftyp" -> when (letras.substring(8)) {
            "avif", "avis" -> "avif"
            "heic", "heix", "heim", "heis", "hevc", "hevx", "mif1", "msf1" -> "heic"
            else -> null // también empiezan así los videos
        }
        else -> null
    }
}
