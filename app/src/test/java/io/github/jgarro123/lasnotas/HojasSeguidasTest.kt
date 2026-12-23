package io.github.jgarro123.lasnotas

import io.github.jgarro123.lasnotas.almacen.AlmacenNotas
import io.github.jgarro123.lasnotas.almacen.Papel
import io.github.jgarro123.lasnotas.almacen.SesionPagina
import io.github.jgarro123.lasnotas.almacen.TipoPapel
import io.github.jgarro123.lasnotas.almacen.almacenDePrueba
import io.github.jgarro123.lasnotas.almacen.texto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

/** Varias hojas cargadas a la vez: cuáles se leen, cuándo se sueltan y que nada escrito se pierda. */
class HojasSeguidasTest {
    @get:Rule val carpeta = TemporaryFolder()
    private lateinit var almacen: AlmacenNotas
    private lateinit var cuaderno: String
    private lateinit var ids: List<String>
    private val pagina = Pagina()
    private val leidas = ArrayList<String>()

    /** El hilo del disco y el de la pantalla: aquí avanzan cuando lo dice la prueba. */
    private val disco = ArrayDeque<Runnable>()
    private fun avanzar() { while (true) (disco.removeFirstOrNull() ?: return).run() }

    private lateinit var carga: CargaHojas

    @Before fun abrir() {
        almacen = almacenDePrueba(carpeta.root)
        cuaderno = almacen.crearCuaderno("Notas").id
        ids = List(6) { almacen.crearPagina(cuaderno).id }
        carga = CargaHojas(pagina, disco::addLast, { it() }) { id ->
            leidas += id
            leer(id)
        }
        val estreno = estreno()
        pagina.mostrar(leer(ids[0]), tira(estreno), estreno)
    }

    private fun leer(id: String): Hoja<Trazo> {
        val error = androidx.compose.runtime.mutableStateOf<String?>(null)
        val sesion = SesionPagina(almacen, id, disco::addLast, { error.value = it?.message })
        return Hoja(id, emptyList(), sesion, 0, error, objetosIniciales = almacen.leerPagina(id).objetos)
    }

    private fun estreno(id: String = "estreno", papel: Papel = Papel.BLANCA, antes: () -> Unit = {}): Hoja<Trazo> {
        val error = androidx.compose.runtime.mutableStateOf<String?>(null)
        val sesion = SesionPagina(almacen, id, disco::addLast, { error.value = it?.message }) {
            antes()
            almacen.estrenarPagina(id, cuaderno, papel)
        }
        return Hoja(id, emptyList(), sesion, 0, error, papel = papel)
    }

    private fun tira(estreno: Hoja<Trazo>) =
        Tira(cuaderno, (almacen.biblioteca.paginasDe(cuaderno).map { it.id } + estreno.paginaId).distinct().map { FichaTira(it, 1000f, 1414f) })

    private fun enDisco(id: String) = almacenDePrueba(carpeta.root).leerPagina(id).objetos.map { it.id }

    @Test fun seLeenDeUnaEnUnaEmpezandoPorLaMasCercana() {
        carga.ver(listOf(ids[1], ids[0], ids[2]))
        assertEquals("se pide una", 1, disco.size)
        avanzar()
        assertEquals(listOf(ids[1], ids[2]), leidas)
        assertEquals(setOf(ids[0], ids[1], ids[2], "estreno"), pagina.cargadas.keys)
    }

    @Test fun alPasarDeprisaSoloSeLeenLasDeLlegada() {
        carga.ver(listOf(ids[1]))
        carga.ver(listOf(ids[3]))
        carga.ver(listOf(ids[5]))
        avanzar()
        assertEquals(listOf(ids[1], ids[5]), leidas)
        assertEquals(setOf(ids[0], ids[5], "estreno"), pagina.cargadas.keys)
    }

