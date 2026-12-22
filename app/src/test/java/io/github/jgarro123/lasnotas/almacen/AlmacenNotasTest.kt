package io.github.jgarro123.lasnotas.almacen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.Executor

class AlmacenNotasTest {
    @get:Rule
    val temporal = TemporaryFolder()
    private val raiz get() = File(temporal.root, "notas")
    private lateinit var almacen: AlmacenNotas

    @Before
    fun abrir() {
        almacen = almacenDePrueba(raiz)
    }

    private fun reabrir() = almacenDePrueba(raiz, prefijo = "otro").also { almacen = it }
    private fun ids(paginaId: String) = almacen.leerTrazos(paginaId).map { it.id }
    private fun archivo(paginaId: String) = File(raiz, "paginas/$paginaId.json.gz")
    private fun diario(paginaId: String) = File(raiz, "paginas/$paginaId.diario")
    private fun nuevaPagina() = almacen.crearPagina(almacen.crearCuaderno("Uno").id).id

    // --- Carpetas ---

    @Test
    fun `las fichas siguen ahi al reabrir`() {
        val carpeta = almacen.crearCarpeta("  Estudio ")
        val cuaderno = almacen.crearCuaderno("Física", carpeta.id)
        almacen.crearPagina(cuaderno.id)
        almacen.renombrarCuaderno(cuaderno.id, "Química")
        val antes = almacen.biblioteca
        reabrir()
        assertEquals(antes, almacen.biblioteca)
        assertEquals("Estudio", almacen.biblioteca.carpetas.getValue(carpeta.id).nombre)
        val leido = almacen.biblioteca.cuadernos.getValue(cuaderno.id)
        assertEquals(listOf("Química", 2, cuaderno.creadoEn), listOf(leido.nombre, leido.version, leido.creadoEn))
        assertTrue(leido.actualizadoEn > leido.creadoEn)
    }

    @Test
    fun `no acepta nombres vacios ni una carpeta dentro de si misma`() {
        val a = almacen.crearCarpeta("A").id
        val b = almacen.crearCarpeta("B", a).id
        assertThrows(IllegalArgumentException::class.java) { almacen.crearCarpeta("  ") }
        assertThrows(IllegalArgumentException::class.java) { almacen.moverCarpeta(a, b) }
        assertThrows(IllegalArgumentException::class.java) { almacen.moverCarpeta(a, a) }
        almacen.moverCarpeta(b, null)
        almacen.moverCarpeta(a, b)
        assertEquals(listOf("A", "B"), almacen.biblioteca.ruta(a).map { it.nombre })
    }

    @Test
    fun `borrar una carpeta oculta su contenido y restaurarla lo devuelve`() {
        val carpeta = almacen.crearCarpeta("A").id
        val cuaderno = almacen.crearCuaderno("C", carpeta)
        almacen.borrarCarpeta(carpeta)
        assertFalse(almacen.biblioteca.visible(cuaderno))
        assertEquals(listOf(carpeta), almacen.biblioteca.papelera.map { it.id })
        assertTrue(almacen.biblioteca.carpetasEn(null).isEmpty())
        assertThrows(IllegalArgumentException::class.java) { almacen.crearPagina(cuaderno.id) }
        almacen.restaurarCarpeta(carpeta)
        assertTrue(almacen.biblioteca.visible(cuaderno))
    }

    @Test
    fun `lo restaurado va a la raiz si su carpeta sigue en la papelera`() {
        val carpeta = almacen.crearCarpeta("A").id
        val cuaderno = almacen.crearCuaderno("C", carpeta).id
        almacen.borrarCuaderno(cuaderno)
        almacen.borrarCarpeta(carpeta)
        almacen.restaurarCuaderno(cuaderno)
        assertEquals(listOf(cuaderno), almacen.biblioteca.cuadernosEn(null).map { it.id })
    }

