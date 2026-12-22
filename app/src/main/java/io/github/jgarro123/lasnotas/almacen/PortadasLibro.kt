package io.github.jgarro123.lasnotas.almacen

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream

/** Lo que admite el acuerdo con MI lector. Lo normal son unos 50 KB. */
const val MAXIMO_PORTADA = 1024 * 1024

/** Con estas medidas se puede reducir sin agotar la memoria, aunque el archivo pese poco. */
fun medidaDePortada(ancho: Int, alto: Int) = ancho in 1..6000 && alto in 1..6000 && ancho.toLong() * alto <= 24_000_000

/**
 * La portada de cada libro de MI lector, para su carpeta. Es una copia prescindible: MI lector la envía con
 * cada petición. Por eso no va con las notas ni en ninguna copia de seguridad.
 *
 * @param sirve si la imagen entera se puede dibujar. Recibe solo JPEG, PNG o WebP que no pasan de [MAXIMO_PORTADA].
 */
class PortadasLibro(private val carpeta: File, private val sirve: (ByteArray) -> Boolean) {
    /** Existe solo si ya llegó una buena. [libroId] viene de una [PeticionNota] o de [libroDe], que lo validan. */
    fun archivo(libroId: String) = File(carpeta, libroId)

    /**
     * Cambia la portada si [entrada] trae una buena y distinta, y dice si cambió.
     * @throws IOException si no sirve. Se conserva la que hubiera.
     */
    fun guardar(libroId: String, entrada: InputStream): Boolean {
        val datos = leerPortada(entrada)
        if (formatoDeImagen(datos) !in setOf("jpg", "png", "webp")) throw IOException("La portada no es JPEG, PNG ni WebP.")
        val destino = archivo(libroId)
        if (destino.length() == datos.size.toLong() && destino.readBytes().contentEquals(datos)) return false
        if (!sirve(datos)) throw IOException("La portada está dañada o es enorme.")
        escribirAtomico(destino, datos)
        return true
    }
}

/** Deja de leer en cuanto se pasa: el tamaño que declare la otra app no cuenta. */
private fun leerPortada(entrada: InputStream): ByteArray {
    val leido = ByteArrayOutputStream()
    val trozo = ByteArray(16 * 1024)
    while (true) {
        val n = entrada.read(trozo)
        if (n < 0) return leido.toByteArray()
        if (leido.size() + n > MAXIMO_PORTADA) throw IOException("La portada pesa demasiado.")
        leido.write(trozo, 0, n)
    }
}
