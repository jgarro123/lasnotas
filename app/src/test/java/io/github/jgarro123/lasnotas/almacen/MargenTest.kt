package io.github.jgarro123.lasnotas.almacen

import io.github.jgarro123.lasnotas.Limites
import io.github.jgarro123.lasnotas.Recuadro
import org.json.JSONObject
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

/** Ampliar una página: que se guarde sin tocar lo escrito y sin afectar a quien no lo usa. */
class MargenTest {
    @get:Rule val temporal = TemporaryFolder()
    private val raiz get() = File(temporal.root, "notas")
    private lateinit var almacen: AlmacenNotas
    private val media = Margen(izquierda = 500f, arriba = 707f, derecha = 330.5f)

    @Before fun abrir() { almacen = almacenDePrueba(raiz) }

    private fun reabrir() { almacen = almacenDePrueba(raiz, prefijo = "n${System.nanoTime()}") }
    private fun hoja() = almacen.crearPagina(almacen.crearCuaderno("C").id).id
    private fun libro(paginas: Int = 3) = almacen.importarPdf("Libro", null, pdf(*Array(paginas) { if (it % 2 == 0) VERTICAL else HORIZONTAL }).inputStream()).id
    private fun archivo(p: String) = File(raiz, "paginas/$p.json.gz")
    private fun formato(p: String) = JSONObject(String(Formato.descomprimir(archivo(p).readBytes()))).getInt("formato")
    private fun formatoBiblioteca() = JSONObject(File(raiz, "biblioteca.json").readText()).getInt("formato")
    private fun ampliar(p: String, m: Margen = media) = almacen.cambiarMargenes(mapOf(p to m))
    private fun fuera(id: String) = trazo(id, desde = -480.25f)

    @Test fun `se guarda con PDF y sin el, y lo escrito no cambia`() {
        val sinPdf = hoja()
        val conPdf = libro().let { almacen.biblioteca.paginasDe(it)[1].id }
        for (p in listOf(sinPdf, conPdf)) {
            almacen.anotar(p, agregar(trazo("a-$p")))
            almacen.consolidar(p)
            val antes = archivo(p).readBytes()
            val medidas = almacen.leerPagina(p).run { ancho to alto }
            ampliar(p)
            assertArrayEquals("no se toca el archivo de la página", antes, archivo(p).readBytes())
            reabrir()
            val leida = almacen.leerPagina(p)
            assertEquals(media, leida.margen)
            assertEquals("el original mide lo mismo", medidas, leida.ancho to leida.alto)
            assertEquals(Limites(-500f, -707f, leida.ancho + 330.5f, leida.alto), leida.zona)
            assertArrayEquals(trazo("a").puntos.x, leida.trazos.single().puntos.x, 0f)
        }
    }

    @Test fun `todo el cuaderno es una sola escritura y no abre paginas`() {
        val c = libro(300)
        val paginas = almacen.biblioteca.paginasDe(c)
        almacen.anotar(paginas[7].id, agregar(trazo("a")))
        almacen.consolidar(paginas[7].id)
        val archivos = File(raiz, "paginas").listFiles()!!.associate { it.name to it.lastModified() }
        val revision = almacen.biblioteca.revision
        almacen.cambiarMargenes(paginas.associate { it.id to Margen(derecha = it.ancho / 2) })
        assertEquals(revision + 1, almacen.biblioteca.revision)
        assertEquals(archivos, File(raiz, "paginas").listFiles()!!.associate { it.name to it.lastModified() })
        reabrir()
        // La misma proporción de cada original, aunque midan distinto.
        assertTrue(almacen.biblioteca.paginasDe(c).all { it.margen.derecha == it.ancho / 2 })
        almacen.cambiarMargenes(almacen.biblioteca.paginas.mapValues { it.value.margen })
        assertEquals("sin cambios no se escribe", revision + 1, almacen.biblioteca.revision)
    }

