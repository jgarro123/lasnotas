package io.github.jgarro123.lasnotas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GestosTest {
    /** Apunta lo que pide el reconocedor. Los movimientos se suman aparte. */
    private class Hoja : RespuestaGestos {
        val hechos = ArrayList<String>()
        var x = 0f
        var y = 0f
        var zoom = 1f
        var vx = 0f
        var vy = 0f

        override fun empezar() { hechos += "empezar" }
        override fun mover(xAntes: Float, yAntes: Float, x: Float, y: Float, factor: Float) {
            this.x += x - xAntes
            this.y += y - yAntes
            zoom *= factor
        }
        override fun volver() {
            hechos += "volver"
            x = 0f
            y = 0f
            zoom = 1f
        }
        override fun soltar(vx: Float, vy: Float) {
            hechos += "soltar"
            this.vx = vx
            this.vy = vy
        }
        override fun toque(dedos: Int) { hechos += "toque $dedos" }
        override fun toqueDeUno(x: Float, y: Float) { uno += x to y }
        override fun sostenido(x: Float, y: Float) { largos += x to y }
        val uno = ArrayList<Pair<Float, Float>>()
        val largos = ArrayList<Pair<Float, Float>>()
    }

    private val hoja = Hoja()
    private val gestos = Gestos(dp = 1f, hoja)

    /** Lleva un dedo en línea recta, con un aviso cada 10 ms. */
    private fun llevar(id: Int, desde: Pair<Float, Float>, hasta: Pair<Float, Float>, t: Long, dura: Long) {
        for (ms in 10..dura step 10) {
            val f = ms.toFloat() / dura
            gestos.poner(id, desde.first + (hasta.first - desde.first) * f, desde.second + (hasta.second - desde.second) * f)
            gestos.mover(t + ms)
        }
    }

    private fun tocar(dedos: Int, t: Long, dura: Long = 100, entre: Long = 10) {
        repeat(dedos) { gestos.bajar(it, 100f + 80 * it, 100f, t + it * entre) }
        repeat(dedos) { gestos.levantar(it, t + dura + it * entre) }
    }

    // --- Elegir con un dedo ---

    @Test fun unToqueQuietoDiceDondeFue() {
        gestos.bajar(0, 100f, 100f, 0)
        llevar(0, 100f to 100f, 103f to 104f, 0, 100)
        gestos.levantar(0, 120)
        assertEquals(listOf(103f to 104f), hoja.uno)
        assertEquals(listOf("soltar"), hoja.hechos)
    }

    @Test fun moverEsperarOTocarConMasDedosNoElige() {
        gestos.bajar(0, 100f, 100f, 0)
        llevar(0, 100f to 100f, 100f to 150f, 0, 100)
        gestos.levantar(0, 110)
        gestos.bajar(0, 100f, 100f, 1000)
        gestos.levantar(0, 1000 + Gestos.DURA_TOQUE + 50)
        tocar(2, 3000)
        tocar(3, 5000)
        assertEquals(emptyList<Any>(), hoja.uno)
    }

    @Test fun laManoYElDedoQueEscribeNoEligen() {
        gestos.bajar(0, 100f, 100f, 0, esPalma = true)
        gestos.levantar(0, 50)
        gestos.bajar(0, 100f, 100f, 1000)
        gestos.levantar(0, 1050, cancelado = true)
        gestos.lapiz(2000)
        gestos.bajar(0, 100f, 100f, 2100)
        gestos.levantar(0, 2150)
        gestos.bajar(0, 100f, 100f, 3000)
        gestos.lapiz(3040)
        gestos.levantar(0, 3050)
        gestos.unDedoMueve = false
        gestos.bajar(0, 100f, 100f, 5000)
        gestos.levantar(0, 5050)
        assertEquals(emptyList<Any>(), hoja.uno)
    }

    @Test fun unDedoSostenidoNoEsAdemasUnToque() {
        gestos.bajar(0, 100f, 100f, 0)
        gestos.sostener(Gestos.SOSTENER - 1)
        assertEquals(emptyList<Any>(), hoja.largos)
        gestos.sostener(Gestos.SOSTENER)
        gestos.sostener(Gestos.SOSTENER + 100)
        gestos.levantar(0, 700)
        assertEquals(listOf(100f to 100f), hoja.largos)
        assertEquals(emptyList<Any>(), hoja.uno)
    }

    @Test fun sostenerNoCuentaSiSeMovioSeLevantoOLlegoOtraCosa() {
        gestos.bajar(0, 100f, 100f, 0)
        llevar(0, 100f to 100f, 100f to 150f, 0, 100)
        gestos.sostener(500)
        gestos.levantar(0, 510)
        gestos.sostener(1000)
        gestos.bajar(0, 100f, 100f, 2000)
        gestos.bajar(1, 200f, 100f, 2050)
        gestos.sostener(2500)
        gestos.levantar(0, 2600)
        gestos.levantar(1, 2600)
        gestos.bajar(0, 100f, 100f, 4000)
        gestos.lapiz(4100)
        gestos.sostener(4500)
        gestos.unDedoMueve = false
        gestos.bajar(0, 100f, 100f, 6000)
        gestos.sostener(6500)
        assertEquals(emptyList<Any>(), hoja.largos)
    }

    // --- Mover con un dedo ---

    @Test fun unDedoMueveLaHojaYSigueAlSoltar() {
        gestos.bajar(0, 100f, 500f, 0)
        llevar(0, 100f to 500f, 100f to 300f, 0, 100)
        gestos.levantar(0, 105)
        assertEquals(listOf("empezar", "soltar"), hoja.hechos)
        assertEquals(-180f, hoja.y, 0.1f) // lo recorrido desde que se supo que era un movimiento
        assertEquals(-2000f, hoja.vy, 1f)
        assertEquals(0f, hoja.vx, 0.1f)
    }

    @Test fun siElDedoSeDetieneAntesDeSoltarNoHayImpulso() {
        gestos.bajar(0, 100f, 500f, 0)
        llevar(0, 100f to 500f, 100f to 300f, 0, 100)
        gestos.levantar(0, 250)
        assertEquals(0f, hoja.vy, 0f)
    }

    @Test fun elTemblorDeUnDedoQuietoNoMueveNada() {
        gestos.bajar(0, 100f, 100f, 0)
        llevar(0, 100f to 100f, 105f to 106f, 0, 400)
        gestos.levantar(0, 410)
        assertEquals(listOf("soltar"), hoja.hechos)
    }

    @Test fun siElDedoEscribeHacenFaltaDosParaMover() {
        gestos.unDedoMueve = false
        gestos.bajar(0, 100f, 500f, 0)
        llevar(0, 100f to 500f, 100f to 300f, 0, 100)
        assertEquals(emptyList<String>(), hoja.hechos)
        gestos.bajar(1, 200f, 300f, 110)
        llevar(1, 200f to 300f, 240f to 300f, 110, 50)
        assertEquals(16f, hoja.x, 0.1f) // el centro avanza la mitad que el dedo
        gestos.levantar(1, 170)
        llevar(0, 100f to 300f, 100f to 100f, 170, 50)
        assertEquals("el dedo que queda no arrastra", 0f, hoja.y, 0.1f)
    }

    // --- Ampliar ---

    @Test fun separarDosDedosAmplia() {
        gestos.bajar(0, 100f, 100f, 0)
        gestos.bajar(1, 200f, 100f, 20)
        gestos.poner(1, 220f, 100f)
        gestos.mover(40)
        assertEquals("sin salto al empezar", 1f, hoja.zoom, 0f)
        gestos.poner(1, 340f, 100f)
        gestos.mover(60)
        assertEquals(2f, hoja.zoom, 0.001f)
        gestos.levantar(0, 100)
        gestos.levantar(1, 110)
        assertEquals(listOf("empezar", "soltar"), hoja.hechos)
    }

    @Test fun alLevantarUnDedoTrasOtroNoHayTironNiImpulso() {
        gestos.bajar(0, 100f, 100f, 0)
        gestos.bajar(1, 300f, 100f, 0)
        llevar(1, 300f to 100f, 500f to 100f, 0, 100)
        val antes = hoja.x
        gestos.levantar(0, 105)
        gestos.poner(1, 500f, 100f)
        gestos.mover(110)
        assertEquals(antes, hoja.x, 0.001f)
        gestos.levantar(1, 115)
        assertEquals(0f, hoja.vx, 0f)
    }

    @Test fun elDedoQueQuedaPuedeSeguirMoviendo() {
        gestos.bajar(0, 100f, 100f, 0)
        gestos.bajar(1, 300f, 100f, 0)
        llevar(1, 300f to 100f, 400f to 100f, 0, 100)
        gestos.levantar(1, 110)
        val antes = hoja.y
        llevar(0, 100f to 100f, 100f to 200f, 110, 100)
        assertEquals(100f, hoja.y - antes, 0.1f)
    }

    // --- Toques para deshacer y rehacer ---

    @Test fun dosYTresDedosTocan() {
        tocar(2, 0)
        tocar(3, 1000)
        tocar(1, 2000)
        tocar(4, 3000)
        assertEquals(listOf("toque 2", "toque 3"), hoja.hechos.filter { it != "soltar" })
    }

    @Test fun variosToquesSeguidosCuentanCadaUno() {
        repeat(3) { tocar(2, it * 200L) }
        assertEquals(3, hoja.hechos.count { it == "toque 2" })
    }

    @Test fun noEsUnToqueSiTardaOSeApoyaPorPartes() {
        tocar(2, 0, dura = 600)
        tocar(2, 1000, dura = 250, entre = 200)
        assertEquals(emptyList<String>(), hoja.hechos.filter { it != "soltar" })
    }

    @Test fun ampliarDeprisaNoDeshace() {
        gestos.bajar(0, 100f, 100f, 0)
        gestos.bajar(1, 200f, 100f, 10)
        llevar(1, 200f to 100f, 260f to 100f, 10, 60)
        gestos.levantar(0, 90)
        gestos.levantar(1, 95)
        assertEquals(listOf("empezar", "soltar"), hoja.hechos)
    }

    // --- La mano y el lápiz ---

    @Test fun laPalmaGrandeNoCuentaNiConvierteUnToqueEnOtro() {
        gestos.bajar(0, 100f, 100f, 0, esPalma = true)
        llevar(0, 100f to 100f, 100f to 300f, 0, 100)
        gestos.levantar(0, 110)
        assertEquals(emptyList<String>(), hoja.hechos)

        gestos.bajar(0, 100f, 100f, 200)
        gestos.bajar(1, 200f, 100f, 210)
        gestos.bajar(2, 300f, 100f, 220, esPalma = true)
        repeat(3) { gestos.levantar(it, 300) }
        assertEquals(listOf("soltar"), hoja.hechos)
    }

    @Test fun siAndroidDiceQueEraLaPalmaLaHojaVuelve() {
        gestos.bajar(0, 100f, 100f, 0)
        llevar(0, 100f to 100f, 100f to 300f, 0, 900)
        gestos.levantar(0, 910, cancelado = true)
        assertEquals(listOf("empezar", "volver", "soltar"), hoja.hechos)
        assertEquals(0f, hoja.y, 0f)
    }

    @Test fun unToqueConUnContactoCanceladoNoDeshace() {
        gestos.bajar(0, 100f, 100f, 0)
        gestos.bajar(1, 200f, 100f, 10)
        gestos.levantar(0, 80, cancelado = true)
        gestos.levantar(1, 90)
        assertEquals(listOf("soltar"), hoja.hechos)
    }

    @Test fun elLapizInterrumpeYLaManoQueSigueApoyadaNoHaceNada() {
        gestos.bajar(0, 100f, 100f, 0)
        gestos.bajar(1, 200f, 100f, 10)
        gestos.lapiz(50)
        // El lápiz escribe y se va; la mano resbala mucho después y se levanta.
        llevar(0, 100f to 100f, 100f to 400f, 5000, 100)
        gestos.levantar(0, 5200)
        gestos.levantar(1, 5210)
        assertEquals(listOf("soltar"), hoja.hechos)
    }

    @Test fun siLaManoAcababaDeMoverLaHojaElLapizLaDevuelve() {
        gestos.bajar(0, 100f, 100f, 0)
        llevar(0, 100f to 100f, 100f to 200f, 0, 100)
        gestos.lapiz(110)
        assertEquals(listOf("empezar", "volver", "soltar"), hoja.hechos)
    }

    @Test fun elLapizNoDeshaceUnMovimientoLargo() {
        gestos.bajar(0, 100f, 100f, 0)
        llevar(0, 100f to 100f, 100f to 300f, 0, 1000)
        gestos.lapiz(1010)
        assertEquals(listOf("empezar", "soltar"), hoja.hechos)
        assertEquals("y no lo lanza", 0f, hoja.vy, 0f)
    }

    @Test fun recienLevantadoElLapizLaManoNoCuenta() {
        gestos.lapiz(1000)
        tocar(2, 1100)
        gestos.bajar(0, 100f, 100f, 1390)
        llevar(0, 100f to 100f, 100f to 300f, 1390, 1000)
        gestos.levantar(0, 2400)
        assertEquals(emptyList<String>(), hoja.hechos)
        tocar(2, 3000)
        assertTrue("toque 2" in hoja.hechos)
    }

    @Test fun deLadoTambienSeMueveLaHoja() {
        gestos.bajar(0, 400f, 100f, 0)
        llevar(0, 400f to 100f, 200f to 100f, 0, 300)
        gestos.levantar(0, 310)
        assertEquals(listOf("empezar", "soltar"), hoja.hechos)
        assertTrue(hoja.x < -100f)
    }
}
