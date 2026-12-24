package io.github.jgarro123.lasnotas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class FiltroLapizTest {
    private val filtro = FiltroLapiz()
    private val ajustes = Ajustes()

    /** Flota desde [t] durante [dura], con un aviso cada 8 ms. Devuelve cuándo terminó. */
    private fun flotar(senal: Senal, t: Long, dura: Long): Long {
        for (ms in 0..dura step 8) filtro.flotar(senal, t + ms)
        return t + dura / 8 * 8
    }

    private fun usada(senal: Senal, t: Long, con: Ajustes = ajustes, elegida: Herramienta = Herramienta.LAPIZ) =
        con.herramientaCon(filtro.creer(senal, t), elegida)

    @Test fun unAvisoFalsoJustoAlTocarEscribe() {
        for (falso in listOf(Senal.BOTON, Senal.PUNTA)) {
            val t = flotar(Senal.NADA, 1000, 400)
            assertEquals(Herramienta.LAPIZ, usada(falso, t + 8))
            assertEquals(Duda.BREVE, filtro.duda(falso, t + 8))
        }
    }

    @Test fun unRebotePocoAntesDeTocarEscribe() {
        val t = flotar(Senal.NADA, 1000, 400)
        filtro.flotar(Senal.BOTON, t + 8)
        filtro.salir(t + 20)
        assertEquals(Herramienta.LAPIZ, usada(Senal.BOTON, t + 20))
    }

    /** Lo que pidió Juan: con un pincel elegido, hundir el botón y tocar enseguida borra. */
    @Test fun hundirElBotonYTocarDeprisaBorra() {
        val t = flotar(Senal.NADA, 1000, 400)
        filtro.flotar(Senal.BOTON, t + 8)
        filtro.salir(t + 48)
        assertEquals(Herramienta.BORRADOR, usada(Senal.BOTON, t + 48))
        // Y sin hundirlo, nunca.
        filtro.levantar(Senal.NADA, Senal.BOTON, t + 300)
        assertEquals(Herramienta.LAPIZ, usada(Senal.NADA, t + 400))
    }

    @Test fun unLapizQueNuncaAvisaEnElAireTambienBorra() {
        assertEquals(Herramienta.BORRADOR, usada(Senal.BOTON, 1000))
        filtro.levantar(Senal.BOTON, Senal.BOTON, 1300)
        assertEquals(Herramienta.BORRADOR, usada(Senal.BOTON, 9000))
        assertEquals(Herramienta.LAPIZ, usada(Senal.NADA, 9500))
    }

    @Test fun elBotonOLaPuntaSostenidosBorran() {
        val t = flotar(Senal.BOTON, 1000, 160)
        assertEquals(Herramienta.BORRADOR, usada(Senal.BOTON, t + 10))
        // Un lápiz real del revés, y también uno que avisa de su botón como si fuera la punta.
        val t2 = flotar(Senal.PUNTA, 9000, 160)
        assertEquals(Herramienta.BORRADOR, usada(Senal.PUNTA, t2 + 10))
    }

    @Test fun unContactoQueParpadeaVuelveAEmpezar() {
        var t = flotar(Senal.BOTON, 1000, 100)
        t = flotar(Senal.NADA, t + 8, 0)
        t = flotar(Senal.BOTON, t + 8, 16)
        assertEquals(Herramienta.LAPIZ, usada(Senal.BOTON, t + 8))
        assertEquals(2, filtro.cambios)
    }

    @Test fun siSueleAvisarEnElAireYEstaVezNoSeEscribe() {
        flotar(Senal.NADA, 0, 100)
        assertEquals(Herramienta.LAPIZ, usada(Senal.PUNTA, 1000))
        assertEquals(Duda.SIN_VUELO, filtro.duda(Senal.PUNTA, 1000))
        assertEquals(-1L, filtro.vuelo(1000))
        // Un vuelo antiguo no vale para un toque de ahora.
        val t = flotar(Senal.BOTON, 2000, 300)
        assertEquals(Herramienta.LAPIZ, usada(Senal.BOTON, t + 500))
    }

    @Test fun quedarseQuietoEnElAireNoAnulaElBoton() {
        val t = flotar(Senal.BOTON, 1000, 200)
        filtro.salir(t + 900) // Android avisa de que deja de flotar justo antes de tocar
        assertEquals(Senal.BOTON, filtro.creer(Senal.BOTON, t + 900))
        assertEquals("y el vuelo cuenta entero", 1100L, filtro.vuelo(t + 900))
    }

    @Test fun alejarseYVolverObligaAProbarDeNuevo() {
        val t = flotar(Senal.BOTON, 1000, 200)
        filtro.salir(t)
        assertEquals(Senal.NADA, filtro.creer(Senal.BOTON, flotar(Senal.BOTON, t + 1000, 16) + 8))
    }

    @Test fun borrarVariasVecesSeguidasNoObligaAEsperar() {
        var t = flotar(Senal.BOTON, 1000, 200) + 8
        assertEquals(Senal.BOTON, filtro.creer(Senal.BOTON, t))
        t += 300
        filtro.levantar(Senal.BOTON, Senal.BOTON, t)
        t = flotar(Senal.BOTON, t + 8, 16)
        assertEquals(Senal.BOTON, filtro.creer(Senal.BOTON, t + 8))
    }

    @Test fun soltarEntreToquesObligaAProbarDeNuevo() {
        var t = flotar(Senal.BOTON, 1000, 200) + 300
        filtro.levantar(Senal.BOTON, Senal.BOTON, t)
        filtro.flotar(Senal.NADA, t + 8)
        t = flotar(Senal.BOTON, t + 16, 16)
        assertEquals(Senal.NADA, filtro.creer(Senal.BOTON, t + 8))
    }

    @Test fun unaSenalRechazadaNoQuedaProbada() {
        val t = flotar(Senal.NADA, 1000, 200) + 8
        val creida = filtro.creer(Senal.BOTON, t)
        filtro.levantar(Senal.BOTON, creida, t + 300)
        assertEquals(Senal.NADA, filtro.creer(Senal.BOTON, flotar(Senal.BOTON, t + 308, 16) + 8))
    }

    @Test fun conLaGarantiaNiElBotonNiLaPuntaBorran() {
        for (boton in BotonLapiz.entries) for (senal in Senal.entries) for (elegida in Herramienta.entries) {
            val usada = Ajustes(boton = boton, segundoBoton = boton, botonNoBorra = true).herramientaCon(senal, elegida)
            assertEquals("$boton $senal $elegida", elegida == Herramienta.BORRADOR && usada == elegida, usada == Herramienta.BORRADOR)
        }
        assertEquals("el lazo sigue", Herramienta.LAZO, Ajustes(BotonLapiz.LAZO, botonNoBorra = true).herramientaCon(Senal.BOTON, Herramienta.LAPIZ))
    }

    @Test fun elSegundoBotonPasaPorElMismoFiltro() {
        val con = Ajustes(segundoBoton = BotonLapiz.BORRADOR)
        var t = flotar(Senal.NADA, 1000, 400)
        assertEquals("aparece justo al tocar", Herramienta.LAPIZ, usada(Senal.SEGUNDO, t + 8, con))
        t = flotar(Senal.SEGUNDO, t + 8, 48)
        assertEquals(Herramienta.BORRADOR, usada(Senal.SEGUNDO, t + 8, con))
        assertEquals("sin él, nunca", Herramienta.LAPIZ, usada(Senal.NADA, t + 8, con))
    }

    @Test fun conElBotonQueBorraPulsadoSiempreSeBorra() {
        for (primero in BotonLapiz.DEL_PRIMERO) for (segundo in BotonLapiz.entries) {
            val con = Ajustes(boton = primero, segundoBoton = segundo)
            fun borra(uno: Boolean, dos: Boolean) = con.herramientaCon(con.senalDe(false, uno, dos), Herramienta.LAPIZ) == Herramienta.BORRADOR
            val nombre = "$primero $segundo"
            assertFalse(nombre, borra(uno = false, dos = false))
            assertEquals(nombre, primero == BotonLapiz.BORRADOR, borra(uno = true, dos = false))
            assertEquals(nombre, segundo == BotonLapiz.BORRADOR, borra(uno = false, dos = true))
            assertEquals(nombre, primero == BotonLapiz.BORRADOR || segundo == BotonLapiz.BORRADOR, borra(uno = true, dos = true))
        }
    }

    @Test fun elSegundoSinUsoNoEstorbaAlPrimero() {
        for (segundo in listOf(BotonLapiz.NADA, BotonLapiz.DESHACER)) {
            val con = Ajustes(segundoBoton = segundo)
            assertEquals(Senal.NADA, con.senalDe(punta = false, boton = false, segundo = true))
            assertEquals(Senal.BOTON, con.senalDe(punta = false, boton = true, segundo = true))
        }
    }

    @Test fun elBotonPuedeNoHacerNada() {
        for (elegida in Herramienta.entries) assertEquals(elegida, Ajustes(BotonLapiz.NADA).herramientaCon(Senal.BOTON, elegida))
    }

    // --- Registro ---

    private fun RegistroLapiz.anotar(senal: Senal, duda: Duda = Duda.NINGUNA, usada: Herramienta = Herramienta.LAPIZ, elegida: Herramienta = Herramienta.LAPIZ) =
        nuevo(5000, 0).also {
            it.senal = senal
            it.duda = duda
            it.usada = usada
            it.elegida = elegida
            it.ajuste = BotonLapiz.BORRADOR
        }

    @Test fun elRegistroDiceDeDondeVinoElBorrado() {
        val registro = RegistroLapiz()
        assertEquals("Borró por el botón del lápiz", registro.anotar(Senal.BOTON, usada = Herramienta.BORRADOR).titulo())
        assertEquals("Borró por la punta de borrador del lápiz", registro.anotar(Senal.PUNTA, usada = Herramienta.BORRADOR).titulo())
        registro.eligioBorrador("la nube", 2000)
        val barra = registro.anotar(Senal.NADA, usada = Herramienta.BORRADOR, elegida = Herramienta.BORRADOR)
        assertEquals("Borró porque el borrador estaba elegido", barra.titulo())
        assertTrue("El borrador se eligió en la nube 3 s antes" in barra.detalle())
        assertTrue("apareció justo al tocar" in registro.anotar(Senal.BOTON, Duda.BREVE).titulo())
        assertTrue("no avisó antes" in registro.anotar(Senal.PUNTA, Duda.SIN_VUELO).titulo())
        assertTrue("el botón no borre" in registro.anotar(Senal.PUNTA).titulo())
        assertEquals("Borró por el segundo botón del lápiz", registro.anotar(Senal.SEGUNDO, usada = Herramienta.BORRADOR).titulo())
        val normal = registro.anotar(Senal.NADA).also { it.ajuste = BotonLapiz.NADA }
        assertEquals("Escribió", normal.titulo())
        assertFalse(normal.quisoBorrar)
    }

    @Test fun elRegistroReutilizaSusSitios() {
        val registro = RegistroLapiz(3)
        val primero = registro.nuevo(1, 1)
        for (n in 2L..4L) registro.nuevo(n, n)
        assertSame("no crea objetos al escribir", primero, registro.ultimos().first())
        assertEquals(listOf(4L, 3L, 2L), registro.ultimos().map { it.hora })
    }
}
