package io.github.jgarro123.lasnotas

import io.github.jgarro123.lasnotas.almacen.TrazoGuardado
import io.github.jgarro123.lasnotas.almacen.SesionPagina
import io.github.jgarro123.lasnotas.almacen.almacenDePrueba
import io.github.jgarro123.lasnotas.almacen.texto
import io.github.jgarro123.lasnotas.almacen.trazo
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Escribe con una hoja y comprueba qué queda en el disco al volver a abrirlo. */
class HojaTest {
    @get:Rule val carpeta = TemporaryFolder()
    private lateinit var paginaId: String

    private class Letra(
        override val id: String,
        private val original: TrazoGuardado? = null,
        override val seGuarda: Boolean = true,
    ) : Guardable {
        override val ordenGuardado get() = original?.orden
        override fun aGuardado(orden: Long) = original ?: trazo(id, orden)
    }

    @Before fun crear() {
        val almacen = almacenDePrueba(carpeta.root)
        paginaId = almacen.crearPagina(almacen.crearCuaderno("Notas").id).id
    }

    private fun abrir(): Hoja<Letra> {
        val almacen = almacenDePrueba(carpeta.root, prefijo = "otro")
        val contenido = almacen.leerPagina(paginaId)
        val guardados = contenido.trazos
        return Hoja(
            paginaId, guardados.map { Letra(it.id, it) }, SesionPagina(almacen, paginaId, Runnable::run),
            (guardados.maxOfOrNull { it.orden } ?: -1) + 1, objetosIniciales = contenido.objetos,
        )
    }

    private fun objetosEnDisco() = almacenDePrueba(carpeta.root).leerPagina(paginaId).objetos.map { it.id to it.marco!!.centroX }

    private fun Hoja<Letra>.escribir(vararg ids: String) = ids.forEach { agregar(listOf(Letra(it))) }
    private fun Hoja<Letra>.borrarId(vararg ids: String) = borrar(trazos.filter { it.id in ids }.toSet())
    private fun enDisco() = almacenDePrueba(carpeta.root).leerTrazos(paginaId).map { it.id }

    @Test fun loEscritoSigueAlReabrirSinHaberCerrado() {
        abrir().escribir("a", "b")
        assertEquals(listOf("a", "b"), enDisco())
        abrir().escribir("c")
        assertEquals(listOf("a", "b", "c"), enDisco())
    }

    @Test fun deshacerYRehacerTambienSeGuardan() {
        val hoja = abrir()
        hoja.escribir("a", "b")
        hoja.deshacer()
        assertEquals(listOf("a"), enDisco())
        hoja.rehacer()
        assertEquals(listOf("a", "b"), enDisco())
    }

    @Test fun deshacerUnBorradoLoDevuelveASuLugarEnElDisco() {
        abrir().apply { escribir("a", "b"); consolidar() }
        val hoja = abrir()
        hoja.escribir("c", "d")
        hoja.borrarId("a", "c")
        assertEquals(listOf("b", "d"), enDisco())
        hoja.deshacer()
        assertEquals(listOf("a", "b", "c", "d"), enDisco())
        assertEquals(hoja.trazos.map { it.id }, enDisco())
    }

    @Test fun losTrazosDePruebaNoLleganAlDisco() {
        val hoja = abrir()
        hoja.agregar(listOf(Letra("prueba", seGuarda = false)))
        hoja.escribir("a")
        hoja.borrarId("prueba")
        hoja.deshacer()
        assertEquals(listOf("prueba", "a"), hoja.trazos.map { it.id })
        assertEquals(listOf("a"), enDisco())
    }

