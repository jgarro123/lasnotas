package io.github.jgarro123.lasnotas.almacen

import io.github.jgarro123.lasnotas.almacen.PdfRechazado.Motivo
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.io.InputStream

class ImportarPdfTest {
    @get:Rule
    val temporal = TemporaryFolder()
    private val raiz get() = File(temporal.root, "notas")
    private var espacio = Long.MAX_VALUE
    private lateinit var almacen: AlmacenNotas
    private val libro = pdf(VERTICAL, HORIZONTAL, "612x792")
    private val id = huella(libro)

    @org.junit.Before
    fun abrir() {
        almacen = almacenDePrueba(raiz) { espacio }
    }

    private var aperturas = 0
    private fun reabrir() {
        almacen = almacenDePrueba(raiz, prefijo = "otro${++aperturas}") { espacio }
    }

    private fun importar(datos: ByteArray = libro, en: String? = null, avance: AvanceImportacion = AvanceImportacion()) =
        almacen.importarPdf("Libro", en, datos.inputStream(), avance)

    private fun archivos() = File(raiz, "documentos").list().orEmpty().sorted()
    private fun paginas(cuadernoId: String) = almacen.biblioteca.paginasDe(cuadernoId)

    private fun rechazo(accion: () -> Unit): Motivo {
        val antes = almacen.biblioteca
        val motivo = assertThrows(PdfRechazado::class.java, accion).motivo
        assertEquals(antes, almacen.biblioteca)
        assertEquals("No debe quedar ningún archivo", emptyList<String>(), archivos())
        return motivo
    }

    @Test
    fun `crea un cuaderno en la carpeta con una pagina por cada una del PDF`() {
        val carpeta = almacen.crearCarpeta("Estudio").id
        val cuaderno = importar(en = carpeta)
        assertEquals(listOf("Libro", carpeta), listOf(cuaderno.nombre, cuaderno.carpetaId))
        val paginas = paginas(cuaderno.id)
        assertEquals(listOf(Fondo(id, 0), Fondo(id, 1), Fondo(id, 2)), paginas.map { it.fondo })
        // El lado corto mide 1000, también si la página es horizontal.
        assertEquals(listOf(1000f, 1415.1261f, 1000f), paginas.map { it.ancho })
        assertEquals(listOf(1415.1261f, 1000f, 1294.1177f), paginas.map { it.alto })
        assertEquals(listOf("$id.pdf"), archivos())
        assertArrayEquals(libro, almacen.documento(id)!!.readBytes())
        val antes = almacen.biblioteca
        reabrir()
        assertEquals(antes, almacen.biblioteca)
        assertTrue(almacen.avisos.isEmpty())
    }

    @Test
    fun `una pagina sin escribir ya tiene fondo, y escribir en ella lo conserva`() {
        val p = paginas(importar().id)[1].id
        fun comprobar(vararg ids: String) {
            val leida = almacen.leerPagina(p)
            assertEquals(listOf(Fondo(id, 1), 1415.1261f, 1000f), listOf(leida.fondo, leida.ancho, leida.alto))
            assertEquals(ids.toList(), leida.trazos.map { it.id })
        }
        comprobar()
        almacen.anotar(p, agregar(trazo("a")))
        comprobar("a")
        almacen.consolidar(p)
        comprobar("a")
        reabrir()
        comprobar("a")
        val enDisco = Formato.leerPagina(almacen.paginaLista(p)!!.datos)
        assertEquals(listOf(Fondo(id, 1), 1), listOf(enDisco.fondo, enDisco.version))
        assertArrayEquals(libro, almacen.documento(id)!!.readBytes())
    }

    @Test
    fun `una hoja en blanco entre las del PDF es normal`() {
        val cuaderno = importar().id
        val nueva = almacen.crearPagina(cuaderno, 1)
        assertNull(nueva.fondo)
        assertEquals(listOf(0, null, 1, 2), paginas(cuaderno).map { it.fondo?.pagina })
    }

