package io.github.jgarro123.lasnotas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CercoTest {
    private fun cerco(vararg p: Float) =
        Cerco(FloatArray(p.size / 2) { p[it * 2] }, FloatArray(p.size / 2) { p[it * 2 + 1] })

    private val cuadro = cerco(0f, 0f, 100f, 0f, 100f, 100f, 0f, 100f)

    @Test fun seCierraSoloYSirveEnLosDosSentidos() {
        for (c in listOf(cuadro, cerco(0f, 100f, 100f, 100f, 100f, 0f, 0f, 0f))) {
            assertTrue(c.contiene(50f, 50f))
            assertTrue(c.contiene(2f, 50f))
            assertFalse(c.contiene(-2f, 50f))
            assertFalse(c.contiene(50f, 102f))
        }
    }

    @Test fun rodearDosVecesNoDeseleccionaElCentro() {
        val doble = cerco(0f, 0f, 100f, 0f, 100f, 100f, 0f, 100f, 0f, 0f, 100f, 0f, 100f, 100f, 0f, 100f)
        assertTrue(doble.contiene(50f, 50f))
    }

    @Test fun lasDosMitadesDeUnOchoCuentan() {
        val ocho = cerco(0f, 0f, 100f, 100f, 0f, 100f, 100f, 0f)
        assertTrue(ocho.contiene(50f, 20f))
        assertTrue(ocho.contiene(50f, 80f))
        assertFalse(ocho.contiene(10f, 50f))
    }

    @Test fun unHuecoQuedaFuera() {
        val u = cerco(0f, 0f, 30f, 0f, 30f, 70f, 70f, 70f, 70f, 0f, 100f, 0f, 100f, 100f, 0f, 100f)
        assertFalse(u.contiene(50f, 30f))
        assertTrue(u.contiene(15f, 30f))
        assertTrue(u.contiene(50f, 85f))
    }

    @Test fun tomaUnTrazoSiLaMitadEstaDentro() {
        val y = floatArrayOf(50f, 50f)
        assertEquals(0.6f, cuadro.parteDentro(floatArrayOf(40f, 140f), y), 0.03f)
        assertTrue(cuadro.toma(floatArrayOf(40f, 140f), y))
        assertFalse(cuadro.toma(floatArrayOf(60f, 160f), y))
        // Cruza de lado a lado con las puntas fuera.
        assertTrue(cuadro.toma(floatArrayOf(-20f, 120f), y))
        assertFalse(cuadro.toma(floatArrayOf(-200f, 300f), y))
    }

    @Test fun pesaLaLongitudYNoLaCantidadDePuntos() {
        val x = FloatArray(100) { 50f + it * 0.01f } + 500f // cien puntos casi quietos y un tramo largo
        assertFalse(cuadro.toma(x, FloatArray(x.size) { 50f }))
    }

    @Test fun unPuntoSueltoTambienSeToma() {
        assertTrue(cuadro.toma(floatArrayOf(5f), floatArrayOf(5f)))
        assertTrue(cuadro.toma(floatArrayOf(5f, 5f), floatArrayOf(5f, 5f)))
        assertFalse(cuadro.toma(floatArrayOf(500f), floatArrayOf(5f)))
        assertFalse(cuadro.toma(floatArrayOf(), floatArrayOf()))
        assertFalse(cerco().toma(floatArrayOf(5f), floatArrayOf(5f)))
    }
}
