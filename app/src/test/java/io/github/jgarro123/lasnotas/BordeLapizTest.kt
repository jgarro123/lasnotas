package io.github.jgarro123.lasnotas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BordeLapizTest {
    /** Un solo reloj, como el del hilo del lienzo. Detecta si se acumulan retiradas pendientes. */
    private class Ventana : VentanaBorde {
        override val densidad = 2f
        override val ancho = 1600
        override var alto = 2400
        var zona: FranjaIzquierda? = null
        var cambios = 0
        var pendiente: Runnable? = null
        private var hora = 0L
        private var plazo = 0L

        override fun mostrar(franja: FranjaIzquierda?) { zona = franja; cambios++ }
        override fun ahora() = hora
        override fun programar(tarea: Runnable, cuando: Long) {
            check(pendiente == null)
            pendiente = tarea
            plazo = cuando
        }
        override fun cancelar(tarea: Runnable) { if (pendiente === tarea) pendiente = null }
        fun avanzar(hasta: Long) {
            hora = hasta
            if (plazo <= hora) {
                val tarea = pendiente
                pendiente = null
                tarea?.run()
            }
        }
    }

    private val ventana = Ventana()
    private val atras = AtrasDelLapiz()
    private val borde = BordeLapiz(ventana, atras)

    @Test fun laPuntaReservaAntesDelContactoYNoHayUnHuecoEntreFlotarYEscribir() {
        borde.ajustar(48)
        borde.flotar(86f, 900f, 100L)
        assertEquals(FranjaIzquierda(48, 704, 1096), ventana.zona)
        borde.salir(110L)
        ventana.avanzar(130L)
        assertNotNull(ventana.zona)
        borde.bajar(true, 2f, 906f)
        assertNull(ventana.pendiente)
        ventana.avanzar(6000L)
        assertEquals(1, ventana.cambios)
        borde.levantar(false, 6010L)
        assertFalse(atras.consumir(6020L))
        ventana.avanzar(6200L)
        assertNull(ventana.zona)
    }

    @Test fun alFlotarSeReutilizaLaZonaHastaQueLaPuntaCambiaDeAltura() {
        for (i in 0..800) borde.flotar(10f, 1200f + i % 30, i.toLong())
        assertEquals(1, ventana.cambios)
        borde.flotar(10f, 1800f, 900L)
        assertEquals(2, ventana.cambios)
        val zona = ventana.zona!!
        assertTrue(1800 in zona.arriba until zona.abajo)
        ventana.avanzar(1500L)
        assertNotNull(ventana.zona)
        ventana.avanzar(2400L) // incluso si el dispositivo nunca avisó de la salida
        assertNull(ventana.zona)
        assertNull(ventana.pendiente)
    }

    @Test fun laFranjaCabeEnLasEsquinasYEnUnaVentanaBaja() {
        borde.ajustar(72)
        borde.flotar(0f, 1f, 0L)
        assertEquals(FranjaIzquierda(72, 0, 392), ventana.zona)
        borde.flotar(0f, 2399f, 10L)
        assertEquals(FranjaIzquierda(72, 2008, 2400), ventana.zona)
        ventana.alto = 130
        borde.flotar(0f, 75f, 20L)
        assertEquals(FranjaIzquierda(72, 0, 130), ventana.zona)
        borde.ajustar(36)
        assertNull(ventana.zona)
        borde.flotar(0f, 1f, 30L)
        assertEquals(36, ventana.zona!!.ancho)
    }

    @Test fun alejarLaPuntaHaciaElCentroOLevantarlaLiberaElBorde() {
        borde.flotar(0f, 300f, 100L)
        borde.flotar(700f, 300f, 110L)
        assertNull(ventana.zona)
        assertNull(ventana.pendiente)
        borde.flotar(2f, 300f, 120L)
        borde.salir(130L)
        ventana.avanzar(331L)
        assertNull(ventana.zona)
        assertFalse(atras.consumir(335L))
    }

    @Test fun siLaPuntaEntraSinFlotarYAndroidCancelaSeDescartaSoloEseAtras() {
        borde.bajar(true, 0f, 1100f)
        borde.levantar(true, 130L)
        assertTrue(atras.consumir(280L))
        assertFalse(atras.consumir(281L))
        ventana.avanzar(600L)
        assertNull(ventana.zona)
    }

    @Test fun siAtrasLlegaAntesDeCancelarTampocoSeConsumeDosVeces() {
        borde.bajar(true, 3f, 400f)
        assertTrue(atras.consumir(100L))
        borde.levantar(true, 110L)
        assertFalse(atras.consumir(120L))
    }

    @Test fun elDedoPuedeVolverAunqueAcabeDeCancelarseElLapiz() {
        borde.bajar(true, 1f, 800f)
        borde.levantar(true, 20L)
        borde.bajar(false, 1f, 800f)
        assertNull(ventana.zona)
        assertNull(ventana.pendiente)
        borde.levantar(true, 60L)
        assertFalse(atras.consumir(120L))
    }

    @Test fun niUnDedoNiLaPuntaEnElCentroODerechaBloqueanAtras() {
        borde.ajustar(24)
        for (x in listOf(24f, 400f, 1599f)) {
            borde.bajar(true, x, 600f)
            assertNull(ventana.zona)
            borde.levantar(true, 100L)
            assertFalse(atras.consumir(200L))
        }
        borde.flotar(6f, 300f, 220L)
        borde.bajar(false, 0f, 300f)
        assertNull(ventana.zona)
        assertFalse(atras.consumir(240L))
    }

    @Test fun unaCancelacionNoQuedaPendienteAlCambiarDeVentanaONavegarMasTarde() {
        borde.bajar(true, 5f, 1100f)
        borde.levantar(true, 100L)
        assertFalse(atras.consumir(1100L))
        borde.bajar(true, 5f, 1100f)
        borde.levantar(true, 1120L)
        borde.reiniciar()
        assertNull(ventana.pendiente)
        assertNull(ventana.zona)
        assertFalse(atras.consumir(1140L))
    }

    @Test fun elLapizNoCierraElCuadernoNiDescartaUnEnlaceNiSaleDePantallaCompleta() {
        val pagina = Pagina()
        pagina.pantallaCompleta = true
        pagina.propuestaEnlace = PropuestaEnlace("hoja", Recuadro(40f, 80f, 12f, 12f), AjusteEnlace())
        var salidas = 0
        val borde = BordeLapiz(ventana, pagina.atrasDelLapiz)
        borde.bajar(true, 2f, 500f)
        borde.levantar(true, 100L)
        pagina.atrasEnHoja(120L) { salidas++ }
        assertNotNull(pagina.propuestaEnlace)
        pagina.atrasEnHoja(220L) { salidas++ }
        assertNull(pagina.propuestaEnlace)
        assertTrue(pagina.pantallaCompleta)
        pagina.atrasEnHoja(320L) { salidas++ }
        assertFalse(pagina.pantallaCompleta)
        assertEquals(0, salidas)
        borde.bajar(true, 0f, 300f)
        borde.levantar(true, 400L)
        pagina.atrasEnHoja(440L) { salidas++ }
        assertEquals(0, salidas)
        pagina.atrasEnHoja(540L) { salidas++ }
        assertEquals(1, salidas)
    }

    @Test fun alCambiarDeCuadernoSeOlvidaLaCancelacionAnterior() {
        val pagina = Pagina()
        pagina.atrasDelLapiz.empezar(true, 1f, 32)
        pagina.atrasDelLapiz.terminar(true, 100L)
        pagina.mostrar(null)
        assertFalse(pagina.atrasDelLapiz.consumir(120L))
    }
}