    @Test fun `un corte al cambiar todo el cuaderno deja todas como estaban`() {
        val c = libro(20)
        val nuevo = almacen.biblioteca.paginasDe(c).associate { it.id to media }
        val estorbo = File(raiz, "biblioteca.json.tmp/x").apply { parentFile!!.mkdirs(); writeText("x") }
        assertThrows(Exception::class.java) { almacen.cambiarMargenes(nuevo) }
        assertTrue(almacen.biblioteca.paginasDe(c).all { it.margen.esNada })
        estorbo.parentFile!!.deleteRecursively()
        reabrir()
        assertTrue(almacen.biblioteca.paginasDe(c).all { it.margen.esNada })
        almacen.cambiarMargenes(nuevo)
        reabrir()
        assertTrue(almacen.biblioteca.paginasDe(c).all { it.margen == media })
    }

    @Test fun `las coordenadas negativas aguantan el diario y el archivo`() {
        val p = hoja()
        ampliar(p)
        almacen.anotar(p, agregar(fuera("a")))
        almacen.anotar(p, poner(imagen("foto").con(Recuadro(-250f, -300f, 100f, 80f))))
        fun comprobar(cuando: String) = almacen.leerPagina(p).let {
            assertArrayEquals(cuando, fuera("a").puntos.x, it.trazos.single().puntos.x, 0.0006f)
            assertEquals(cuando, -250f, it.objetos.single().marco!!.centroX, 0f)
        }
        comprobar("en el diario, sin cerrar")
        reabrir()
        comprobar("tras un corte")
        almacen.consolidar(p)
        reabrir()
        comprobar("en el archivo")
    }

    @Test fun `si se pierde la biblioteca lo escrito en la extension sigue dentro de la hoja`() {
        val sueltas = hoja()
        val delPdf = libro().let { almacen.biblioteca.paginasDe(it)[0].id }
        for (p in listOf(sueltas, delPdf)) {
            almacen.anotar(p, agregar(trazo("antes-$p")))
            almacen.consolidar(p)
            ampliar(p, Margen(abajo = 100f))
            almacen.anotar(p, agregar(trazo("medio-$p")))
            ampliar(p)
            almacen.anotar(p, agregar(fuera("despues-$p"))) // sin consolidar: solo está en el diario
        }
        File(raiz, "biblioteca.json").delete()
        File(raiz, "biblioteca.anterior.json").delete()
        raiz.listFiles()!!.filter { it.name.startsWith("biblioteca") }.forEach { it.delete() }
        reabrir()
        for (p in listOf(sueltas, delPdf)) {
            assertEquals(media, almacen.leerPagina(p).margen)
            assertEquals(listOf("antes-$p", "medio-$p", "despues-$p").toSet(), almacen.leerTrazos(p).map { it.id }.toSet())
        }
    }

    @Test fun `el formato 4 solo aparece en lo que se amplia, y se va al quitarlo`() {
        val normal = hoja()
        val ampliada = hoja()
        for (p in listOf(normal, ampliada)) almacen.anotar(p, agregar(trazo(p)))
        listOf(normal, ampliada).forEach(almacen::consolidar)
        assertEquals("quien no amplía puede volver a cualquier versión", listOf(1, 1, 1), listOf(formatoBiblioteca(), formato(normal), formato(ampliada)))

        ampliar(ampliada)
        almacen.anotar(ampliada, agregar(fuera("b")))
        assertEquals("ya antes de cerrar la página", 4, formato(ampliada))
        almacen.consolidar(ampliada)
        almacen.anotar(normal, agregar(trazo("c")))
        almacen.consolidar(normal)
        assertEquals(listOf(4, 1, 4), listOf(formatoBiblioteca(), formato(normal), formato(ampliada)))

        almacen.anotar(ampliada, quitar("b"))
        ampliar(ampliada, Margen.NADA)
        almacen.consolidar(ampliada)
        assertEquals(listOf(1, 1, 1), listOf(formatoBiblioteca(), formato(normal), formato(ampliada)))
        assertFalse("margen" in File(raiz, "biblioteca.json").readText())
    }

