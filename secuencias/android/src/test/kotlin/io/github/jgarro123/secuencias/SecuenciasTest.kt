package io.github.jgarro123.secuencias

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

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

    @Test fun laQueCabeLlenaElEspacioSinSalirse() {
        val fina = Ficha(805, 261, 180, 12, false, 1)
        for ((ancho, alto) in listOf(2400 to 480, 1440 to 320, 2640 to 560, 700 to 160)) {
            val (w, h) = medidaEnPantalla(fina, Ajuste.CABER, ancho, alto)
            assertTrue("$ancho x $alto: $w x $h", w <= ancho && h <= alto && h >= alto - 1)
        }
        assertEquals("un dibujo de píxel grande sigue entero", 500 to 400, medidaEnPantalla(Ficha(100, 80, 1, 1, true, 1), Ajuste.CABER, 2400, 479))
        assertEquals("la de siempre no cambia", 2400 to 480, medidaEnPantalla(ficha(), Ajuste.LLENAR, 2400, 480))
        assertTrue(suave(fina, 1480))
        assertFalse(suave(fina, 1610))
        assertFalse(suave(ficha(), 2400))
    }

    @Test fun elTurnoSeSaltaLasQueNoSirven() {
        val texto = """{"ancho":400,"alto":80,"animaciones":[{"carpeta":"a"},{"carpeta":"falta"},{"carpeta":"b","entera":true,"lugar":0.25,"entrada":4},{"carpeta":"c","lugar":7,"entrada":99}]}"""
        val turno = Turno.leer(texto) { if (it == "falta") null else ficha(bucle = false) }!!
        assertEquals(listOf("a" to false, "b" to true, "c" to false), turno.animaciones.map { it.carpeta to it.entera })
        assertEquals("a lo ancho, en el centro si no se dice", listOf(0.5f, 0.25f, 1f), turno.animaciones.map { it.lugar })
        assertEquals("dónde empieza, sin salirse", listOf(1, 4, 5), turno.animaciones.map { it.entrada })
        assertEquals(400 to 80, turno.ancho to turno.alto)
        assertEquals(null, Turno.leer(texto) { null })
        assertThrows(Exception::class.java) { Turno.leer("""{"ancho":0,"alto":80,"animaciones":[]}""") { ficha() } }
    }

    private fun turnos(cuantas: Int, danadas: Set<Int> = emptySet(), hasta: Int = 200, semilla: Int = 1, desde: Int = 0): List<Int> = runBlocking {
        val vistas = ArrayList<Int>()
        turnar(cuantas, desde, Random(semilla)) {
            vistas += it
            if (it in danadas) Fin.DANADA else if (vistas.size == hasta) Fin.PARADA else Fin.COMPLETA
        }
        vistas
    }

    @Test fun sinRepetirLaMismaDosVecesSeguidas() {
        assertEquals("con dos, se alternan", List(200) { it % 2 }, turnos(2))
        for (semilla in 1..20) {
            val v = turnos(4, semilla = semilla)
            assertEquals("empieza por la que se le dice", 0, v.first())
            v.zipWithNext { a, b -> assertTrue(a != b) }
            assertEquals("salen todas", 4, v.toSet().size)
        }
        assertEquals("una sola se repite", List(200) { 0 }, turnos(1))
        assertEquals("sigue por la que iba", 1, turnos(2, desde = 1).first())
    }

    @Test fun laPrimeraTambienSaleAlAzarYNoRepiteLaAnterior() {
        val carpetas = listOf("a", "b", "c")
        val azar = Random(1)
        assertEquals("sin anterior sale cualquiera", setOf(0, 1, 2), List(60) { primera(carpetas, null, azar) }.toSet())
        var anterior = "a"
        repeat(200) { // cada vuelta es una apertura
            val va = carpetas[primera(carpetas, anterior, azar)]
            assertTrue(va != anterior)
            anterior = va
        }
        assertEquals("con una sola, esa", 0, primera(listOf("a"), "a", azar))
        assertEquals("la anterior ya no está", setOf(0, 1, 2), List(60) { primera(carpetas, "quitada", azar) }.toSet())
    }

    @Test fun unaDanadaNoVuelveYNoDetieneALasDemas() {
        assertEquals(1, turnos(3, setOf(1)).count { it == 1 })
        assertEquals("la primera dañada", listOf(0) + List(199) { 1 }, turnos(2, setOf(0)))
        assertEquals("todas dañadas: termina", setOf(0, 1, 2), turnos(3, setOf(0, 1, 2)).also { assertEquals(3, it.size) }.toSet())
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
