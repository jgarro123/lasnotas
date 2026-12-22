package io.github.jgarro123.lasnotas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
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
}
