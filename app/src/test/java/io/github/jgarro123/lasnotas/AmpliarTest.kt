package io.github.jgarro123.lasnotas

import io.github.jgarro123.lasnotas.almacen.AlmacenNotas
import io.github.jgarro123.lasnotas.almacen.HORIZONTAL
import io.github.jgarro123.lasnotas.almacen.Lado
import io.github.jgarro123.lasnotas.almacen.Margen
import io.github.jgarro123.lasnotas.almacen.SesionPagina
import io.github.jgarro123.lasnotas.almacen.VERTICAL
import io.github.jgarro123.lasnotas.almacen.agregar
import io.github.jgarro123.lasnotas.almacen.almacenDePrueba
import io.github.jgarro123.lasnotas.almacen.pdf
import io.github.jgarro123.lasnotas.almacen.poner
import io.github.jgarro123.lasnotas.almacen.texto
import io.github.jgarro123.lasnotas.almacen.trazo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.random.Random

class AmpliarTest {
    @get:Rule val carpeta = TemporaryFolder()
    private val a = 1000f
    private val h = 1414f

    // --- Lo que se elige ---

    @Test fun cadaToquePoneMediaEnteraYNada() {
        assertEquals(listOf(0.5f, 1f, 0f), listOf(siguienteParte(0f, 1f), siguienteParte(0.5f, 1f), siguienteParte(1f, 1f)))
        assertEquals("tras una medida libre, la siguiente mayor", 0.5f, siguienteParte(0.32f, 1f), 0f)
        assertEquals("lo que no cabe se salta", 0f, siguienteParte(0.5f, 0.7f), 0f)
        assertEquals(0f, siguienteParte(0f, 0.3f), 0f)
    }

    @Test fun alArrastrarSePegaAMediaYAEnteraSinPasarDelTope() {
        assertEquals(0.5f, parteArrastrada(0.53f, 1f), 0f)
        assertEquals(1f, parteArrastrada(4f, 1f), 0f)
        assertEquals(0f, parteArrastrada(-0.2f, 1f), 0f)
        assertEquals(0.32f, parteArrastrada(0.3249f, 1f), 0.0001f)
        assertEquals(0.41f, parteArrastrada(0.9f, 0.415f), 0.0001f)
        assertEquals(listOf("Nada", "Media", "Entera", "32 %"), listOf(0f, 0.5f, 1f, 0.32f).map(::nombreParte))
    }

    @Test fun conLosBotonesSeRecorreTodoSinQuedarsePegado() {
        var parte = 0f
        val subida = List(20) { partePorPasos(parte, sube = true, 1f).also { parte = it } }
        subida.forEachIndexed { i, p -> assertEquals((i + 1) * 0.05f, p, 0.001f) }
        val bajada = List(20) { partePorPasos(parte, sube = false, 1f).also { parte = it } }
        assertEquals(0f, bajada.last(), 0.001f)
        assertTrue(bajada.zipWithNext().all { (x, y) -> y < x })
        assertEquals("desde una medida libre va al múltiplo", 0.35f, partePorPasos(0.32f, true, 1f), 0.001f)
        assertEquals(0.415f, partePorPasos(0.4f, true, 0.415f), 0.001f)
    }

    @Test fun laMismaParteEnHojasDeDistintoTamano() {
        assertEquals(500f, Margen.NADA.conParte(Lado.DERECHA, 0.5f, a, h).derecha, 0f)
        assertEquals(707.5f, Margen.NADA.conParte(Lado.DERECHA, 0.5f, 1415f, a).derecha, 0f)
        val lleno = Margen(izquierda = a, derecha = a)
        val m = lleno.conParte(Lado.ABAJO, 1f, a, h)
        m.zona(a, h).let { assertTrue(it.ancho * it.alto <= Margen.SUPERFICIE + 10) }
        assertEquals("tocar otro lado no achica uno que ya pasaba", 5000f, Margen(abajo = 5000f).conParte(Lado.ABAJO, 9f, a, h).abajo, 0f)
    }

