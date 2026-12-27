package io.github.jgarro123.lasnotas

import io.github.jgarro123.lasnotas.almacen.Margen
import io.github.jgarro123.lasnotas.almacen.Papel
import io.github.jgarro123.lasnotas.almacen.TipoPapel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Que el trazo caiga justo donde se apoya el lápiz, con hojas ampliadas y de distinto tamaño. */
class ColocacionTest {
    private val hojas = listOf(
        FichaTira("normal", 1000f, 1414f),
        FichaTira("ampliada", 1000f, 1414f, margen = Margen(izquierda = 500f, arriba = 707f, derecha = 1000f)),
        FichaTira("apaisada", 1415f, 1000f, margen = Margen(izquierda = 300f, abajo = 1000f)),
        FichaTira("otra", 1000f, 1414f),
    )

    private fun en(activa: String, tira: Tira = Tira("c", hojas)) = Colocacion().apply {
        ancho = 1600
        alto = 2400
        margenArriba = 40f
        poner(tira, activa)
        encuadrar(conservarAumento = false)
    }

    /** El píxel donde se ve el punto (x, y) de la hoja [i], contado desde donde ella empieza. */
    private fun Colocacion.pixel(i: Int, x: Float, y: Float) =
        origenX.toDouble() + x * escalaDe(i) to origenDe(i) + y * escalaDe(i)

    private fun cerca(esperado: Pair<Double, Double>, real: Pair<Double, Double>, texto: String = "") {
        assertTrue("$texto: $esperado y $real", abs(esperado.first - real.first) < 0.05 && abs(esperado.second - real.second) < 0.05)
    }

    @Test fun volverAUnEnlaceConElZoomFijoMuestraTambienElMargenLateral() {
        val s = en("ampliada")
        s.aumento = 3f
        s.acercar(200f, 1700f)
        assertEquals(3f, s.aumento)
        assertEquals(800f, s.origenX + s.escala * 1700f, 0.01f)
    }

    @Test fun acercarDejaEsaAlturaALaVistaConSitioDebajo() {
        val s = en("ampliada")
        s.mover(0f, 0f, 0f, 0f, 3f)
        s.acercar(-300f) // en lo ampliado por arriba
        assertEquals(40f + 2360 * 0.3f, s.origenY - 300f * s.escala, 0.5f)
        val primera = en("normal")
        primera.acercar(0f) // más arriba no hay hoja
        assertEquals(40f, primera.origenY, 0.5f)
    }

    @Test fun loArrastradoFueraDeSuHojaCaeDondeSeVe() {
        for (activa in hojas.indices) for (aumento in listOf(0.5f, 1f, 4f)) for (destino in hojas.indices) {
            val s = en(hojas[activa].id)
            s.mover(800f, 900f, 640f, 700f, aumento / s.aumento)
            val (px, py) = s.pixel(destino, 250f, 300f)
            val (i, punto) = s.desdeLaActiva(s.aPagina(px.toFloat(), py.toFloat()))!!
            assertEquals(destino, i)
            assertEquals(250f, punto.x, 0.5f)
            assertEquals(300f, punto.y, 0.5f)
            // Y al revés, para dibujar encima de otra hoja con las cuentas de la activa.
            val (escala, abajo) = s.respectoALaActiva(destino)
            val enActiva = s.aPagina(px.toFloat(), py.toFloat())
            assertEquals(enActiva.x, 250f * escala, 0.5f)
            assertEquals(enActiva.y, 300f * escala + abajo, 0.5f)
        }
    }

    @Test fun lasHojasSoloSeEmpujanCercaDelBorde() {
        fun en(y: Float) = empuje(y, 40f, 2400f, 100f)
        assertEquals(0f, en(1200f), 0f)
        assertEquals(0f, en(145f), 0f)
        assertEquals(0f, en(2299f), 0f)
        assertEquals(-0.25f, en(90f), 0.001f)
        assertEquals(0.25f, en(2350f), 0.001f)
        assertEquals("tapado por la barra o fuera, lo mismo", -1f, en(-30f), 0f)
        assertEquals(1f, en(2500f), 0f)
    }

