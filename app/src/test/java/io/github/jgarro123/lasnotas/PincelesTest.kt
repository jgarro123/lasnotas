package io.github.jgarro123.lasnotas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PincelesTest {
    private val roja = AjustePincel(TipoPincel.PLUMA, 0xFFD32F2F.toInt(), 5.5f)
    private val verde = AjustePincel(TipoPincel.RESALTADOR, 0xFF7CB342.toInt(), 30f)

    @Test fun cadaTipoRecuerdaSuColorYGrosor() {
        val estuche = Estuche().usar(roja).usar(verde)
        assertEquals(verde, estuche.actual)
        assertEquals(roja, estuche.elegir(TipoPincel.PLUMA).actual)
        assertEquals(AjustePincel(TipoPincel.MARCADOR), estuche.elegir(TipoPincel.MARCADOR).actual)
    }

    @Test fun marcarDosVecesQuitaElFavorito() {
        val con = Estuche().usar(roja).alternarFavorito()
        assertTrue(con.actualEsFavorito)
        assertFalse(con.alternarFavorito().actualEsFavorito)
    }

    @Test fun seGuardaYSeRecuperaIgual() {
        val estuche = Estuche().usar(roja).alternarFavorito().usar(verde).alternarFavorito()
        assertEquals(estuche, Estuche.deTexto(estuche.aTexto()))
    }

    @Test fun losDatosDanadosNoImpidenAbrir() {
        assertEquals(Estuche(), Estuche.deTexto(null))
        assertEquals(Estuche(), Estuche.deTexto("{roto"))
    }

    @Test fun omiteSoloElPincelDesconocido() {
        val texto = Estuche().usar(roja).alternarFavorito().aTexto()
            .replace("\"favoritos\":[", "\"favoritos\":[{\"tipo\":\"ACUARELA\",\"color\":\"#FF000000\",\"grosor\":3},")
        assertEquals(listOf(roja), Estuche.deTexto(texto).favoritos)
    }

    @Test fun corrigeUnGrosorFueraDeRango() {
        val texto = Estuche().usar(roja.copy(grosor = 900f)).aTexto()
        assertEquals(15f, Estuche.deTexto(texto).actual.grosor)
    }
}
