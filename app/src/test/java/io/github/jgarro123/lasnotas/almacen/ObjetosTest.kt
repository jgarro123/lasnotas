package io.github.jgarro123.lasnotas.almacen

import io.github.jgarro123.lasnotas.Limites
import io.github.jgarro123.lasnotas.Recuadro
import io.github.jgarro123.lasnotas.almacen.ImagenRechazada.Motivo
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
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
import java.io.InputStream
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.PI

class ObjetosTest {
    @get:Rule
    val temporal = TemporaryFolder()
    private val raiz get() = File(temporal.root, "notas")
    private var espacio = Long.MAX_VALUE
    private lateinit var almacen: AlmacenNotas
    private lateinit var p: String
    private val gato = nombreDe(foto())

    @Before
    fun abrir() {
        almacen = almacenDePrueba(raiz) { espacio }
        p = almacen.crearPagina(almacen.crearCuaderno("C").id).id
    }

    private var aperturas = 0
    private fun reabrir() {
        almacen = almacenDePrueba(raiz, prefijo = "otro${++aperturas}") { espacio }
    }

    private fun recibir(foto: ByteArray = foto()) = almacen.recibirImagen(foto.inputStream()).archivo
    private fun insertar(id: String, foto: ByteArray = foto()) {
        recibir(foto)
        almacen.anotar(p, poner(imagen(id, foto)))
    }

    private fun archivos() = File(raiz, "imagenes").list().orEmpty().sorted()
    private fun ids() = almacen.leerPagina(p).objetos.map { it.id }
    private fun formato() = JSONObject(String(Formato.descomprimir(archivoPagina().readBytes()))).getInt("formato")
    private fun archivoPagina() = File(raiz, "paginas/$p.json.gz")

    // --- Formato ---

    @Test
    fun `imagenes y textos sobreviven al guardado con su lugar y su giro`() {
        val girado = imagen("i").con(marco = Recuadro(10.5f, 20.25f, 300f, 200f, (PI / 6).toFloat()))
        val nota = texto("t", "Hola\nñ 😀 \"x\" ", orden = 1)
        val leida = Formato.leerPagina(Formato.pagina(ContenidoPagina("p", "c", 1, FECHA, listOf(trazo("a")), objetos = listOf(girado, nota))))
        assertEquals(listOf("i", "t"), leida.objetos.map { it.id })
        assertEquals(girado.marco!!.giro, leida.objetos[0].marco!!.giro, 0.001f)
        assertEquals(girado.marco!!.copy(giro = 0f), leida.objetos[0].marco!!.copy(giro = 0f))
        assertEquals(Imagen(gato), leida.objetos[0].contenido)
        assertEquals(nota.contenido, leida.objetos[1].contenido)
        assertEquals(1, leida.trazos.size)
    }

    @Test
    fun `lo desconocido o danado se conserva y no estropea la pagina`() {
        val raros = listOf(
            """{"id":"x","orden":5,"tipo":"holograma","x":1,"y":2,"ancho":3,"alto":4,"extra":{"a":[1]}}""",
            """{"id":"../../fuera","tipo":"imagen","imagen":"../../secreto.jpg","x":1,"y":2,"ancho":3,"alto":4}""",
            """{"id":"y","tipo":"texto","texto":7,"tamano":"gigante","x":"a","ancho":-3}""",
            "{}",
        )
        almacen.anotar(p, agregar(trazo("a")) + poner(texto("t")))
        almacen.consolidar(p)
        val json = JSONObject(String(Formato.descomprimir(archivoPagina().readBytes())))
        raros.forEach { json.getJSONArray("objetos").put(JSONObject(it)) }
        json.getJSONArray("objetos").put("ni siquiera es un objeto")
        archivoPagina().writeBytes(Formato.comprimir(json.toString().toByteArray()))
        reabrir()
        val leida = almacen.leerPagina(p)
        assertEquals(listOf("a"), leida.trazos.map { it.id })
        assertEquals(5, leida.objetos.size)
        assertTrue(leida.objetos.filter { it.id != "t" }.all { it.contenido == null })
        assertNull(leida.objetos.first { it.id == "y" }.marco)
        dibujarSvg(leida, ContornoSimple)
        // Guardar otra cosa no cambia ni una coma de lo que no se entiende.
        almacen.anotar(p, agregar(trazo("b", 1)))
        almacen.consolidar(p)
        val despues = Formato.leerPagina(archivoPagina().readBytes()).objetos.map { it.json }
        raros.forEach { raro -> assertTrue(raro, despues.any { campos(raro) == campos(it) }) }
    }

    private fun campos(json: String) = JSONObject(json).let { j -> j.keys().asSequence().associateWith { j.get(it).toString() } }

    @Test
    fun `mover conserva los campos que no se conocen`() {
        val original = Objeto(JSONObject(imagen("i").json).put("recorte", JSONArray(listOf(1, 2))).toString())
        val movido = original.con(marco = original.marco!!.copy(centroX = 7f))
        assertEquals(7f, movido.marco!!.centroX)
        assertEquals(2, JSONObject(movido.json).getJSONArray("recorte").length())
        assertEquals(FECHA, JSONObject(movido.json).getString("creadoEn"))
    }

