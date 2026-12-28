package io.github.jgarro123.lasnotas

import io.github.jgarro123.lasnotas.almacen.AlmacenNotas
import io.github.jgarro123.lasnotas.almacen.EnlaceInterno
import io.github.jgarro123.lasnotas.almacen.FECHA
import io.github.jgarro123.lasnotas.almacen.Objeto
import io.github.jgarro123.lasnotas.almacen.Operacion
import io.github.jgarro123.lasnotas.almacen.almacenDePrueba
import io.github.jgarro123.lasnotas.almacen.trazo
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OrdenPaginasTest {
    @get:Rule val carpeta = TemporaryFolder()
    private lateinit var almacen: AlmacenNotas
    private lateinit var cuaderno: String
    private lateinit var ids: List<String>
    private lateinit var orden: OrdenPaginas

    @Before fun iniciar() {
        almacen = almacenDePrueba(carpeta.root)
        cuaderno = almacen.crearCuaderno("Álgebra").id
        ids = List(5) { almacen.crearPagina(cuaderno).id }
        orden = OrdenPaginas(cuaderno, "Álgebra", ids, ids[2])
    }

    private fun guardar() = almacen.organizarPaginas(cuaderno, orden.originales, orden.ids, orden.aPapelera())
    private fun visibles() = almacen.biblioteca.paginasDe(cuaderno).map { it.id }

    @Test fun esLaUltimaHerramientaYSePuedePonerEnLaNube() {
        assertEquals(Util.ORGANIZAR_PAGINAS, Util.entries.last())
        assertSame(Util.ORGANIZAR_PAGINAS, favoritoDeJson(Util.ORGANIZAR_PAGINAS.aJson()))
    }

    @Test fun ultimaAlInicioYUnaDelMedioAlFinalSinPerderLaHojaAbierta() {
        assertEquals(2, orden.indice)
        orden.elegir(ids.last())
        orden.mover(0)
        assertEquals(0, orden.indice)
        assertEquals(listOf(ids.last()) + ids.dropLast(1), orden.ids)
        orden.elegir(ids[2])
        orden.mover(orden.ids.lastIndex)
        assertEquals(listOf(ids[4], ids[0], ids[1], ids[3], ids[2]), orden.ids)
        assertEquals(ids[2], orden.volverA)
        assertEquals(ids, visibles())
        guardar()
        almacen = almacenDePrueba(carpeta.root)
        assertEquals(orden.ids, visibles())
        assertEquals("Álgebra · pág. 5", almacen.biblioteca.nombrePagina(ids[2]))
    }

    @Test fun moverAUsaElNumeroVisibleYUnaPosicionInvalidaNoCambiaNada() {
        for (valor in listOf("", "0", "-1", "6", "2.5", "xx", "99999999999999")) assertNull(orden.posicion(valor))
        assertEquals(0, orden.posicion(" 1 "))
        assertEquals(4, orden.posicion("5"))
        orden.mover(99)
        orden.mover(-1)
        orden.mover(orden.indice)
        assertFalse(orden.puedeDeshacer)
        orden.mover(orden.posicion("4")!!)
        assertEquals(listOf(ids[0], ids[1], ids[3], ids[2], ids[4]), orden.ids)
        assertEquals(3, orden.indice)
        orden.mover(orden.posicion("2")!!)
        assertEquals(ids[2], orden.ids[1])
    }

    @Test fun descartarYDeshacerNoEscribenNiCambianVersiones() {
        val antes = almacen.biblioteca
        orden.mover(0)
        orden.eliminar()
        assertEquals(setOf(ids[2]), orden.aPapelera())
        orden.deshacer()
        assertEquals(ids[2], orden.elegida)
        assertEquals(0, orden.indice)
        assertEquals(ids[2], orden.volverA)
        orden.deshacer()
        assertFalse(orden.cambios)
        assertFalse(orden.puedeDeshacer)
        guardar()
        assertSame(antes, almacen.biblioteca)
    }

    @Test fun quitarLaActivaPrefiereLaSiguienteYSinoLaAnterior() {
        orden.eliminar()
        assertEquals(ids[3], orden.volverA)
        orden.eliminar()
        assertEquals(ids[4], orden.volverA)
        orden.eliminar()
        assertEquals(ids[1], orden.volverA)
        assertEquals(3, orden.eliminadas)
        orden.deshacer()
        assertEquals(ids[4], orden.volverA)
        assertEquals(ids[4], orden.elegida)
    }

    @Test fun soloLasFichasQueSeMuevenCambianYTodoSeGuardaUnaVez() {
        val antes = almacen.biblioteca
        orden.mover(1)
        orden.elegir(ids[4])
        orden.eliminar()
        guardar()
        val despues = almacen.biblioteca
        assertEquals(antes.revision + 1, despues.revision)
        assertEquals(listOf(ids[0], ids[2], ids[1], ids[3]), visibles())
        for (i in ids.indices) {
            val previa = antes.paginas.getValue(ids[i])
            val nueva = despues.paginas.getValue(ids[i])
            if (i == 0 || i == 3) assertEquals(previa, nueva) else assertEquals(previa.version + 1, nueva.version)
        }
        assertEquals(ids[2], orden.volverA)
        assertTrue(despues.paginas.getValue(ids.last()).borradoEn != null)
    }

    @Test fun restaurarLasEliminadasRespetaLosHuecosYLaPapeleraAnterior() {
        almacen.borrarPagina(ids[0])
        orden = OrdenPaginas(cuaderno, "Álgebra", visibles(), ids[2])
        orden.eliminar()
        orden.elegir(ids[4])
        orden.mover(0)
        guardar()
        assertEquals(listOf(ids[4], ids[1], ids[3]), visibles())
        almacen.restaurarPagina(ids[2])
        assertEquals(listOf(ids[4], ids[2], ids[1], ids[3]), visibles())
        assertTrue(almacen.biblioteca.paginas.getValue(ids[0]).borradoEn != null)
    }

    @Test fun unCuadernoPuedeQuedarVacioYVolverDesdeLaPapelera() {
        repeat(ids.size) { orden.eliminar() }
        assertNull(orden.elegida)
        assertNull(orden.volverA)
        assertEquals(-1, orden.indice)
        assertEquals(ids.toSet(), orden.aPapelera())
        guardar()
        assertTrue(visibles().isEmpty())
        assertNull(almacen.biblioteca.cuadernos.getValue(cuaderno).borradoEn)
        ids.reversed().forEach(almacen::restaurarPagina)
        assertEquals(ids, visibles())
    }

    @Test fun laHojaDeEstrenoNoSeCreaNiSeMueve() {
        orden = OrdenPaginas(cuaderno, "Álgebra", ids, "estreno")
        assertEquals(ids.last(), orden.elegida)
        orden.mover(0)
        guardar()
        assertEquals("estreno", orden.volverA)
        assertFalse("estreno" in almacen.biblioteca.paginas)
        val vacio = OrdenPaginas(cuaderno, "Otro", emptyList(), "sin-guardar")
        vacio.mover(0)
        vacio.eliminar()
        vacio.deshacer()
        assertFalse(vacio.cambios)
        assertNull(vacio.elegida)
    }

    @Test fun unaHojaQueLlegaMientrasSeEditaNuncaSePierde() {
        orden.eliminar()
        val nueva = almacen.crearPagina(cuaderno).id
        val antes = almacen.biblioteca
        assertThrows(IllegalArgumentException::class.java) { guardar() }
        assertEquals(ids + nueva, visibles())
        assertSame(antes, almacen.biblioteca)
    }

    @Test fun rechazaDuplicadasAjenasYOmisionesSinBorradoExplicito() {
        val ajena = almacen.crearPagina(almacen.crearCuaderno("Otro").id).id
        val antes = almacen.biblioteca
        fun rechazar(lista: List<String>, quitar: Set<String> = emptySet()) {
            assertThrows(IllegalArgumentException::class.java) { almacen.organizarPaginas(cuaderno, ids, lista, quitar) }
            assertSame(antes, almacen.biblioteca)
        }
        rechazar(ids + ids.first())
        rechazar(ids + ajena)
        rechazar(ids.drop(1))
        rechazar(ids, setOf(ids.first()))
        rechazar(ids, setOf(ajena))
    }

    @Test fun losEnlacesYLaTintaSiguenEnLaMismaHojaTrasMoverEliminarYRestaurar() {
        val origen = ids.first()
        val destino = ids.last()
        val marco = Recuadro(320f, 460f, 14f, 14f)
        val vuelta = Recuadro(90f, 260f, 10f, 10f)
        val enlace = Objeto("enlace", FECHA, marco, EnlaceInterno(destino, vuelta))
        almacen.anotar(origen, listOf(Operacion.Poner(listOf(enlace))))
        almacen.anotar(destino, listOf(Operacion.Agregar(listOf(trazo("tinta")))))
        almacen.consolidar(origen)
        almacen.consolidar(destino)
        val archivos = listOf(origen, destino).associateWith { almacen.paginaLista(it)!!.datos }
        orden.elegir(destino)
        orden.mover(0)
        guardar()
        almacen = almacenDePrueba(carpeta.root)
        fun regreso() = Conexiones(almacen.biblioteca).vueltas(destino)
        assertEquals(origen, regreso().single().hasta.paginaId)
        assertEquals(vuelta, regreso().single().marco)
        assertEquals("Álgebra · pág. 1", almacen.biblioteca.nombrePagina(destino))
        orden = OrdenPaginas(cuaderno, "Álgebra", visibles(), destino)
        orden.eliminar()
        guardar()
        assertTrue(regreso().isEmpty())
        almacen.restaurarPagina(destino)
        assertEquals(origen, regreso().single().hasta.paginaId)
        assertEquals("tinta", almacen.leerTrazos(destino).single().id)
        archivos.forEach { (id, datos) -> assertArrayEquals(datos, almacen.paginaLista(id)!!.datos) }
    }

    @Test fun trayectosLargosYBorradosMezcladosSeDeshacenSinDuplicarHojas() {
        val mil = List(1000) { "hoja-$it" }
        val edicion = OrdenPaginas(cuaderno, "Apuntes", mil, mil[500])
        val azar = kotlin.random.Random(31)
        repeat(150) { paso ->
            val desde = azar.nextInt(edicion.ids.size)
            val elegida = edicion.ids[desde]
            edicion.elegir(elegida)
            if (paso % 4 == 0) edicion.eliminar() else {
                val destino = azar.nextInt(edicion.ids.size)
                edicion.mover(destino)
                assertEquals(elegida, edicion.ids[destino])
                assertEquals(elegida, edicion.elegida)
            }
            assertEquals(edicion.ids.size, edicion.ids.distinct().size)
            assertTrue(edicion.volverA in edicion.ids)
        }
        while (edicion.puedeDeshacer) edicion.deshacer()
        assertEquals(mil, edicion.ids)
        assertEquals(mil[500], edicion.volverA)
        assertFalse(edicion.cambios)
    }

    @Test fun moverLaUnicaHojaNoHaceNadaYSePuedeRecuperarTrasQuitarla() {
        val unica = OrdenPaginas(cuaderno, "Una", listOf(ids.first()), ids.first())
        unica.mover(0)
        assertFalse(unica.puedeDeshacer)
        unica.eliminar()
        assertNull(unica.volverA)
        unica.deshacer()
        assertEquals(ids.first(), unica.volverA)
        assertFalse(unica.cambios)
    }

    @Test fun reordenarNoCambiaElPuntoDeEscrituraEnPantalla() {
        val marco = Colocacion().apply {
            ancho = 960
            alto = 1280
            origenX = -90f
            origenY = -310f
            aumento = 1.7f
        }
        fun tira() = Tira(cuaderno, orden.ids.map { FichaTira(it, 1000f, 1414f) })
        marco.poner(tira(), orden.activa)
        val punto = marco.aPagina(120f, 360f)
        orden.mover(4)
        marco.poner(tira(), orden.volverA)
        assertEquals(4, marco.indice)
        assertEquals(punto, marco.aPagina(120f, 360f))
    }
}
