package io.github.jgarro123.lasnotas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SitioFavoritosTest {
    private val libre = Zona(10, 20, 1010, 720)
    private val panel = Zona(200, 0, 800, 150)
    private val salir = Zona(950, 0, 1020, 80)

    @Test fun nuncaSeSaleNiTapaNada() {
        val pantallas = listOf(libre, Zona(0, 0, 2500, 1500), Zona(8, 8, 380, 2000), Zona(8, 8, 900, 420))
        for (pantalla in pantallas) for (obstaculos in listOf(emptyList(), listOf(panel), listOf(panel, salir))) {
            val sitio = SitioFavoritos(pantalla, obstaculos)
            for ((w, h) in listOf(56 to 56, 56 to 5000, 5000 to 56)) for (x in 0..10) for (y in 0..10) {
                val ancho = minOf(w, sitio.anchoMaximo)
                val alto = minOf(h, sitio.altoMaximo)
                val (izquierda, arriba) = sitio.esquina(ancho, alto, x / 10f, y / 10f)
                val barra = Zona(izquierda, arriba, izquierda + ancho, arriba + alto)
                assertTrue("$barra en $pantalla", barra.izquierda >= pantalla.izquierda && barra.derecha <= pantalla.derecha)
                assertTrue("$barra en $pantalla", barra.arriba >= pantalla.arriba && barra.abajo <= pantalla.abajo)
                for (o in obstaculos) assertTrue("$barra tapa $o", barra.arriba >= o.abajo || barra.derecha <= o.izquierda || barra.izquierda >= o.derecha)
            }
        }
    }

    @Test fun soloSeApartaDeLoQueTaparia() {
        val sitio = SitioFavoritos(libre, listOf(panel))
        assertEquals(10 to 20, sitio.esquina(56, 300, 0f, 0f))
        assertEquals(482 to 150, sitio.esquina(56, 300, 0.5f, 0f))
        assertEquals("ya estaba más abajo", 482 to 420, sitio.esquina(56, 300, 0.5f, 1f))
    }

    @Test fun pegadaAUnBordeSiguePegadaAlGirar() {
        val puesta = SitioFavoritos(libre, emptyList()).partes(56, 300, 954, 420, AjustesFavoritos())
        assertEquals(1f to 1f, puesta.x to puesta.y)
        val girada = Zona(10, 20, 710, 1020)
        assertEquals(654 to 720, SitioFavoritos(girada, emptyList()).esquina(56, 300, puesta.x, puesta.y))
    }

    @Test fun loQueSeGuardaVuelveAlMismoSitio() {
        val sitio = SitioFavoritos(libre, emptyList())
        for ((x, y) in listOf(10 to 20, 333 to 77, 954 to 420)) {
            val f = sitio.partes(56, 300, x, y, AjustesFavoritos())
            assertEquals(x to y, sitio.esquina(56, 300, f.x, f.y))
        }
    }

    @Test fun sinEspacioNoFallaNiPierdeElSitio() {
        val antes = AjustesFavoritos(x = 0.2f, y = 0.8f)
        val sitio = SitioFavoritos(Zona(8, 8, 50, 40), listOf(Zona(0, 0, 60, 100)))
        assertEquals(0, sitio.altoMaximo)
        sitio.esquina(56, 56, 1f, 1f)
        assertEquals(antes, sitio.partes(56, 56, 8, 8, antes))
    }

    @Test fun alSoltarlaEnUnBordeQuedaDePie() {
        val sitio = SitioFavoritos(Zona(0, 0, 1000, 800), emptyList())
        val acostada = AjustesFavoritos(horizontal = true, x = 0.5f)
        val izquierda = sitio.soltada(300, 60, 0, 370, dedo = 20, orilla = 72, antes = acostada)
        assertEquals(false to 0f, izquierda.horizontal to izquierda.x)
        val derecha = sitio.soltada(300, 60, 700, 370, dedo = 990, orilla = 72, antes = acostada)
        assertEquals(false to 1f, derecha.horizontal to derecha.x)
    }

    @Test fun alSoltarlaEnMedioQuedaAcostadaDondeEstabaElAsa() {
        val sitio = SitioFavoritos(Zona(0, 0, 1000, 800), emptyList())
        val nueva = sitio.soltada(60, 300, 350, 200, dedo = 380, orilla = 72, antes = AjustesFavoritos(horizontal = false))
        assertEquals(true, nueva.horizontal)
        assertEquals(350 to 200, sitio.esquina(300, 60, nueva.x, nueva.y))
    }

    @Test fun moverlaSinCambiarDePosturaSoloCambiaElSitio() {
        val sitio = SitioFavoritos(Zona(0, 0, 1000, 800), emptyList())
        val antes = AjustesFavoritos(horizontal = false, x = 1f, y = 0f)
        assertEquals(antes.copy(y = 1f), sitio.soltada(60, 300, 940, 500, dedo = 970, orilla = 72, antes = antes))
    }
}