    @Test fun conElLapizApoyadoNiSeLeeNiSeMuestraNada() {
        pagina.apoyado()
        carga.ver(listOf(ids[1], ids[2]))
        avanzar()
        assertEquals(emptyList<String>(), leidas)
        pagina.levantado()
        disco.removeFirst().run().also { assertEquals(listOf(ids[1]), leidas) }
        assertTrue(ids[1] in pagina.cargadas)

        pagina.apoyado() // la segunda ya se había pedido: se lee, pero no aparece hasta levantar
        avanzar()
        assertFalse(ids[2] in pagina.cargadas)
        pagina.levantado()
        assertTrue(ids[2] in pagina.cargadas)
    }

    @Test fun unaHojaEscritaSeSueltaGuardadaYVuelveIgual() {
        carga.ver(listOf(ids[0], ids[1]))
        avanzar()
        pagina.activar(pagina.cargadas.getValue(ids[1]))
        pagina.agregarObjeto(texto("a"))
        pagina.activar(pagina.cargadas.getValue(ids[0]))
        carga.ver(listOf(ids[0]))
        assertTrue("espera a que esté en el disco", ids[1] in pagina.cargadas)
        avanzar()
        assertFalse(ids[1] in pagina.cargadas)
        assertEquals(listOf("a"), enDisco(ids[1]))
        carga.ver(listOf(ids[0], ids[1]))
        avanzar()
        assertEquals(listOf("a"), pagina.cargadas.getValue(ids[1]).objetos.map { it.id })
    }

    @Test fun siSeVuelveAEscribirMientrasSeSueltaNoSeSuelta() {
        carga.ver(listOf(ids[0], ids[1]))
        avanzar()
        val otra = pagina.cargadas.getValue(ids[1])
        pagina.agregar(emptyList(), otra)
        otra.agregarObjeto(texto("a"))
        carga.ver(listOf(ids[0]))
        otra.agregarObjeto(texto("b"))
        avanzar()
        assertSame(otra, pagina.cargadas[ids[1]])
        assertEquals(listOf("a", "b"), enDisco(ids[1]))
    }

    @Test fun loQueNoSePudoGuardarNoSeSueltaYSeAvisa() {
        var lleno = true
        val nueva = estreno("otra") { if (lleno) throw IOException("Sin espacio") }
        pagina.ponerTira(tira(nueva), nueva)
        pagina.activar(nueva)
        pagina.agregarObjeto(texto("a"))
        avanzar()
        assertSame(nueva, pagina.conError)

        // Aunque ya no sea la última y quede lejos.
        val otra = estreno("mas")
        pagina.ponerTira(Tira(cuaderno, tira(nueva).hojas + FichaTira("mas", 1000f, 1414f)), otra)
        pagina.activar(pagina.cargadas.getValue(ids[0]))
        carga.ver(listOf(ids[0]))
        avanzar()
        assertSame(nueva, pagina.cargadas["otra"])

        lleno = false
        nueva.reintentar()
        avanzar()
        assertNull(pagina.conError)
        assertEquals(listOf("a"), enDisco("otra"))
        carga.ver(listOf(ids[0], ids[1]))
        avanzar()
        assertFalse("otra" in pagina.cargadas)
    }

    @Test fun laHojaDelFinalSoloExisteSiSeEscribeEnElla() {
        val negra = Papel(TipoPapel.CUADRICULA, color = Papel.BLANCO, colorHoja = 0xFF000000.toInt())
        val nueva = estreno("nueva", negra)
        pagina.ponerTira(tira(nueva), nueva)
        pagina.activar(nueva)
        nueva.consolidar()
        avanzar()
        assertNull("mirarla no la crea", almacen.biblioteca.paginas["nueva"])
        assertNull(nueva.error.value)

        pagina.agregarObjeto(texto("a"))
        pagina.agregarObjeto(texto("b"))
        nueva.consolidar()
        avanzar()
        assertEquals(ids + "nueva", almacen.biblioteca.paginasDe(cuaderno).map { it.id })
        assertEquals(listOf("a", "b"), enDisco("nueva"))
        assertEquals(negra, almacen.biblioteca.papelDe(almacen.biblioteca.paginas.getValue("nueva")))
        almacen.estrenarPagina("nueva", cuaderno, Papel.BLANCA)
        assertEquals("no se crea dos veces", 7, almacen.biblioteca.paginasDe(cuaderno).size)
    }