    // --- Achicar ---

    @Test fun achicarNuncaDejaNadaFuera() {
        val azar = Random(7)
        repeat(2000) {
            fun lado(largo: Float) = if (azar.nextBoolean()) 0f else azar.nextFloat() * largo
            val antes = Margen(lado(a), lado(h), lado(a), lado(h))
            val quiere = Margen(lado(a), lado(h), lado(a), lado(h))
            val zona = antes.zona(a, h)
            fun entre(x: Float, y: Float) = x + azar.nextFloat() * (y - x)
            val (x1, x2) = listOf(entre(zona.izquierda, zona.derecha), entre(zona.izquierda, zona.derecha)).sorted()
            val (y1, y2) = listOf(entre(zona.arriba, zona.abajo), entre(zona.arriba, zona.abajo)).sorted()
            val final = antes.achicadoA(quiere, Limites(x1, y1, x2, y2), a, h).zona(a, h)
            // Lo que asoma 7 unidades se sigue viendo, como al rozar el borde.
            assertTrue("$antes $quiere", x1 >= final.izquierda - 7 && x2 <= final.derecha + 7 && y1 >= final.arriba - 7 && y2 <= final.abajo + 7)
            for (l in Lado.entries) {
                val m = antes.achicadoA(quiere, Limites(x1, y1, x2, y2), a, h)
                if (quiere[l] >= antes[l]) assertEquals("lo que crece, como se pidió", quiere[l], m[l], 0f)
                else assertTrue("ni más de lo que había ni menos de lo pedido", m[l] in quiere[l]..antes[l])
            }
        }
        val media = Margen(derecha = 500f)
        assertEquals("sin nada escrito se quita del todo", Margen.NADA, media.achicadoA(Margen.NADA, null, a, h))
        assertEquals("escrito solo en el original, también", Margen.NADA, media.achicadoA(Margen.NADA, Limites(10f, 10f, 999f, 90f), a, h))
        assertEquals(315f, media.achicadoA(Margen.NADA, Limites(10f, 10f, 1300f, 90f), a, h).derecha, 0f)
    }

    private fun almacenConLibro(): Pair<AlmacenNotas, List<String>> {
        val almacen = almacenDePrueba(carpeta.root)
        val c = almacen.importarPdf("L", null, pdf(VERTICAL, HORIZONTAL, VERTICAL, VERTICAL).inputStream()).id
        return almacen to almacen.biblioteca.paginasDe(c).map { it.id }
    }

    @Test fun alAchicarTodoElCuadernoCadaPaginaRespetaLoSuyo() {
        val (almacen, ids) = almacenConLibro()
        almacen.cambiarMargenes(ids.associateWith { Margen(derecha = 500f, arriba = 300f) })
        almacen.anotar(ids[0], agregar(trazo("a", desde = 1200f))) // en el diario, sin cerrar
        almacen.anotar(ids[1], poner(texto("t").con(Recuadro(400f, -200f, 100f, 40f))))
        almacen.consolidar(ids[1])
        assertEquals("solo se abren las que pueden tener algo", listOf(true, true, false, false), ids.map(almacen::puedeTenerAlgo))

        val r = resolverMargenes(almacen.biblioteca.paginas, ids.associateWith { Margen.NADA }, setOf(ids[3])) { almacen.leerPagina(it).ocupado() }
        assertEquals("la ilegible no se toca", setOf(ids[0], ids[1], ids[2]), r.nuevos.keys)
        assertEquals(3, r.retenidas)
        almacen.cambiarMargenes(r.nuevos)
        for (id in ids.take(3)) {
            val p = almacen.leerPagina(id)
            p.ocupado()?.let { assertTrue(id, p.zona.izquierda <= it.izquierda && p.zona.arriba <= it.arriba && p.zona.derecha >= it.derecha && p.zona.abajo >= it.abajo) }
        }
        assertEquals(Margen.NADA, almacen.leerPagina(ids[2]).margen)
        assertEquals("solo el lado donde hay algo", 0f, almacen.leerPagina(ids[0]).margen.arriba, 0f)
    }