    // --- Recortar, copiar y bloquear ---

    private val mitad = Recorte(0.5f, 0f, 1f, 0.5f)
    private fun Objeto.recortado(r: Recorte?): Objeto {
        val entero = marcoEntero!!
        return con(r?.parteDe(entero) ?: entero, Imagen(imagen!!, r))
    }
    private fun iguales(esperado: Recuadro, visto: Recuadro) = listOf(
        esperado.centroX to visto.centroX, esperado.centroY to visto.centroY, esperado.ancho to visto.ancho,
        esperado.alto to visto.alto, esperado.giro to visto.giro,
    ).forEach { (a, b) -> assertEquals(a, b, 0.02f) }

    @Test
    fun `recortar no mueve lo que se ve y se puede volver a la foto entera`() {
        for (giro in listOf(0f, (PI / 2).toFloat(), 0.7f)) {
            val entera = imagen("i").let { it.con(it.marco!!.copy(giro = giro)) }
            val corta = entera.recortado(mitad)
            assertEquals(Imagen(gato, mitad), corta.contenido)
            assertEquals(200f to 150f, corta.marco!!.ancho to corta.marco!!.alto)
            // La esquina superior derecha de la foto sigue en el mismo sitio.
            val (a, b) = listOf(entera, corta).map { it.marco!!.esquinas()[1] }
            assertEquals(a.x, b.x, 0.02f)
            assertEquals(a.y, b.y, 0.02f)
            iguales(entera.marco!!, corta.recortado(null).marco!!)
            assertEquals(Imagen(gato), corta.recortado(null).contenido)
        }
    }

    @Test
    fun `una version sin recorte ve la foto entera y sin deformar`() {
        val datos = JSONObject(imagen("i").recortado(mitad).json)
        assertEquals(listOf(500.0, 700.0, 400.0, 300.0), listOf("x", "y", "ancho", "alto").map { datos.getDouble(it) })
        assertTrue(datos.has("recorte"))
        assertTrue(!JSONObject(imagen("i").recortado(mitad).recortado(null).json).has("recorte"))
    }

    @Test
    fun `mover muchas veces una foto recortada no la va cambiando`() {
        var foto = imagen("i").recortado(Recorte(0.123456f, 0.2f, 0.777f, 0.95f))
        val antes = foto.marco!!
        repeat(200) { foto = foto.con(foto.marco!!.copy(centroX = foto.marco!!.centroX + if (it % 2 == 0) 33.37f else -33.37f)) }
        assertEquals(antes.ancho, foto.marco!!.ancho, 0.05f)
        assertEquals(antes.centroX, foto.marco!!.centroX, 0.5f)
    }

    @Test
    fun `un recorte imposible muestra la foto entera y se conserva`() {
        for (malo in listOf("""{"izquierda":0.9,"arriba":0,"derecha":0.1,"abajo":1}""", """{"izquierda":"a"}""", """{"izquierda":-1,"arriba":0,"derecha":2,"abajo":1}""")) {
            val raro = Objeto(JSONObject(imagen("i").json).put("recorte", JSONObject(malo)).toString())
            assertEquals(imagen("i").marco, raro.marco)
            assertEquals(Imagen(gato), raro.contenido)
            assertTrue(JSONObject(raro.con(orden = 4).json).has("recorte"))
        }
        assertNull(Recorte(0f, 0f, 1f, 1f).oNada())
    }

    @Test
    fun `una copia usa el mismo archivo, conserva el recorte y no nace bloqueada`() {
        val original = imagen("i").recortado(mitad).con(bloqueado = true)
        assertTrue(Objeto(original.json).bloqueado && original.con(orden = 3).bloqueado)
        val copia = original.copia("j", "2026-12-23T00:00:00Z", original.marco!!.copy(centroX = 50f))
        assertEquals(listOf("j", original.contenido, false), listOf(copia.id, copia.contenido, copia.bloqueado))
        assertEquals(50f, copia.marco!!.centroX, 0.02f)
        assertTrue(!JSONObject(copia.json).has("bloqueado"))
        // En otra página de otro cuaderno, el original sigue siendo uno solo.
        insertar("i")
        val otra = almacen.crearPagina(almacen.crearCuaderno("D").id).id
        almacen.anotar(otra, poner(copia))
        almacen.anotar(p, quitar("i"))
        listOf(p, otra).forEach(almacen::consolidar)
        reabrir()
        assertEquals(listOf(gato), archivos())
        assertEquals(copia.contenido, almacen.leerPagina(otra).objetos.single().contenido)
        assertEquals(setOf(gato), almacen.imagenesEnUso())
    }

    // --- Enlaces al libro ---

    @Test
    fun `un enlace sobrevive al guardado y uno invalido se conserva sin seguirse`() {
        val leido = Formato.leerPagina(Formato.pagina(ContenidoPagina("p", "c", 1, FECHA, emptyList(), objetos = listOf(enlace("o", "nota-1"))))).objetos.single()
        assertEquals(Enlace("nota-1", "libro-1", "adarga antigua"), leido.contenido)
        for ((clave, malo) in listOf("enlaceId" to "../x", "enlaceId" to "", "libroId" to "Con espacios", "texto" to " ")) {
            val raro = Objeto(JSONObject(leido.json).put(clave, malo).toString())
            assertNull("$clave=$malo", raro.contenido)
            assertEquals(malo, JSONObject(raro.con(orden = 9).json).getString(clave))
        }
    }

