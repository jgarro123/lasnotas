package io.github.jgarro123.lasnotas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TiraTest {
    private val hueco = Tira.SEPARACION
    private val tira = Tira("c", listOf(FichaTira("a", 1000f, 2000f), FichaTira("b", 2000f, 1000f), FichaTira("c", 1000f, 1000f)))

    @Test fun cadaHojaEmpiezaDondeAcabaLaAnterior() {
        assertEquals(0.0, tira.arriba(0), 1e-9)
        assertEquals("se ven igual de anchas, aunque una sea horizontal", 2 + hueco, tira.arriba(1), 1e-9)
        assertEquals(2.5 + 2 * hueco, tira.arriba(2), 1e-9)
        assertEquals(3.5 + 2 * hueco, tira.alto, 1e-9)
        assertEquals(listOf(1, -1), listOf(tira.indiceDe("b"), tira.indiceDe("z")))
    }

    @Test fun elLapizCaeEnLaHojaQueTieneDebajo() {
        val casos = listOf(-5.0 to 0, 0.0 to 0, 1.99 to 0, 2 + hueco * 0.4 to 0, 2 + hueco * 0.6 to 1, tira.arriba(1) to 1, tira.arriba(2) + 0.1 to 2, 99.0 to 2)
        for ((y, i) in casos) assertEquals("$y", i, tira.en(y))
    }

    @Test fun seSabeCualesSeVen() {
        assertEquals(0..0, tira.entre(0.0, 1.0))
        assertEquals(0..1, tira.entre(1.0, 2.2))
        assertEquals("solo se ve el hueco y la siguiente", 1..1, tira.entre(2 + hueco / 2, 2.2))
        assertEquals(0..2, tira.entre(-1.0, 50.0))
        assertEquals(2..2, tira.entre(50.0, 60.0))
        assertEquals(IntRange.EMPTY, Tira("c", emptyList()).entre(0.0, 1.0))
    }

    @Test fun conMilHojasNoSePierdePrecision() {
        val larga = Tira("c", List(1000) { FichaTira("$it", 1000f, 1414f) })
        assertEquals(999 * (1.414 + hueco), larga.arriba(999), 1e-4)
        for (i in 0..999) assertEquals(i, larga.en(larga.arriba(i) + 0.7))
    }

    @Test fun seBajaHastaElFinalYNiUnPixelMas() {
        // La hoja activa tiene 3000 px de otras por encima, y quedan 5000 desde su comienzo.
        fun y(origen: Float) = limitarTira(origen, 3000.0, 5000.0, espacio = 1000f, antes = 50f, despues = 20f)
        assertEquals("a mitad no se toca", 123.4f, y(123.4f), 0f)
        assertEquals("arriba del todo se ve la primera bajo la barra", 3050f, y(9000f), 0f)
        assertEquals("abajo del todo", -4020f, y(-9000f), 0f)
    }

    @Test fun siTodoCabeSeCentra() {
        assertEquals(100f, limitarTira(-50f, 0.0, 800.0, 1000f, 0f, 0f), 0f)
        assertEquals("la barra tapa el centro", 150f, limitarTira(0f, 0.0, 800.0, 1000f, 150f, 0f), 0f)
        assertEquals("la segunda de dos", 500f, limitarTira(0f, 300.0, 300.0, 1000f, 0f, 0f), 0f)
    }

    @Test fun unaSolaHojaTambienEsUnaTira() {
        assertTrue(Tira("c", listOf(FichaTira("a", 1000f, 1414f))).en(0.5) == 0)
    }
}
