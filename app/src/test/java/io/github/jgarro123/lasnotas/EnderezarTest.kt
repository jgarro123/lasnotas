package io.github.jgarro123.lasnotas

import io.github.jgarro123.lasnotas.almacen.Puntos
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

class EnderezarTest {
    /** Un pulso humano: se desvía poco a poco, no punto a punto. */
    private class Pulso(semilla: Int, private val fuerza: Float) {
        private val azar = Random(semilla)
        private val fases = List(4) { azar.nextFloat() * 6.28f }
        fun en(p: Punto, i: Int) = Punto(
            p.x + fuerza * (sin(i * 0.11f + fases[0]) + 0.5f * sin(i * 0.37f + fases[1])),
            p.y + fuerza * (sin(i * 0.13f + fases[2]) + 0.5f * sin(i * 0.31f + fases[3])),
        )
    }

    private fun recorrido(vararg v: Punto) = v.toList().zipWithNext().flatMap { (a, b) ->
        val n = (hypot(b.x - a.x, b.y - a.y) / 4).toInt()
        List(n) { Punto(a.x + (b.x - a.x) * it / n, a.y + (b.y - a.y) * it / n) }
    } + v.last()

    private fun elipse(rx: Float, ry: Float, giro: Float = 0f, vuelta: Double = 2 * PI) = List(120) {
        val t = (vuelta * it / 119).toFloat()
        Punto(500f + rx * cos(t) * cos(giro) - ry * sin(t) * sin(giro), 500f + rx * cos(t) * sin(giro) + ry * sin(t) * cos(giro))
    }

    private fun reconocer(puntos: List<Punto>, semilla: Int = 0, fuerza: Float = 0f): Figura? {
        val p = Pulso(semilla, fuerza).let { pulso -> puntos.mapIndexed { i, punto -> pulso.en(punto, i) } }
        return reconocer(FloatArray(p.size) { p[it].x }, FloatArray(p.size) { p[it].y })
    }

    private fun girados(puntos: List<Punto>, giro: Float) = puntos.map {
        Punto(500 + (it.x - 500) * cos(giro) - (it.y - 500) * sin(giro), 500 + (it.x - 500) * sin(giro) + (it.y - 500) * cos(giro))
    }

    private val rectangulo = recorrido(Punto(350f, 420f), Punto(650f, 420f), Punto(650f, 580f), Punto(350f, 580f), Punto(350f, 420f))
    private val triangulo = recorrido(Punto(500f, 380f), Punto(640f, 600f), Punto(360f, 600f), Punto(500f, 380f))

    @Test fun conPulsoHumanoReconoceCadaFigura() {
        for (semilla in 0 until 40) {
            for (giro in listOf(0f, 0.4f, 1f)) {
                val caso = "semilla $semilla, giro $giro"
                assertTrue(caso, reconocer(girados(recorrido(Punto(300f, 500f), Punto(700f, 500f)), giro), semilla, 5f) is Figura.Linea)
                assertEquals(caso, 4, (reconocer(girados(rectangulo, giro), semilla, 4f) as? Figura.Poligono)?.vertices?.size)
                assertEquals(caso, 3, (reconocer(girados(triangulo, giro), semilla, 4f) as? Figura.Poligono)?.vertices?.size)
                assertTrue(caso, reconocer(elipse(150f, 80f, giro), semilla, 4f) is Figura.Elipse)
                assertTrue(caso, (reconocer(elipse(100f, 95f, giro), semilla, 4f) as? Figura.Elipse)?.let { it.radioX == it.radioY } == true)
            }
        }
    }

    @Test fun lasMedidasSonLasDibujadas() {
        val r = (reconocer(rectangulo) as Figura.Poligono).vertices
        assertEquals(350f, r.minOf { it.x }, 6f)
        assertEquals(650f, r.maxOf { it.x }, 6f)
        assertEquals(420f, r.minOf { it.y }, 6f)
        assertEquals(580f, r.maxOf { it.y }, 6f)
        val e = reconocer(elipse(150f, 80f, 0.6f)) as Figura.Elipse
        assertEquals(150f, e.radioX, 2f)
        assertEquals(80f, e.radioY, 2f)
        assertEquals(0.6f, e.giro, 0.02f)
        assertEquals(500f, e.centro.x, 1f)
    }

