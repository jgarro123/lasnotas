package io.github.jgarro123.lasnotas

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

/** Lo que no depende de Android al exportar: qué páginas, con qué nombre y dónde quedan los archivos. */

/** Las páginas pedidas, contando desde 1. Null si no son un intervalo del cuaderno. */
fun intervalo(desde: String, hasta: String, total: Int): IntRange? {
    val a = desde.trim().toIntOrNull() ?: return null
    val b = hasta.trim().toIntOrNull() ?: return null
    return if (a in 1..b && b <= total) a..b else null
}

/** El nombre propuesto. Dice qué páginas lleva si no es el cuaderno entero. */
fun nombreDePdf(cuaderno: String, paginas: IntRange, total: Int): String {
    val detalle = when {
        paginas == 1..total -> ""
        paginas.first == paginas.last -> " - página ${paginas.first}"
        else -> " - páginas ${paginas.first} a ${paginas.last}"
    }
    return "${nombreValido(cuaderno)}$detalle.pdf"
}

// Lo que no admiten Windows, Android o una tarjeta SD, y los caracteres que invierten el texto.
private val NO_PERMITIDOS = Regex("""[\\/:*?"<>|\p{Cc}\u202A-\u202E\u2066-\u2069]+""")
private val RESERVADOS = Regex("(?i)(con|prn|aux|nul|com[0-9]|lpt[0-9])(\\..*)?")

/** Un archivo admite 255 bytes: aquí queda sitio para las páginas, la extensión y un «(1)». */
private const val BYTES_NOMBRE = 180

private fun nombreValido(nombre: String): String {
    val limpio = nombre.replace(NO_PERMITIDOS, " ").replace(Regex("\\s+"), " ")
    val corto = StringBuilder()
    var bytes = 0
    var i = 0
    while (i < limpio.length) {
        // De carácter en carácter completo, para no partir un emoji.
        val letra = String(Character.toChars(limpio.codePointAt(i)))
        bytes += letra.toByteArray().size
        if (bytes > BYTES_NOMBRE) break
        corto.append(letra)
        i += letra.length
    }
    // Un punto al principio lo ocultaría; al final, Windows no lo admite.
    val final = corto.trim { it == '.' || it.isWhitespace() }.toString()
    return when {
        final.isEmpty() -> "Cuaderno"
        RESERVADOS.matches(final) -> "_$final"
        else -> final
    }
}

/** Lo que tarda como mucho en borrarse un PDF compartido: la otra app puede leerlo bastante después. */
private const val VIDA_MS = 24 * 60 * 60 * 1000L

/**
 * Los PDF recién creados. Cada uno va en su propia carpeta: conserva su nombre aunque se exporte
 * dos veces. Es la única carpeta que pueden leer otras apps, y solo archivo por archivo.
 */
class ArchivosExportados(private val raiz: File, private val reloj: () -> Long = System::currentTimeMillis) {

    /** El archivo solo aparece con su nombre cuando está completo. Si algo falla, no queda nada. */
    fun crear(nombre: String, escribir: (OutputStream) -> Unit): File {
        val carpeta = File(raiz, UUID.randomUUID().toString())
        if (!carpeta.mkdirs()) throw IOException("No se pudo preparar la carpeta temporal.")
        var completo = false
        try {
            val parcial = File(carpeta, "parcial")
            parcial.outputStream().use(escribir)
            val final = File(carpeta, nombre)
            if (!parcial.renameTo(final)) throw IOException("No se pudo terminar el archivo.")
            completo = true
            return final
        } finally {
            if (!completo) carpeta.deleteRecursively()
        }
    }

    fun borrar(archivo: File) {
        val carpeta = archivo.parentFile ?: return
        if (carpeta.parentFile == raiz) carpeta.deleteRecursively()
    }

    /** Borra lo que ya nadie debería estar leyendo. */
    fun limpiar() {
        val limite = reloj() - VIDA_MS
        raiz.listFiles().orEmpty().filter { it.lastModified() < limite }.forEach { it.deleteRecursively() }
    }
}

/** Copia por partes. [comprobar] se llama antes de cada una y puede lanzar una excepción para cancelar. */
fun copiar(entrada: InputStream, salida: OutputStream, comprobar: () -> Unit) {
    val parte = ByteArray(1 shl 16)
    while (true) {
        comprobar()
        val n = entrada.read(parte)
        if (n < 0) return
        salida.write(parte, 0, n)
    }
}

/** Un fallo cuyo mensaje ya está escrito para el usuario. */
class FalloAlExportar(mensaje: String, causa: Throwable? = null) : Exception(mensaje, causa)

fun mensajeDeFallo(error: Throwable): String = when {
    error is FalloAlExportar -> error.message.orEmpty()
    faltaEspacio(error) ->
        "No hay espacio suficiente. Libera algo de espacio y vuelve a intentarlo."
    else -> "No se pudo exportar: ${error.message ?: "error desconocido"}. Tus notas no han cambiado."
}

fun faltaEspacio(error: Throwable) =
    generateSequence(error) { it.cause }.take(10).any { e -> SIN_ESPACIO.any { it in e.message.orEmpty() } }

/** Así nombra Android el disco lleno y la cuota agotada. */
private val SIN_ESPACIO = listOf("ENOSPC", "EDQUOT", "No space left")