    @Test fun `los objetos y el papel siguen en el formato 3`() {
        val p = hoja()
        almacen.anotar(p, poner(texto("t")))
        assertEquals(3, formato(p))
        almacen.consolidar(p)
        almacen.cambiarPapel(p, Papel(TipoPapel.LINEAS))
        assertEquals(listOf(3, 3), listOf(formatoBiblioteca(), formato(p)))
    }

    @Test fun `un margen que no se entiende no impide abrir`() {
        val p = hoja()
        ampliar(p)
        val biblioteca = File(raiz, "biblioteca.json")
        val json = JSONObject(biblioteca.readText())
        json.getJSONArray("paginas").getJSONObject(0).put("margen", JSONObject("""{"izquierda":-5,"arriba":"x","derecha":20}"""))
        biblioteca.writeText(json.toString())
        reabrir()
        assertEquals(Margen(derecha = 20f), almacen.leerPagina(p).margen)
    }

    @Test fun `cada lado llega a una pagina entera sin pasar del tope`() {
        assertEquals(1f, Margen.NADA.tope(Lado.DERECHA, 1000f, 1414f), 0f)
        assertEquals("a los dos lados sí", 1f, Margen(izquierda = 1000f).tope(Lado.DERECHA, 1000f, 1414f), 0f)
        val dosLados = Margen(izquierda = 1000f, derecha = 1000f)
        val abajo = dosLados.tope(Lado.ABAJO, 1000f, 1414f)
        assertTrue("$abajo", abajo in 0.41f..0.42f)
        val zona = dosLados.copy(abajo = abajo * 1414f).zona(1000f, 1414f)
        assertEquals(Margen.SUPERFICIE, zona.ancho * zona.alto, 10f)
        assertEquals("lo que ya mide cuenta como suyo", 1f, Margen(derecha = 1000f).tope(Lado.DERECHA, 1000f, 1414f), 0f)
        assertEquals("un original enorme se queda como está", 0f, Margen.NADA.tope(Lado.ABAJO, 1000f, 9000f), 0f)
    }

    @Test fun `insertar un PDF en medio conserva los margenes, tambien el de una hoja vacia`() {
        val c = almacen.crearCuaderno("C").id
        val (a, vacia, b) = List(3) { almacen.crearPagina(c).id }
        for (p in listOf(a, b)) almacen.anotar(p, agregar(fuera(p)))
        almacen.cambiarMargenes(mapOf(a to media, vacia to Margen(abajo = 1414f), b to Margen(izquierda = 1000f)))
        almacen.prepararPdf(pdf(VERTICAL, HORIZONTAL).inputStream()).use { almacen.insertarPdf(it, c, a, listOf(0, 1)) }
        almacen.prepararPdf(pdf(VERTICAL).inputStream()).use { almacen.insertarPdf(it, c, vacia, listOf(0)) }
        reabrir()
        val paginas = almacen.biblioteca.paginasDe(c)
        assertEquals(listOf(a, null, null, null, vacia, b), paginas.map { if (it.fondo == null) it.id else null })
        assertEquals(
            listOf(media, Margen.NADA, Margen.NADA, Margen.NADA, Margen(abajo = 1414f), Margen(izquierda = 1000f)), paginas.map { it.margen },
        )
        assertEquals(-480.25f, almacen.leerPagina(b).trazos.single().puntos.x[0], 0f)
    }

    @Test fun `ampliar y elegir una imagen para el cuaderno conviven`() {
        val p = hoja()
        val c = almacen.biblioteca.paginas.getValue(p).cuadernoId
        val imagen = almacen.recibirImagen(foto().inputStream()).archivo
        almacen.cambiarImagen(c, imagen)
        ampliar(p)
        reabrir()
        assertEquals(imagen to media, almacen.biblioteca.cuadernos.getValue(c).imagen to almacen.leerPagina(p).margen)
        ampliar(p, Margen.NADA)
        assertEquals("la imagen no sube el formato", 1, formatoBiblioteca())
    }

