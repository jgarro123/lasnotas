package io.github.jgarro123.lasnotas.almacen

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.random.Random

/** Con miles de páginas, buscar las de un cuaderno no puede costar recorrerlas todas cada vez. */
class BibliotecaTest {
    /** Un mapa que cuenta cuántas veces se recorre entero. */
    private class Contado(private val dentro: Map<String, PaginaGuardada>) : Map<String, PaginaGuardada> by dentro {
        var recorridos = 0
        override val values: Collection<PaginaGuardada>
            get() {
                recorridos++
                return dentro.values
            }
    }

    private fun pagina(id: String, cuaderno: String, orden: Int, borrada: Boolean = false) =
        PaginaGuardada(id, cuaderno, orden, creadoEn = FECHA, borradoEn = if (borrada) FECHA else null)

    @Test fun seRepartenUnaSolaVez() {
        val paginas = Contado(List(5000) { pagina("p$it", "c${it % 300}", it) }.associateBy { it.id })
        val biblioteca = Biblioteca(paginas = paginas).preparada()
        assertEquals(1, paginas.recorridos)
        repeat(300) { biblioteca.paginasDe("c$it") }
        repeat(300) { biblioteca.paginasDe("c7") }
        assertEquals(1, paginas.recorridos)
    }

    @Test fun daLoMismoQueBuscarlasUnaAUna() {
        val azar = Random(3)
        val paginas = List(2000) { pagina("p${azar.nextInt(10_000)}", "c${azar.nextInt(40)}", azar.nextInt(30), azar.nextInt(5) == 0) }.associateBy { it.id }
        val biblioteca = Biblioteca(paginas = paginas)
        for (c in (0..41).map { "c$it" }) {
            val esperadas = paginas.values.filter { it.cuadernoId == c && it.borradoEn == null }.sortedWith(compareBy({ it.orden }, { it.id }))
            assertEquals(c, esperadas, biblioteca.paginasDe(c))
        }
        // Una copia con cambios no hereda el reparto de la anterior.
        val una = biblioteca.paginasDe("c1").first()
        val sinUna = biblioteca.copy(paginas = paginas + (una.id to una.copy(borradoEn = FECHA)))
        assertEquals(biblioteca.paginasDe("c1") - una, sinUna.paginasDe("c1"))
        assertEquals("es solo una ayuda: dos iguales lo siguen siendo", biblioteca, biblioteca.copy().preparada())
    }
}