    @Test
    fun `el mismo PDF importado dos veces se guarda una`() {
        val uno = importar()
        val dos = importar()
        assertEquals(6, almacen.biblioteca.paginas.size)
        assertTrue(uno.id != dos.id)
        assertEquals(listOf("$id.pdf"), archivos())
    }

    @Test
    fun `la papelera conserva el original`() {
        val cuaderno = importar().id
        almacen.borrarCuaderno(cuaderno)
        paginas(cuaderno).forEach { almacen.borrarPagina(it.id) }
        reabrir()
        assertEquals(setOf(id), almacen.documentosEnUso())
        assertTrue(almacen.documento(id) != null)
        assertEquals(1, almacen.biblioteca.cuadernos.size) // no se toma por un original perdido
        almacen.restaurarCuaderno(cuaderno)
        assertTrue(almacen.biblioteca.visible(almacen.biblioteca.cuadernos.getValue(cuaderno)))
    }

    // --- Rechazos ---

    @Test
    fun `rechaza lo danado, lo que tiene clave y lo vacio sin dejar rastro`() {
        assertEquals(Motivo.DANADO, rechazo { importar("hola".toByteArray()) })
        assertEquals(Motivo.CON_CLAVE, rechazo { importar("clave".toByteArray()) })
        assertEquals(Motivo.DANADO, rechazo { importar(ByteArray(0)) })
    }

    @Test
    fun `rechaza si la lectura se corta a mitad`() {
        val cortada = object : InputStream() {
            private var n = 0
            override fun read() = if (n++ < 100_000) 1 else throw IllegalStateException("la nube falló")
            override fun read(b: ByteArray, off: Int, len: Int): Int { repeat(len) { b[off + it] = read().toByte() }; return len }
        }
        assertEquals(Motivo.NO_SE_LEE, rechazo { almacen.importarPdf("x", null, cortada) })
    }

    @Test
    fun `rechaza lo enorme mientras copia`() {
        val infinita = object : InputStream() {
            override fun read() = 1
            override fun read(b: ByteArray, off: Int, len: Int) = len
        }
        assertEquals(Motivo.ENORME, rechazo { almacen.importarPdf("x", null, infinita) })
    }

    @Test
    fun `no usa el espacio reservado para las notas`() {
        espacio = 1_000_000
        assertEquals(Motivo.SIN_ESPACIO, rechazo { importar() })
        // También si se acaba después de copiar, al guardar la biblioteca.
        espacio = Long.MAX_VALUE
        File(raiz, "biblioteca.json.tmp/x").apply { parentFile!!.mkdirs(); writeText("x") }
        assertEquals(Motivo.SIN_ESPACIO, rechazo { importar(avance = object : AvanceImportacion() {
            override fun confirmar() { espacio = 0 }
        }) })
    }

    @Test
    fun `se puede cancelar en cualquier momento`() {
        fun cancelar(): Nothing = throw PdfRechazado(Motivo.CANCELADA)
        val momentos = listOf(
            object : AvanceImportacion() { override fun alCopiar(bytes: Long) = cancelar() },
            object : AvanceImportacion() { override fun alMedir(hechas: Int, total: Int) { if (hechas == 1) cancelar() } },
            object : AvanceImportacion() { override fun confirmar() = cancelar() },
        )
        for (momento in momentos) assertEquals(Motivo.CANCELADA, rechazo { importar(avance = momento) })
    }

    @Test
    fun `un fallo al repetir una importacion no quita el original que ya se usaba`() {
        importar()
        File(raiz, "biblioteca.json.tmp/x").apply { parentFile!!.mkdirs(); writeText("x") }
        assertThrows(IOException::class.java) { importar() }
        assertEquals(listOf("$id.pdf"), archivos())
    }

    // --- Cortes ---

    private fun suelto(nombre: String) = File(raiz, "documentos/$nombre").apply { parentFile!!.mkdirs(); writeBytes(libro) }

