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
        assertEquals(1, File(raiz, "importadas/anteriores").list()!!.size)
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
            override fun alGuardar(biblioteca: Biblioteca, milisegundos: Long) { guardados++ }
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
        val hoja = File(raiz, "importadas/b1.json.gz").apply { writeBytes(File(raiz, "importadas/a1.json.gz").readBytes()) }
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
        assertTrue(Formato.sinTocar(File(raiz, "importadas/a1.json.gz").readBytes()))
        escribir("a1", "mio")
        assertFalse(Formato.sinTocar(File(raiz, "paginas/a1.json.gz").readBytes()))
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
        fun pagina(id: String) = File(raiz, "importadas/$id.json.gz").length()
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

    @Test
    fun `si el disco falla al guardar una tanda, no queda nada de ella y despues se puede repetir`() {
        importar(paquete(a))
        val antes = almacen.biblioteca
        val estorbo = File(raiz, "biblioteca.json.tmp").apply { mkdirs() }
        val r = importar(paquete(Nota("a", listOf(Hoja("a1", listOf("otro"), version = 9), Hoja("a2"))), b))
        assertTrue(r.interrumpido!!, "guardar" in r.interrumpido)
        assertEquals(antes, almacen.biblioteca)
        assertEquals(listOf("x", "y"), ids("a1"))
        assertEquals(listOf("a1.json.gz"), hojas(raiz))
        assertEquals(0, File(raiz, "documentos").list()!!.size)
        estorbo.delete()
        assertEquals(emptyList<String>(), almacenDePrueba(raiz).avisos)
        val fin = importar(paquete(Nota("a", listOf(Hoja("a1", listOf("otro"), version = 9), Hoja("a2"))), b))
        assertTrue(fin.completo)
        assertEquals(listOf("otro"), ids("a1"))
    }

    @Test
    fun `una hoja que no cabria en la memoria no entra`() {
        val enorme = ByteArrayOutputStream().also { s -> java.util.zip.GZIPOutputStream(s).use { g -> repeat(50) { g.write(ByteArray(1 shl 20)) } } }.toByteArray()
        val r = importar(paquete(a, b) { it["paginas/a1.json.gz"] = enorme })
        assertEquals(1, r.completos)
        assertTrue("Nota a" in r.fallidos.single())
    }

    @Test
    fun `se apague donde se apague, al abrir no falta ni sobra nada y se puede repetir`() {
        importar(paquete(a))
        val completo = paquete(
            Nota("a", listOf(Hoja("a1", listOf("x", "y", "nuevo"), version = 7), Hoja("a2"))), b,
            Nota("c", listOf(Hoja("c1", listOf("q"), pdf = pdf(HORIZONTAL)), Hoja("c2", listOf("r")))),
        )
        val momentos = ArrayList<File>()
        // La copia del disco en ese instante es justo lo que se encontraría al volver a encender.
        almacen.alDarPaso = { momentos += File(temporal.root, "momento${momentos.size}").also { raiz.copyRecursively(it) } }
        assertTrue(importar(completo).completo)
        assertEquals("anotar, 3 originales, 4 hojas, biblioteca, borrar la nota y 3 nombres definitivos", 13, momentos.size)
        for ((n, disco) in momentos.withIndex()) {
            val otro = almacenDePrueba(disco)
            assertEquals("paso $n", emptyList<String>(), otro.avisos)
            val b = otro.biblioteca
            assertTrue("paso $n: ${b.cuadernos.keys}", b.cuadernos.keys == setOf("importado-a") || b.cuadernos.size == 3)
            assertEquals("paso $n", b.paginas.values.filter { it.versionContenido > 0 }.map { "${it.id}.json.gz" }.sorted(), hojas(disco))
            for (p in b.paginas.values) {
                otro.leerPagina(p.id)
                p.fondo?.let { assertTrue("paso $n", otro.documento(it.documentoId)!!.exists()) }
                p.imagenes.forEach { assertTrue("paso $n", otro.imagen(it)!!.exists()) }
            }
            assertTrue("paso $n", otro.leerTrazos("a1").size in 2..3)
            val r = importar(completo, en = otro)
            assertTrue("paso $n: $r", r.completo)
            assertEquals("paso $n", 7, otro.biblioteca.paginas.getValue("a1").versionContenido)
            assertEquals("paso $n", 5, otro.biblioteca.paginas.size)
            assertEquals("paso $n", 3, otro.leerTrazos("a1").size)
            assertEquals("paso $n", emptyList<String>(), almacenDePrueba(disco).avisos)
        }
    }

    @Test
    fun `una tanda se cierra al juntar muchas hojas`() {
        almacen
        val antes = almacen.biblioteca.revision
        val notas = (1..3).map { n -> Nota("n$n", (1..250).map { Hoja("p$n-$it") }) }.toTypedArray()
        assertTrue(importar(paquete(*notas)).completo)
        assertEquals("dos tandas y la carpeta vacía", antes + 3, almacen.biblioteca.revision)
    }

    /** Los archivos de hojas en las dos carpetas. Repetida una, saldría dos veces. */
    private fun hojas(disco: File) = listOf("paginas", "importadas").flatMap { File(disco, it).list().orEmpty().filter { n -> n.endsWith(".json.gz") } }.sorted()

    /** Lo que Android deja al restaurar su copia: todo menos lo que dicen sus reglas. */
    private fun restaurada(reglas: String): File {
        val fuera = Regex("path=\"notas/([a-z]+)\"").findAll(File("src/main/res/xml/$reglas.xml").readText()).map { it.groupValues[1] }.toSet()
        assertEquals(setOf("documentos", "imagenes", "importacion", "importadas", "restauracion"), fuera)
        return File(temporal.root, reglas).also { raiz.copyRecursively(it); fuera.forEach { f -> File(it, f).deleteRecursively() } }
    }

    @Test
    fun `lo importado queda fuera de la copia de Android hasta que se cambia`() {
        importar(paquete(a, b))
        assertEquals(emptyList<String>(), File(raiz, "paginas").list().orEmpty().toList())
        assertEquals(setOf("a1.json.gz", "b1.json.gz"), File(raiz, "importadas").list()!!.toSet())
        escribir("a1", "mio")
        assertEquals(listOf("a1.json.gz"), File(raiz, "paginas").list()!!.toList())
        assertEquals(listOf("a1.json.gz", "b1.json.gz"), hojas(raiz))
        assertEquals(listOf("x", "y", "mio"), almacenDePrueba(raiz).leerTrazos("a1").map { it.id })
    }

    @Test
    fun `se apague donde se apague al escribir en una importada, hay una sola hoja y esta completa`() {
        importar(paquete(a, b))
        val momentos = ArrayList<File>()
        almacen.alDarPaso = { momentos += File(temporal.root, "al-escribir${momentos.size}").also { raiz.copyRecursively(it) } }
        escribir("a1", "mio")
        assertEquals("cambiar de carpeta, anotar, escribir la hoja y guardar la biblioteca", 4, momentos.size)
        for ((n, disco) in momentos.withIndex()) {
            val otro = almacenDePrueba(disco)
            assertEquals("paso $n", emptyList<String>(), otro.avisos)
            assertEquals("paso $n", listOf("x", "y") + if (n == 0) emptyList() else listOf("mio"), otro.leerTrazos("a1").map { it.id })
            assertEquals("paso $n", listOf("a1.json.gz", "b1.json.gz"), hojas(disco))
            assertEquals("paso $n", 3, otro.biblioteca.paginas.size)
        }
    }

    @Test
    fun `si quedaran dos, manda la que se cambio aqui`() {
        importar(paquete(a))
        val vieja = File(raiz, "importadas/a1.json.gz").readBytes()
        escribir("a1", "mio")
        File(raiz, "importadas/a1.json.gz").writeBytes(vieja)
        val otro = almacenDePrueba(raiz)
        assertEquals(3, otro.leerTrazos("a1").size)
        importar(paquete(a), en = otro)
        assertEquals(3, almacenDePrueba(raiz).leerTrazos("a1").size)
    }

    @Test
    fun `restaurada en otra tablet, dice lo que falta y el paquete lo repone sin duplicar`() {
        for (reglas in listOf("copia_de_seguridad", "copia_de_seguridad_antigua")) {
            raiz.deleteRecursively()
            val aqui = almacenDePrueba(raiz)
            val notas = arrayOf(a, b, Nota("c", listOf(Hoja("c1", listOf("q")), Hoja("c2", listOf("r")))))
            importar(paquete(*notas), en = aqui)
            aqui.anotar("a1", agregar(trazo("mio", 99)))
            aqui.consolidar("a1")
            aqui.cambiarPapel("c1", Papel(TipoPapel.LINEAS)) // cambia la ficha, no el contenido
            aqui.renombrarCuaderno("importado-b", "Otro nombre")

            val otra = almacenDePrueba(restaurada(reglas))
            assertEquals(1, otra.avisos.size)
            assertTrue(otra.avisos.single(), "A 2 cuadernos importados les falta" in otra.avisos.single())
            assertEquals("lo cambiado sí vuelve", 3, otra.leerTrazos("a1").size)
            for (id in listOf("b1", "c1", "c2")) {
                assertThrows(SinContenido::class.java) { otra.leerPagina(id) }
                assertThrows(SinContenido::class.java) { otra.anotar(id, agregar(trazo("encima", 1))) }
                assertTrue("al achicar no puede contar como vacía", otra.puedeTenerAlgo(id))
            }
            assertThrows(SinContenido::class.java) { otra.moverPagina("c2", "importado-a") }

            var esperan = emptySet<String>()
            val r = importar(paquete(*notas), object : AvancePaquete { override fun alEmpezar(nuevos: Set<String>) { esperan = nuevos } }, otra)
            assertTrue(r.toString(), r.completo)
            assertEquals(listOf(0, 3), listOf(r.nuevos, r.renovadas))
            assertEquals("Drive no debe subirlos sin permiso", setOf("importado-b", "importado-c"), esperan)
            val fin = almacenDePrueba(File(temporal.root, reglas))
            assertEquals(emptyList<String>(), fin.avisos)
            assertEquals(aqui.biblioteca.paginas.keys, fin.biblioteca.paginas.keys)
            assertEquals("Otro nombre", fin.biblioteca.cuadernos.getValue("importado-b").nombre)
            assertEquals("lineas", fin.biblioteca.paginas.getValue("c1").papel?.clave)
            for (p in aqui.biblioteca.paginas.keys) assertEquals(aqui.leerTrazos(p).map { it.id }, fin.leerTrazos(p).map { it.id })
        }
    }

    @Test
    fun `si se pierde la biblioteca, las importadas vuelven a su cuaderno y el paquete las ordena`() {
        val notas = arrayOf(Nota("a", listOf(Hoja("a9", listOf("x")), Hoja("a1", listOf("y")), Hoja("a5"))), b)
        importar(paquete(*notas))
        val antes = almacen.biblioteca
        escribir("a1", "mio")
        File(raiz, "biblioteca.json").delete()
        File(raiz, "biblioteca.anterior.json").delete()
        File(raiz, "documentos").deleteRecursively() // para mirar solo las hojas
        val otro = almacenDePrueba(raiz)
        assertEquals(setOf("importado-a", "importado-b"), otro.biblioteca.cuadernos.keys)
        assertEquals(listOf("y", "mio"), otro.leerTrazos("a1").map { it.id })
        val r = importar(paquete(*notas), en = otro)
        assertTrue(r.toString(), r.completo)
        val fin = almacenDePrueba(raiz)
        assertEquals(emptyList<String>(), fin.avisos)
        assertEquals(antes.cuadernos, fin.biblioteca.cuadernos)
        assertEquals(antes.carpetas, fin.biblioteca.carpetas)
        assertEquals(listOf("a9", "a1", "a5"), fin.biblioteca.paginasDe("importado-a").map { it.id })
        assertEquals(listOf("y", "mio"), fin.leerTrazos("a1").map { it.id })
        assertEquals("lo cambiado se sigue copiando a Drive", setOf("importado-b"), fin.biblioteca.intactos(setOf("importado-a", "importado-b")))
    }

    @Test
    fun `una importada intacta que vuelve de Drive tampoco va en la copia de Android`() {
        importar(paquete(a))
        val datos = File(raiz, "importadas/a1.json.gz").readBytes()
        val otro = almacenDePrueba(File(temporal.root, "otra"))
        otro.incorporarBiblioteca(almacen.biblioteca, mapOf("a1" to otro.incorporarPagina("a1", datos)))
        assertTrue(File(temporal.root, "otra/importadas/a1.json.gz").exists())
        assertEquals(2, otro.leerTrazos("a1").size)
    }

    @Test
    fun `una hoja importada que se mueve a un cuaderno propio va con las propias`() {
        importar(paquete(a))
        almacen.moverPagina("a1", almacen.crearCuaderno("Mío").id)
        assertTrue(File(raiz, "paginas/a1.json.gz").exists())
        assertEquals(listOf("x", "y"), almacenDePrueba(raiz).leerTrazos("a1").map { it.id })
    }

    @Test
    fun `un archivo que no cabe no para a los demas ni atasca el siguiente intento`() {
        val grande = Nota("g", listOf(Hoja("g1", listOf("q"), foto = foto("enorme"))))
        val datos = paquete(a, grande, b) { m -> m.keys.filter { "imagenes" in it && nombreDe(foto()) !in it }.forEach { m[it] = ByteArray((MAXIMO_IMAGEN + 1).toInt()) } }
        repeat(2) {
            val r = importar(datos)
            assertNull(r.interrumpido)
            assertEquals(2, r.completos)
            assertTrue(r.fallidos.single(), "Nota g: uno de sus archivos es demasiado grande" in r.fallidos.single())
        }
    }

    @Test
    fun `si falta memoria al guardar una tanda se deshace, y no se atasca`() {
        importar(paquete(a))
        val antes = almacen.biblioteca
        var pasos = 0
        almacen.alDarPaso = { if (++pasos == 5) throw OutOfMemoryError() } // con las hojas ya puestas y la biblioteca sin guardar
        val completo = paquete(Nota("a", listOf(Hoja("a1", listOf("otro"), version = 9), Hoja("a2"))), b)
        assertThrows(OutOfMemoryError::class.java) { importar(completo) }
        assertEquals(antes, almacen.biblioteca)
        assertEquals(listOf("a1.json.gz"), hojas(raiz))
        assertEquals(listOf("x", "y"), ids("a1"))
        assertEquals(emptyList<String>(), almacenDePrueba(raiz).avisos)
        assertTrue(importar(completo).completo)
    }

    @Test
    fun `se espera al lapiz antes de guardar cada tanda`() {
        val muchos = (1..45).map { Nota("n$it", listOf(Hoja("p$it", listOf("t$it")))) }.toTypedArray()
        val orden = ArrayList<String>()
        importar(paquete(*muchos), object : AvancePaquete {
            override fun cancelar() = false.also { orden += "espera" }
            override fun alGuardar(biblioteca: Biblioteca, milisegundos: Long) { orden += "guarda" }
        })
        val guardados = orden.indices.filter { orden[it] == "guarda" }
        assertEquals("tres tandas y las carpetas", 4, guardados.size)
        for (i in guardados.take(2)) assertEquals("espera", orden[i - 1])
        assertEquals("una por archivo, otra por tanda y la del final", 45 + 2 + 1, orden.count { it == "espera" })
    }

    @Test
    fun `al repetir no se vuelve a abrir lo que ya esta`() {
        val basura = paquete(a) { it["paginas/a1.json.gz"] = "basura".toByteArray() }
        importar(paquete(a))
        // Si aquí hay los mismos bytes, no se miran por dentro: ni siquiera se nota que no son una hoja.
        File(raiz, "importadas/a1.json.gz").writeText("basura")
        assertEquals(emptyList<String>(), importar(basura).fallidos)
    }

    @Test
    fun `anadir una hoja a un cuaderno importado cuenta como cambiarlo`() {
        importar(paquete(a, b))
        fun intactos() = almacen.biblioteca.intactos(setOf("importado-a", "importado-b"))
        assertEquals(setOf("importado-a", "importado-b"), intactos())
        almacen.crearPagina("importado-a")
        assertEquals(setOf("importado-b"), intactos())
        almacen.prepararPdf(pdf(VERTICAL, HORIZONTAL).inputStream()).use { almacen.insertarPdf(it, "importado-b", "b1", listOf(1)) }
        assertEquals(emptySet<String>(), intactos())
    }

    @Test
    fun `las hojas de un cuaderno abierto no se cambian por otras`() {
        importar(paquete(a, b))
        val nuevo = paquete(Nota("a", listOf(Hoja("a1", listOf("otro"), version = 9), Hoja("a2"))), Nota("b", listOf(Hoja("b1", listOf("w"), version = 9))))
        var abierto = "importado-a"
        val mirando = object : AvancePaquete { override fun enUso(cuadernoId: String) = cuadernoId == abierto }
        val r = importar(nuevo, mirando)
        assertEquals(listOf("x", "y"), ids("a1"))
        assertEquals(listOf("w"), ids("b1"))
        assertTrue(r.avisos.single(), "Nota a: estaba abierto" in r.avisos.single())
        assertEquals(emptyList<String>(), r.editados)
        abierto = ""
        importar(nuevo, mirando)
        assertEquals(listOf("otro"), ids("a1"))
    }
}
