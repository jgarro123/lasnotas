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
}