    @Test
    fun `un corte antes de confirmar no deja cuaderno ni archivos`() {
        almacen.crearCuaderno("Otro")
        val antes = almacen.biblioteca
        suelto("0123.tmp")
        suelto("$id.importando")
        reabrir()
        assertEquals(antes, almacen.biblioteca)
        assertEquals(emptyList<String>(), archivos())
        assertTrue(almacen.avisos.isEmpty())
    }

    @Test
    fun `un corte justo despues de confirmar deja la importacion completa`() {
        val cuaderno = importar().id
        assertTrue(File(raiz, "documentos/$id.pdf").renameTo(File(raiz, "documentos/$id.importando")))
        assertArrayEquals(libro, almacen.documento(id)!!.readBytes())
        reabrir()
        assertEquals(listOf("$id.pdf"), archivos())
        assertEquals(3, paginas(cuaderno).size)
        assertEquals(1, almacen.biblioteca.cuadernos.size)
    }

    // --- Rescates ---

    @Test
    fun `sin biblioteca se rehace el cuaderno del PDF con lo escrito en su sitio`() {
        val originales = paginas(importar().id)
        almacen.anotar(originales[1].id, agregar(trazo("a")))
        raiz.listFiles()!!.filter { it.isFile }.forEach { it.delete() }
        reabrir()
        val cuaderno = almacen.biblioteca.cuadernos.values.single()
        assertEquals("PDF recuperado", cuaderno.nombre)
        val paginas = paginas(cuaderno.id)
        assertEquals(listOf(Fondo(id, 0), Fondo(id, 1), Fondo(id, 2)), paginas.map { it.fondo })
        assertEquals(originales.map { it.ancho to it.alto }, paginas.map { it.ancho to it.alto })
        assertEquals(originales[1].id, paginas[1].id)
        assertEquals(listOf("a"), almacen.leerTrazos(paginas[1].id).map { it.id })
        val antes = almacen.biblioteca
        reabrir()
        assertEquals(antes, almacen.biblioteca)
    }

    @Test
    fun `si se dana la biblioteca recien importado, el original no se toma por un resto`() {
        almacen.crearCuaderno("Otro")
        importar()
        File(raiz, "documentos/$id.pdf").renameTo(File(raiz, "documentos/$id.importando"))
        File(raiz, "biblioteca.json").writeText("{")
        reabrir()
        assertEquals(setOf("Otro", "PDF recuperado"), almacen.biblioteca.cuadernos.values.map { it.nombre }.toSet())
        assertEquals(3, almacen.biblioteca.paginas.size)
    }

    @Test
    fun `si falta el original se puede seguir escribiendo, y al importarlo de nuevo reaparece`() {
        val p = paginas(importar().id)[0].id
        assertTrue(File(raiz, "documentos/$id.pdf").delete())
        reabrir()
        assertNull(almacen.documento(id))
        almacen.anotar(p, agregar(trazo("a")))
        assertEquals(Fondo(id, 0), almacen.leerPagina(p).fondo)
        importar()
        assertArrayEquals(libro, almacen.documento(id)!!.readBytes())
    }

    @Test
    fun `un original danado se aparta y se repone al importarlo`() {
        importar()
        File(raiz, "documentos/$id.pdf").writeText("basura")
        importar()
        assertArrayEquals(libro, almacen.documento(id)!!.readBytes())
        assertEquals(listOf("$id.pdf", "$id.pdf.danado-1"), archivos())
    }

    @Test
    fun `solo cambia de formato lo que tiene fondo`() {
        val comun = almacen.crearPagina(almacen.crearCuaderno("Otro").id).id
        val conFondo = paginas(importar().id)[0].id
        listOf(comun, conFondo).forEach { almacen.anotar(it, agregar(trazo("a"))); almacen.consolidar(it) }
        fun formato(p: String) = JSONObject(String(Formato.descomprimir(almacen.paginaLista(p)!!.datos))).getInt("formato")
        assertEquals(listOf(1, 2), listOf(formato(comun), formato(conFondo)))
        assertEquals(2, JSONObject(File(raiz, "biblioteca.json").readText()).getInt("formato"))
        assertFalse(archivos().isEmpty())
    }
}
