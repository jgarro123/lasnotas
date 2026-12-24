package io.github.jgarro123.lasnotas

import io.github.jgarro123.lasnotas.almacen.Biblioteca
import io.github.jgarro123.lasnotas.almacen.Carpeta
import io.github.jgarro123.lasnotas.almacen.Cuaderno
import org.junit.Assert.assertEquals
import org.junit.Test

class InicioTest {
    private fun carpeta(id: String, en: String? = null, dia: Int = 1, borrada: Boolean = false) =
        Carpeta(id, id, en, "2026-01-%02dT00:00:00Z".format(dia), borradoEn = if (borrada) "2026-02-01T00:00:00Z" else null)

    private fun cuaderno(id: String, en: String? = null) = Cuaderno(id, id, en, "2026-01-01T00:00:00Z")
    private fun biblioteca(carpetas: List<Carpeta>, cuadernos: List<Cuaderno>) =
        Biblioteca(carpetas = carpetas.associateBy { it.id }, cuadernos = cuadernos.associateBy { it.id })

    @Test fun elTituloCuentaLoQueSeVe() {
        assertEquals("Tu primera hoja te espera.", tituloInicio(Biblioteca()))
        assertEquals("Un cuaderno, una sola mano.", tituloInicio(biblioteca(emptyList(), listOf(cuaderno("a")))))
        val b = biblioteca(listOf(carpeta("c"), carpeta("d", borrada = true)), listOf(cuaderno("a", "c"), cuaderno("b"), cuaderno("e", "d")))
        assertEquals("Una carpeta, dos cuadernos, una sola mano.", tituloInicio(b))
        assertEquals("21 cuadernos, una sola mano.", tituloInicio(biblioteca(emptyList(), List(21) { cuaderno("$it") })))
    }

    @Test fun cadaCarpetaDiceLoQueTieneDentro() {
        val b = biblioteca(listOf(carpeta("a"), carpeta("b", "a"), carpeta("c"), carpeta("d", "c"), carpeta("e")), listOf(cuaderno("x", "b"), cuaderno("y", "a")))
        assertEquals(mapOf("a" to "2 cuadernos", "b" to "1 cuaderno", "c" to "1 carpeta", "d" to "Vacía", "e" to "Vacía"), detalleCarpetas(b))
    }

    @Test fun elDibujoDeUnaCarpetaNoCambiaAlBorrarOtraOAnadirMas() {
        val tres = listOf(carpeta("a", dia = 1), carpeta("b", dia = 2), carpeta("c", dia = 3))
        val antes = obrasDe(biblioteca(tres, emptyList()))
        assertEquals("vecinas distintas", 3, antes.values.toSet().size)
        val despues = obrasDe(biblioteca(tres.map { if (it.id == "a") it.copy(borradoEn = "x") else it.copy(nombre = "otro") } + carpeta("0", dia = 9), emptyList()))
        assertEquals(antes, despues - "0")
    }

    @Test fun elVinoEsSoloParaMiLector() {
        val b = biblioteca(listOf(carpeta("a"), carpeta("libros"), carpeta("novela", "libros")), listOf(cuaderno("milector-1", "novela"), cuaderno("x", "a")))
        val obras = obrasDe(b)
        assertEquals(setOf("libros", "novela"), obras.filterValues { it == Obra.LECTOR }.keys)
    }

    @Test fun elResumenCabeEnUnaLinea() {
        assertEquals("Tu primera hoja te espera.", resumenInicio(Biblioteca()))
        assertEquals("1 cuaderno", resumenInicio(biblioteca(emptyList(), listOf(cuaderno("a")))))
        assertEquals("1 carpeta, 2 cuadernos", resumenInicio(biblioteca(listOf(carpeta("c"), carpeta("d", borrada = true)), listOf(cuaderno("a", "c"), cuaderno("b"), cuaderno("e", "d")))))
    }

    @Test fun laEntradaNoHaceEsperar() {
        assertEquals("la larga sube a los 2,5 segundos", 2_500L, esperaParaSubir(8_400))
        assertEquals("la corta termina al llegar", 1_983L, esperaParaSubir(2_333))
        assertEquals(0L, esperaParaSubir(100))
    }

    @Test fun laEntradaSaleUnaVezPorArranque() {
        Arranque.alCrear(limpio = true)
        assertEquals(true, Arranque.conEntrada)
        Arranque.alCrear(limpio = false) // al girar
        assertEquals(false, Arranque.conEntrada)
        Arranque.alCrear(limpio = true) // se cerró la pantalla, pero la app seguía viva
        assertEquals(false, Arranque.conEntrada)
    }
}
