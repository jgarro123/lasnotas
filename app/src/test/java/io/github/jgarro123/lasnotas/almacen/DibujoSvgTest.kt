package io.github.jgarro123.lasnotas.almacen

import io.github.jgarro123.lasnotas.AjustePincel
import io.github.jgarro123.lasnotas.TipoPincel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.xml.parsers.DocumentBuilderFactory

class DibujoSvgTest {
    private fun pagina(vararg trazos: TrazoGuardado) = ContenidoPagina("p", "c", 1, FECHA, trazos.toList())
    private fun trazos(svg: String) = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        .parse(svg.byteInputStream()).getElementsByTagName("path")

    @Test
    fun `el resaltador se ve translucido y debajo de la tinta, aunque se haya usado despues`() {
        val amarillo = PincelGuardado(AjustePincel(TipoPincel.RESALTADOR, 0xFFFFCC00.toInt(), 20f))
        val resaltador = TrazoGuardado("r", 1, FECHA, amarillo, trazo("x").puntos)
        val dibujados = trazos(dibujarSvg(pagina(trazo("a"), resaltador), ContornoSimple))
        assertEquals(2, dibujados.length)
        assertEquals("#ffcc00", dibujados.item(0).attributes.getNamedItem("fill").nodeValue)
        assertEquals("0.45", dibujados.item(0).attributes.getNamedItem("fill-opacity").nodeValue)
        assertEquals("#1b2440", dibujados.item(1).attributes.getNamedItem("fill").nodeValue)
        assertNull(dibujados.item(1).attributes.getNamedItem("fill-opacity"))
    }

    @Test
    fun `las puntas giran igual que el trazo, para no dejar huecos`() {
        fun giro(p: FloatArray) = (p.indices step 2).sumOf { i ->
            val j = (i + 2) % p.size
            (p[i] * p[j + 1] - p[j] * p[i + 1]).toDouble()
        } > 0
        assertEquals(1, ContornoSimple.de(trazo("a")).map(::giro).distinct().size)
    }

    @Test
    fun `sobre un PDF el dibujo es transparente y tiene su tamano`() {
        val svg = dibujarSvg(ContenidoPagina("p", "c", 1, FECHA, emptyList(), 1500f, 1000f, Fondo("ab".repeat(32), 0)), ContornoSimple)
        assertTrue(svg, svg.contains("viewBox=\"0 0 1500 1000\"") && !svg.contains("<rect"))
    }

    @Test
    fun `usa el contorno que le den`() {
        val svg = dibujarSvg(pagina(trazo("a")), { listOf(floatArrayOf(0f, 0f, 10.126f, 0f, 10f, -5.5f)) })
        assertTrue(svg, svg.contains("d=\"M0 0L10.13 0L10 -5.5Z\""))
    }

    @Test
    fun `un punto suelto se ve y un trazo vacio se omite`() {
        fun con(n: Int) = TrazoGuardado("a", 0, FECHA, PincelGuardado(AjustePincel(TipoPincel.PLUMA)), Puntos(FloatArray(n) { 5f }, FloatArray(n) { 5f }, IntArray(n)))
        assertEquals(1, trazos(dibujarSvg(pagina(con(1)), ContornoSimple)).length)
        assertEquals(1, trazos(dibujarSvg(pagina(con(3)), ContornoSimple)).length)
        assertEquals(0, trazos(dibujarSvg(pagina(con(0)), ContornoSimple)).length)
    }

    @Test
    fun `una hoja ampliada sale entera, con el original en su sitio`() {
        val margen = Margen(izquierda = 500f, arriba = 100f, derecha = 250f)
        val hoja = dibujarSvg(ContenidoPagina("p", "c", 1, FECHA, emptyList(), margen = margen), ContornoSimple)
        assertTrue(hoja, """viewBox="-500 -100 1750 1514"""" in hoja && """<rect x="-500" y="-100" width="1750" height="1514"""" in hoja)
        val pdf = dibujarSvg(ContenidoPagina("p", "c", 1, FECHA, emptyList(), 1500f, 1000f, Fondo("a".repeat(64), 0), margen = margen), ContornoSimple)
        assertTrue(pdf, "<rect" !in pdf && "M-500 -100h2250v1100h-2250zM0 0h1500v1000h-1500z" in pdf)
    }
}
