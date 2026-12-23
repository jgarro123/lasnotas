package io.github.jgarro123.lasnotas

import io.github.jgarro123.lasnotas.almacen.AlmacenNotas
import io.github.jgarro123.lasnotas.almacen.Biblioteca
import io.github.jgarro123.lasnotas.almacen.Lado
import io.github.jgarro123.lasnotas.almacen.Margen
import io.github.jgarro123.lasnotas.almacen.SesionPagina
import io.github.jgarro123.lasnotas.almacen.almacenDePrueba
import io.github.jgarro123.lasnotas.almacen.poner
import io.github.jgarro123.lasnotas.almacen.texto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Cambiar de tamaño con los hilos en el peor orden: cada cola avanza solo cuando lo dice la prueba. */
class TamanosTest {
    @get:Rule val carpeta = TemporaryFolder()
    private lateinit var almacen: AlmacenNotas
    private lateinit var cuaderno: String
    private lateinit var ids: List<String>
    private val pagina = Pagina()

    private class Cola { val pasos = ArrayDeque<() -> Unit>() }
    private val disco = Cola()
    private val aparte = Cola()
    private val pantalla = Cola()
    private fun Cola.uno() = pasos.removeFirst()()
    private fun todo() {
        while (true) (listOf(disco, aparte, pantalla).firstOrNull { it.pasos.isNotEmpty() } ?: return).uno()
    }

    private val avisos = ArrayList<String>()

    private inner class CasaFalsa : Casa {
        override var biblioteca: Biblioteca? = null
        override var ocupada = false
        override fun ocupar() { ocupada = true }
        override fun liberar() { ocupada = false }
        override fun abrir() = almacen
        override fun recibir(nueva: Biblioteca) { if (nueva.revision >= biblioteca!!.revision) biblioteca = nueva }
        // Lo que hace la libreta al rehacer la tira.
        override fun recolocar() = pagina.alLevantar {
            for (hoja in pagina.cargadas.values) biblioteca!!.paginas[hoja.paginaId]?.let { hoja.margen = tamanos.margenDe(it) }
        }
        override fun avisar(texto: String) { avisos += texto }
        override fun registrar(que: String, e: Exception) = Unit
    }

    private val casa = CasaFalsa()
    private val tamanos = Tamanos(casa, { t -> disco.pasos += { t.run() } }, { t -> aparte.pasos += { t.run() } }, { pantalla.pasos += it })

    private fun leer(id: String): Hoja<Trazo> = almacen.leerPagina(id).let { p ->
        Hoja<Trazo>(id, emptyList(), SesionPagina(almacen, id, Runnable::run), 0, objetosIniciales = p.objetos, margen = p.margen)
            .also { hoja -> hoja.alVolverMargen = { tamanos.volver(pagina, hoja, it) } }
    }

    @Before fun abrir() {
        almacen = almacenDePrueba(carpeta.root)
        cuaderno = almacen.crearCuaderno("C").id
        ids = List(5) { almacen.crearPagina(cuaderno).id }
        casa.biblioteca = almacen.biblioteca
        pagina.mostrar(leer(ids[0]), Tira(cuaderno, ids.map { FichaTira(it, 1000f, 1414f) }))
    }

    private fun margen(id: String) = almacen.biblioteca.paginas.getValue(id).margen
    private fun fuera(id: String, x: Float = 1300f) = texto(id).con(Recuadro(x, 100f, 100f, 40f))
    private val hoja get() = pagina.hoja!!

    /** Todo el cuaderno con media página a la derecha, como si ya estuviera así al abrir. */
    private fun ampliado() {
        tamanos.ampliarTodas(pagina, Lado.DERECHA, 0.5f)
        todo()
        assertTrue(ids.all { margen(it) == Margen(derecha = 500f) })
    }

    @Test fun unaHojaQueSeSueltaMientrasSeMiraConservaLoSuyoDentro() {
        ampliado()
        almacen.anotar(ids[2], poner(fuera("mirada")))
        pagina.cargar(leer(ids[1]))
        pagina.cargadas.getValue(ids[1]).agregarObjeto(fuera("suelta"))

        tamanos.ampliarTodas(pagina, Lado.DERECHA, 0f)
        aparte.uno() // se miran las que no estaban en la pantalla
        pagina.descargar(pagina.cargadas.getValue(ids[1])) // y justo ahora termina de guardarse y se suelta una que sí
        todo()
        assertEquals("llega hasta lo escrito", 365f, margen(ids[1]).derecha, 0f)
        assertEquals(365f, margen(ids[2]).derecha, 0f)
        assertEquals(listOf(0f, 0f, 0f), listOf(0, 3, 4).map { margen(ids[it]).derecha })
        assertEquals("Se achicaron 5 páginas. 2 conservan espacio porque ahí hay algo escrito.", tamanos.cambioCuaderno!!.texto)
        assertFalse(casa.ocupada)
        assertNull(tamanos.revision)
    }

