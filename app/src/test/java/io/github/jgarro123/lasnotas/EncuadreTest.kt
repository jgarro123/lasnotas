package io.github.jgarro123.lasnotas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EncuadreTest {
    private fun Encuadre.caja() = recorte.run { listOf(izquierda, arriba, ancho, alto) }

    @Test fun empiezaCentradoYLoMasGrandePosible() {
        assertEquals(listOf(0, 0, 400, 300), Encuadre(400, 300, 4 / 3f).caja())
        assertEquals(listOf(100, 0, 400, 300), Encuadre(600, 300, 4 / 3f).caja()) // apaisada
        assertEquals(listOf(0, 250, 400, 300), Encuadre(400, 800, 4 / 3f).caja()) // vertical
    }

    @Test fun laFotoSigueAlDedoYNoSeSaleDelMarco() {
        val foto = Encuadre(600, 300, 4 / 3f)
        assertEquals(listOf(60, 0, 400, 300), foto.mover(0.1f, 0f).caja()) // arrastrarla a la derecha descubre su izquierda
        assertEquals(listOf(0, 0, 400, 300), foto.mover(9f, 9f).caja())
        assertEquals(listOf(200, 0, 400, 300), foto.mover(-9f, -9f).caja())
    }

    @Test fun acercarTieneLimitesYAlAlejarVuelveADentro() {
        val foto = Encuadre(600, 300, 4 / 3f)
        assertEquals(listOf(200, 75, 200, 150), foto.acercar(2f).caja())
        assertEquals(foto.acercar(3f).caja(), foto.acercar(50f).caja())
        assertEquals(foto.caja(), foto.acercar(0.1f).caja())
        assertEquals(listOf(200, 0, 400, 300), foto.acercar(2f).mover(-9f, -9f).acercar(1f).caja())
    }

    @Test fun nuncaSeSaleNiSeDeforma() {
        for ((ancho, alto) in listOf(1 to 1, 2 to 2400, 2400 to 2, 2399 to 1601, 7 to 5)) for (forma in listOf(FORMA_CARPETA, FORMA_CUADERNO)) {
            var e = Encuadre(ancho, alto, forma)
            for (paso in listOf(0.3f to 1.7f, -0.8f to 2.9f, 0.5f to 1.2f, -5f to 1f)) {
                e = e.mover(paso.first, -paso.first).acercar(paso.second)
                val r = e.recorte
                assertTrue("$ancho × $alto", r.izquierda >= 0 && r.arriba >= 0 && r.ancho >= 1 && r.alto >= 1)
                assertTrue("$ancho × $alto", r.izquierda + r.ancho <= ancho && r.arriba + r.alto <= alto)
                if (r.ancho > 200) assertEquals(forma, r.ancho / r.alto.toFloat(), 0.02f)
            }
        }
    }
}
