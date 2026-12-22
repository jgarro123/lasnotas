package io.github.jgarro123.lasnotas

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class GranoTest {
    private val fuerte = Grano.opacidades(10)
    private fun en(x: Int, y: Int) = fuerte[y * Grano.LADO + x]

    @Test fun siempreSaleIgual() {
        assertArrayEquals(fuerte, Grano.opacidades(10), 0f)
        // Si esto cambia, cambia el aspecto de lo ya escrito.
        assertEquals(HUELLA, fuerte.fold(7) { h, v -> h * 31 + (v * 255).toInt() })
    }

    @Test fun losBordesEncajan() {
        val ultimo = Grano.LADO - 1
        val dentro = (0..ultimo).map { abs(en(100, it) - en(101, it)) }.average()
        val costura = (0..ultimo).map { abs(en(ultimo, it) - en(0, it)) }.average()
        assertTrue("$costura frente a $dentro", costura < dentro * 1.5)
    }

    @Test fun masTexturaDejaMenosTinta() {
        assertEquals(1f, Grano.cobertura(0f))
        val coberturas = (1..10).map { Grano.cobertura(it / 10f) }
        assertEquals(coberturas.sortedDescending(), coberturas)
        assertTrue(coberturas.last() in 0.5f..0.8f)
        assertTrue(fuerte.all { it in 0f..1f })
    }

    private companion object {
        const val HUELLA = -138753883
    }
}