    @Test
    fun `una version que no conoce los enlaces los mueve sin perder nada`() {
        // Para ella es un tipo desconocido, como este.
        val ajeno = Objeto(JSONObject(enlace("o", "nota-1").json).put("tipo", "enlace-del-futuro").toString())
        assertNull(ajeno.contenido)
        val movido = ajeno.con(marco = ajeno.marco!!.copy(centroX = 7f))
        val devuelto = Objeto(JSONObject(movido.json).put("tipo", "enlace").toString())
        assertEquals(Enlace("nota-1", "libro-1", "adarga antigua"), devuelto.contenido)
        assertEquals(7f, devuelto.marco!!.centroX)
    }

    @Test
    fun `la etiqueta se dibuja con formas, dentro de su marco y siguiendo su giro`() {
        for (giro in listOf(0f, (PI / 2).toFloat())) {
            val puesto = enlace("o", "nota-1").let { it.con(it.marco!!.copy(giro = giro)) }
            val pagina = ContenidoPagina("p", "c", 1, FECHA, emptyList(), objetos = listOf(puesto))
            val formas = piezasDe(pagina).map { it as Pieza.Formas }
            assertEquals(listOf(Enlace.RAYA, Enlace.FONDO, Enlace.TINTA), formas.map { it.color })
            assertEquals(3, formas[2].contornos.size) // las dos partes de la flecha y un renglón
            val l = puesto.marco!!.limites()
            for (forma in formas.flatMap { it.contornos }) for (i in forma.indices step 2) {
                assertTrue(forma[i] in l.izquierda - 0.1f..l.derecha + 0.1f && forma[i + 1] in l.arriba - 0.1f..l.abajo + 0.1f)
            }
            assertEquals(3, Regex("<path").findAll(dibujarSvg(pagina, ContornoSimple)).count())
        }
    }

    // --- La cita entera y su raya ---

    private val larga = "palabra ".repeat(250).take(2000)

    @Test
    fun `la cita entera sobrevive al guardado y las etiquetas de antes siguen igual`() {
        almacen.anotar(p, poner(enlace("vieja", "nota-1"), cita("nueva", "nota-2", larga, orden = 1)))
        almacen.consolidar(p)
        reabrir()
        val (vieja, nueva) = almacen.leerPagina(p).objetos
        assertEquals(Enlace("nota-1", "libro-1", "adarga antigua", 22f, completa = false), vieja.contenido)
        assertTrue(!JSONObject(vieja.json).has("cita"))
        assertEquals(Enlace("nota-2", "libro-1", larga, 17f, completa = true), nueva.contenido)
        // Mover una vieja no la convierte.
        val movida = vieja.con(vieja.marco!!.copy(centroY = 900f))
        assertEquals(vieja.contenido, movida.contenido)
        assertTrue(!JSONObject(movida.json).has("cita"))
    }

    /** Lo que hace la 0.20 al mover o agrandar: vuelve a escribir los campos que conoce y no toca los demás. */
    private fun comoVersionAnterior(o: Objeto) = JSONObject(o.json).let {
        Objeto(it.put("texto", it.getString("texto").take(300)).put("tamano", 20).put("y", 900).toString())
    }

    @Test
    fun `una version anterior no pierde ni la cita ni el enlace, aunque mueva la etiqueta`() {
        val original = cita("o", "nota-1", larga)
        // Lo que ella entiende es una etiqueta de las suyas, con el comienzo de la cita.
        val suTexto = JSONObject(original.json).getString("texto")
        assertEquals(larga.take(300), suTexto)
        assertEquals(3, JSONObject(String(Formato.descomprimir(Formato.pagina(ContenidoPagina("p", "c", 1, FECHA, listOf(trazo("a")), objetos = listOf(original)))))).getInt("formato"))
        val devuelta = comoVersionAnterior(original)
        assertEquals(Enlace("nota-1", "libro-1", larga, 20f, completa = true), devuelta.contenido)
        assertEquals(900f, devuelta.marco!!.centroY)
    }

    @Test
    fun `una cita danada deja la etiqueta con su texto corto`() {
        val json = cita("o", "nota-1", larga).json
        for (malo in listOf(7, " ", JSONObject.NULL)) {
            val enlace = Objeto(JSONObject(json).put("cita", malo).toString()).contenido as Enlace
            assertEquals(false, enlace.completa)
            assertEquals(300, enlace.texto.length)
        }
        assertEquals("a", "a😀".hasta(2)) // no se parte un emoji
        assertEquals("a😀", "a😀".hasta(3))
    }