    @Test
    fun `las paginas se insertan, se mueven y se borran conservando el orden`() {
        val uno = almacen.crearCuaderno("Uno").id
        val dos = almacen.crearCuaderno("Dos").id
        val a = almacen.crearPagina(uno).id
        val c = almacen.crearPagina(uno).id
        val b = almacen.crearPagina(uno, 1).id
        fun orden(cuaderno: String) = almacen.biblioteca.paginasDe(cuaderno).map { it.id }
        assertEquals(listOf(a, b, c), orden(uno))
        almacen.moverPagina(c, uno, 0)
        assertEquals(listOf(c, a, b), orden(uno))
        almacen.moverPagina(a, dos)
        assertEquals(listOf(c, b), orden(uno))
        assertEquals(listOf(a), orden(dos))
        almacen.borrarPagina(c)
        assertEquals(listOf(b), orden(uno))
        almacen.restaurarPagina(c)
        assertEquals(listOf(c, b), orden(uno))
    }

    // --- Trazos ---

    @Test
    fun `lo anotado se lee sin consolidar y tras reabrir`() {
        val p = nuevaPagina()
        almacen.anotar(p, agregar(trazo("a", 0), trazo("b", 1)))
        almacen.anotar(p, quitar("a"))
        assertEquals(listOf("b"), ids(p))
        reabrir()
        assertEquals(listOf("b"), ids(p))
        assertFalse(diario(p).exists())
        assertEquals(1, almacen.biblioteca.paginas.getValue(p).versionContenido)
    }

    @Test
    fun `deshacer un borrado devuelve el trazo a su lugar`() {
        val p = nuevaPagina()
        almacen.anotar(p, agregar(trazo("a", 0), trazo("b", 1), trazo("c", 2)))
        almacen.consolidar(p)
        almacen.anotar(p, quitar("b"))
        almacen.consolidar(p)
        almacen.anotar(p, agregar(trazo("b", 1)))
        assertEquals(listOf("a", "b", "c"), ids(p))
    }

    @Test
    fun `una linea a medias no estropea ni lo anterior ni lo siguiente`() {
        val p = nuevaPagina()
        almacen.anotar(p, agregar(trazo("a", 0)))
        diario(p).appendText("deadbeef {\"op\":\"agre")
        almacen.anotar(p, agregar(trazo("b", 1)))
        assertEquals(listOf("a", "b"), ids(p))
        almacen.consolidar(p)
        assertEquals(listOf("a", "b"), ids(p))
        // Lo ilegible se aparta, no se borra.
        assertTrue(File(raiz, "paginas/$p.diario.danado-1").exists())
    }

    @Test
    fun `repetir el diario tras un corte no duplica nada`() {
        val p = nuevaPagina()
        almacen.anotar(p, agregar(trazo("a", 0), trazo("b", 1)))
        almacen.anotar(p, quitar("a"))
        val copia = diario(p).readBytes()
        almacen.consolidar(p)
        diario(p).writeBytes(copia) // como si se apagara antes de quitar el diario
        reabrir()
        assertEquals(listOf("b"), ids(p))
    }

    @Test
    fun `consolidar sin cambios no crea una version nueva`() {
        val p = nuevaPagina()
        almacen.anotar(p, agregar(trazo("a")))
        almacen.consolidar(p)
        val antes = almacen.biblioteca
        almacen.consolidar(p)
        assertEquals(antes, almacen.biblioteca)
    }

    // --- Daños ---

    @Test
    fun `una pagina danada no se sobrescribe ni impide abrir las demas`() {
        val mala = nuevaPagina()
        val buena = almacen.crearPagina(almacen.biblioteca.paginas.getValue(mala).cuadernoId).id
        almacen.anotar(mala, agregar(trazo("a")))
        almacen.consolidar(mala)
        archivo(mala).writeText("basura")
        almacen.anotar(mala, agregar(trazo("b")))
        almacen.anotar(buena, agregar(trazo("c")))
        reabrir()
        assertEquals(1, almacen.avisos.size)
        assertEquals("basura", archivo(mala).readText())
        assertTrue(diario(mala).exists())
        assertEquals(listOf("c"), ids(buena))
    }

