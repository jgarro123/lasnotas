package io.github.jgarro123.lasnotas

import io.github.jgarro123.lasnotas.almacen.TrazoGuardado
import io.github.jgarro123.lasnotas.almacen.SesionPagina
import io.github.jgarro123.lasnotas.almacen.almacenDePrueba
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
        val guardados = almacen.leerTrazos(paginaId)
        return Hoja(
            paginaId, guardados.map { Letra(it.id, it) }, SesionPagina(almacen, paginaId, Runnable::run),
            (guardados.maxOfOrNull { it.orden } ?: -1) + 1,
        )
    }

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
