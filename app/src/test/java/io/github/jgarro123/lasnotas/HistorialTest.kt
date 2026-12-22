package io.github.jgarro123.lasnotas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class HistorialTest {
    private fun con(vararg letras: String) = Historial<String>().apply { letras.forEach { agregar(listOf(it)) } }

    @Test fun deshaceYRehaceLoEscrito() {
        val h = con("a", "b")
        h.deshacer()
        assertEquals(listOf("a"), h.elementos)
        h.rehacer()
        assertEquals(listOf("a", "b"), h.elementos)
    }

    @Test fun deshacerUnBorradoDevuelveCadaCosaASuSitio() {
        val h = con("a", "b", "c", "d", "e")
        h.borrar(setOf("a", "c", "d"))
        assertEquals(listOf("b", "e"), h.elementos)
        h.deshacer()
        assertEquals(listOf("a", "b", "c", "d", "e"), h.elementos)
        h.rehacer()
        assertEquals(listOf("b", "e"), h.elementos)
    }

    @Test fun mezclaDePasosVuelveAlPrincipio() {
        val h = con("a", "b", "c")
        h.borrar(setOf("b"))
        h.agregar(listOf("d", "e"))
        h.borrar(setOf("a", "e"))
        repeat(6) { h.deshacer() }
        assertEquals(emptyList<String>(), h.elementos)
        assertFalse(h.puedeDeshacer)
        repeat(6) { h.rehacer() }
        assertEquals(listOf("c", "d"), h.elementos)
    }

    @Test fun escribirDespuesDeDeshacerDescartaElRehacer() {
        val h = con("a", "b")
        h.deshacer()
        h.agregar(listOf("c"))
        assertFalse(h.puedeRehacer)
        assertEquals(listOf("a", "c"), h.elementos)
    }

    @Test fun borrarNadaNoCreaUnPaso() {
        val h = Historial<String>()
        h.borrar(setOf("z"))
        assertFalse(h.puedeDeshacer)
    }

    @Test fun reemplazarEsUnSoloPasoYRespetaElLugar() {
        val h = con("a", "b", "c", "d")
        val cambio = h.reemplazar(mapOf("d" to listOf("D"), "b" to listOf("b1", "b2"), "a" to emptyList()))!!
        assertEquals(listOf("b1", "b2", "c", "D"), h.elementos)
        assertEquals(listOf("a", "b", "d"), cambio.salieron)
        assertEquals(listOf("b1", "b2", "D"), cambio.entraron)
        h.deshacer()
        assertEquals(listOf("a", "b", "c", "d"), h.elementos)
        h.rehacer()
        assertEquals(listOf("b1", "b2", "c", "D"), h.elementos)
    }

    @Test fun cualquierMezclaSeDeshacePasoAPaso() {
        val azar = kotlin.random.Random(7)
        val h = Historial(List(5) { "i$it" })
        val estados = mutableListOf(h.elementos.toList())
        repeat(200) { n ->
            val elegidos = h.elementos.filter { azar.nextInt(4) == 0 }
            val cambio = when (azar.nextInt(3)) {
                0 -> h.agregar(List(azar.nextInt(3)) { "a$n-$it" })
                1 -> h.borrar(elegidos.toSet())
                else -> h.reemplazar(elegidos.associateWith { e -> List(azar.nextInt(4)) { "$e/$n-$it" } })
            }
            if (cambio != null) estados += h.elementos.toList()
        }
        for (estado in estados.dropLast(1).reversed()) { h.deshacer(); assertEquals(estado, h.elementos) }
        for (estado in estados.drop(1)) { h.rehacer(); assertEquals(estado, h.elementos) }
    }
}