    @Test fun loCasiRectoQuedaRecto() {
        val l = reconocer(recorrido(Punto(100f, 100f), Punto(500f, 115f))) as Figura.Linea
        assertEquals(Punto(500f, 100f), l.b)
        val v = reconocer(recorrido(Punto(100f, 100f), Punto(95f, 400f))) as Figura.Linea
        assertEquals(Punto(100f, 400f), v.b)
        assertEquals(Punto(400f, 300f), (reconocer(recorrido(Punto(100f, 100f), Punto(400f, 300f))) as Figura.Linea).b)
        val r = (reconocer(girados(rectangulo, 0.05f)) as Figura.Poligono).vertices
        assertEquals(r[0].y, r[1].y, 0.01f)
    }

    @Test fun tambienSiNoSeCierraDelTodoOSePasa() {
        assertTrue(reconocer(elipse(100f, 100f, vuelta = 1.9 * PI)) is Figura.Elipse)
        assertTrue(reconocer(elipse(100f, 100f, vuelta = 2.15 * PI)) is Figura.Elipse)
    }

    @Test fun loQueNoEsUnaFiguraSeQuedaComoEsta() {
        assertNull("letra", reconocer(elipse(12f, 12f)))
        assertNull("arco", reconocer(elipse(100f, 100f, vuelta = 1.3 * PI)))
        assertNull("dos vueltas", reconocer(elipse(100f, 100f, vuelta = 4 * PI)))
        assertNull("esquina", reconocer(recorrido(Punto(100f, 100f), Punto(300f, 100f), Punto(300f, 300f))))
        val garabato = List(200) { Punto(100f + it * 1.5f, 300f + 40 * sin(it * 0.4f)) }
        assertNull("garabato", reconocer(garabato))
        val estrella = recorrido(*Array(11) {
            val r = if (it % 2 == 0) 150f else 60f
            Punto(500 + r * sin(it * PI.toFloat() / 5), 500 - r * cos(it * PI.toFloat() / 5))
        })
        assertNull("estrella", reconocer(estrella))
        assertNull(reconocer(emptyList()))
        assertNull(reconocer(List(50) { Punto(5f, 5f) }))
    }

    private fun conPausa(ms: Int, temblor: Float = 0f): Puntos {
        val x = FloatArray(60) { if (it < 50) it * 4f else 196f + temblor * (it % 2) }
        return Puntos(x, FloatArray(60), IntArray(60) { if (it < 50) it * 5 else 245 + (it - 49) * ms / 10 })
    }

    @Test fun soloCuentaSiSeSostuvoAlFinal() {
        assertNull(conPausa(200).hastaSostener(3f))
        assertEquals(50, conPausa(600).hastaSostener(3f))
        assertEquals("un lápiz quieto tiembla", 50, conPausa(600, temblor = 2f).hastaSostener(3f))
        // Un punto largo no es una figura.
        assertNull(Puntos(FloatArray(3), FloatArray(3), intArrayOf(0, 400, 900)).hastaSostener(3f))
        // Detenerse a mitad y seguir, tampoco.
        val x = floatArrayOf(0f, 50f, 50f, 100f, 150f)
        assertNull(Puntos(x, FloatArray(5), intArrayOf(0, 50, 900, 950, 1000)).hastaSostener(3f))
        // Android no avisa mientras no se mueve: solo llega el final.
        assertEquals(3, Puntos(floatArrayOf(0f, 50f, 100f, 100f), FloatArray(4), intArrayOf(0, 10, 20, 700)).hastaSostener(3f))
    }

    @Test fun loDibujadoSirveParaLaBibliotecaDeTinta() {
        val original = Puntos(
            floatArrayOf(0f, 1f, 2f), FloatArray(3), intArrayOf(0, 5, 9), floatArrayOf(.2f, .4f, .6f), floatArrayOf(.1f, .5f, .9f), null,
        )
        val figuras = listOf(
            Figura.Linea(Punto(0f, 0f), Punto(300f, 0f)),
            Figura.Elipse(Punto(100f, 100f), 80f, 40f, 1f),
            Figura.Poligono(listOf(Punto(0f, 0f), Punto(100f, 0f), Punto(50f, 90f))),
        )
        for (figura in figuras) {
            val p = figura.dibujada(original)
            assertEquals("ningún punto se descarta", p.cantidad, p.saneados().cantidad)
            assertTrue(p.presion!!.all { abs(it - .4f) < 0.001f })
            assertTrue(p.inclinacion!!.all { it == .5f })
            assertNull(p.orientacion)
            if (figura !is Figura.Linea) {
                assertEquals(p.x.first(), p.x.last(), 0.001f)
                assertEquals(p.y.first(), p.y.last(), 0.001f)
            }
        }
    }
}
