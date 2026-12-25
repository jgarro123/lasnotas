package io.github.jgarro123.lasnotas

import io.github.jgarro123.lasnotas.almacen.AlmacenNotas
import io.github.jgarro123.lasnotas.almacen.Papel
import io.github.jgarro123.lasnotas.almacen.SesionPagina
import io.github.jgarro123.lasnotas.almacen.TrazoGuardado
import io.github.jgarro123.lasnotas.almacen.almacenDePrueba
import io.github.jgarro123.lasnotas.almacen.enlace
import io.github.jgarro123.lasnotas.almacen.imagen
import io.github.jgarro123.lasnotas.almacen.trazo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

/** Lo que pasa de una hoja a otra está siempre en una sola, se deshaga desde donde se deshaga. */
class TrasladoTest {
    @get:Rule val carpeta = TemporaryFolder()
    private lateinit var almacen: AlmacenNotas
    private lateinit var cuaderno: String
    private lateinit var a: Hoja<Letra>
    private lateinit var b: Hoja<Letra>

    /** El hilo del disco: avanza cuando lo dice la prueba. */
    private val disco = ArrayDeque<Runnable>()
    private fun avanzar() { while (true) (disco.removeFirstOrNull() ?: return).run() }

    private class Letra(override val id: String, private val original: TrazoGuardado? = null) : Guardable {
        override val seGuarda get() = true
        override val ordenGuardado get() = original?.orden
        override fun aGuardado(orden: Long) = original ?: trazo(id, orden)
    }

    @Before fun abrir() {
        almacen = almacenDePrueba(carpeta.root)
        cuaderno = almacen.crearCuaderno("Notas").id
        a = hoja(almacen.crearPagina(cuaderno).id)
        b = hoja(almacen.crearPagina(cuaderno).id)
        a.escribir("x", "y", "z")
        b.escribir("m")
        avanzar()
    }

    private fun hoja(id: String) = Hoja<Letra>(id, emptyList(), SesionPagina(almacen, id, disco::addLast), 0)
    private fun Hoja<Letra>.escribir(vararg ids: String) = ids.forEach { agregar(listOf(Letra(it))) }
    private fun Hoja<Letra>.ids() = trazos.map { it.id }
    private fun Hoja<Letra>.enDisco() = almacenDePrueba(carpeta.root).leerTrazos(paginaId).map { it.id }

    /** Pasa «x» e «y», que allí se llaman «x2» e «y2». */
    private fun pasar(origen: Hoja<Letra> = a, destino: Hoja<Letra> = b): Traslado<Letra> {
        val t = Traslado(origen.paginaId, origen.trazos.filter { it.id in setOf("x", "y") }, destino.paginaId, listOf(Letra("x2"), Letra("y2")))
        pasar(t, origen, destino)
        return t
    }

    private fun buscar(id: String) = listOf(a, b).find { it.paginaId == id }
    private fun Hoja<Letra>.atras() = volver(atras = true, ::buscar)
    private fun Hoja<Letra>.adelante() = volver(atras = false, ::buscar)

    private fun quedan(enA: String, enB: String) {
        assertEquals(enA, a.ids().joinToString(" "))
        assertEquals(enB, b.ids().joinToString(" "))
        avanzar()
        assertEquals(a.ids().toSet(), a.enDisco().toSet())
        assertEquals(b.ids().toSet(), b.enDisco().toSet())
    }

    @Test fun unSoloDeshacerLoDevuelveDesdeCualquieraDeLasDos() {
        pasar()
        quedan("z", "m x2 y2")
        assertSame(a, b.atras())
        quedan("x y z", "m")
        assertSame(a, b.adelante())
        quedan("z", "m x2 y2")
        assertSame(b, a.atras())
        quedan("x y z", "m")
        // Lo deshecho en una se puede rehacer en la otra.
        assertSame(a, b.adelante())
        quedan("z", "m x2 y2")
        // Y antes del traslado, cada hoja sigue con lo suyo.
        b.atras()
        assertNull(b.atras())
        quedan("x y z", "")
        a.atras()
        quedan("x y", "")
    }

    @Test fun siDespuesSeEscribioEnLaOtraTampocoSePierdeNiSeRepite() {
        pasar()
        a.escribir("w")
        b.atras()
        quedan("z w x y", "m")
        b.adelante()
        quedan("z w", "m x2 y2")
        b.atras()
        quedan("z w x y", "m")
        // En la hoja donde volvieron, deshacer hasta el principio también cuadra.
        while (a.puedeDeshacer) {
            a.atras()
            val aqui = a.ids().count { it in setOf("x", "y") }
            val alli = b.ids().count { it in setOf("x2", "y2") }
            assertTrue("$aqui y $alli", aqui == 0 || alli == 0)
        }
        while (a.puedeRehacer) a.adelante()
        val enA = a.ids().filter { it in setOf("x", "y") }.size
        assertEquals(2, enA + b.ids().filter { it in setOf("x2", "y2") }.size)
        avanzar()
        assertEquals(a.ids().toSet(), a.enDisco().toSet())
        assertEquals(b.ids().toSet(), b.enDisco().toSet())
    }

