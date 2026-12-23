package io.github.jgarro123.lasnotas.almacen

import io.github.jgarro123.lasnotas.Limites
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PapelTest {
    @get:Rule
    val temporal = TemporaryFolder()
    private val raiz get() = File(temporal.root, "notas")
    private lateinit var almacen: AlmacenNotas
    private val lineas = Papel(TipoPapel.LINEAS)
    private val puntos = Papel(TipoPapel.PUNTOS, 24f, 0xFFB9CFE8.toInt())

    @Before
    fun abrir() {
        almacen = almacenDePrueba(raiz)
    }

    private var aperturas = 0
    private fun reabrir() {
        almacen = almacenDePrueba(raiz, prefijo = "otro${++aperturas}")
    }

    private fun papel(p: String) = almacen.leerPagina(p).papel
    private fun formatoBiblioteca() = JSONObject(File(raiz, "biblioteca.json").readText()).getInt("formato")
    private fun formato(p: String) = JSONObject(String(Formato.descomprimir(almacen.paginaLista(p)!!.datos))).getInt("formato")
    private fun escribir(p: String, id: String) {
        almacen.anotar(p, agregar(trazo(id)))
        almacen.consolidar(p)
    }

    @Test
    fun `la pagina nueva hereda la hoja de su cuaderno`() {
        val c = almacen.crearCuaderno("C", papel = lineas).id
        val p = almacen.crearPagina(c).id
        assertEquals(lineas, papel(p))
        assertNull(almacen.biblioteca.paginas.getValue(p).papel)
        val antes = almacen.biblioteca
        reabrir()
        assertEquals(antes, almacen.biblioteca)
        assertEquals(lineas, papel(p))
    }

    @Test
    fun `se cambia una pagina o todo el cuaderno`() {
        val c = almacen.crearCuaderno("C", papel = lineas).id
        val (p, q) = List(2) { almacen.crearPagina(c).id }
        almacen.cambiarPapel(p, puntos)
        assertEquals(listOf(puntos, lineas), listOf(papel(p), papel(q)))
        almacen.cambiarPapel(q, Papel.BLANCA)
        reabrir()
        assertEquals(listOf(puntos, Papel.BLANCA), listOf(papel(p), papel(q)))
        almacen.cambiarPapelDelCuaderno(c, puntos)
        assertEquals(listOf(puntos, puntos), listOf(papel(p), papel(q)))
        assertEquals(puntos, papel(almacen.crearPagina(c).id))
        // Volver a la del cuaderno no deja una excepción.
        almacen.cambiarPapel(p, lineas)
        almacen.cambiarPapel(p, puntos)
        assertNull(almacen.biblioteca.paginas.getValue(p).papel)
    }

    @Test
    fun `una pagina que cambia de cuaderno conserva su hoja`() {
        val uno = almacen.crearCuaderno("Uno", papel = lineas).id
        val dos = almacen.crearCuaderno("Dos", papel = puntos).id
        val p = almacen.crearPagina(uno).id
        almacen.moverPagina(p, dos)
        assertEquals(lineas, papel(p))
        almacen.moverPagina(p, uno)
        assertEquals(lineas, papel(p))
        assertNull(almacen.biblioteca.paginas.getValue(p).papel)
    }

    @Test
    fun `solo sube el formato de lo que usa otra hoja, y vuelve al quitarla`() {
        val c = almacen.crearCuaderno("C").id
        val p = almacen.crearPagina(c).id
        escribir(p, "a")
        assertEquals(listOf(1, 1), listOf(formatoBiblioteca(), formato(p)))
        almacen.cambiarPapelDelCuaderno(c, lineas)
        escribir(p, "b")
        assertEquals(listOf(3, 3), listOf(formatoBiblioteca(), formato(p)))
        almacen.cambiarPapelDelCuaderno(c, Papel.BLANCA)
        escribir(p, "c")
        assertEquals(listOf(1, 1), listOf(formatoBiblioteca(), formato(p)))
        assertEquals(listOf("a", "b", "c"), almacen.leerTrazos(p).map { it.id })
    }

    @Test
    fun `sin biblioteca la pagina suelta vuelve con su hoja`() {
        val p = almacen.crearPagina(almacen.crearCuaderno("C", papel = puntos).id).id
        escribir(p, "a")
        raiz.listFiles()!!.filter { it.isFile }.forEach { it.delete() }
        reabrir()
        assertEquals(puntos, papel(p))
    }

    @Test
    fun `una hoja desconocida se conserva y una ilegible no impide abrir`() {
        val c = almacen.crearCuaderno("C", papel = lineas).id
        val archivo = File(raiz, "biblioteca.json")
        fun con(papel: Any) {
            val json = JSONObject(archivo.readText())
            json.getJSONArray("cuadernos").getJSONObject(0).put("papel", papel)
            archivo.writeText(json.toString())
            reabrir()
        }
        con(JSONObject("""{"tipo":"pentagrama","separacion":40,"color":"#FF112233"}"""))
        val raro = almacen.biblioteca.cuadernos.getValue(c).papel!!
        assertEquals(TipoPapel.BLANCA, raro.tipo)
        assertEquals(0, raro.lineas(1000f, 1414f).size)
        almacen.renombrarCuaderno(c, "D")
        reabrir()
        assertEquals(Papel("pentagrama", 40f, 0xFF112233.toInt()), almacen.biblioteca.cuadernos.getValue(c).papel)
        con(JSONObject("""{"tipo":"lineas","separacion":"mucha","color":7}"""))
        assertEquals(lineas.copy(color = 7), almacen.biblioteca.cuadernos.getValue(c).papel)
        con("basura")
        assertNull(almacen.biblioteca.cuadernos.getValue(c).papel)
        assertTrue(almacen.avisos.isEmpty())
    }

    @Test
    fun `las lineas caben en la hoja y la cuadricula queda centrada`() {
        for (tipo in TipoPapel.entries) for ((ancho, alto) in listOf(1000f to 1414f, 1415f to 1000f, 20f to 5000f)) {
            val papel = Papel(tipo, 24f)
            val todo = papel.lineas(ancho, alto) + papel.puntos(ancho, alto)
            for (i in todo.indices step 2) assertTrue(todo[i] in 0f..ancho && todo[i + 1] in 0f..alto)
        }
        val verticales = Papel(TipoPapel.CUADRICULA, 48f).lineas(1000f, 1414f).toList().chunked(4).filter { it[0] == it[2] }.map { it[0] }
        assertEquals(1000f, verticales.first() + verticales.last(), 0.01f)
        assertEquals(48f, verticales[1] - verticales[0], 0.01f)
        // Una separación absurda no llena la hoja de miles de líneas.
        assertTrue(Papel(TipoPapel.CUADRICULA, 0.001f).lineas(1000f, 1414f).size < 1200)
    }

    @Test
    fun `el dibujo lleva la hoja debajo de la tinta, salvo sobre un PDF`() {
        fun svg(papel: Papel, fondo: Fondo? = null) =
            dibujarSvg(ContenidoPagina("p", "c", 1, FECHA, listOf(trazo("a")), fondo = fondo, papel = papel), ContornoSimple)
        val conLineas = svg(lineas)
        assertTrue(conLineas.indexOf("stroke=\"#c5cbd3\"") in 1 until conLineas.indexOf("fill=\"#1b2440\""))
        assertTrue(svg(puntos).contains("stroke-linecap=\"round\""))
        assertTrue(!svg(lineas, Fondo("ab".repeat(32), 0)).contains("stroke"))
        assertEquals(svg(Papel.BLANCA), svg(Papel("pentagrama")))
    }

    private val crema = 0xFFFFFAEE.toInt()

    @Test
    fun `lo guardado antes se lee igual y se vuelve a escribir igual`() {
        val antes = """{"papel":{"tipo":"cuadricula","separacion":34,"color":"#FFC5CBD3"}}"""
        val leido = Formato.leerPapel(JSONObject(antes))!!
        assertEquals(Papel(TipoPapel.CUADRICULA), leido)
        assertEquals(1f, leido.grosorLinea, 0f)
        assertEquals(2f, leido.radioPunto, 0f)
        assertEquals(Papel.COLOR, leido.colorGuias)
        assertEquals(JSONObject(antes).getJSONObject("papel").toString(), Formato.papel(leido).toString())
    }

    @Test
    fun `los ajustes nuevos se guardan en el cuaderno y en la pagina`() {
        val mia = Papel(TipoPapel.PUNTOS, 61.5f, 0x803366CC.toInt(), 2.25f, crema)
        val p = almacen.crearPagina(almacen.crearCuaderno("C", papel = mia).id).id
        escribir(p, "a")
        reabrir()
        assertEquals(mia, papel(p))
        assertEquals(mia, Formato.leerPagina(almacen.paginaLista(p)!!.datos).papel)
    }

    @Test
    fun `una hoja sin guias pero de color no es una hoja blanca`() {
        val color = Papel(TipoPapel.BLANCA, colorHoja = crema)
        assertTrue(Papel.BLANCA.esBlanca && !color.esBlanca)
        val c = almacen.crearCuaderno("C", papel = color).id
        val (p, q) = List(2) { almacen.crearPagina(c).id }
        escribir(p, "a")
        assertEquals(listOf(3, 3), listOf(formatoBiblioteca(), formato(p)))
        almacen.cambiarPapel(q, Papel.BLANCA)
        reabrir()
        assertEquals(listOf(color, Papel.BLANCA), listOf(papel(p), papel(q)))
        // Las guías que no se ven no cuentan: sigue siendo la del cuaderno.
        almacen.cambiarPapel(q, Papel(TipoPapel.BLANCA, 80f, 7, 3f, crema))
        assertNull(almacen.biblioteca.paginas.getValue(q).papel)
        almacen.cambiarPapelDelCuaderno(c, Papel(TipoPapel.BLANCA, 80f))
        assertNull(almacen.biblioteca.cuadernos.getValue(c).papel)
    }

    @Test
    fun `los valores extranos no tapan la hoja ni la dejan sin color`() {
        fun leer(papel: String) = Formato.leerPapel(JSONObject("""{"papel":$papel}"""))!!
        val roto = leer("""{"tipo":"puntos","separacion":1e30,"grosor":"mucho","colorHoja":"crema"}""")
        assertEquals(listOf(Papel.GROSOR, Papel.BLANCO.toFloat()), listOf(roto.grosor, roto.colorHoja.toFloat()))
        assertTrue(roto.puntos(1000f, 1414f).size < 100)
        assertEquals(Papel.GROSOR, leer("""{"tipo":"lineas","grosor":-3}""").grosor, 0f)
        for (grosor in listOf(1e-9f, 1f, 1e9f)) for (separacion in listOf(0.001f, 15f, 1e9f)) {
            val papel = Papel(TipoPapel.PUNTOS, separacion, grosor = grosor)
            val paso = separacion.coerceIn(10f, 300f)
            assertTrue(papel.grosorLinea in 0.1f..paso / 2)
            assertTrue("siempre queda hoja entre los puntos", papel.radioPunto * 2 in 0.1f..paso / 2)
        }
        // Una hoja translúcida no existe.
        assertEquals(crema, leer("""{"tipo":"blanca","colorHoja":"#10FFFAEE"}""").colorHoja)
    }

    @Test
    fun `la opacidad mezcla la guia con el color de la hoja`() {
        fun guias(color: Long, hoja: Int = Papel.BLANCO) = Papel(TipoPapel.LINEAS, color = color.toInt(), colorHoja = hoja).colorGuias
        assertEquals(0xFF102030.toInt(), guias(0xFF102030, crema))
        assertEquals(crema, guias(0x00102030, crema))
        assertEquals(0xFF7F7F7F.toInt(), guias(0x80000000))
    }

    @Test
    fun `los milimetros van de medio en medio y respetan los de siempre`() {
        for (medios in 6..60) assertEquals(medios / 2f, Papel.aMm(Papel.deMm(medios / 2f)), 0f)
        assertEquals(Papel.SEPARACION, Papel.deMm(7.1f), 0f)
        assertEquals(12.5f / 210 * 1000, Papel.deMm(12.5f), 0.01f)
    }

    @Test
    fun `el dibujo lleva el color de la hoja y el grosor elegidos`() {
        val papel = Papel(TipoPapel.LINEAS, color = 0x80000000.toInt(), grosor = 3f, colorHoja = crema)
        fun svg(fondo: Fondo?) = dibujarSvg(ContenidoPagina("p", "c", 1, FECHA, emptyList(), fondo = fondo, papel = papel), ContornoSimple)
        val dibujo = svg(null)
        assertTrue("""height="1414" fill="#fffaee"/>""" in dibujo)
        assertTrue("""stroke="#7f7d77" stroke-width="3"""" in dibujo)
        assertTrue("fffaee" !in svg(Fondo("ab".repeat(32), 0)))
    }

    private val negro = 0xFF000000.toInt()

    @Test
    fun `una hoja negra con guias blancas o grises se guarda y se dibuja`() {
        for (guias in listOf(Papel.BLANCO, Papel.COLOR, 0xFF6B7380.toInt())) {
            val negra = Papel(TipoPapel.CUADRICULA, color = guias, colorHoja = negro)
            val p = almacen.crearPagina(almacen.crearCuaderno("C", papel = negra).id).id
            escribir(p, "a")
            reabrir()
            assertEquals(negra, papel(p))
            assertEquals(guias, negra.colorGuias)
        }
        val svg = dibujarSvg(
            ContenidoPagina("p", "c", 1, FECHA, listOf(trazo("a")), papel = Papel(TipoPapel.LINEAS, color = Papel.BLANCO, colorHoja = negro)), ContornoSimple,
        )
        assertTrue("""fill="#000000"/>""" in svg && """stroke="#ffffff"""" in svg)
        assertTrue("la tinta sale con su color, aunque no se vea", "#1b2440" in svg)
    }

    @Test
    fun `al cambiar el color de la hoja las guias no desaparecen`() {
        val blancas = Papel(TipoPapel.LINEAS, color = Papel.BLANCO, colorHoja = negro)
        assertEquals(Papel.COLOR, blancas.conHoja(Papel.BLANCO).color)
        assertEquals(Papel.BLANCO, blancas.conHoja(0xFF2B2D31.toInt()).color)
        assertEquals(Papel.COLOR, Papel(TipoPapel.LINEAS).conHoja(negro).color)
    }

    @Test
    fun `las guias de una hoja ampliada continuan las del original`() {
        val margen = Margen(izquierda = 500f, arriba = 300f, derecha = 250f, abajo = 700f)
        val zona = margen.zona(1000f, 1414f)
        for (tipo in listOf(TipoPapel.CUADRICULA, TipoPapel.PUNTOS, TipoPapel.LINEAS)) {
            val papel = Papel(tipo, 48f)
            fun todas(m: Margen, pdf: Boolean = false) = (papel.lineas(1000f, 1414f, m, pdf) + papel.puntos(1000f, 1414f, m, pdf)).toList().chunked(2)
            val ampliada = todas(margen)
            assertTrue(ampliada.all { (x, y) -> x in zona.izquierda..zona.derecha && y in zona.arriba..zona.abajo })
            if (tipo == TipoPapel.PUNTOS) {
                fun redondos(l: List<List<Float>>) = l.map { (x, y) -> Math.round(x * 100) to Math.round(y * 100) }.toSet()
                assertTrue("los de antes no se mueven", redondos(ampliada).containsAll(redondos(todas(Margen.NADA))))
                assertTrue(ampliada.size > 2 * todas(Margen.NADA).size)
            }
            // Junto a un PDF ninguna lo pisa: ni un extremo dentro ni una línea que lo cruce.
            val fuera = todas(margen, pdf = true)
            assertTrue(fuera.isNotEmpty() && fuera.none { (x, y) -> x > 0f && x < 1000f && y > 0f && y < 1414f })
            if (tipo != TipoPapel.PUNTOS) fuera.chunked(2).forEach { (a, b) ->
                val medio = Limites((a[0] + b[0]) / 2, (a[1] + b[1]) / 2, 0f, 0f)
                assertFalse("$a $b", medio.izquierda > 0 && medio.izquierda < 1000 && medio.arriba > 0 && medio.arriba < 1414)
            }
            assertEquals("un PDF sin ampliar no lleva guías", 0, piezasDe(ContenidoPagina("p", "c", 1, FECHA, emptyList(), fondo = Fondo("a".repeat(64), 0), papel = papel)).size)
        }
        val rayas = Papel(TipoPapel.CUADRICULA, 48f).lineas(1000f, 1414f, margen).toList().chunked(4).filter { it[0] == it[2] }.map { it[0] }
        rayas.zipWithNext().forEach { (a, b) -> assertEquals("sin saltos en la unión", 48f, b - a, 0.01f) }
    }

    @Test
    fun `junto a un PDF el papel es claro y sus guias se ven`() {
        val negra = Papel(TipoPapel.LINEAS, color = Papel.BLANCO, colorHoja = negro)
        assertEquals(Papel.BLANCO, negra.juntoAPdf.colorHoja)
        assertEquals(Papel.COLOR, negra.juntoAPdf.color)
        val pagina = ContenidoPagina("p", "c", 1, FECHA, emptyList(), fondo = Fondo("a".repeat(64), 0), papel = negra, margen = Margen(derecha = 500f))
        assertEquals(Papel.BLANCO, pagina.colorHoja)
        assertEquals(1, piezasDe(pagina).size)
    }

    private fun Papel.guias(ancho: Float, alto: Float, m: Margen = Margen.NADA) = lineas(ancho, alto, m).size / 4 + puntos(ancho, alto, m).size / 2

    @Test
    fun `por grande que sea la hoja las guias tienen un tope`() {
        val lado = 141_400f
        val doble = Margen(2 * lado, 2 * lado, 2 * lado, 2 * lado)
        for (tipo in listOf(TipoPapel.PUNTOS, TipoPapel.LINEAS, TipoPapel.CUADRICULA)) for (paso in listOf(10f, 24f, 34f)) {
            val papel = Papel(tipo, paso)
            for ((ancho, alto, m) in listOf(Triple(lado, lado, doble), Triple(1000f, lado, Margen.NADA), Triple(1000f, 1414f, Margen(2000f, 2828f, 2000f, 2828f)))) {
                val n = papel.guias(ancho, alto, m)
                assertTrue("$tipo cada $paso en $ancho x $alto: $n", n in 1..Papel.GUIAS)
            }
            assertEquals("solo cambia cómo se dibuja", paso, papel.separacion, 0f)
        }
    }

    @Test
    fun `en un A4 y en lo mas grande que se puede elegir salen todas`() {
        val cada10 = Papel(TipoPapel.PUNTOS, 10f)
        cada10.guias(1000f, 1414f).let { assertTrue("$it", it in 13_900..14_200) }
        val tope = cada10.guias(1000f, 1414f, Margen(izquierda = 1000f, derecha = 1000f, abajo = 586f))
        assertTrue("$tope", tope in 59_000..60_000)
        val alTope = Papel(TipoPapel.CUADRICULA, 10f).lineas(1000f, 1414f, Margen(derecha = 1000f, abajo = 1414f)).toList().chunked(4)
        assertEquals("ninguna se salta", 10f, alTope.map { it[1] }.distinct().sorted().filter { it > 0 }.zipWithNext { a, b -> b - a }.max(), 0.01f)
    }

    @Test
    fun `las que quedan caen sobre las de verdad`() {
        val largo = 60_000f
        val puntos = Papel(TipoPapel.PUNTOS, 10f).puntos(1000f, largo).toList().chunked(2)
        val xs = puntos.map { it[0] }.distinct().sorted()
        val paso = xs[1] - xs[0]
        assertTrue("$paso", paso > 10f && paso % 10f == 0f)
        val deVerdad = Papel(TipoPapel.PUNTOS, 10f).puntos(1000f, 1414f).toList().chunked(2).map { it[0] }.toSet()
        assertTrue(xs.all { x -> deVerdad.any { kotlin.math.abs(it - x) < 0.01f } })
    }
}
