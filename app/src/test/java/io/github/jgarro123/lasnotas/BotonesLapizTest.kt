package io.github.jgarro123.lasnotas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BotonesLapizTest {
    private val pulsacion = PulsacionLapiz()
    private var t = 1000L

    /** Flota [dura] ms con un aviso cada 8. Devuelve cuántas veces se cumplió. */
    private fun flotar(pulsado: Boolean, dura: Long): Int {
        var veces = 0
        for (ms in 0..dura step 8) if (pulsacion.flotar(pulsado, t + ms)) veces++
        t += dura / 8 * 8 + 8
        return veces
    }

    @Test fun deshaceUnaSolaVezPorPulsacion() {
        assertEquals(0, flotar(false, 100))
        assertEquals(1, flotar(true, 2000))
        assertEquals(0, flotar(false, 100))
        assertEquals(1, flotar(true, 100))
    }

    @Test fun unRebotePorSiSoloNoCuentaNiRepite() {
        flotar(false, 100)
        assertEquals(0, flotar(true, 0) + flotar(false, 100))
        assertEquals(1, flotar(true, 100))
        assertEquals("un corte breve es la misma pulsación", 0, flotar(false, 8) + flotar(true, 200))
    }

    @Test fun llegarConElBotonHundidoNoDeshace() {
        assertEquals(0, flotar(true, 500))
        // Tampoco si se hundió escribiendo: al levantar el lápiz ya venía pulsado.
        flotar(false, 100)
        pulsacion.salir()
        assertEquals(0, flotar(true, 500))
    }

    @Test fun conElLapizQuietoSeCumpleAlSoltar() {
        flotar(false, 100)
        assertFalse(pulsacion.flotar(true, t))
        assertTrue(pulsacion.flotar(false, t + 200))
        assertFalse(pulsacion.flotar(false, t + 208))
    }

    @Test fun laPruebaDiceQueBotonLlego() {
        val vistos = BotonesVistos()
        assertFalse(vistos.lapiz)
        vistos.mirar(esPunta = false, botones = 0)
        assertEquals(listOf(true, false, false, false), listOf(vistos.lapiz, vistos.primero, vistos.segundo, vistos.punta))
        vistos.mirar(esPunta = false, botones = SEGUNDO_BOTON)
        assertEquals("el segundo botón", vistos.ahora)
        vistos.mirar(esPunta = false, botones = 0)
        assertEquals("nada", vistos.ahora)
        assertTrue("se acuerda", vistos.segundo)
        assertFalse(vistos.primero)
        vistos.mirar(esPunta = false, botones = 2) // BUTTON_SECONDARY
        assertEquals("botones 2", vistos.otra)
    }
}
