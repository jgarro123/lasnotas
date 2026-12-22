package io.github.jgarro123.lasnotas

import io.github.jgarro123.lasnotas.almacen.Puntos
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

class TintaTest {
    @Test fun quitaPuntosRepetidosYTiemposQueRetroceden() {
        val p = Puntos(
            floatArrayOf(1f, 1f, 2f, 3f, 4f), floatArrayOf(1f, 1f, 1f, 1f, 1f), intArrayOf(0, 0, 0, 5, 3),
            floatArrayOf(.1f, .2f, .3f, .4f, .5f),
        ).saneados()
        assertArrayEquals(floatArrayOf(1f, 2f, 3f), p.x, 0f)
        assertArrayEquals(intArrayOf(0, 0, 5), p.tiempo)
        assertArrayEquals(floatArrayOf(.1f, .3f, .4f), p.presion, 0f)
    }

    @Test fun elRedondeoNoSacaLosAngulosDeRango() {
        val p = Puntos(
            floatArrayOf(1f), floatArrayOf(1f), intArrayOf(0),
            floatArrayOf(1.0001f), floatArrayOf(1.5708f), floatArrayOf(6.2832f),
        ).saneados()
        assertEquals(1f, p.presion!![0])
        assertTrue(p.inclinacion!![0] <= (PI / 2).toFloat())
        assertTrue(p.orientacion!![0] < (2 * PI).toFloat())
    }

    @Test fun unTrazoNormalQuedaIgual() {
        val p = Puntos(floatArrayOf(1f, 2f), floatArrayOf(3f, 4f), intArrayOf(0, 4)).saneados()
        assertEquals(2, p.cantidad)
        assertEquals(null, p.presion)
    }
}