    @Test
    fun `solo las nuevas llevan raya, de lado a lado de la hoja y encima de la etiqueta`() {
        fun rayas(objeto: Objeto, margen: Margen = Margen.NADA) =
            piezasDe(ContenidoPagina("p", "c", 1, FECHA, emptyList(), objetos = listOf(objeto), margen = margen)).filterIsInstance<Pieza.Lineas>()
        assertEquals(0, rayas(enlace("o", "nota-1")).size)
        val nueva = cita("o", "nota-1") // la etiqueta empieza en 180
        assertArrayEquals(floatArrayOf(0f, 159.6f, 1000f, 159.6f), rayas(nueva).single().extremos, 0.01f)
        assertArrayEquals(floatArrayOf(-500f, 159.6f, 1000f, 159.6f), rayas(nueva, Margen(izquierda = 500f)).single().extremos, 0.01f)
        // Se mueve con ella, y sigue recta aunque la etiqueta se gire: queda encima de su punto más alto.
        val movida = nueva.con(nueva.marco!!.copy(centroX = 800f, centroY = 700f))
        assertArrayEquals(floatArrayOf(0f, 659.6f, 1000f, 659.6f), rayas(movida).single().extremos, 0.01f)
        val girada = nueva.con(Recuadro(500f, 700f, 400f, 40f, (PI / 2).toFloat()))
        assertArrayEquals(floatArrayOf(0f, 479.6f, 1000f, 479.6f), rayas(girada).single().extremos, 0.05f)
        assertEquals("pegada al borde no hay dónde ponerla", 0, rayas(cita("o", "nota-1", y = 30f)).size)
        val svg = dibujarSvg(ContenidoPagina("p", "c", 1, FECHA, emptyList(), objetos = listOf(nueva)), ContornoSimple)
        assertTrue("M0 159.6L1000 159.6" in svg)
    }

    @Test
    fun `la cita entera se encaja y la de antes se corta`() {
        val pedidos = ArrayList<String>()
        val letras = object : Letras {
            override fun de(texto: Texto, ancho: Float) = emptyList<FloatArray>().also { pedidos += "${texto.texto.length} ${texto.cursiva}" }
            override fun cortar(texto: Texto, ancho: Float, renglones: Int) = texto.also { pedidos += "cortar $renglones" }
            override fun encajar(texto: Texto, ancho: Float, alto: Float) = texto.also { pedidos += "encajar" }
        }
        piezasDe(ContenidoPagina("p", "c", 1, FECHA, emptyList(), objetos = listOf(enlace("v", "nota-1"), cita("n", "nota-2", larga, orden = 1))), letras)
        assertEquals(listOf("cortar 2", "14 false", "encajar", "${larga.length} true"), pedidos)
    }

    // --- La letra del libro y el cuadrito ---

    private val a4 = Limites(0f, 0f, 1000f, 1414f)
    private val Objeto.enlace get() = contenido as Enlace
    private fun Objeto.otra(zona: Limites = a4) = conOtraForma(zona)!!
    private fun paginaCon(vararg objetos: Objeto) = ContenidoPagina("p", "c", 1, FECHA, emptyList(), objetos = objetos.toList())
    private fun cerca(esperado: Recuadro, real: Recuadro) {
        for ((a, b) in listOf(esperado.centroX to real.centroX, esperado.centroY to real.centroY, esperado.ancho to real.ancho, esperado.alto to real.alto, esperado.giro to real.giro)) {
            assertEquals("$esperado / $real", a, b, 0.03f)
        }
    }

    @Test
    fun `cada generacion conserva su tamano, su letra y sus renglones`() {
        almacen.anotar(p, poner(enlace("a", "n-1"), cita("b", "n-2", larga, orden = 1), citaConLetra("c", "n-3", larga, orden = 2)))
        almacen.consolidar(p)
        reabrir()
        val enlaces = almacen.leerPagina(p).objetos.map { it.con(it.marco!!.copy(centroY = 900f)).enlace } // tampoco al moverlas
        assertEquals(listOf(22f, 17f, 13f), enlaces.map { it.tamano })
        assertEquals(listOf(null, null, "literata"), enlaces.map { it.fuente })
        assertEquals(listOf(false, true, true), enlaces.map { it.completa })
        assertTrue(enlaces.none { it.esCuadro })
        assertTrue(Enlace.TAMANO_NUEVA in Texto.TAMANOS)
        // Las de antes no ganan campos: el archivo es el mismo que escribía la versión que las puso.
        for (o in listOf(enlace("a", "n-1"), cita("b", "n-2"))) assertTrue(listOf("letra", "cuadro").none { JSONObject(o.json).has(it) })
    }

    @Test
    fun `una letra rara no estorba, y una desconocida se guarda por si otra version la tiene`() {
        val json = citaConLetra("o", "nota-1").json
        for (mala in listOf(7, "", "Con Espacios", "../x", "a".repeat(41), JSONObject.NULL)) {
            val leido = Objeto(JSONObject(json).put("letra", mala).toString())
            assertNull("$mala", leido.enlace.fuente)
            assertEquals("adarga antigua", leido.enlace.texto)
        }
        val futura = Objeto(JSONObject(json).put("letra", "letra-del-futuro").toString()).con(orden = 5)
        assertEquals("letra-del-futuro", futura.enlace.fuente)
        // La etiqueta corta de las primeras nunca la usa.
        assertNull(Objeto(JSONObject(enlace("v", "nota-1").json).put("letra", "literata").toString()).enlace.fuente)
    }