    @Test fun elGrosorDelTrazoTambienCuenta() {
        val almacen = almacenDePrueba(carpeta.root)
        val p = almacen.crearPagina(almacen.crearCuaderno("C").id).id
        assertNull(almacen.leerPagina(p).ocupado())
        almacen.anotar(p, agregar(trazo("a", desde = 100f)))
        assertEquals(Limites(96.5f, 45.625f, 106.5f, 55f), almacen.leerPagina(p).ocupado())
    }

    @Test fun seDiceLoQuePaso() {
        assertEquals("Se ampliaron 128 páginas.", textoDeCambio(128, 0, crece = true))
        assertEquals("Se achicó 1 página. 3 conservan espacio porque ahí hay algo escrito.", textoDeCambio(1, 3, crece = false))
        assertEquals("Ninguna página cambió. 1 conserva espacio porque ahí hay algo escrito.", textoDeCambio(0, 1, crece = false))
    }

    // --- Deshacer ---

    @Test fun elTamanoEntraEnDeshacerEnSuOrden() {
        val almacen = almacenDePrueba(carpeta.root)
        val id = almacen.crearPagina(almacen.crearCuaderno("C").id).id
        val hoja = Hoja<Trazo>(id, emptyList(), SesionPagina(almacen, id, Runnable::run), 0)
        val media = Margen(derecha = 500f)
        hoja.alVolverMargen = { hoja.margen = hoja.margen.achicadoA(it, hoja.ocupado(), hoja.ancho, hoja.alto) }
        hoja.agregarObjeto(texto("antes"))
        hoja.anotarMargen(Margen.NADA, media)
        hoja.margen = media
        hoja.agregarObjeto(texto("fuera").con(Recuadro(1200f, 100f, 100f, 40f)))

        hoja.deshacer()
        assertEquals("primero lo escrito", listOf("antes"), hoja.objetos.map { it.id })
        assertEquals(media, hoja.margen)
        hoja.deshacer()
        assertEquals(Margen.NADA, hoja.margen)
        hoja.deshacer()
        assertFalse(hoja.puedeDeshacer)
        repeat(3) { hoja.rehacer() }
        assertEquals(media to listOf("antes", "fuera"), hoja.margen to hoja.objetos.map { it.id })

        hoja.deshacer()
        hoja.deshacer()
        hoja.agregarObjeto(texto("otro"))
        assertFalse("al escribir ya no se puede rehacer", hoja.puedeRehacer)
        hoja.deshacer()
        hoja.deshacer()
        assertEquals(emptyList<String>(), hoja.objetos.map { it.id })
    }

    @Test fun alAmpliarSeVeLoAnadido() {
        fun s(m: Margen) = Colocacion().apply {
            ancho = 1600
            alto = 2400
            poner(Tira("c", listOf(FichaTira("x", a, h), FichaTira("p", a, h, margen = m), FichaTira("y", a, h))), "p")
            aumento = 1f
            limitar()
        }
        s(Margen(derecha = 500f)).run {
            mostrar(Lado.DERECHA, conservarAumento = false)
            assertEquals(1600f, derechaDe(1), 0.5f)
            assertEquals(0f, izquierdaDe(1), 0.5f)
        }
        s(Margen(derecha = 500f)).run {
            mostrar(Lado.DERECHA, conservarAumento = true)
            assertEquals("con el zoom bloqueado se corre, no se aleja", 1f, aumento, 0f)
            assertEquals(1600f, derechaDe(1), 0.5f)
        }
        s(Margen(izquierda = 500f)).run {
            mostrar(Lado.IZQUIERDA, conservarAumento = true)
            assertEquals(0f, izquierdaDe(1), 0.5f)
        }
        s(Margen(arriba = 700f)).run {
            mostrar(Lado.ARRIBA, conservarAumento = false)
            assertEquals(0.0, arribaDe(1), 0.5)
        }
    }
}
