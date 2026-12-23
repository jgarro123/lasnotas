package io.github.jgarro123.lasnotas.almacen

import io.github.jgarro123.lasnotas.enPalabras
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Todo lo de aquí es inventado. */
class ImportadorPaqueteTest {
    @get:Rule
    val temporal = TemporaryFolder()
    private val raiz get() = File(temporal.root, "notas")
    private var espacio = Long.MAX_VALUE
    private val almacen by lazy { almacenDePrueba(raiz, espacio = { espacio }) }

    private class Hoja(val id: String, val trazos: List<String> = emptyList(), val version: Int = 1, val pdf: ByteArray? = null, val foto: ByteArray? = null)
    private class Nota(val id: String, val hojas: List<Hoja>, val nombre: String = "Nota $id", val trazos: Int? = null)

    private fun archivoDe(nota: Nota, hoja: Hoja): ByteArray? {
        if (hoja.trazos.isEmpty() && hoja.foto == null) return null
        val contenido = ContenidoPagina(
            hoja.id, "importado-${nota.id}", hoja.version, FECHA, hoja.trazos.mapIndexed { i, t -> trazo(t, i.toLong()) },
            fondo = hoja.pdf?.let { Fondo(huella(it), 0) }, objetos = listOfNotNull(hoja.foto?.let { imagen("foto", it) }),
        )
        val json = String(Formato.descomprimir(Formato.pagina(contenido)))
        return Formato.comprimir(json.replaceFirst("{", "{\"importada\":true,").toByteArray())
    }

    /** Un paquete como los que hace el PC. [estropear] cambia sus archivos después de hacer la lista. */
    private fun paquete(vararg notas: Nota, estropear: (MutableMap<String, ByteArray>) -> Unit = {}): ByteArray {
        val archivos = LinkedHashMap<String, ByteArray>()
        val carpetas = listOf(Carpeta("importado-raiz", "De otra app", null, FECHA), Carpeta("importado-c1", "Dentro", "importado-raiz", FECHA), Carpeta("importado-vacia", "Vacía", "importado-raiz", FECHA))
        val fichas = ArrayList<PaginaGuardada>()
        val lista = JSONArray()
        for (n in notas) {
            val suyos = LinkedHashSet<String>()
            n.hojas.forEachIndexed { i, h ->
                val datos = archivoDe(n, h)
                h.pdf?.let { archivos["documentos/${huella(it)}.pdf"] = it; suyos += "documentos/${huella(it)}.pdf" }
                h.foto?.let { archivos["imagenes/${nombreDe(it)}"] = it; suyos += "imagenes/${nombreDe(it)}" }
                datos?.let { archivos["paginas/${h.id}.json.gz"] = it; suyos += "paginas/${h.id}.json.gz" }
                fichas += PaginaGuardada(
                    h.id, "importado-${n.id}", i, if (datos == null) 0 else h.version, FECHA, fondo = h.pdf?.let { Fondo(huella(it), 0) },
                    objetos = if (h.foto == null) 0 else 1, imagenes = listOfNotNull(h.foto?.let(::nombreDe)),
                )
            }
            lista.put(
                JSONObject().put("id", "importado-${n.id}").put("trazos", n.trazos ?: n.hojas.sumOf { it.trazos.size }).put("objetos", 0).put("archivos", JSONArray(suyos)),
            )
        }
        val biblioteca = Biblioteca(
            1, carpetas.associateBy { it.id },
            notas.associate { "importado-${it.id}" to Cuaderno("importado-${it.id}", it.nombre, "importado-c1", FECHA) }, fichas.associateBy { it.id },
        )
        val indice = JSONObject().put("formato", 1).put("tipo", "paquete").put("nombre", "De otra app").put("cuadernos", lista)
            .put("biblioteca", JSONObject(String(Formato.biblioteca(biblioteca, "pc"))))
            .put("archivos", JSONObject(archivos.mapValues { it.value.size }))
        estropear(archivos)
        val salida = ByteArrayOutputStream()
        ZipOutputStream(salida).use { zip ->
            for ((nombre, datos) in mapOf("paquete.json" to indice.toString().toByteArray()) + archivos) {
                zip.putNextEntry(ZipEntry(nombre))
                zip.write(datos)
            }
        }
        return salida.toByteArray()
    }