    @Test fun trazosYObjetosSeDeshacenEnElOrdenEnQueSeHicieron() {
        val hoja = abrir()
        hoja.escribir("a")
        hoja.agregarObjeto(texto("t"))
        hoja.escribir("b")
        val puesto = hoja.objetos.single()
        hoja.cambiarObjeto(puesto, puesto.con(marco = puesto.marco!!.copy(centroX = 7f)))
        assertEquals(listOf("t" to 7f), objetosEnDisco())
        hoja.deshacer()
        assertEquals(listOf("t" to 300f), objetosEnDisco())
        assertEquals(listOf("a", "b"), enDisco())
        hoja.deshacer()
        assertEquals(listOf("a"), enDisco())
        hoja.deshacer()
        assertEquals(emptyList<Any>(), objetosEnDisco())
        repeat(3) { hoja.rehacer() }
        assertEquals(false, hoja.puedeRehacer)
        assertEquals(listOf("t" to 7f), objetosEnDisco())
        assertEquals(listOf("a", "b"), enDisco())
    }

    @Test fun unPasoNuevoOlvidaLoDeshechoAunqueSeaDeOtraClase() {
        val hoja = abrir()
        hoja.agregarObjeto(texto("t"))
        hoja.agregarObjeto(texto("u"))
        hoja.deshacer()
        hoja.escribir("a")
        assertEquals(false, hoja.puedeRehacer)
        hoja.deshacer()
        hoja.deshacer()
        hoja.rehacer()
        hoja.rehacer()
        assertEquals(listOf("t"), hoja.objetos.map { it.id })
        assertEquals(listOf("t" to 300f), objetosEnDisco())
        assertEquals(listOf("a"), enDisco())
    }

    @Test fun borrarYTraerAlFrenteTambienSeDeshacen() {
        abrir().apply { agregarObjeto(texto("t")); agregarObjeto(texto("u")); consolidar() }
        val hoja = abrir()
        hoja.traerAlFrente(hoja.objetos.first { it.id == "t" })
        assertEquals(listOf("u", "t"), objetosEnDisco().map { it.first })
        hoja.borrarObjeto(hoja.objetos.first { it.id == "u" })
        assertEquals(listOf("t"), objetosEnDisco().map { it.first })
        hoja.deshacer()
        hoja.deshacer()
        assertEquals(listOf("t", "u"), objetosEnDisco().map { it.first })
    }

    @Test fun loBloqueadoNoCambiaHastaDesbloquearlo() {
        val hoja = abrir()
        hoja.agregarObjeto(texto("t"))
        hoja.agregarObjeto(texto("u"))
        fun u() = hoja.objetos.first { it.id == "u" }
        hoja.cambiarObjeto(u(), u().con(bloqueado = true))
        val pasos = hoja.cambios
        hoja.cambiarObjeto(u(), u().con(marco = u().marco!!.copy(centroX = 7f)))
        hoja.enviarAtras(u())
        hoja.borrarObjeto(u())
        assertEquals(pasos, hoja.cambios) // tampoco dejan pasos vacíos en «Deshacer»
        assertEquals(listOf("t" to 300f, "u" to 300f), objetosEnDisco())
        hoja.cambiarObjeto(u(), u().con(bloqueado = false))
        hoja.enviarAtras(u())
        assertEquals(listOf("u", "t"), objetosEnDisco().map { it.first })
        repeat(3) { hoja.deshacer() }
        assertEquals(false, u().bloqueado)
        assertEquals(listOf("t", "u"), objetosEnDisco().map { it.first })
    }

    @Test fun loReemplazadoQuedaEnSuLugarTambienAlReabrir() {
        abrir().apply { escribir("a", "b", "c"); consolidar() }
        val hoja = abrir() // «b» viene del disco: su reemplazo debe heredar el orden guardado
        hoja.escribir("d")
        hoja.reemplazar(mapOf(hoja.trazos[1] to listOf(Letra("b1"), Letra("b2")), hoja.trazos[3] to listOf(Letra("D"))))
        assertEquals(listOf("a", "b1", "b2", "c", "D"), enDisco())
        hoja.deshacer()
        assertEquals(listOf("a", "b", "c", "d"), enDisco())
        hoja.rehacer()
        assertEquals(listOf("a", "b1", "b2", "c", "D"), enDisco())
    }
}
