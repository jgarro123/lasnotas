package io.github.jgarro123.lasnotas

import androidx.compose.ui.geometry.Offset
import io.github.jgarro123.lasnotas.almacen.Biblioteca
import io.github.jgarro123.lasnotas.almacen.Carpeta
import io.github.jgarro123.lasnotas.almacen.Cuaderno
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val HOY = "2026-12-23T10:00:00Z"

class MudanzaTest {
    private fun carpeta(id: String, en: String? = null, borrada: Boolean = false) = Carpeta(id, id.uppercase(), en, HOY, borradoEn = if (borrada) HOY else null)
    private fun cuaderno(id: String, en: String? = null) = Cuaderno(id, id.uppercase(), en, HOY)

    /** a contiene b, y b contiene c; z está aparte y t, en la papelera. */
    private val biblioteca = Biblioteca(
        carpetas = listOf(carpeta("a"), carpeta("b", "a"), carpeta("c", "b"), carpeta("z"), carpeta("t", borrada = true)).associateBy { it.id },
        cuadernos = listOf(cuaderno("n1"), cuaderno("n2", "b"), cuaderno("n3", "t"), cuaderno("milector-general-x")).associateBy { it.id },
    )

    @Test fun unaCarpetaNoCabeEnSiMismaNiEnLoSuyo() {
        for (destino in listOf("a", "b", "c", "t", "no-existe", null)) assertFalse("$destino", biblioteca.puedenIr(setOf("a"), destino))
        assertTrue(biblioteca.puedenIr(setOf("a"), "z"))
        assertTrue(biblioteca.puedenIr(setOf("b"), null))
        assertFalse("basta con que una no pueda", biblioteca.puedenIr(setOf("n1", "a"), "c"))
        assertTrue("basta con que uno cambie", biblioteca.puedenIr(setOf("n1", "n2"), "b"))
        assertFalse("ya está ahí", biblioteca.puedenIr(setOf("n2"), "b"))
    }

    @Test fun losDestinosLlevanSuCamino() {
        assertEquals(listOf("A", "A › B", "A › B › C", "Z"), biblioteca.carpetasPara(setOf("n1")).map { it.second })
        assertEquals(listOf(null, "z"), biblioteca.carpetasPara(setOf("b")).map { it.first })
        assertEquals("ni él, ni los de MI lector, ni los de la papelera", listOf("n2" to "A › B › N2"), biblioteca.cuadernosPara("n1"))
    }

    @Test fun elAvisoDiceQueYAdonde() {
        assertEquals("«N1» pasó a «Z».", biblioteca.textoDeMovida(setOf("n1"), "z"))
        assertEquals("2 elementos pasaron a «Inicio».", biblioteca.textoDeMovida(setOf("n2", "c"), null))
    }

    @Test fun laListaSoloAvanzaCercaDeLosBordes() {
        assertEquals(0f, empujeAlBorde(500f, 1000f, 100f))
        assertEquals(-0.5f, empujeAlBorde(50f, 1000f, 100f))
        assertEquals(-1f, empujeAlBorde(-300f, 1000f, 100f))
        assertEquals(0.5f, empujeAlBorde(950f, 1000f, 100f))
        assertEquals("sin sitio no hay bordes", 0f, empujeAlBorde(10f, 150f, 100f))
    }

    private class Soltado { var ids: Set<String>? = null }
    private fun mudanza(soltado: Soltado, elegidos: Set<String>? = null) = Mudanza(elegidos).apply { alSoltar = { ids, _ -> soltado.ids = ids } }

    @Test fun mantenerYSoltarEnElSitioEmpiezaAElegir() {
        val soltado = Soltado()
        val m = mudanza(soltado)
        m.levantar("n1", Offset.Zero)
        assertFalse(m.moviendo)
        m.soltar("n1")
        assertEquals(setOf("n1"), m.elegidos)
        m.alternar("n2")
        m.levantar("n2", Offset.Zero)
        m.soltar("n2") // mantener pulsado uno ya elegido no lo quita
        assertEquals(setOf("n1", "n2"), m.elegidos)
        m.alternar("n1")
        m.alternar("n2")
        assertTrue("quitar el último no cierra el modo", m.eligiendo)
        m.terminar()
        assertFalse(m.eligiendo)
        assertNull(soltado.ids)
    }

    @Test fun soltarFueraNoCambiaNada() {
        val soltado = Soltado()
        val m = mudanza(soltado, setOf("n1"))
        m.levantar("n2", Offset.Zero)
        assertEquals("se llevan los elegidos y este", setOf("n1", "n2"), m.llevados)
        m.llevar(Offset(300f, 300f))
        assertTrue(m.moviendo)
        m.soltar("n2")
        assertNull(soltado.ids)
        assertEquals("sigue lo que estaba elegido", setOf("n1"), m.elegidos)
        assertFalse(m.moviendo)
        assertEquals(emptySet<String>(), m.llevados)
    }

    @Test fun loQueDesapareceDejaDeEstarElegido() {
        val m = Mudanza(setOf("n1", "n2"))
        m.conservar(setOf("n2", "z"))
        assertEquals(setOf("n2"), m.elegidos)
    }
}