    @Test
    fun `si la biblioteca se dana usa la anterior y rescata las paginas que falten`() {
        val p = nuevaPagina()
        almacen.anotar(p, agregar(trazo("a")))
        val biblioteca = File(raiz, "biblioteca.json")
        biblioteca.writeText("{")
        reabrir() // la anterior ya tenía el cuaderno, pero no la página
        assertEquals(listOf("a"), ids(p))
        assertEquals("Recuperadas", almacen.biblioteca.cuadernos.getValue(almacen.biblioteca.paginas.getValue(p).cuadernoId).nombre)
        assertEquals("{", File(raiz, "biblioteca.json.danado-1").readText())
        assertTrue(almacen.biblioteca.cuadernos.values.any { it.nombre == "Uno" })
    }

    @Test
    fun `sin ninguna biblioteca se rescatan todas las paginas`() {
        val p = nuevaPagina()
        almacen.anotar(p, agregar(trazo("a")))
        almacen.consolidar(p)
        raiz.listFiles()!!.filter { it.isFile }.forEach { it.delete() }
        reabrir()
        assertEquals(listOf("a"), ids(p))
    }

    @Test
    fun `una biblioteca mas nueva que la app queda intacta`() {
        nuevaPagina()
        val archivo = File(raiz, "biblioteca.json")
        archivo.writeText("""{"formato":99}""")
        assertThrows(VersionMasNueva::class.java) { reabrir() }
        assertEquals("""{"formato":99}""", archivo.readText())
    }

    @Test
    fun `los temporales de un corte se limpian`() {
        nuevaPagina()
        val resto = File(raiz, "biblioteca.json.tmp").apply { writeText("a medias") }
        reabrir()
        assertFalse(resto.exists())
        assertTrue(almacen.avisos.isEmpty())
    }

    @Test
    fun `si no se puede guardar, la memoria no se adelanta al disco`() {
        almacen.crearCarpeta("A")
        val antes = almacen.biblioteca
        val estorbo = File(raiz, "biblioteca.json.tmp/x").apply { parentFile!!.mkdirs(); writeText("x") }
        assertThrows(java.io.IOException::class.java) { almacen.crearCarpeta("B") }
        assertEquals(antes, almacen.biblioteca)
        estorbo.parentFile!!.deleteRecursively()
        almacen.crearCarpeta("B")
        assertEquals(2, reabrir().biblioteca.carpetas.size)
    }

    // --- Sesión ---

    @Test
    fun `la sesion no trabaja en el hilo que la llama y conserva el orden`() {
        val p = nuevaPagina()
        val tareas = ArrayDeque<Runnable>()
        val sesion = SesionPagina(almacen, p, tareas::addLast)
        var convertido = false
        sesion.agregar { convertido = true; listOf(trazo("a"), trazo("b", 1)) }
        sesion.quitar(listOf("a"))
        sesion.consolidar()
        assertFalse(convertido)
        while (tareas.isNotEmpty()) tareas.removeFirst().run()
        assertEquals(listOf("b"), ids(p))
        assertFalse(diario(p).exists())
    }

    @Test
    fun `la sesion conserva y reintenta lo que no se pudo guardar`() {
        val p = nuevaPagina()
        val errores = ArrayList<Exception?>()
        val sesion = SesionPagina(almacen, p, Executor { it.run() }, errores::add)
        diario(p).mkdirs() // una carpeta en su sitio impide escribir
        sesion.agregar { listOf(trazo("a")) }
        assertTrue(errores.last() != null)
        diario(p).delete()
        sesion.agregar { listOf(trazo("b", 1)) }
        assertNull(errores.last())
        assertEquals(listOf("a", "b"), ids(p))
    }

    @Test
    fun `el identificador de la instalacion se conserva`() {
        val archivo = File(raiz, "dispositivo")
        val id = leerOCrearDispositivoId(archivo)
        assertEquals(id, leerOCrearDispositivoId(archivo))
    }
}
