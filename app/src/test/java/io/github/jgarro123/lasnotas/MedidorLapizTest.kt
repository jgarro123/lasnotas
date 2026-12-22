package io.github.jgarro123.lasnotas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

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
}
