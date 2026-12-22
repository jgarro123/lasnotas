package io.github.jgarro123.lasnotas.almacen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.xml.parsers.DocumentBuilderFactory

class DibujoSvgTest {
    private fun pagina(vararg trazos: TrazoGuardado) = ContenidoPagina("p", "c", 1, FECHA, trazos.toList())
    private fun trazos(svg: String) = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        .parse(svg.byteInputStream()).getElementsByTagName("path")

    @Test
    fun `dibuja un trazo por elemento con su color y transparencia`() {
        val puntos = trazo("x").puntos
        val resaltador = TrazoGuardado("r", 1, FECHA, PincelGuardado("resaltador", 0x80FFCC00.toInt(), 20f), puntos)
        val dibujados = trazos(dibujarSvg(pagina(trazo("a"), resaltador), ContornoSimple))
        assertEquals(2, dibujados.length)
        assertEquals("#1b2440", dibujados.item(0).attributes.getNamedItem("fill").nodeValue)
        assertEquals("0.5", dibujados.item(1).attributes.getNamedItem("fill-opacity").nodeValue)
    }

    @Test
    fun `usa el contorno que le den`() {
        val svg = dibujarSvg(pagina(trazo("a"))) { listOf(floatArrayOf(0f, 0f, 10.126f, 0f, 10f, -5.5f)) }
        assertTrue(svg, svg.contains("d=\"M0 0L10.13 0L10 -5.5Z\""))
    }

    @Test
    fun `un punto suelto se ve y un trazo vacio se omite`() {
        fun con(n: Int) = TrazoGuardado("a", 0, FECHA, PincelGuardado("p", -1, 4f), Puntos(FloatArray(n) { 5f }, FloatArray(n) { 5f }, IntArray(n)))
        assertEquals(1, trazos(dibujarSvg(pagina(con(1)), ContornoSimple)).length)
        assertEquals(1, trazos(dibujarSvg(pagina(con(3)), ContornoSimple)).length)
        assertEquals(0, trazos(dibujarSvg(pagina(con(0)), ContornoSimple)).length)
    }
}
