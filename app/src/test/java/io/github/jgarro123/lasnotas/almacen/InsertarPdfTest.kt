package io.github.jgarro123.lasnotas.almacen

import io.github.jgarro123.lasnotas.almacen.PdfRechazado.Motivo
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class InsertarPdfTest {
    @get:Rule val temporal = TemporaryFolder()
    private val raiz get() = File(temporal.root, "notas")
    private lateinit var almacen: AlmacenNotas
    private lateinit var cuaderno: String
    private val libro = pdf(VERTICAL, HORIZONTAL, "612x792", VERTICAL)
    private val id = huella(libro)

    @Before fun abrir() {
        almacen = almacenDePrueba(raiz)
        cuaderno = almacen.crearCuaderno("Notas").id
    }

    private fun escrita(en: String = cuaderno) = almacen.crearPagina(en).id.also {
        almacen.anotar(it, agregar(trazo("t-$it")))
        almacen.consolidar(it)
    }

    private fun insertar(tras: String, vararg cuales: Int, en: String = cuaderno, avance: AvanceImportacion = AvanceImportacion()) =
        almacen.prepararPdf(libro.inputStream()).use { almacen.insertarPdf(it, en, tras, cuales.toList(), avance) }

    /** Las del PDF, por su número; las demás, por su id. */
    private fun orden(en: String = cuaderno) = almacen.biblioteca.paginasDe(en).map { it.fondo?.pagina ?: it.id }
    private fun archivos() = File(raiz, "documentos").list().orEmpty().toList()
    private fun contenidos() = File(raiz, "paginas").listFiles().orEmpty().associate { it.name to it.readBytes().toList() }

    @Test fun `entran seguidas tras la hoja y lo escrito no cambia`() {
        val (a, b) = escrita() to escrita()
        val antes = contenidos()
        val revision = almacen.biblioteca.revision
        val primera = insertar(a, 1, 3)
        assertEquals(listOf(a, 1, 3, b), orden())
        assertEquals(primera, almacen.biblioteca.paginasDe(cuaderno)[1].id)
        assertEquals("una sola escritura", revision + 1, almacen.biblioteca.revision)
        assertEquals(antes, contenidos())
        // Cada una con su tamaño: la 1 es horizontal.
        assertEquals(listOf(1415.1261f to 1000f, 1000f to 1415.1261f), almacen.biblioteca.paginasDe(cuaderno).slice(1..2).map { it.ancho to it.alto })
        assertEquals(listOf("$id.pdf"), archivos())
        val guardada = almacen.biblioteca
        almacen = almacenDePrueba(raiz, prefijo = "otro")
        assertEquals(guardada, almacen.biblioteca)
        assertEquals("no aparecen las que no se eligieron", 4, almacen.biblioteca.paginas.size)
    }

    @Test fun `tras la ultima hoja o la nueva del final van al final`() {
        val a = escrita()
        insertar(a, 0)
        insertar("la-que-aun-no-existe", 2)
        assertEquals(listOf(a, 0, 2), orden())
    }

    @Test fun `una hoja vacia queda detras y no se borra`() {
        val (a, vacia, b) = Triple(escrita(), almacen.crearPagina(cuaderno).id, escrita())
        insertar(vacia, 0, 1)
        assertEquals(listOf(a, 0, 1, vacia, b), orden())
    }

    @Test fun `una hoja con algo no cuenta como vacia`() {
        // Aún sin consolidar.
        val sinCerrar = almacen.crearPagina(cuaderno).id.also { almacen.anotar(it, agregar(trazo("a"))) }
        insertar(sinCerrar, 0)
        assertEquals(listOf(sinCerrar, 0), orden())
        // Solo con un texto.
        val conTexto = almacen.crearPagina(cuaderno).id.also { almacen.anotar(it, poner(texto("x"))) }
        insertar(conTexto, 1)
        assertEquals(listOf(sinCerrar, 0, conTexto, 1), orden())
        // La página de un PDF, aunque no se haya escrito en ella.
        insertar(almacen.biblioteca.paginasDe(cuaderno).last().id, 2)
        assertEquals(listOf(sinCerrar, 0, conTexto, 1, 2), orden())
        // Ilegible: ante la duda, tiene algo.
        val danada = escrita().also { File(raiz, "paginas/$it.json.gz").writeText("basura") }
        insertar(danada, 3)
        assertEquals(listOf(sinCerrar, 0, conTexto, 1, 2, danada, 3), orden())
    }

    @Test fun `el original se guarda una vez para varios cuadernos`() {
        val otro = almacen.crearCuaderno("Otro").id
        insertar(escrita(), 0)
        insertar(escrita(otro), 0, 1, en = otro)
        almacen.importarPdf("Entero", null, libro.inputStream())
        assertEquals(listOf("$id.pdf"), archivos())
        assertArrayEquals(libro, almacen.documento(id)!!.readBytes())
    }

    // --- Cancelar y fallar ---

    private fun intacto(accion: () -> Unit) {
        val antes = almacen.biblioteca
        val disco = File(raiz, "biblioteca.json").readText()
        val paginas = contenidos()
        accion()
        assertEquals(antes, almacen.biblioteca)
        assertEquals(disco, File(raiz, "biblioteca.json").readText())
        assertEquals(paginas, contenidos())
        assertEquals(emptyList<String>(), archivos())
    }

    private fun cancela(): Nothing = throw PdfRechazado(Motivo.CANCELADA)

    @Test fun `cancelar deja el cuaderno exacto`() {
        val a = escrita()
        intacto { almacen.prepararPdf(libro.inputStream()).close() } // con las miniaturas a la vista
        val momentos = listOf(
            object : AvanceImportacion() { override fun alMedir(hechas: Int, total: Int) { if (hechas == 1) cancela() } },
            object : AvanceImportacion() { override fun confirmar() = cancela() },
        )
        for (momento in momentos) intacto { assertThrows(PdfRechazado::class.java) { insertar(a, 0, 1, avance = momento) } }
        intacto { assertThrows(PdfRechazado::class.java) { almacen.prepararPdf(libro.inputStream(), momentos[1]) } }
        intacto {
            val alCopiar = object : AvanceImportacion() { override fun alCopiar(bytes: Long) = cancela() }
            assertThrows(PdfRechazado::class.java) { almacen.prepararPdf(libro.inputStream(), alCopiar) }
        }
    }

    @Test fun `un PDF malo o un fallo al guardar no cambian nada`() {
        val a = escrita()
        for ((datos, motivo) in listOf("hola" to Motivo.DANADO, "clave" to Motivo.CON_CLAVE)) intacto {
            assertEquals(motivo, assertThrows(PdfRechazado::class.java) { almacen.prepararPdf(datos.byteInputStream()) }.motivo)
        }
        val estorbo = File(raiz, "biblioteca.json.tmp/x").apply { parentFile!!.mkdirs(); writeText("x") }
        intacto { assertThrows(IOException::class.java) { insertar(a, 0) } }
        estorbo.parentFile!!.deleteRecursively()
        intacto { assertThrows(IllegalArgumentException::class.java) { insertar(a) } }
        intacto { assertThrows(IllegalArgumentException::class.java) { insertar(a, 4) } }
        almacen.borrarCuaderno(cuaderno)
        intacto { assertThrows(IllegalArgumentException::class.java) { insertar(a, 0) } }
    }

    @Test fun `un corte con el selector abierto o a mitad de guardar no deja restos`() {
        escrita()
        intacto {
            almacen.prepararPdf(libro.inputStream()) // la app se cierra sin llegar a usarlo
            assertFalse(archivos().isEmpty())
            File(raiz, "documentos/$id.importando").writeBytes(libro) // preparado, sin confirmar en la biblioteca
            almacen = almacenDePrueba(raiz, prefijo = "otro")
        }
        assertTrue(almacen.avisos.isEmpty())
    }

    @Test fun `un corte tras guardar la biblioteca deja la insercion completa`() {
        val a = escrita()
        insertar(a, 0, 1)
        assertTrue(File(raiz, "documentos/$id.pdf").renameTo(File(raiz, "documentos/$id.importando")))
        almacen = almacenDePrueba(raiz, prefijo = "otro")
        assertEquals(listOf(a, 0, 1), orden())
        assertEquals(listOf("$id.pdf"), archivos())
    }

    // --- MI lector ---

    private val libroId = "ab".repeat(32)
    private val nota = "milector-pasaje-nota-1"
    private fun peticion() = PeticionNota.leer(1, false, mapOf("tipo" to "pasaje", "cuadernoId" to nota, "libroId" to libroId, "libro" to "El Quijote", "nombre" to "Cita")::get)

    @Test fun `en una nota de MI lector todo sigue en su cuaderno`() {
        val hoja = (almacen.abrirNota(peticion()) as NotaPedida.Lista).paginaId
        almacen.anotar(hoja, agregar(trazo("t")))
        almacen.consolidar(hoja)
        val ficha = almacen.biblioteca.cuadernos.getValue(nota)
        val marcaHoja = EscaparateLector(almacen).hojas(nota).single().marca
        val marcaNota = EscaparateLector(almacen).notas().single().marca

        insertar(hoja, 0, 1, en = nota)
        assertEquals(ficha, almacen.biblioteca.cuadernos.getValue(nota))
        val hojas = EscaparateLector(almacen).hojas(nota)
        assertEquals(listOf(true, false, false), hojas.map { it.escrita }) // MI lector solo enseña las escritas
        assertEquals("no vuelve a pedir la imagen de lo que no cambió", marcaHoja, hojas[0].marca)
        assertTrue(marcaNota != EscaparateLector(almacen).notas().single().marca)

        almacen.anotar(hojas[1].paginaId, agregar(trazo("encima")))
        assertEquals(listOf(true, true, false), EscaparateLector(almacen).hojas(nota).map { it.escrita })
        assertEquals(Fondo(id, 0), EscaparateLector(almacen).pagina(hojas[1].paginaId)!!.first.fondo)
        assertTrue(almacen.abrirNota(peticion()) is NotaPedida.Lista)
    }

    // --- Muchas páginas ---

    @Test fun `dos mil paginas entran de una vez y elegir una solo mide esa`() {
        val a = escrita()
        val b = escrita()
        val largo = pdf(*Array(2000) { VERTICAL })
        val medidas = ArrayList<Int>()
        val avance = object : AvanceImportacion() { override fun alMedir(hechas: Int, total: Int) { medidas += total } }
        almacen.prepararPdf(largo.inputStream()).use { almacen.insertarPdf(it, cuaderno, a, listOf(1999), avance) }
        assertEquals(listOf(1), medidas)

        val revision = almacen.biblioteca.revision
        almacen.prepararPdf(largo.inputStream()).use { almacen.insertarPdf(it, cuaderno, a, List(1997) { i -> i }) }
        assertEquals(revision + 1, almacen.biblioteca.revision)
        assertEquals(listOf(a) + List(1997) { it } + listOf(1999, b), orden())
        // Ya hay 2000: no cabe ninguna más.
        val antes = almacen.biblioteca
        assertEquals(Motivo.CUADERNO_LLENO, assertThrows(PdfRechazado::class.java) { insertar(a, 0) }.motivo)
        assertEquals(antes, almacen.biblioteca)

        // Lo que cuesta guardar una hoja con esta biblioteca, en el hilo de guardado. Solo informa.
        almacen.anotar(b, agregar(trazo("c", 1)))
        val inicio = System.nanoTime()
        almacen.consolidar(b)
        println("Guardar una hoja con 2000 páginas: ${(System.nanoTime() - inicio) / 1_000_000} ms, ${File(raiz, "biblioteca.json").length() / 1024} KB")
    }
}
