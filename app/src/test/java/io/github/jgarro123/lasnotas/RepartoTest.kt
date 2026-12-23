package io.github.jgarro123.lasnotas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Escribir debe costar lo mismo con la página vacía que llena. Aquí se cuenta el trabajo, no el tiempo. */
class RepartoTest {
    /** Una lista que anota cuántos elementos se le leen. */
    private class Contada(val dentro: MutableList<Int> = ArrayList()) : AbstractList<Int>() {
        var lecturas = 0
        override val size get() = dentro.size
        override fun get(index: Int): Int {
            lecturas++
            return dentro[index]
        }
    }

    private val esPar = { n: Int -> n % 2 == 0 }

    @Test fun anadirUnTrazoNoRecorreLaPagina() {
        fun lecturas(enLaPagina: Int): Int {
            val lista = Contada((1..enLaPagina).toMutableList())
            val reparto = Reparto(100, esPar).apply { actualizar(lista, 0) }
            lista.dentro += enLaPagina + 1
            lista.lecturas = 0
            reparto.actualizar(lista, 0)
            return lista.lecturas
        }
        assertEquals(lecturas(10), lecturas(20_000))
    }

    @Test fun sinCambiosNoLeeNada() {
        val lista = Contada((1..5000).toMutableList())
        val reparto = Reparto(100, esPar).apply { actualizar(lista, 0) }
        lista.lecturas = 0
        reparto.actualizar(lista, 0)
        assertEquals(0, lista.lecturas)
    }

    @Test fun losGruposLlenosNoSeVuelvenADibujar() {
        val historial = Historial((1..999).toList())
        val reparto = Reparto<Int>(100) { false }.apply { actualizar(historial.elementos, historial.reordenes) }
        val antes = reparto.encima.toList()
        historial.agregar(listOf(1000, 1001))
        reparto.actualizar(historial.elementos, historial.reordenes)
        repeat(9) { assertSame(antes[it], reparto.encima[it]) }
        assertEquals(listOf(100, 1), reparto.encima.takeLast(2).map { it.size })
    }

    /** Pase lo que pase con la página, se ve lo mismo que repartiéndola entera cada vez. */
    @Test fun siempreEsIgualQueRepartirDesdeCero() {
        val azar = Random(7)
        val historial = Historial((1..250).toList())
        val reparto = Reparto(20, esPar)
        var siguiente = 1000
        repeat(3000) { paso ->
            val hay = historial.elementos
            when (azar.nextInt(8)) {
                in 0..3 -> historial.agregar(List(azar.nextInt(4)) { siguiente++ })
                4 -> if (hay.isNotEmpty()) historial.borrar(setOf(hay.random(azar)))
                5 -> if (hay.isNotEmpty()) historial.reemplazar(mapOf(hay.random(azar) to List(azar.nextInt(3)) { siguiente++ }))
                6 -> historial.deshacer()
                7 -> historial.rehacer()
            }
            if (azar.nextInt(3) == 0) return@repeat // varios cambios en el mismo fotograma
            reparto.actualizar(hay, historial.reordenes)
            val (debajo, encima) = hay.partition(esPar)
            assertEquals("paso $paso", debajo.chunked(20), reparto.debajo)
            assertEquals("paso $paso", encima.chunked(20), reparto.encima)
        }
    }

    @Test fun otraPaginaEmpiezaDeNuevo() {
        val reparto = Reparto<Int>(100) { false }
        reparto.actualizar(listOf(1, 2, 3), 0)
        reparto.actualizar(listOf(4, 5, 6, 7), 0)
        assertEquals(listOf(listOf(4, 5, 6, 7)), reparto.encima)
        reparto.actualizar(emptyList(), 0)
        assertEquals(emptyList<List<Int>>(), reparto.encima)
    }

    // --- Lo que no se ve no se dibuja ---

    /** Se recorta por la caja: si un trazo no cupiera entero, le faltaría un trozo. */
    @Test fun ningunTrazoSeSaleDeSuCaja() {
        val azar = Random(11)
        repeat(5000) {
            val escala = listOf(0.2f, 0.4f, 1.2f, 2f, 16f).random(azar)
            val x = azar.nextFloat() * 60_000 - 50_000
            val y = azar.nextFloat() * 60_000 - 50_000
            val trazos = List(1 + azar.nextInt(100)) {
                val a = azar.nextFloat() * 8000 - 4000 // también en los márgenes de la izquierda y de arriba
                val b = azar.nextFloat() * 8000 - 4000
                Limites(a, b, a + azar.nextFloat() * 300, b + azar.nextFloat() * 300)
            }
            val caja = cajaDe(trazos, escala, x, y)!!
            for (t in trazos) {
                assertTrue(caja.izquierda <= t.izquierda * escala + x - HOLGURA_CAJA + 1 && caja.derecha >= t.derecha * escala + x + HOLGURA_CAJA - 1)
                assertTrue(caja.arriba <= t.arriba * escala + y - HOLGURA_CAJA + 1 && caja.abajo >= t.abajo * escala + y + HOLGURA_CAJA - 1)
            }
        }
    }

    @Test fun anteLaDudaSeDibujaSiempre() {
        val normal = Limites(0f, 0f, 10f, 10f)
        assertNull(cajaDe(emptyList(), 1f, 0f, 0f))
        assertNull("uno sin contorno conocido", cajaDe(listOf(normal, null), 1f, 0f, 0f))
        assertNull(cajaDe(listOf(normal, Limites(0f, 0f, Float.NaN, 10f)), 1f, 0f, 0f))
        assertNull(cajaDe(listOf(normal, Limites(0f, 0f, 1e30f, 10f)), 1f, 0f, 0f))
        assertNull(cajaDe(listOf(normal), 1f, Float.NaN, 0f))
        assertEquals("un punto también tiene caja", Caja(-27, -27, 37, 37), cajaDe(listOf(Limites(5f, 5f, 5f, 5f)), 1f, 0f, 0f))
    }

    /** Lo que se gana: escribiendo por renglones, cada bloque ocupa solo unos pocos. */
    @Test fun ampliandoUnaHojaLlenaLaMayorParteQuedaFuera() {
        val trazos = List(8600) { i -> // 43 renglones de 200 trazos
            val x = 40f + i % 200 * 4.6f
            val y = 40f + i / 200 * 31f
            Limites(x, y, x + 4, y + 20)
        }
        val cajas = trazos.chunked(100).map { cajaDe(it, 6f, -2000f, -4000f)!! } // pantalla de 2000 x 1200
        val seVen = cajas.count { it.derecha > 0 && it.izquierda < 2000 && it.abajo > 0 && it.arriba < 1200 }
        assertEquals(86, cajas.size)
        assertTrue("$seVen", seVen in 1..20)
    }
}
