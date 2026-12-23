package io.github.jgarro123.lasnotas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ElegirPaginasTest {
    @Test fun entiendeNumerosYTramosEnElOrdenEscrito() {
        assertEquals(listOf(5, 8, 9, 10), leerPaginas("5, 8-10", 20))
        assertEquals(listOf(9, 1, 2, 3), leerPaginas(" 9;1 – 3 , 2,", 20))
        assertEquals(emptyList<Int>(), leerPaginas("", 20))
        assertEquals(2000, leerPaginas("1-2000", 2000)!!.size)
    }

    @Test fun rechazaLoQueNoEstaEnElPdf() {
        for (malo in listOf("0", "21", "3-21", "8-5", "5-", "-5", "1-2-3", "dos", "99999999999")) assertNull(malo, leerPaginas(malo, 20))
    }

    @Test fun juntaLasSeguidasYVuelveALeerLoMismo() {
        val elegidas = setOf(12, 1, 2, 3, 7, 11)
        assertEquals("1-3, 7, 11-12", escribirPaginas(elegidas))
        assertEquals(elegidas, leerPaginas(escribirPaginas(elegidas), 20)!!.toSet())
        assertEquals("", escribirPaginas(emptySet()))
    }
}