    private val a = Nota("a", listOf(Hoja("a1", listOf("x", "y")), Hoja("a2")))
    private val b = Nota("b", listOf(Hoja("b1", listOf("z"), pdf = pdf(VERTICAL), foto = foto())))

    private fun importar(datos: ByteArray, avance: AvancePaquete = object : AvancePaquete {}, en: AlmacenNotas = almacen) =
        ImportadorPaquete(en, avance).importar(datos.inputStream())

    private fun ids(pagina: String) = almacen.leerTrazos(pagina).map { it.id }
    private fun escribir(pagina: String, id: String) {
        almacen.anotar(pagina, agregar(trazo(id, 99)))
        almacen.consolidar(pagina)
    }

    @Test
    fun `entra todo en su carpeta, con una sola escritura de la biblioteca por tanda`() {
        almacen.crearCuaderno("Mío")
        val antes = almacen.biblioteca.revision
        val r = importar(paquete(a, b))
        assertTrue(r.toString(), r.completo)
        assertEquals("2 2 3 3 3 3 2", "${r.cuadernos} ${r.completos} ${r.hojas} ${r.hojasPresentes} ${r.trazos} ${r.trazosPresentes} ${r.nuevos}")
        assertNull(r.interrumpido)
        assertEquals("una por la tanda y otra por la carpeta vacía", antes + 2, almacen.biblioteca.revision)
        assertEquals(listOf("De otra app"), almacen.biblioteca.carpetasEn(null).map { it.nombre })
        assertEquals(listOf("Dentro", "Vacía"), almacen.biblioteca.carpetasEn("importado-raiz").map { it.nombre })
        assertEquals(listOf("x", "y"), ids("a1"))
        assertTrue(almacen.documento(huella(pdf(VERTICAL)))!!.name.endsWith(".pdf"))
        assertTrue(almacen.imagen(nombreDe(foto()))!!.exists())
        val otro = almacenDePrueba(raiz)
        assertEquals(emptyList<String>(), otro.avisos)
        assertEquals(almacen.biblioteca, otro.biblioteca)
        assertFalse(File(raiz, "importacion").exists())
    }

    @Test
    fun `repetirlo no cambia nada`() {
        importar(paquete(a, b))
        val antes = almacen.biblioteca
        val r = importar(paquete(a, b))
        assertTrue(r.completo)
        assertEquals(listOf(0, 0), listOf(r.nuevos, r.renovadas))
        assertEquals(antes, almacen.biblioteca)
    }

    @Test
    fun `el paquete completo no duplica las notas del de prueba`() {
        importar(paquete(a))
        val r = importar(paquete(a, b))
        assertEquals(1, r.nuevos)
        assertEquals(setOf("importado-a", "importado-b"), almacen.biblioteca.cuadernos.keys)
        assertEquals(3, almacen.biblioteca.paginas.size)
    }

    @Test
    fun `lo que se cambio aqui no se toca y se dice`() {
        importar(paquete(a, b))
        escribir("a1", "mio")
        val r = importar(paquete(Nota("a", listOf(Hoja("a1", listOf("x", "y", "nuevo"), version = 7), Hoja("a2"))), b))
        assertEquals(listOf("x", "y", "mio"), ids("a1"))
        assertEquals(listOf("Nota a"), r.editados)
        assertEquals(0, r.renovadas)
    }

    @Test
    fun `lo que esta en el diario tambien cuenta como cambiado`() {
        importar(paquete(a))
        almacen.anotar("a1", agregar(trazo("mio", 99)))
        importar(paquete(Nota("a", listOf(Hoja("a1", listOf("nuevo"), version = 7), Hoja("a2")))))
        assertEquals(listOf("x", "y", "mio"), ids("a1"))
    }

    @Test
    fun `lo que sigue intacto se pone al dia y lo anterior se guarda aparte`() {
        importar(paquete(a))
        val nueva = Nota("a", listOf(Hoja("a1", listOf("x", "y", "nuevo"), version = 7), Hoja("a3", listOf("w")), Hoja("a2", listOf("v"))))
        val r = importar(paquete(nueva))
        assertEquals(listOf("x", "y", "nuevo"), ids("a1"))
        assertEquals(listOf("a1", "a3", "a2"), almacen.biblioteca.paginasDe("importado-a").map { it.id })
        assertEquals(7, almacen.biblioteca.paginas.getValue("a1").versionContenido)
        assertTrue(r.completo)
        assertEquals(2, r.renovadas)
        assertEquals(1, File(raiz, "conflictos").list()!!.size)
        assertTrue("y se puede volver a poner al día", importar(paquete(Nota("a", listOf(Hoja("a1", listOf("otro"), version = 9))))).renovadas == 1)
    }