    @Test
    fun `de cita a cuadrito y vuelta no cambia nada, en las tres generaciones`() {
        for (puesta in listOf(enlace("o", "nota-1"), cita("o", "nota-1", larga), citaConLetra("o", "nota-1", larga))) {
            val cuadro = Objeto(puesta.otra().json) // guardado y leído
            assertTrue(cuadro.enlace.esCuadro)
            cerca(Recuadro.entre(300f, 180f, 336f, 216f), cuadro.marco!!)
            val vuelta = Objeto(cuadro.otra().json)
            assertEquals(puesta.enlace, vuelta.enlace)
            cerca(puesta.marco!!, vuelta.marco!!)
            assertFalse(JSONObject(vuelta.json).has("cuadro"))
        }
        assertNull(texto("t").conOtraForma(a4))
        assertNull(imagen("i").conOtraForma(a4))
    }

    @Test
    fun `la cita vuelve donde este el cuadrito, con sus medidas y sin salirse de la hoja`() {
        val cuadro = citaConLetra("o", "nota-1", larga).otra()
        fun en(x: Float, y: Float, lado: Float = 36f) = Objeto(cuadro.con(Recuadro.entre(x, y, x + lado, y + lado)).json)
        cerca(Recuadro.entre(100f, 700f, 500f, 740f), en(100f, 700f).otra().marco!!)
        cerca(Recuadro.entre(600f, 1374f, 1000f, 1414f), en(964f, 1378f).otra().marco!!) // la esquina de abajo a la derecha
        cerca(Recuadro.entre(0f, 0f, 400f, 40f), en(-18f, -18f).otra().marco!!) // medio fuera
        cerca(Recuadro.entre(100f, 700f, 500f, 740f), en(100f, 700f, lado = 20f).otra().marco!!) // al mínimo
        assertEquals(larga, en(964f, 1378f, 20f).otra().enlace.texto)
        // Con la hoja ampliada, los bordes son los de la hoja entera.
        cerca(Recuadro.entre(1100f, 700f, 1500f, 740f), en(1100f, 700f).otra(Limites(-500f, 0f, 1500f, 1414f)).marco!!)
        // Girada, vuelve igual de girada.
        val girada = cita("g", "nota-2").let { it.con(it.marco!!.copy(centroY = 700f, giro = (PI / 2).toFloat())) }
        cerca(girada.marco!!, girada.otra().otra().marco!!)
    }

    @Test
    fun `una cita casi fuera de la hoja no deja un cuadrito que no se pueda tocar`() {
        val fuera = cita("o", "nota-1").let { it.con(it.marco!!.copy(centroX = 0f, centroY = 0f)) } // empieza en -200, -20
        cerca(Recuadro.entre(0f, 0f, 36f, 36f), fuera.otra().marco!!)
        val abajo = cita("o", "nota-1").let { it.con(it.marco!!.copy(centroX = 1190f, centroY = 1414f)) } // empieza en 990, 1394
        cerca(Recuadro.entre(964f, 1378f, 1000f, 1414f), abajo.otra().marco!!)
    }

    @Test
    fun `mover, ordenar, bloquear o copiar un cuadrito conserva su forma y su cita`() {
        val cuadro = citaConLetra("o", "nota-1", larga).otra()
        val movido = cuadro.con(cuadro.marco!!.copy(centroX = 700f)).con(orden = 8).con(bloqueado = true)
        val copia = movido.copia("otro", FECHA, cuadro.marco!!.copy(centroY = 900f))
        for (o in listOf(movido, copia)) {
            assertEquals(cuadro.enlace, o.enlace)
            assertEquals(36f, o.marco!!.ancho, 0.01f)
        }
        // Cambiar de hoja es escribirlo en otra: va el mismo objeto.
        val otra = almacen.crearPagina(almacen.biblioteca.paginas.getValue(p).cuadernoId).id
        almacen.anotar(p, poner(copia))
        almacen.anotar(otra, poner(almacen.leerPagina(p).objetos.single()))
        almacen.consolidar(otra)
        reabrir()
        assertEquals(cuadro.enlace, almacen.leerPagina(otra).objetos.single().enlace)
    }

    /** La 0.22 no conoce `cuadro` ni `letra`: ve la cita entera, con la esquina donde está el cuadrito. */
    @Test
    fun `una version anterior no pierde ni la forma ni la letra, y mueve los dos a la vez`() {
        val cuadro = citaConLetra("o", "nota-1", larga).otra().let { it.con(Recuadro.entre(100f, 700f, 140f, 740f)) }
        val json = JSONObject(cuadro.json)
        assertEquals(listOf(300.0, 720.0, 400.0, 40.0), listOf("x", "y", "ancho", "alto").map(json::getDouble))
        assertEquals(3, JSONObject(String(Formato.descomprimir(Formato.pagina(paginaCon(cuadro))))).getInt("formato"))
        // Al moverla escribe los campos que conoce, cada uno con su valor, y deja los demás.
        val vuelve = Objeto(json.put("x", 350).put("y", 820).put("texto", larga.take(300)).put("cita", larga).put("tamano", 13).toString())
        assertEquals(cuadro.enlace, vuelve.enlace)
        cerca(Recuadro.entre(150f, 800f, 190f, 840f), vuelve.marco!!)
        assertEquals("literata", vuelve.otra().enlace.fuente)
    }