    @Test fun `lo que pasa del tope se ve entero y no se recorta solo`() {
        val p = hoja()
        val pasado = Margen(izquierda = 1100f, arriba = 1555f, derecha = 1100f, abajo = 1555f)
        ampliar(p, pasado)
        almacen.anotar(p, agregar(trazo("a", desde = -1090f)))
        almacen.consolidar(p)
        reabrir()
        val leida = almacen.leerPagina(p)
        assertEquals(pasado, leida.margen)
        assertEquals(Limites(-1100f, -1555f, 2100f, 2969f), leida.zona)
        assertEquals("pero no se puede pedir más", 0f, pasado.tope(Lado.DERECHA, 1000f, 1414f), 0f)
    }

    /** Una hoja sin PDF de otro tamaño: la app aún no las crea, pero las lee y las guarda. */
    private fun deTamano(p: String, ancho: Any, alto: Any) {
        val biblioteca = File(raiz, "biblioteca.json")
        val json = JSONObject(biblioteca.readText())
        json.getJSONArray("paginas").let { l -> (0 until l.length()).map(l::getJSONObject) }.single { it.getString("id") == p }.put("ancho", ancho).put("alto", alto)
        biblioteca.writeText(json.toString())
        reabrir()
    }

    @Test fun `una hoja sin PDF puede tener otro tamano`() {
        val p = hoja()
        val normal = hoja()
        deTamano(p, 1414, 1000)
        almacen.anotar(p, agregar(trazo("a", desde = 1300f))) // solo en el diario
        almacen.anotar(normal, agregar(trazo("b")))
        almacen.consolidar(normal)
        assertEquals(listOf(4, 4, 1), listOf(formatoBiblioteca(), formato(p), formato(normal)))
        reabrir()
        assertEquals(1414f to 1000f, almacen.leerPagina(p).run { ancho to alto })
        assertEquals(1000f to 1414f, almacen.leerPagina(normal).run { ancho to alto })
        assertFalse("en las de siempre no se escribe", "ancho" in JSONObject(File(raiz, "biblioteca.json").readText()).getJSONArray("paginas").toString().substringAfter(normal))

        raiz.listFiles()!!.filter { it.name.startsWith("biblioteca") }.forEach { it.delete() }
        reabrir()
        assertEquals("también al rescatarla", 1414f to 1000f, almacen.leerPagina(p).run { ancho to alto })
        assertEquals(1000f to 1414f, almacen.leerPagina(normal).run { ancho to alto })
    }

    @Test fun `un tamano que no se entiende es el de siempre`() {
        val p = hoja()
        for ((ancho, alto) in listOf<Pair<Any, Any>>("x" to 5, -3 to 1000, 1000 to 1e12)) {
            deTamano(p, ancho, alto)
            assertEquals("$ancho x $alto", 1000f to 1414f, almacen.leerPagina(p).run { this.ancho to this.alto })
        }
    }

    @Test fun `una huerfana con un tamano absurdo se rescata con el de siempre`() {
        val p = hoja()
        almacen.anotar(p, agregar(trazo("a")))
        almacen.consolidar(p)
        val json = JSONObject(String(Formato.descomprimir(archivo(p).readBytes()))).put("ancho", 1e12).put("alto", 1e12)
        archivo(p).writeBytes(Formato.comprimir(json.toString().toByteArray()))
        raiz.listFiles()!!.filter { it.name.startsWith("biblioteca") }.forEach { it.delete() }
        reabrir()
        val leida = almacen.leerPagina(p)
        assertEquals(1000f to 1414f, leida.ancho to leida.alto)
        assertEquals(listOf("a"), leida.trazos.map { it.id })
    }
}