    @Test
    fun `las hojas que se anadieron aqui quedan detras de las nuevas`() {
        importar(paquete(a))
        val mia = almacen.crearPagina("importado-a").id
        importar(paquete(Nota("a", a.hojas + Hoja("a3", listOf("w")))))
        assertEquals(listOf("a1", "a2", "a3", mia), almacen.biblioteca.paginasDe("importado-a").map { it.id })
    }

    @Test
    fun `lo que se mando a la papelera no vuelve`() {
        importar(paquete(a, b))
        almacen.borrarCuaderno("importado-a")
        val r = importar(paquete(a, b))
        assertEquals(listOf("Nota a"), r.enPapelera)
        assertFalse(almacen.biblioteca.visible(almacen.biblioteca.cuadernos.getValue("importado-a")))
        almacen.borrarCarpeta("importado-raiz")
        val otra = importar(paquete(Nota("c", listOf(Hoja("c1", listOf("q"))))))
        assertEquals(listOf("Nota c"), otra.enPapelera)
        assertFalse("importado-c" in almacen.biblioteca.cuadernos)
    }

    @Test
    fun `cancelado o cortado, los cuadernos entran enteros o no entran, y la siguiente vez sigue`() {
        val muchos = (1..50).map { Nota("n$it", listOf(Hoja("p$it-1", listOf("t$it")), Hoja("p$it-2", listOf("u$it")))) }.toTypedArray()
        var guardados = 0
        val r = importar(paquete(*muchos), object : AvancePaquete {
            override fun cancelar() = guardados > 0
            override fun alGuardar(biblioteca: Biblioteca) { guardados++ }
        })
        assertEquals("Lo dejaste a medias.", r.interrumpido)
        assertEquals(20, r.completos)
        for (c in almacen.biblioteca.cuadernos.keys) assertEquals(2, almacen.biblioteca.paginasDe(c).size)

        val entero = paquete(*muchos)
        val cortado = importar(entero.copyOf(entero.size * 2 / 3))
        assertTrue(cortado.interrumpido!!, "incompleto" in cortado.interrumpido)
        assertTrue(cortado.completos in 21..49)

        val fin = importar(entero)
        assertTrue(fin.completo)
        assertEquals(100, almacen.biblioteca.paginas.size)
    }

    @Test
    fun `si la tablet se apaga a mitad de una tanda no aparecen hojas sueltas`() {
        importar(paquete(a))
        // Como quedaría el disco: hojas en su sitio, la lista de la tanda, y la biblioteca sin ellas.
        val hoja = File(raiz, "paginas/b1.json.gz").apply { writeBytes(File(raiz, "paginas/a1.json.gz").readBytes()) }
        File(raiz, "importacion").mkdirs()
        File(raiz, "importacion/en-curso").writeText("b1\na1")
        File(raiz, "importacion/b2.json.gz").writeText("a medias")
        val otro = almacenDePrueba(raiz)
        assertEquals(emptyList<String>(), otro.avisos)
        assertFalse(hoja.exists())
        assertFalse(File(raiz, "importacion").exists())
        assertEquals("lo que ya estaba guardado no se toca", 2, otro.leerTrazos("a1").size)
    }

    @Test
    fun `una nota danada no impide las demas`() {
        val r = importar(paquete(a, b) { it["paginas/a1.json.gz"] = "basura".toByteArray() })
        assertEquals(listOf("importado-b"), almacen.biblioteca.cuadernos.keys.toList())
        assertEquals(1, r.fallidos.size)
        assertTrue(r.fallidos.single(), "Nota a" in r.fallidos.single())
        assertFalse(r.completo)
        val foto = importar(paquete(Nota("d", listOf(Hoja("d1", listOf("q"), foto = foto("perro"))))) { m -> m.keys.filter { "imagenes" in it }.forEach { m[it] = foto("otro") } })
        assertEquals(0, foto.completos)
        assertEquals(1, File(raiz, "imagenes").list()!!.size)
    }