    @Test
    fun `un cuadrito danado se ve como cita`() {
        val cuadro = JSONObject(cita("o", "nota-1").otra().json)
        for (malo in listOf("grande", -3, 0, JSONObject.NULL)) {
            val o = Objeto(JSONObject(cuadro.toString()).put("cuadro", malo).toString())
            assertFalse("$malo", o.enlace.esCuadro)
            assertEquals(400f, o.marco!!.ancho)
        }
    }

    @Test
    fun `el cuadrito se dibuja solo con la flecha, dentro de su marco y por delante de las fotos`() {
        val cuadro = citaConLetra("o", "nota-1", larga).otra()
        val letras = Letras { _, _ -> error("no lleva letras") }
        for (lado in listOf(20f, 36f, 300f)) for (giro in listOf(0f, 1f)) {
            val puesto = cuadro.con(Recuadro(500f, 700f, lado, lado, giro))
            val piezas = piezasDe(paginaCon(imagen("foto", orden = 9), puesto), letras) // la foto se puso después
            assertTrue(piezas.first() is Pieza.Foto)
            val formas = piezas.drop(1).map { it as Pieza.Formas } // ninguna raya
            assertEquals(listOf(Enlace.RAYA, Enlace.FONDO, Enlace.TINTA), formas.map { it.color })
            assertEquals(2, formas[2].contornos.size)
            val l = puesto.marco!!.limites()
            for (forma in formas.flatMap { it.contornos }) for (i in forma.indices step 2) {
                assertTrue(forma[i] in l.izquierda - 0.1f..l.derecha + 0.1f && forma[i + 1] in l.arriba - 0.1f..l.abajo + 0.1f)
            }
        }
    }

    // --- Diario ---

    @Test
    fun `poner, mover y quitar se guardan antes y despues de consolidar`() {
        fun comprobar(x: Float, vararg esperados: String) {
            repeat(3) { vuelta ->
                val objetos = almacen.leerPagina(p).objetos
                assertEquals(esperados.toList(), objetos.map { it.id })
                assertEquals(x, objetos.first { it.id == "i" }.marco!!.centroX)
                if (vuelta == 0) almacen.consolidar(p) else reabrir()
            }
        }
        insertar("i")
        almacen.anotar(p, poner(texto("t", orden = 1)) + agregar(trazo("a")))
        comprobar(500f, "i", "t")
        val i = almacen.leerPagina(p).objetos[0]
        almacen.anotar(p, poner(i.con(marco = i.marco!!.copy(centroX = 90f))))
        comprobar(90f, "i", "t")
        almacen.anotar(p, quitar("t"))
        comprobar(90f, "i")
        assertEquals(listOf("a"), almacen.leerTrazos(p).map { it.id })
        val ficha = almacen.biblioteca.paginas.getValue(p)
        assertEquals(listOf(1, listOf(gato)), listOf(ficha.objetos, ficha.imagenes))
    }

    @Test
    fun `una version anterior se detiene desde el primer objeto, tambien sin consolidar`() {
        almacen.anotar(p, agregar(trazo("a")))
        almacen.consolidar(p)
        assertEquals(1, formato())
        almacen.anotar(p, poner(texto("t")))
        assertEquals(3, formato())
        assertEquals(listOf("a"), almacen.leerTrazos(p).map { it.id })
        almacen.consolidar(p)
        assertEquals(3, formato())
        assertEquals(3, JSONObject(File(raiz, "biblioteca.json").readText()).getInt("formato"))
        // Al quitarlo todo vuelve a abrirse en cualquier versión, y otro objeto lo marca de nuevo.
        almacen.anotar(p, quitar("t"))
        almacen.consolidar(p)
        assertEquals(1, formato())
        assertEquals(1, JSONObject(File(raiz, "biblioteca.json").readText()).getInt("formato"))
        almacen.anotar(p, poner(texto("u")))
        assertEquals(3, formato())
    }

    // --- Imágenes ---

    @Test
    fun `el original se guarda intacto y una sola vez`() {
        insertar("i")
        insertar("j")
        assertEquals(listOf(gato), archivos())
        assertArrayEquals(foto(), almacen.imagen(gato)!!.readBytes())
        reabrir()
        assertEquals(listOf("i", "j"), ids())
        assertEquals(setOf(gato), almacen.imagenesEnUso())
    }

    private fun rechazo(foto: ByteArray): Motivo = rechazo(foto.inputStream())
    private fun rechazo(entrada: InputStream, avance: AvanceImportacion = AvanceImportacion()): Motivo {
        val motivo = assertThrows(ImagenRechazada::class.java) { almacen.recibirImagen(entrada, avance) }.motivo
        assertEquals(emptyList<String>(), archivos())
        assertEquals(emptyList<String>(), ids())
        return motivo
    }

