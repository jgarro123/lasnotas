package io.github.jgarro123.lasnotas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ContrasteTest {
    private val negro = 0xFF000000.toInt()
    private val blanco = 0xFFFFFFFF.toInt()
    private val tintas = coloresPincel.map { it.second } + TipoPincel.entries.map { it.color } + 0xFF0000FF.toInt()

    @Test fun elNegroSeVeBlancoEnUnaHojaNegra() {
        assertEquals(21f, contraste(negro, blanco), 0.01f)
        assertEquals(blanco, colorSobre(negro, negro))
        assertEquals("conserva la opacidad", 0x80FFFFFF.toInt(), colorSobre(0x80000000.toInt(), negro))
    }

    @Test fun enCualquierHojaOscuraSeVeTodaTinta() {
        for (gris in 0..0x70 step 8) {
            val hoja = negro or gris * 0x010101
            if (esOscura(hoja)) for (tinta in tintas) assertTrue(codigoDe(tinta), contraste(colorSobre(tinta, hoja), hoja) >= 2.2f)
        }
    }

    @Test fun loQueYaSeVeNoCambia() {
        for (color in listOf(0xFFD32F2F, 0xFF1E66D0, 0xFFFFD600, 0xFF2E8B57, 0xFFFFFFFF)) assertEquals(color.toInt(), colorSobre(color.toInt(), negro))
        for (tinta in tintas) for (hoja in listOf(blanco, 0xFFFFFAEE.toInt(), 0xFF808080.toInt())) assertEquals(tinta, colorSobre(tinta, hoja))
    }

    @Test fun seAclaraSinCambiarDeTono() {
        val azul = colorSobre(0xFF1B2440.toInt(), negro)
        val (r, g, b) = listOf(16, 8, 0).map { azul ushr it and 0xFF }
        assertTrue(r < g && g < b && r > 0x90)
    }

    @Test fun elPincelGuardadoNoSeToca() {
        val pluma = AjustePincel(TipoPincel.PLUMA)
        assertSame(pluma, pluma.sobre(blanco))
        assertEquals(pluma.copy(color = colorSobre(pluma.color, negro)), pluma.sobre(negro))
        val resaltador = AjustePincel(TipoPincel.RESALTADOR, negro)
        assertSame(resaltador, resaltador.sobre(negro))
    }
}
