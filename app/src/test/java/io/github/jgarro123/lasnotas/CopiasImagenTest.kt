package io.github.jgarro123.lasnotas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class CopiasImagenTest {
    @get:Rule val temporal = TemporaryFolder()

    @Test fun `dibuja una vez y no deja imagenes a medias`() {
        val copias = CopiasImagen(temporal.root)
        assertThrows(IOException::class.java) {
            copias.obtener("a") {
                it.writeText("mitad")
                throw IOException("corte")
            }
        }
        assertTrue(temporal.root.list()!!.isEmpty())
        assertEquals("bien", copias.obtener("a") { it.writeText("bien") }.readText())
        assertEquals("bien", copias.obtener("a") { error("ya estaba") }.readText())
    }

    @Test fun `quita las que hace mas que no se piden`() {
        val copias = CopiasImagen(temporal.root, maximo = 25)
        for ((i, n) in listOf("a", "b").withIndex()) copias.obtener(n) { it.writeText("x".repeat(10)) }.setLastModified(1000L * (i + 1))
        copias.obtener("a") {} // se vuelve a pedir
        copias.obtener("c") { it.writeText("x".repeat(10)) }
        assertEquals(setOf("a", "c"), temporal.root.list()!!.toSet())
        copias.obtener("enorme") { it.writeText("x".repeat(100)) }
        assertEquals(listOf("enorme"), temporal.root.list()!!.toList())
        assertFalse(File(temporal.root, "a").exists())
    }

    @Test fun `una pagina muy larga no agota la memoria`() {
        assertEquals(1.6f, escalaDeImagen(1600, 1000f, 1414f), 0.0001f)
        for ((ancho, alto) in listOf(1000f to 14_000f, 14_000f to 1000f, 1000f to 200_000f)) {
            val escala = escalaDeImagen(2400, ancho, alto)
            assertTrue(ancho * escala * alto * escala <= 8_001_000f && maxOf(ancho, alto) * escala <= 16_383.5f)
        }
    }
}