    @Test
    fun `una insercion que falla no deja restos`() {
        assertEquals(Motivo.NO_ES_IMAGEN, rechazo("esto es un texto largo".toByteArray()))
        assertEquals(Motivo.NO_ES_IMAGEN, rechazo(ByteArray(0)))
        assertEquals(Motivo.NO_ES_IMAGEN, rechazo(foto("rota")))
        assertEquals(Motivo.NO_SE_LEE, rechazo(object : InputStream() {
            override fun read(): Int = throw IllegalStateException("la nube falló")
            override fun read(b: ByteArray, off: Int, len: Int): Int = throw IllegalStateException("la nube falló")
        }))
        assertEquals(Motivo.ENORME, rechazo(object : InputStream() {
            override fun read() = 1
            override fun read(b: ByteArray, off: Int, len: Int) = len
        }))
        assertEquals(Motivo.CANCELADA, rechazo(foto().inputStream(), object : AvanceImportacion() {
            override fun confirmar() = throw PdfRechazado(PdfRechazado.Motivo.CANCELADA)
        }))
        espacio = 1_000_000
        assertEquals(Motivo.SIN_ESPACIO, rechazo(foto()))
    }

    @Test
    fun `una imagen recibida que no se usa se descarta, y una en uso no`() {
        recibir()
        almacen.descartarImagen(gato)
        assertEquals(emptyList<String>(), archivos())
        insertar("i")
        recibir()
        almacen.descartarImagen(gato)
        assertEquals(listOf(gato), archivos())
    }

    @Test
    fun `un corte antes de anotar no deja nada, y justo despues la termina`() {
        recibir()
        File(raiz, "imagenes/123.tmp").writeText("a medias")
        reabrir()
        assertEquals(emptyList<String>(), archivos())
        insertar("i")
        assertTrue(File(raiz, "imagenes/$gato").renameTo(File(raiz, "imagenes/$gato.importando")))
        assertArrayEquals(foto(), almacen.imagen(gato)!!.readBytes())
        reabrir()
        assertEquals(listOf(gato), archivos())
        assertEquals(listOf("i"), ids())
    }

    @Test
    fun `si algo esta danado no se borra ninguna imagen`() {
        insertar("i")
        assertTrue(File(raiz, "imagenes/$gato").renameTo(File(raiz, "imagenes/$gato.importando")))
        File(raiz, "paginas/$p.diario").writeText("ilegible\n")
        reabrir()
        assertEquals(listOf(gato), archivos())
    }

    @Test
    fun `quitar la imagen conserva el original para poder deshacer`() {
        insertar("i")
        almacen.anotar(p, quitar("i"))
        almacen.consolidar(p)
        reabrir()
        assertEquals(emptySet<String>(), almacen.imagenesEnUso())
        assertEquals(listOf(gato), archivos())
    }

    @Test
    fun `si falta el original la pagina se abre, y al insertarlo de nuevo reaparece`() {
        insertar("i")
        File(raiz, "imagenes/$gato").delete()
        reabrir()
        assertNull(almacen.imagen(gato))
        assertEquals(listOf("i"), ids())
        insertar("j")
        assertArrayEquals(foto(), almacen.imagen(gato)!!.readBytes())
        assertNull(almacen.imagen("../biblioteca.json"))
    }

    @Test
    fun `sin biblioteca la pagina vuelve con sus objetos`() {
        insertar("i")
        almacen.consolidar(p)
        raiz.listFiles()!!.filter { it.isFile }.forEach { it.delete() }
        reabrir()
        assertEquals(listOf("i"), ids())
        assertEquals(setOf(gato), almacen.imagenesEnUso())
        assertEquals(listOf(gato), archivos())
    }

    // --- La imagen elegida para una carpeta o un cuaderno ---

    private fun imagenDe(id: String) = almacen.biblioteca.run { carpetas[id]?.imagen ?: cuadernos[id]?.imagen }

    @Test
    fun `la imagen elegida se guarda, sobrevive a los cambios y se puede quitar`() {
        val carpeta = almacen.crearCarpeta("Viajes").id
        val cuaderno = almacen.crearCuaderno("Diario", carpeta).id
        for (id in listOf(carpeta, cuaderno)) {
            almacen.cambiarImagen(id, recibir())
            assertEquals(gato, imagenDe(id))
        }
        assertEquals(listOf(gato), archivos())
        almacen.renombrarCarpeta(carpeta, "Otros viajes")
        almacen.moverCuaderno(cuaderno, null)
        almacen.borrarCuaderno(cuaderno)
        reabrir()
        almacen.restaurarCuaderno(cuaderno)
        assertEquals(gato, imagenDe(carpeta))
        assertEquals(gato, imagenDe(cuaderno))
        almacen.cambiarImagen(carpeta, null)
        almacen.cambiarImagen(cuaderno, null)
        reabrir()
        assertNull(imagenDe(carpeta))
        assertNull(imagenDe(cuaderno))
        assertEquals(emptySet<String>(), almacen.imagenesEnUso())
    }