    @Test fun dosLadosSeguidosQuedanLosDosYSeDeshacenEnOrden() {
        tamanos.ampliar(pagina, Lado.DERECHA, 0.5f)
        assertEquals("se ve antes de que el disco conteste", 500f, hoja.margen.derecha, 0f)
        tamanos.ampliar(pagina, Lado.IZQUIERDA, 1f)
        val losDos = Margen(izquierda = 1000f, derecha = 500f)
        assertEquals(losDos, hoja.margen)
        disco.uno()
        pantalla.uno() // llega el primero con el segundo aún en camino
        assertEquals("no se vuelve atrás ni un momento", losDos, hoja.margen)
        tamanos.ampliar(pagina, Lado.ARRIBA, 0.5f)
        todo()
        assertEquals(losDos.copy(arriba = 707f), margen(ids[0]))

        repeat(3) { pagina.deshacer() } // también muy seguidos
        assertFalse(pagina.puedeDeshacer)
        todo()
        assertEquals(Margen.NADA to Margen.NADA, margen(ids[0]) to hoja.margen)
        repeat(3) { pagina.rehacer() }
        todo()
        assertEquals(losDos.copy(arriba = 707f), margen(ids[0]))
    }

    @Test fun unaBibliotecaViejaQueLlegaTardeNoPisaALaNueva() {
        val vieja = almacen.biblioteca
        tamanos.ampliar(pagina, Lado.DERECHA, 0.5f)
        pagina.apoyado() // el lápiz está escribiendo mientras contesta el disco
        disco.uno()
        val otra = almacen.crearCuaderno("Otro").id // y entretanto otra operación deja una más nueva
        casa.recibir(almacen.biblioteca)
        pantalla.uno()
        casa.recibir(vieja)
        assertTrue(otra in casa.biblioteca!!.cuadernos)
        assertEquals(500f, casa.biblioteca!!.paginas.getValue(ids[0]).margen.derecha, 0f)
        pagina.levantado()
        todo()
        assertEquals(500f, hoja.margen.derecha, 0f)
    }

    @Test fun cancelarAMitadNoEscribeNada() {
        ampliado()
        ids.drop(1).forEach { almacen.anotar(it, poner(fuera(it))) }
        val revision = almacen.biblioteca.revision
        tamanos.ampliarTodas(pagina, Lado.DERECHA, 0f)
        assertEquals(4, tamanos.revision!!.total)
        assertTrue("mientras tanto no se admite otra cosa", casa.ocupada)
        tamanos.ampliarTodas(pagina, Lado.ABAJO, 1f)
        tamanos.revision!!.cancelada = true
        todo()
        assertEquals("0 escrituras", revision, almacen.biblioteca.revision)
        assertTrue(ids.all { margen(it).derecha == 500f && hoja.margen.derecha == 500f })
        assertFalse(casa.ocupada)
        assertNull(tamanos.revision)
    }

    @Test fun loEscritoMientrasSeGuardabaNoQuedaFuera() {
        ampliado()
        tamanos.ampliar(pagina, Lado.DERECHA, 0f)
        pagina.agregarObjeto(fuera("a"))
        todo()
        assertEquals(365f, margen(ids[0]).derecha, 0f)
        assertEquals(365f, hoja.margen.derecha, 0f)
    }

    @Test fun siElDiscoFallaTodoVuelveAComoEstaba() {
        pagina.agregarObjeto(texto("antes"))
        val estorbo = File(carpeta.root, "biblioteca.json.tmp/x").apply { parentFile!!.mkdirs(); writeText("x") }
        tamanos.ampliar(pagina, Lado.DERECHA, 0.5f)
        todo()
        assertEquals(Margen.NADA to Margen.NADA, margen(ids[0]) to hoja.margen)
        assertEquals(1, avisos.size)
        pagina.deshacer()
        assertTrue("«Deshacer» va a lo anterior, no a un cambio que no ocurrió", hoja.objetos.isEmpty())
        estorbo.parentFile!!.deleteRecursively()
        tamanos.ampliar(pagina, Lado.DERECHA, 0.5f)
        todo()
        assertEquals(500f, margen(ids[0]).derecha, 0f)
    }

    @Test fun deshacerTodoElCuadernoRespetaLoEscritoYLoCambiadoDespues() {
        ampliado()
        almacen.anotar(ids[1], poner(fuera("a")))
        tamanos.ampliar(pagina, Lado.IZQUIERDA, 0.5f)
        todo()
        tamanos.deshacerTodas(pagina)
        todo()
        assertEquals("la que se cambió después se queda", Margen(izquierda = 500f, derecha = 500f), margen(ids[0]))
        assertEquals(365f, margen(ids[1]).derecha, 0f)
        assertEquals(Margen.NADA, margen(ids[2]))
        assertFalse(tamanos.cambioCuaderno!!.sePuedeDeshacer)
    }

    @Test fun siSeAbreOtroCuadernoElAvisoNoSeCuela() {
        tamanos.ampliarTodas(pagina, Lado.DERECHA, 0.5f)
        pagina.mostrar(null)
        tamanos.olvidar()
        todo()
        assertNull(tamanos.cambioCuaderno)
        assertTrue("lo pedido se guarda igual", ids.all { margen(it).derecha == 500f })
    }
}