    @Test fun deshacerDesdeElOrigenQuitaLoDelDestinoAunqueSeHayaEscritoAlli() {
        pasar()
        b.escribir("n")
        a.atras()
        quedan("x y z", "m n")
        a.adelante()
        quedan("z", "m x2 y2 n")
    }

    @Test fun loQueSeCambioDespuesSeQueda() {
        pasar()
        val x2 = b.trazos.first { it.id == "x2" }
        b.reemplazar(mapOf(x2 to listOf(Letra("X"))))
        a.atras() // «X» ya es otra cosa: antes repetido que perdido
        quedan("x y z", "m X")
    }

    @Test fun enElDiscoPrimeroApareceYLuegoDesaparece() {
        pasar()
        disco.removeFirst().run()
        assertEquals(listOf("m", "x2", "y2"), b.enDisco())
        assertEquals(listOf("x", "y", "z"), a.enDisco())
        avanzar()
        assertEquals(listOf("z"), a.enDisco())

        b.atras()
        disco.removeFirst().run()
        assertEquals(setOf("x", "y", "z"), a.enDisco().toSet())
        assertEquals(listOf("m", "x2", "y2"), b.enDisco())
        avanzar()
        assertEquals(listOf("m"), b.enDisco())
    }

    @Test fun siElDestinoNoSePuedeGuardarElOrigenNoBorraNada() {
        var lleno = true
        val errores = HashMap<String, String?>()
        b = Hoja("estreno", emptyList(), SesionPagina(almacen, "estreno", disco::addLast, { errores["b"] = it?.message }) {
            if (lleno) throw IOException("Sin espacio")
            almacen.estrenarPagina("estreno", cuaderno, Papel.BLANCA)
        }, 0)
        a = Hoja(a.paginaId, a.trazos.toList(), SesionPagina(almacen, a.paginaId, disco::addLast, { errores["a"] = it?.message }), 9)
        pasar()
        avanzar()
        assertEquals(setOf("x", "y", "z"), a.enDisco().toSet())
        assertTrue(errores["a"] != null && errores["b"] != null)
        // Deshacer sin haber podido guardar: cada una espera a la otra, y al volver el espacio las dos terminan.
        b.atras()
        avanzar()
        assertEquals(setOf("x", "y", "z"), a.enDisco().toSet())
        lleno = false
        a.reintentar()
        b.reintentar()
        a.reintentar()
        avanzar()
        assertEquals(mapOf("a" to null, "b" to null), errores)
        quedan("x y z", "")
        b.adelante()
        quedan("z", "x2 y2")
    }

    @Test fun siNoSePuedenPrepararParaElDestinoElOrigenNoBorraNada() {
        val rota = object : Guardable {
            override val id = "rota"
            override val seGuarda = true
            override val ordenGuardado: Long? = null
            override fun aGuardado(orden: Long): TrazoGuardado = throw IllegalStateException("No se pudo preparar")
        }
        val origen = SesionPagina(almacen, a.paginaId, disco::addLast)
        val destino = SesionPagina(almacen, b.paginaId, disco::addLast)
        destino.cambiar(emptyList()) { listOf(rota.aGuardado(0)) }
        origen.cambiar(listOf("x", "y"), despuesDe = destino) { emptyList() }
        avanzar()
        assertEquals(setOf("x", "y", "z"), a.enDisco().toSet())
        assertEquals(listOf("m"), b.enDisco())
        // Lo que sí llega después se quita como siempre.
        destino.cambiar(emptyList()) { listOf(trazo("x2")) }
        origen.cambiar(listOf("x"), despuesDe = destino) { emptyList() }
        avanzar()
        assertEquals(setOf("y", "z"), a.enDisco().toSet())
        assertEquals(listOf("m", "x2"), b.enDisco())
    }

    /** Se cortó en un cuaderno y se pegó en otro: la hoja de origen ya no está cargada, pero se sigue guardando en ella. */
    @Test fun desdeUnCuadernoYaCerradoTambienEsUnSoloPaso() {
        val t = Traslado(a.paginaId, a.trazos.filter { it.id != "z" }, b.paginaId, listOf(Letra("x2"), Letra("y2")), desdeFuera = a)
        pasar(t, a, b)
        a.consolidar()
        quedan("z", "m x2 y2")
        assertSame(a, b.volver(atras = true) { null })
        a.consolidar()
        quedan("x y z", "m")
        assertSame(a, b.volver(atras = false) { null })
        quedan("z", "m x2 y2")
    }

    @Test fun quitarLoQueYaNoEstaEnElDiscoNoHaceDano() {
        val vieja = a // la que quedó al cerrar el cuaderno
        val cortados = vieja.trazos.filter { it.id != "z" }
        val leidos = almacen.leerTrazos(a.paginaId)
        val otraVez = Hoja(a.paginaId, leidos.map { Letra(it.id, it) }, SesionPagina(almacen, a.paginaId, disco::addLast), 9)
        otraVez.borrar(otraVez.trazos.filter { it.id == "x" }.toSet())
        otraVez.escribir("w")
        avanzar()
        pasar(Traslado(a.paginaId, cortados, b.paginaId, listOf(Letra("x2"), Letra("y2")), desdeFuera = vieja), vieja, b)
        avanzar()
        assertEquals("lo escrito después sigue", listOf("z", "w"), a.enDisco())
        assertEquals(listOf("m", "x2", "y2"), b.enDisco())
    }

