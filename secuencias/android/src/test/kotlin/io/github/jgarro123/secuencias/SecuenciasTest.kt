package io.github.jgarro123.secuencias

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SecuenciasTest {
    private fun ficha(fotogramas: Int = 5, bucle: Boolean = true) = Ficha(400, 80, fotogramas, 10, bucle, 1)

    @Test fun laFichaSeLeeYSeRevisa() {
        val f = Ficha.leer("""{"ancho":400,"alto":80,"fotogramas":48,"porSegundo":12,"bucle":false,"quieto":3}""")
        assertEquals(listOf(400, 80, 48, 12, false, 3), listOf(f.ancho, f.alto, f.fotogramas, f.porSegundo, f.bucle, f.quieto))
        assertEquals("0007.png", Ficha.archivo(7))
        for (mala in listOf("{}", """{"ancho":0,"alto":80,"fotogramas":1,"porSegundo":12}""", """{"ancho":4000,"alto":4000,"fotogramas":1,"porSegundo":12}""", """{"ancho":4,"alto":8,"fotogramas":1,"porSegundo":0}""")) {
            assertThrows(Exception::class.java) { Ficha.leer(mala) }
        }
    }

    @Test fun cadaPixelOcupaUnNumeroEntero() {
        assertEquals(6, escala(ficha(), Ajuste.LLENAR, 2400, null))
        assertEquals("cubre: nunca falta por los lados", 7, escala(ficha(), Ajuste.LLENAR, 2401, null))
        assertEquals("manda el alto si es mayor", 10, escala(ficha(), Ajuste.LLENAR, 1200, 800))
        assertEquals("cabe entera", 5, escala(ficha(), Ajuste.ENTERA, 2399, 1000))
        assertEquals("nunca menos de uno", 1, escala(ficha(), Ajuste.ENTERA, 100, 20))
    }

    /** Un reloj de mentira y, por imagen, un número que dice en qué hueco de memoria está. */
    private class Prueba(val ficha: Ficha, val tarda: Long = 0, val parar: (vistas: Int) -> Boolean = { false }) {
        var hora = 0L
        val vistas = ArrayList<Pair<Int, Long>>()
        val huecos = ArrayList<Int>()
        private var creados = 0
        fun correr(desde: Int = 1) = runBlocking {
            reproducir<Int>(
                ficha, desde, { !parar(vistas.size) },
                { _, sobre -> hora += tarda; sobre ?: creados++ },
                { n, hueco -> vistas += n to hora; huecos += hueco },
                { hora }, { hora += it },
            )
        }
    }

    @Test fun unaVezLlegaAlFinalYSeDetiene() {
        val p = Prueba(ficha(3, bucle = false))
        assertTrue(p.correr())
        assertEquals(listOf(1 to 0L, 2 to 100L, 3 to 200L), p.vistas)
        assertEquals("la última también dura", 300L, p.hora)
    }

    @Test fun elBucleSigueHastaQueSePara() {
        val p = Prueba(ficha(3)) { it == 8 }
        assertFalse(p.correr(desde = 2))
        assertEquals(listOf(2, 3, 1, 2, 3, 1, 2, 3), p.vistas.map { it.first })
    }

    @Test fun sinPermisoSoloSeVeUna() {
        val p = Prueba(ficha()) { true }
        assertFalse(p.correr())
        assertEquals(1, p.vistas.size)
        assertEquals(0L, p.hora)
    }

    @Test fun laMemoriaNoCreceYNoSePisaLoQueSeAcabaDeVer() {
        val p = Prueba(ficha(500)) { it == 1200 }
        p.correr()
        assertEquals(3, p.huecos.toSet().size)
        p.huecos.windowed(3).forEach { assertEquals(3, it.toSet().size) }
    }

    @Test fun siSeRetrasaNoCorreParaAlcanzar() {
        val p = Prueba(ficha(5, bucle = false), tarda = 250)
        p.correr()
        p.vistas.zipWithNext { a, b -> assertEquals(250L, b.second - a.second) }
    }
}
