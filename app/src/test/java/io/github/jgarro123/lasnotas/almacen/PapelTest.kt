package io.github.jgarro123.lasnotas.almacen

import org.json.JSONObject
import org.junit.Assert.assertEquals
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
}