    @Test
    fun `si llegan menos trazos de los que dice la lista, no entra`() {
        val r = importar(paquete(Nota("a", listOf(Hoja("a1", listOf("x"))), trazos = 5), b))
        assertEquals(1, r.completos)
        assertTrue("menos trazos" in r.fallidos.single())
    }

    @Test
    fun `sin espacio no empieza`() {
        almacen
        espacio = 100L shl 20
        val e = assertThrows(PaqueteRechazado::class.java) { importar(paquete(a, b)) }
        assertTrue("espacio" in e.message!!)
        assertTrue(almacen.biblioteca.cuadernos.isEmpty())
    }

    @Test
    fun `rechaza lo que no es un paquete o quiere hacerse pasar por algo de aqui`() {
        for (malo in listOf(ByteArray(0), "hola".toByteArray(), paquete(a).copyOf(40)))
            assertThrows(PaqueteRechazado::class.java) { importar(malo) }
        val ajeno = String(paquete(a), Charsets.ISO_8859_1).toByteArray(Charsets.ISO_8859_1)
        assertTrue(importar(ajeno).completo)
        val salida = ByteArrayOutputStream()
        ZipOutputStream(salida).use { zip ->
            zip.putNextEntry(ZipEntry("paquete.json"))
            val b = Biblioteca(1, mapOf("mia" to Carpeta("mia", "x", null, FECHA)))
            zip.write(
                JSONObject().put("formato", 1).put("tipo", "paquete").put("nombre", "x").put("cuadernos", JSONArray()).put("archivos", JSONObject())
                    .put("biblioteca", JSONObject(String(Formato.biblioteca(b, "pc")))).toString().toByteArray(),
            )
        }
        assertThrows(PaqueteRechazado::class.java) { importar(salida.toByteArray()) }
    }

    @Test
    fun `lo que se escribe mientras se importa no se pierde`() {
        val mia = almacen.crearPagina(almacen.crearCuaderno("Mío").id).id
        var n = 0
        importar(paquete(a, b), object : AvancePaquete {
            override fun alAvanzar(bytes: Long, total: Long, cuadernos: Int) = escribir(mia, "t${n++}")
        })
        assertTrue(n > 0)
        assertEquals(n, almacenDePrueba(raiz).leerTrazos(mia).size)
    }

    @Test
    fun `la marca de intacta se pierde al escribir`() {
        importar(paquete(a))
        val archivo = File(raiz, "paginas/a1.json.gz")
        assertTrue(Formato.sinTocar(archivo.readBytes()))
        escribir("a1", "mio")
        assertFalse(Formato.sinTocar(archivo.readBytes()))
    }

    @Test
    fun `el resumen dice en palabras que entro y que no`() {
        importar(paquete(a, b))
        escribir("a1", "mio")
        val r = importar(paquete(Nota("a", listOf(Hoja("a1", listOf("otro"), version = 7), Hoja("a2"))), b, Nota("c", listOf(Hoja("c1", listOf("q"))))) { it["paginas/c1.json.gz"] = "basura".toByteArray() })
        val texto = enPalabras(r).joinToString("\n")
        assertTrue(texto, "Cuadernos: 2 de 3." in texto && "Hojas: 3 de 4." in texto)
        assertTrue(texto, "No se tocaron las hojas que cambiaste aquí, en:\n· Nota a" in texto)
        assertTrue(texto, "No entraron:\n· Nota c: una de sus hojas está dañada" in texto)
    }

    @Test
    fun `el peso cuenta una vez cada original compartido`() {
        importar(paquete(b, Nota("c", listOf(Hoja("c1", listOf("q"), pdf = pdf(VERTICAL))))))
        fun pagina(id: String) = File(raiz, "paginas/$id.json.gz").length()
        assertEquals(pagina("b1") + pagina("c1") + pdf(VERTICAL).size + foto().size, almacen.peso(setOf("importado-b", "importado-c")))
        assertEquals(0, almacen.peso(emptySet()))
    }

    @Test
    fun `un original que se perdio vuelve al importar otra vez`() {
        importar(paquete(a, b))
        assertTrue(almacen.documento(huella(pdf(VERTICAL)))!!.delete())
        assertTrue(importar(paquete(a, b)).completo)
        assertTrue(almacenDePrueba(raiz).documento(huella(pdf(VERTICAL)))!!.exists())
    }
}
