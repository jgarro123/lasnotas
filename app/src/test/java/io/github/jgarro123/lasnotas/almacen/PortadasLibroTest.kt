package io.github.jgarro123.lasnotas.almacen

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import javax.imageio.ImageIO

private const val LIBRO = "libro-inventado"

/** Portadas de un color, inventadas: el repositorio es público. */
private fun portada(color: Color, ancho: Int = 32, alto: Int = 48, formato: String = "png"): ByteArray {
    val imagen = BufferedImage(ancho, alto, BufferedImage.TYPE_INT_RGB)
    imagen.createGraphics().apply { this.color = color }.fillRect(0, 0, ancho, alto)
    return ByteArrayOutputStream().also { ImageIO.write(imagen, formato, it) }.toByteArray()
}

class PortadasLibroTest {
    @get:Rule val temporal = TemporaryFolder()
    private val carpeta get() = File(temporal.root, "portadas")

    /** En la tablet lo decide ImageDecoder; aquí, el lector de imágenes de Java. */
    private val portadas by lazy {
        PortadasLibro(carpeta) { datos ->
            try {
                ImageIO.read(ByteArrayInputStream(datos))?.let { medidaDePortada(it.width, it.height) } ?: false
            } catch (_: IOException) {
                false
            }
        }
    }

    private fun guardar(datos: ByteArray) = portadas.guardar(LIBRO, ByteArrayInputStream(datos))
    private fun rechaza(datos: ByteArray) = assertThrows(IOException::class.java) { guardar(datos) }

    @Test fun `guarda la que llega y solo reescribe si cambia`() {
        val roja = portada(Color.RED)
        assertTrue(guardar(roja))
        assertArrayEquals(roja, portadas.archivo(LIBRO).readBytes())
        assertFalse(guardar(roja))
        val azul = portada(Color.BLUE, formato = "jpg")
        assertTrue(guardar(azul))
        assertArrayEquals(azul, portadas.archivo(LIBRO).readBytes())
        assertEquals(listOf(LIBRO), carpeta.list()!!.toList())
    }

    @Test fun `con lo que llega mal se queda la ultima buena`() {
        val buena = portada(Color.RED)
        guardar(buena)
        rechaza(ByteArray(0))
        rechaza("<html>no es una imagen</html>".toByteArray())
        rechaza("GIF89a".toByteArray() + ByteArray(40)) // una imagen, pero no de las acordadas
        rechaza(portada(Color.BLUE).copyOf(60)) // cortada
        rechaza(portada(Color.BLUE).also { it.fill(7, 20, it.size) }) // el principio engaña
        rechaza(portada(Color.BLUE, 6001, 1)) // pesa poco, pero mide demasiado
        assertArrayEquals(buena, portadas.archivo(LIBRO).readBytes())
        assertEquals(listOf(LIBRO), carpeta.list()!!.toList())
    }

    @Test fun `si la primera llega mal no queda nada`() {
        rechaza(portada(Color.RED).copyOf(60))
        assertFalse(portadas.archivo(LIBRO).exists())
    }

    @Test fun `deja de leer en cuanto pasa de un mega`() {
        var leido = 0L
        val sinFin = object : InputStream() {
            override fun read() = 0.also { leido++ }
            override fun read(b: ByteArray, desde: Int, cuantos: Int) = cuantos.also { leido += it }
        }
        assertThrows(IOException::class.java) { portadas.guardar(LIBRO, sinFin) }
        assertTrue("leyó $leido", leido <= MAXIMO_PORTADA + 64 * 1024)
        // El límite justo sí entra: unos bytes de más al final no estropean un PNG.
        assertTrue(guardar(portada(Color.GREEN).copyOf(MAXIMO_PORTADA)))
        rechaza(portada(Color.GREEN).copyOf(MAXIMO_PORTADA + 1))
    }

    @Test fun `las medidas se limitan aunque pese poco`() {
        assertTrue(medidaDePortada(320, 480))
        assertTrue(medidaDePortada(4000, 6000))
        for ((ancho, alto) in listOf(0 to 10, 10 to -1, 6001 to 10, 6000 to 6000, 65535 to 65535)) assertFalse(medidaDePortada(ancho, alto))
    }
}
