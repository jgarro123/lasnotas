package io.github.jgarro123.lasnotas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

class RecuadroTest {
    private val cuarto = (PI / 2).toFloat()
    private val r = Recuadro.entre(100f, 200f, 300f, 300f)

    private fun igual(x: Float, y: Float, p: Punto) {
        assertEquals(x, p.x, 0.01f)
        assertEquals(y, p.y, 0.01f)
    }

    private fun Recuadro.tocar(x: Float, y: Float) = controlEn(x, y, radio = 20f, separacion = 40f)

    @Test fun moverLlevaElCentroSinCambiarElTamano() {
        assertEquals(Recuadro(210f, 230f, 200f, 100f), r.arrastrado(Control.DENTRO, 150f, 250f, 160f, 230f, 10f))
    }

    @Test fun escalarNoDeformaNiMueveLaEsquinaOpuesta() {
        val n = r.arrastrado(Control.ABAJO_DERECHA, 305f, 298f, 505f, 398f, 10f) // se tocó un poco al lado
        assertEquals(400f, n.ancho, 0.01f)
        assertEquals(200f, n.alto, 0.01f)
        igual(100f, 200f, n.posicion(Control.ARRIBA_IZQUIERDA))
    }

    @Test fun escalarGiradoTampocoMueveLaEsquinaOpuesta() {
        val girado = r.copy(giro = 0.7f)
        for (control in Control.ESQUINAS) {
            val p = girado.posicion(control)
            val n = girado.arrastrado(control, p.x, p.y, 2 * p.x - r.centroX, 2 * p.y - r.centroY, 10f)
            val opuesta = Control.ESQUINAS[(Control.ESQUINAS.indexOf(control) + 2) % 4]
            girado.posicion(opuesta).let { igual(it.x, it.y, n.posicion(opuesta)) }
            assertEquals(1.5f, n.ancho / r.ancho, 0.001f)
            assertEquals(0.7f, n.giro, 0f)
        }
    }

    @Test fun nuncaSeVuelveDelRevesNiMasPequenoQueElMinimo() {
        val n = r.arrastrado(Control.ABAJO_DERECHA, 300f, 300f, -900f, -900f, 10f)
        assertEquals(10f, n.ancho, 0.01f)
        assertEquals(5f, n.alto, 0.01f)
        // Lo que ya era menor no crece de golpe.
        val punto = Recuadro(0f, 0f, 4f, 4f)
        assertEquals(4f, punto.arrastrado(Control.ABAJO_DERECHA, 2f, 2f, -50f, -50f, 10f).ancho, 0.01f)
    }

    @Test fun losLadosCambianSoloUnaMedida() {
        val n = r.arrastrado(Control.IZQUIERDA, 100f, 250f, 50f, 280f, 10f)
        assertEquals(Recuadro.entre(50f, 200f, 300f, 300f), n)
        assertEquals(10f, r.arrastrado(Control.ABAJO, 200f, 300f, 200f, 0f, 10f).alto, 0.01f)
    }

    @Test fun girarSigueAlLapizYSePegaALosAngulosRectos() {
        assertEquals(cuarto / 2, r.arrastrado(Control.GIRO, 200f, 150f, 300f, 150f, 10f).giro, 0.001f)
        assertEquals(cuarto, r.arrastrado(Control.GIRO, 200f, 150f, 300f, 252f, 10f).giro, 0f)
        assertEquals(0f, r.arrastrado(Control.GIRO, 200f, 150f, 202f, 150f, 10f).giro, 0f)
        // Nunca pasa de media vuelta: 170° más 90° son -100°.
        val casi = r.copy(giro = (170 * PI / 180).toFloat())
        assertEquals((-100 * PI / 180).toFloat(), casi.arrastrado(Control.GIRO, 200f, 150f, 300f, 250f, 10f).giro, 0.001f)
    }

    @Test fun reconoceQueSeToco() {
        assertEquals(Control.DENTRO, r.tocar(200f, 250f))
        assertEquals(Control.ARRIBA_IZQUIERDA, r.tocar(90f, 190f))
        assertEquals(Control.ABAJO_DERECHA, r.tocar(295f, 295f))
        assertEquals(Control.GIRO, r.tocar(200f, 155f))
        assertNull(r.tocar(400f, 250f))
        assertNull("los lados solo si se piden", r.tocar(310f, 250f))
        assertEquals(Control.DERECHA, r.controlEn(310f, 250f, 20f, 40f, controles = Control.ESQUINAS + Control.LADOS))
        assertEquals(Control.ARRIBA_DERECHA, r.copy(giro = cuarto).tocar(250f, 350f))
    }

    @Test fun algoPequenoSiempreSePuedeMover() {
        val punto = Recuadro(50f, 50f, 2f, 2f).holgado(8f, minimo = 40f)
        assertEquals(40f, punto.ancho, 0f)
        assertEquals(Control.DENTRO, punto.tocar(50f, 50f))
        assertEquals(Control.ABAJO_DERECHA, punto.tocar(72f, 72f))
    }

    @Test fun elControlDeGirarBuscaSitioDentroDeLaHoja() {
        val hoja = Limites(0f, 0f, 1000f, 1414f)
        assertEquals(Control.ARRIBA, r.ladoParaGiro(40f, hoja))
        assertEquals(Control.ABAJO, Recuadro.entre(100f, 10f, 300f, 90f).ladoParaGiro(40f, hoja))
        assertEquals(Control.DERECHA, Recuadro.entre(10f, 10f, 300f, 1400f).ladoParaGiro(40f, hoja))
        val abajo = Recuadro.entre(100f, 10f, 300f, 90f)
        assertEquals(Control.GIRO, abajo.controlEn(200f, 130f, 20f, 40f, Control.ABAJO))
    }

    @Test fun laTransformacionLlevaCadaEsquinaASuLugar() {
        val de = r.copy(giro = 0.4f)
        for (a in listOf(Recuadro(500f, 600f, 400f, 200f, -1.2f), Recuadro(1f, 2f, 50f, 300f, 2f))) {
            val t = Transformacion(de, a)
            de.esquinas().zip(a.esquinas()).forEach { (antes, despues) ->
                igual(despues.x, despues.y, Punto(t.x(antes.x, antes.y), t.y(antes.x, antes.y)))
            }
            igual(a.centroX, a.centroY, t.de(de).let { Punto(it.centroX, it.centroY) })
            assertEquals(a.giro, t.de(de).giro, 0.001f)
        }
    }

    @Test fun unRecuadroSinAltoTambienSeTransforma() {
        val linea = Recuadro(0f, 0f, 100f, 0f)
        val t = Transformacion(linea, linea.arrastrado(Control.ABAJO_DERECHA, 50f, 0f, 150f, 0f, 1f))
        assertEquals(2f, t.escala, 0.001f)
        igual(150f, 0f, Punto(t.x(50f, 0f), t.y(50f, 0f)))
        assertTrue(Transformacion(Recuadro(0f, 0f, 0f, 0f), linea).valores().all { it.isFinite() })
    }

    @Test fun losLimitesDeUnoGirado() {
        val l = r.copy(giro = cuarto).limites()
        assertEquals(150f, l.izquierda, 0.01f)
        assertEquals(150f, l.arriba, 0.01f)
        assertEquals(100f, l.ancho, 0.01f)
        assertEquals(200f, l.alto, 0.01f)
    }
}