    @Test fun alApoyarEnOtraHojaDeshacerActuaEnEllaYLaInterfazSeEnteraDespues() {
        pagina.agregarObjeto(texto("a"))
        assertTrue(pagina.puedeDeshacer)
        carga.ver(listOf(ids[0], ids[1]))
        avanzar()
        val antes = pagina.revision
        pagina.apoyado()
        pagina.activar(pagina.cargadas.getValue(ids[1]))
        assertEquals(ids[1], pagina.hoja?.paginaId)
        assertEquals("la barra no se rehace con el lápiz apoyado", antes to true, pagina.revision to pagina.puedeDeshacer)
        pagina.levantado()
        assertFalse(pagina.puedeDeshacer)
        pagina.agregarObjeto(texto("b"))
        pagina.deshacer()
        assertEquals(listOf("a"), pagina.cargadas.getValue(ids[0]).objetos.map { it.id })
        assertEquals(0, pagina.hoja!!.objetos.size)
    }

    @Test fun llegarALoInsertadoConservaLasHojasAbiertasYSuDeshacer() {
        val activa = pagina.hoja!!
        pagina.agregarObjeto(texto("a"))
        avanzar()
        val nueva = almacen.crearPagina(cuaderno, 1).id
        pagina.ponerTira(tira(pagina.estreno!!), pagina.estreno!!)
        assertSame("nada se mueve al cambiar la tira", activa, pagina.hoja)
        pagina.llegar(leer(nueva))
        assertEquals(nueva, pagina.hoja?.paginaId)
        assertSame(activa, pagina.cargadas[ids[0]])
        carga.ver(listOf(nueva, ids[0], ids[1]))
        avanzar()
        assertEquals("solo se lee la vecina que faltaba", listOf(ids[1]), leidas)
        pagina.saltar(activa)
        assertTrue(pagina.puedeDeshacer)
        pagina.deshacer()
        avanzar()
        assertEquals(emptyList<String>(), enDisco(ids[0]))
    }

    @Test fun loLeidoParaOtroCuadernoNoSeCuela() {
        carga.ver(listOf(ids[1]))
        pagina.mostrar(leer(ids[4]))
        avanzar()
        assertEquals(setOf(ids[4]), pagina.cargadas.keys)
        carga.ver(emptyList())
        pagina.mostrar(null)
        assertTrue(pagina.cargadas.isEmpty())
    }

    @Test fun unaHojaQueNoSeLeeNoImpideVerLasDemas() {
        val mala = CargaHojas(pagina, disco::addLast, { it() }) { if (it == ids[1]) null else leer(it) }
        mala.ver(listOf(ids[1], ids[2]))
        avanzar()
        assertEquals(setOf(ids[1]), pagina.ilegibles)
        assertNotNull(pagina.cargadas[ids[2]])
    }

    @Test fun aUnaImportadaSinContenidoSeLeDiceQueHacerYVuelveAlImportar() {
        var llego = false
        val otra = CargaHojas(pagina, disco::addLast, { it() }) { id ->
            if (id == ids[1] && !llego) null.also { pagina.faltaSuContenido(id) } else if (id == ids[2]) null else leer(id)
        }
        otra.ver(listOf(ids[1], ids[2]))
        avanzar()
        assertTrue("paquete" in pagina.porQueNoSeLee(ids[1]))
        assertTrue("sigue guardado" in pagina.porQueNoSeLee(ids[2]))
        llego = true
        pagina.volverAMirar()
        otra.seguir() // sin otro ver: el lienzo mira las mismas hojas y no avisa
        avanzar()
        assertNotNull(pagina.cargadas[ids[1]])
        assertEquals(setOf(ids[2]), pagina.ilegibles)
    }
}