    @Test fun mientrasSePuedaDeshacerLaOtraHojaNoSeSuelta() {
        assertEquals(emptySet<String>(), a.parejas)
        pasar()
        assertEquals(setOf(b.paginaId), a.parejas)
        assertEquals(setOf(a.paginaId), b.parejas)
        b.atras()
        assertEquals(setOf(a.paginaId), b.parejas)
        b.escribir("n") // ya no se puede rehacer
        assertEquals(emptySet<String>(), b.parejas)
    }

    private fun Hoja<Letra>.objetosEnDisco() = almacenDePrueba(carpeta.root).leerPagina(paginaId).objetos.map { it.id }

    /** Los trazos de cada hoja no cambian nunca: solo pasa el objeto. */
    private fun objetoEn(enA: String, enB: String) {
        assertEquals(enA, a.objetos.joinToString(" ") { it.id })
        assertEquals(enB, b.objetos.joinToString(" ") { it.id })
        avanzar()
        assertEquals(a.objetos.map { it.id }.toSet(), a.objetosEnDisco().toSet())
        assertEquals(b.objetos.map { it.id }.toSet(), b.objetosEnDisco().toSet())
        quedan("x y z", "m")
    }

    private fun pasarObjeto() {
        a.agregarObjeto(enlace("o", "nota-1"))
        b.agregarObjeto(imagen("foto"))
        avanzar()
        val viejo = a.objetos.single()
        val t = Traslado(a.paginaId, emptyList<Letra>(), b.paginaId, emptyList(), objeto = viejo to b.encimaDeTodos(viejo.conId("o2")))
        pasar(t, a, b)
    }

    @Test fun unObjetoTambienPasaYVuelveConUnSoloDeshacer() {
        pasarObjeto()
        assertEquals("encima de lo que había", 1L, b.objetos.last().orden)
        assertEquals(setOf(b.paginaId), a.parejas)
        objetoEn("", "foto o2")
        assertSame(a, b.atras())
        objetoEn("o", "foto")
        assertSame(a, b.adelante())
        objetoEn("", "foto o2")
        assertSame(b, a.atras())
        objetoEn("o", "foto")
        assertSame(b, a.adelante())
        objetoEn("", "foto o2")
        // Moverlo un poco allí y arrepentirse de todo, paso a paso.
        val puesto = b.objetos.last()
        b.cambiarObjeto(puesto, puesto.con(puesto.marco!!.copy(centroY = 900f)))
        assertNull(b.atras())
        assertSame(a, b.atras())
        objetoEn("o", "foto")
    }

    @Test fun deshacerDesdeElOrigenQuitaElObjetoDelDestinoAunqueSeHayaPuestoOtro() {
        pasarObjeto()
        b.agregarObjeto(imagen("otra"))
        assertSame(b, a.atras())
        objetoEn("o", "foto otra")
        assertSame(b, a.adelante())
        objetoEn("", "foto o2 otra")
    }

    @Test fun unObjetoApareceEnElDiscoAntesDeDesaparecer() {
        pasarObjeto()
        disco.removeFirst().run()
        assertEquals(listOf("foto", "o2"), b.objetosEnDisco())
        assertEquals(listOf("o"), a.objetosEnDisco())
        avanzar()
        assertEquals(emptyList<String>(), a.objetosEnDisco())
        b.atras()
        disco.removeFirst().run()
        assertEquals(listOf("o"), a.objetosEnDisco())
        assertEquals(listOf("foto", "o2"), b.objetosEnDisco())
        avanzar()
        assertEquals(listOf("foto"), b.objetosEnDisco())
    }

    @Test fun siElDestinoNoSePuedeGuardarElObjetoSigueEnElOrigen() {
        var lleno = true
        b = Hoja("estreno", emptyList(), SesionPagina(almacen, "estreno", disco::addLast) {
            if (lleno) throw IOException("Sin espacio")
            almacen.estrenarPagina("estreno", cuaderno, Papel.BLANCA)
        }, 0)
        a.agregarObjeto(enlace("o", "nota-1"))
        avanzar()
        val viejo = a.objetos.single()
        pasar(Traslado(a.paginaId, emptyList<Letra>(), b.paginaId, emptyList(), objeto = viejo to b.encimaDeTodos(viejo.conId("o2"))), a, b)
        avanzar()
        assertEquals(listOf("o"), a.objetosEnDisco())
        lleno = false
        b.reintentar()
        a.reintentar()
        avanzar()
        assertEquals(emptyList<String>(), a.objetosEnDisco())
        assertEquals(listOf("o2"), b.objetosEnDisco())
    }

    @Test fun sinLaOtraHojaNoSeDeshaceNada() {
        pasar()
        assertNull(b.volver(atras = true) { null })
        quedan("z", "m x2 y2")
        assertTrue(b.puedeDeshacer)
    }
}