    @Test
    fun `una portada en uso nunca se borra, tampoco desde la papelera ni tras un corte`() {
        val carpeta = almacen.crearCarpeta("Viajes").id
        almacen.cambiarImagen(carpeta, recibir())
        almacen.borrarCarpeta(carpeta)
        assertEquals(setOf(gato), almacen.imagenesEnUso())
        // Un corte entre guardar la ficha y terminar la imagen.
        assertTrue(File(raiz, "imagenes/$gato").renameTo(File(raiz, "imagenes/$gato.importando")))
        reabrir()
        assertEquals(listOf(gato), archivos())
        recibir()
        almacen.descartarImagen(gato)
        assertEquals(listOf(gato), archivos())
    }

    @Test
    fun `si no se puede elegir no cambia nada ni quedan restos`() {
        val carpeta = almacen.crearCarpeta("Viajes").id
        assertThrows(IllegalArgumentException::class.java) { almacen.cambiarImagen(carpeta, gato) } // no se ha recibido
        assertThrows(IllegalArgumentException::class.java) { almacen.cambiarImagen(carpeta, "../biblioteca.json") }
        recibir()
        assertThrows(IllegalArgumentException::class.java) { almacen.cambiarImagen("no-existe", gato) }
        assertEquals(emptyList<String>(), archivos())
        assertNull(imagenDe(carpeta))
    }

    @Test
    fun `la imagen elegida es opcional, no sube el formato y si esta mal se ignora`() {
        val carpeta = almacen.crearCarpeta("Viajes").id
        val archivo = File(raiz, "biblioteca.json")
        assertTrue("\"imagen\"" !in archivo.readText()) // igual que las de antes
        almacen.cambiarImagen(carpeta, recibir())
        assertEquals(1, JSONObject(archivo.readText()).getInt("formato"))
        archivo.writeText(archivo.readText().replace(gato, "../../secreto.jpg"))
        reabrir()
        assertEquals("Viajes", almacen.biblioteca.carpetas.getValue(carpeta).nombre)
        assertNull(imagenDe(carpeta))
        assertEquals(listOf(gato), archivos())
    }

    @Test
    fun `reconoce el formato por su contenido`() {
        fun formato(inicio: String) = temporal.newFile().apply { writeBytes(inicio.toByteArray(Charsets.ISO_8859_1)) }.let(::formatoDeImagen)
        assertEquals("jpg", formato("\u00FF\u00D8\u00FF\u00E0 resto del archivo"))
        assertEquals("png", formato("\u0089PNG\r\n\u001A\n resto"))
        assertEquals("webp", formato("RIFF1234WEBPVP8 "))
        assertEquals("heic", formato("\u0000\u0000\u0000\u0018ftypheic"))
        assertNull(formato("\u0000\u0000\u0000\u0018ftypisom")) // un video
        assertNull(formato("%PDF-1.7 resto"))
        assertNull(formato("corto"))
    }

    // --- Dibujo ---

    @Test
    fun `el dibujo lleva los objetos entre la hoja y la tinta, cada uno en su orden`() {
        val pagina = ContenidoPagina(
            "p", "c", 1, FECHA, listOf(trazo("a")), papel = Papel(TipoPapel.LINEAS),
            objetos = listOf(texto("t", orden = 2), imagen("i", orden = 1)),
        )
        val svg = dibujarSvg(pagina, ContornoSimple, reducidas = { Reducida("image/png", byteArrayOf(1, 2, 3), 4, 3) })
        val nodos = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(svg.byteInputStream()).documentElement.childNodes
        assertEquals(listOf("rect", "path", "image", "path", "path"), List(nodos.length) { nodos.item(it).nodeName })
        val foto = nodos.item(2).attributes
        assertEquals("data:image/png;base64,AQID", foto.getNamedItem("href").nodeValue)
        assertEquals("translate(500 700) rotate(0) translate(-200 -150)", foto.getNamedItem("transform").nodeValue)
        // Sin el original queda su hueco, no una referencia rota.
        assertTrue("<image" !in dibujarSvg(pagina, ContornoSimple))
    }

    @Test
    fun `las copias reciben la foto ya recortada y en su sitio`() {
        val pedidas = ArrayList<Imagen>()
        val svg = dibujarSvg(ContenidoPagina("p", "c", 1, FECHA, emptyList(), objetos = listOf(imagen("i").recortado(mitad))), ContornoSimple, reducidas = {
            pedidas += it
            Reducida("image/png", byteArrayOf(1), 2, 2)
        })
        assertEquals(listOf(Imagen(gato, mitad)), pedidas)
        assertTrue(svg, "<image width=\"200\" height=\"150\"" in svg && "translate(600 625) rotate(0) translate(-100 -75)" in svg)
    }

    @Test
    fun `las letras giran con su cuadro`() {
        val girado = texto("t").con(marco = Recuadro(300f, 100f, 200f, 40f, (PI / 2).toFloat()))
        val piezas = piezasDe(ContenidoPagina("p", "c", 1, FECHA, emptyList(), objetos = listOf(girado))) { _, _ -> listOf(floatArrayOf(0f, 0f, 200f, 0f, 200f, 40f)) }
        val forma = (piezas.single() as Pieza.Formas).contornos.single()
        assertArrayEquals(floatArrayOf(320f, 0f, 320f, 200f, 280f, 200f), forma, 0.01f)
    }
}
