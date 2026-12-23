package io.github.jgarro123.lasnotas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContrasteTest {
    private val negro = 0xFF000000.toInt()
    private val blanco = 0xFFFFFFFF.toInt()

    @Test fun vaDeUnoAVeintiuno() {
        assertEquals(1f, contraste(negro, negro), 0.01f)
        assertEquals(21f, contraste(negro, blanco), 0.01f)
        assertEquals(21f, contraste(blanco, negro), 0.01f)
    }

    @Test fun distingueLasHojasOscuras() {
        for (hoja in listOf(negro, 0xFF2B2D31.toInt(), 0xFF1B2440.toInt())) assertTrue(codigoDe(hoja), esOscura(hoja))
        for (hoja in listOf(blanco, 0xFFFFFAEE.toInt(), 0xFF808080.toInt())) assertFalse(codigoDe(hoja), esOscura(hoja))
    }
}