    @Test fun elTrazoCaeDondeSeApoyaEnCualquierHoja() {
        val puntos = listOf(0f to 0f, 250f to 300f, -200f to 400f, -480f to -700f, 1400f to 90f, 60f to 1900f)
        for (inicial in hojas.indices) for (aumento in listOf(0.4f, 1f, 3.7f, 8f)) for (destino in hojas.indices) {
            val s = en(hojas[inicial].id)
            s.mover(800f, 900f, 640f, 700f, aumento / s.aumento)
            for ((x, y) in puntos) {
                val zona = hojas[destino].run { margen.zona(ancho, alto) }
                if (!zona.contiene(x, y)) continue
                val copia = en(hojas[inicial].id).also { it.aumento = s.aumento; it.origenX = s.origenX; it.origenY = s.origenY }
                val (px, py) = copia.pixel(destino, x, y)
                // Lo que hace el lienzo al apoyar: ver qué hoja hay debajo, hacerla activa y pasar el píxel a sus unidades.
                val i = copia.tira.en(copia.enTira(py.toFloat()))
                assertEquals("hoja bajo ($x, $y) de ${hojas[destino].id}", destino, i)
                assertTrue(copia.dentroDe(i, px.toFloat(), 1f))
                val sinActivar = copia.hojaEn(px.toFloat(), py.toFloat())
                copia.activar(i)
                val p = copia.aPagina(px.toFloat(), py.toFloat())
                val error = 0.6f / copia.escala // menos de un píxel, también lejos de la activa
                assertEquals(x, p.x, error)
                assertEquals(y, p.y, error)
                if (sinActivar != null) { // justo en el borde puede dar la mesa
                    assertEquals(destino, sinActivar.first)
                    assertEquals(x, sinActivar.second.x, error)
                    assertEquals(y, sinActivar.second.y, error)
                } else assertTrue("($x, $y)", x == 0f || y == 0f)
            }
        }
    }

    @Test fun pasarDeUnaHojaAOtraNoMueveNadaEnLaPantalla() {
        for (desde in hojas.indices) for (a in hojas.indices) {
            val s = en(hojas[desde].id)
            s.mover(0f, 0f, 30f, -500f, 2.3f)
            val antes = hojas.indices.map { listOf(s.arribaDe(it), s.abajoDe(it), s.origenDe(it), s.izquierdaDe(it).toDouble(), s.derechaDe(it).toDouble()) }
            s.activar(a)
            val despues = hojas.indices.map { listOf(s.arribaDe(it), s.abajoDe(it), s.origenDe(it), s.izquierdaDe(it).toDouble(), s.derechaDe(it).toDouble()) }
            antes.flatten().zip(despues.flatten()).forEach { (x, y) -> assertEquals(x, y, 0.01) }
        }
    }

    @Test fun ampliarLaHojaNoMueveLoEscrito() {
        val sola = listOf(FichaTira("a", 1000f, 1414f), FichaTira("b", 1000f, 1414f))
        val s = en("b", Tira("c", sola))
        s.mover(800f, 1000f, 800f, 900f, 2f)
        val antes = s.pixel(1, 300f, 500f)
        s.poner(Tira("c", listOf(sola[0], FichaTira("b", 1000f, 1414f, margen = Margen(500f, 700f, 500f, 700f)))), "b")
        cerca(antes, s.pixel(1, 300f, 500f), "la misma hoja, ampliada")
        s.poner(Tira("c", listOf(FichaTira("a", 1000f, 1414f, margen = Margen(abajo = 1414f)), sola[1])), "b")
        s.limitar()
        cerca(antes, s.pixel(1, 300f, 500f), "otra de más arriba")
    }

    @Test fun elOriginalSeVeIgualDeGrandeEnTodasLasHojas() {
        val s = en("normal")
        for (i in hojas.indices) assertEquals(s.anchoOriginal, hojas[i].ancho.toDouble() * s.escalaDe(i), 0.01)
    }

    @Test fun elTopeDeLadoNoCambiaAlBajar() {
        val s = en("normal")
        s.mover(0f, 0f, 0f, 0f, 4f)
        val topes = hojas.indices.map { i ->
            s.activar(i)
            s.limitarX(-1e9f) to s.limitarX(1e9f)
        }
        assertEquals(1, topes.distinct().size)
        assertEquals("se llega al borde de la más ancha por la izquierda", 0.5 * s.anchoOriginal, topes[0].second.toDouble(), 0.1)
        assertEquals("y por la derecha", s.ancho - 2 * s.anchoOriginal, topes[0].first.toDouble(), 0.1)
    }

