package io.github.jgarro123.lasnotas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.lang.management.ManagementFactory

class MedidorLapizTest {
    private var reloj = 0.0

    private fun MedidorLapiz.escribir(puntos: Int, cadaMs: Double, retrasoMs: Float) {
        empezarTrazo(reloj)
        repeat(puntos) {
            reloj += cadaMs
            punto(reloj)
            retraso(retrasoMs)
        }
    }

    @Test fun sinDatosNoInventaNumeros() = assertNull(MedidorLapiz().leer().puntosPorSegundo)

    @Test fun calculaElRitmoYElRetraso() {
        val lectura = MedidorLapiz().apply { escribir(480, 1000.0 / 240, 12f) }.leer()
        assertEquals(240, lectura.puntosPorSegundo)
        assertEquals(12, lectura.retrasoMs)
        assertEquals(2, lectura.segundosEscribiendo)
    }

    @Test fun laPausaEntreTrazosYElLapizQuietoNoBajanElRitmo() {
        val medidor = MedidorLapiz()
        medidor.escribir(100, 5.0, 10f)
        reloj += 60_000
        medidor.escribir(100, 5.0, 10f)
        reloj += 800
        medidor.punto(reloj)
        assertEquals(200, medidor.leer().puntosPorSegundo)
    }

    @Test fun avisaSiLleganMenosPuntosQueAlInicio() {
        val medidor = MedidorLapiz()
        medidor.escribir(2000, 5.0, 10f)
        assertFalse(medidor.leer().empeoro)
        medidor.escribir(500, 10.0, 10f)
        assertTrue(medidor.leer().empeoro)
        assertEquals(200, medidor.leer().puntosAlInicio)
    }

    @Test fun avisaSiAumentaElRetraso() {
        val medidor = MedidorLapiz()
        medidor.escribir(1000, 5.0, 10f)
        medidor.escribir(500, 5.0, 25f)
        assertTrue(medidor.leer().empeoro)
    }

    @Test fun resumeTodoLoEscritoYNoSoloLoUltimo() {
        val medidor = MedidorLapiz(muestrasInicio = 10, muestrasRecientes = 10)
        assertNull(medidor.leer().retraso)
        medidor.escribir(900, 5.0, 8f)
        medidor.escribir(100, 5.0, 40f)
        val todo = medidor.leer().retraso!!
        assertEquals(8f, todo.mitad, 0.25f)
        assertEquals(40f, todo.peor, 0.25f)
        assertEquals(2, medidor.leer().trazos)
        medidor.arranque(20f)
        medidor.cierre(3f)
        assertEquals(20f, medidor.leer().arranque!!.mitad, 0.25f)
        assertEquals(3f, medidor.leer().cierre!!.mitad, 0.25f)
    }

    @Test fun losValoresImposiblesNoLoRompen() {
        val medidor = MedidorLapiz()
        listOf(-5f, 0f, 90_000f, Float.NaN).forEach(medidor::retraso)
        assertTrue(medidor.leer().retraso!!.peor <= 250f)
    }

    @Test fun reiniciarOlvidaTodo() {
        val medidor = MedidorLapiz()
        medidor.escribir(1500, 5.0, 10f)
        medidor.reiniciar()
        assertEquals(MedidorLapiz().leer(), medidor.leer())
        medidor.escribir(10, 5.0, 30f)
        assertEquals(30, medidor.leer().retrasoMs)
    }

    /** Medir no puede frenar el lápiz: anotar un punto no crea objetos, por mucho que se lleve escrito. */
    @Test fun anotarNoGastaMemoria() {
        val hilo = ManagementFactory.getThreadMXBean() as? com.sun.management.ThreadMXBean
        assumeTrue(hilo?.isThreadAllocatedMemorySupported == true)
        val medidor = MedidorLapiz()
        fun gasto(): Long {
            val antes = hilo!!.getThreadAllocatedBytes(Thread.currentThread().id)
            escribirSinRepartir(medidor)
            return hilo.getThreadAllocatedBytes(Thread.currentThread().id) - antes
        }
        gasto() // la primera vez se cargan las clases
        val bytes = (1..5).minOf { gasto() }
        assertTrue("$bytes bytes en 10.000 puntos", bytes < 10_000)
    }

    private fun escribirSinRepartir(medidor: MedidorLapiz) {
        for (i in 1..10_000) {
            medidor.punto(i * 5.0)
            medidor.retraso(8f)
        }
    }
}