    @Test fun alAbrirSeVeLaHojaEnteraALoAncho() {
        for (i in hojas.indices) {
            val s = en(hojas[i].id)
            assertEquals(hojas[i].id, 0f, s.izquierdaDe(i), 0.1f)
            assertEquals(hojas[i].id, s.ancho.toFloat(), s.derechaDe(i), 0.1f)
            if (i < hojas.lastIndex) assertEquals("bajo la barra", 40.0, s.arribaDe(i), 0.1) // tras la última no hay más que subir
        }
        val fijo = en("ampliada").apply { aumento = 3f; encuadrar(conservarAumento = true) }
        assertEquals(3f, fijo.aumento, 0f)
    }

    @Test fun elAumentoSeMideSobreElOriginal() {
        val s = en("ampliada")
        s.mover(0f, 0f, 0f, 0f, 100f)
        assertEquals(8f, s.aumento, 0f)
        s.mover(0f, 0f, 0f, 0f, 0.0001f)
        assertEquals("cabe la más ancha", 0.4f, s.aumento, 0.001f)
        val normales = en("a", Tira("c", listOf(FichaTira("a", 1000f, 1414f))))
        assertEquals("sin ampliar, como siempre", 0.5f, normales.aumentoMinimo, 0f)
        assertEquals(1f, normales.aumento, 0f)
    }

    @Test fun enLaMesaNoEmpiezaUnTrazo() {
        val s = en("ampliada")
        assertTrue(s.dentroDe(1, 20f, 0f))
        assertFalse("a la izquierda de una hoja normal hay mesa", s.dentroDe(0, 20f, 16f))
        assertTrue("rozar el borde vale", s.dentroDe(0, s.izquierdaDe(0) - 10f, 16f))
        assertFalse(s.dentroDe(3, s.derechaDe(3) + 17f, 16f))
    }

    @Test fun enLaMesaYEntreHojasNoHayHoja() {
        val s = en("ampliada")
        assertEquals(null, s.hojaEn(20f, s.arribaDe(0).toFloat() + 50f))
        assertEquals(null, s.hojaEn(800f, s.arribaDe(1).toFloat() - 1f))
        assertEquals(null, Colocacion().hojaEn(1f, 1f))
    }

    @Test fun nuncaSeCarganMasDeOchoHojas() {
        assertEquals(listOf(5, 4, 6, 3, 7), hojasCercanas(4..6, 5, 40))
        assertEquals(8, hojasCercanas(3..30, 12, 40).size)
        assertTrue("las más cercanas al centro", hojasCercanas(3..30, 12, 40).all { it in 8..16 })
        assertEquals(listOf(0, 1), hojasCercanas(0..0, 0, 5))
        assertEquals(listOf(5, 4), hojasCercanas(5..5, 5, 5))
    }

    @Test fun elFondoPideLosMismosPixelesConYSinMargen() {
        fun pixeles(hoja: FichaTira, cargadas: Int): Float {
            // Las medidas que recibe el fondo son las del original, y ampliar no las cambia.
            val e = escalaDeFondoEntero(1600, hoja.ancho, hoja.alto, pixelesDeFondo(cargadas))
            return hoja.ancho * e * hoja.alto * e
        }
        assertEquals(pixeles(hojas[0], 3), pixeles(hojas[1], 3), 0f)
        assertEquals("no cambian mientras van llegando hojas", 1, (5..8).map { pixeles(hojas[1], it) }.distinct().size)
        for (n in 1..HOJAS_CARGADAS) assertTrue(n * pixelesDeFondo(n) <= 24_000_000f)
    }

    @Test fun unMargenAbsurdoNoLlenaLaMemoria() {
        val roto = Margen(1e9f, 1e9f, 1e9f, 1e9f)
        assertEquals(Limites(-2000f, -2828f, 3000f, 4242f), roto.zona(1000f, 1414f))
        val puntos = Papel(TipoPapel.PUNTOS, 10f)
        assertTrue(puntos.puntos(1000f, 1414f, roto).size < 800_000)
        assertTrue(Papel(TipoPapel.CUADRICULA, 10f).lineas(1000f, 1414f, roto).size < 5_000)
        val tira = Tira("c", listOf(FichaTira("a", 1000f, 1414f, margen = roto), FichaTira("b", 1000f, 1414f)))
        assertEquals(5 * 1.414, tira.abajo(0), 1e-3)
        assertEquals(2.0, tira.derecha, 1e-6)
        assertEquals("se guarda como estaba", 1e9f, tira.hojas[0].margen.izquierda, 0f)
    }

    @Test fun seSabeSiLaHojaCabeALoAncho() {
        val s = en("normal")
        assertTrue(s.cabeALoAncho)
        s.mover(0f, 0f, 0f, 0f, 1.5f)
        assertFalse(s.cabeALoAncho)
    }
}
