package io.github.jgarro123.lasnotas.almacen

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FormatoTest {
    private fun idaYVuelta(t: TrazoGuardado) = Formato.leerTrazo(JSONObject(Formato.trazo(t).toString()))

    @Test
    fun `un trazo vuelve igual, con su pincel`() {
        val pincel = PincelGuardado(
            "resaltador", 0x80FFCC00.toInt(), 0.05f, 2,
            mapOf("suavizado" to 0.3, "textura" to "papel", "mezcla" to true, "capas" to 2.0),
        )
        val puntos = Puntos(
            floatArrayOf(0f, 999.999f, -3.5f), floatArrayOf(1414f, 0.001f, 7f), intArrayOf(0, 3, 900),
            floatArrayOf(0f, 0.12f, 1f), floatArrayOf(0f, 0.7f, 1.5707f), floatArrayOf(0f, 3.1416f, 6.28f),
        )
        val leido = idaYVuelta(TrazoGuardado("a", 7, FECHA, pincel, puntos, Entrada.DEDO, -9, 0.0125f))
        assertEquals(pincel, leido.pincel)
        assertArrayEquals(puntos.x, leido.puntos.x, 0.0006f)
        assertArrayEquals(puntos.y, leido.puntos.y, 0.0006f)
        assertArrayEquals(puntos.tiempo, leido.puntos.tiempo)
        assertArrayEquals(puntos.presion, leido.puntos.presion, 0.0001f)
        assertArrayEquals(puntos.inclinacion, leido.puntos.inclinacion, 0.0001f)
        assertArrayEquals(puntos.orientacion, leido.puntos.orientacion, 0.0001f)
        assertEquals(listOf(7L, Entrada.DEDO, -9, 0.0125f), listOf(leido.orden, leido.entrada, leido.semilla, leido.cmPorUnidad))
    }

    @Test
    fun `guardar lo leido no lo cambia mas`() {
        val una = Formato.trazo(idaYVuelta(trazo("a", desde = 123.4567f))).toString()
        assertEquals(una, Formato.trazo(idaYVuelta(idaYVuelta(trazo("a", desde = 123.4567f)))).toString())
    }

    @Test
    fun `los puntos se escriben como enteros y diferencias, y el color para la web`() {
        val json = Formato.trazo(trazo("a"))
        assertEquals("100000 1250 1750", json.getString("x"))
        assertEquals("0 4 5", json.getString("t"))
        assertEquals("#1b2440ff", json.getJSONObject("pincel").getString("color"))
    }

    @Test
    fun `los canales que faltan quedan vacios y un valor imposible no impide guardar`() {
        val puntos = Puntos(floatArrayOf(1f, Float.NaN, 3f), floatArrayOf(1f, 2f, Float.POSITIVE_INFINITY), intArrayOf(0, 1, 2))
        val leido = idaYVuelta(TrazoGuardado("a", 0, FECHA, PincelGuardado("p", 0, 1f), puntos)).puntos
        assertArrayEquals(floatArrayOf(1f, 1f, 3f), leido.x, 0f)
        assertArrayEquals(floatArrayOf(1f, 2f, 2f), leido.y, 0f)
        assertNull(leido.presion)
    }

    @Test
    fun `una pagina vuelve igual`() {
        val leida = Formato.leerPagina(Formato.pagina(ContenidoPagina("p", "c", 4, FECHA, listOf(trazo("a"), trazo("b", 1)))))
        assertEquals(listOf("p", "c", 4, FECHA, 1000f, 1414f), listOf(leida.paginaId, leida.cuadernoId, leida.version, leida.escritoEn, leida.ancho, leida.alto))
        assertEquals(listOf("a", "b"), leida.trazos.map { it.id })
    }

    @Test
    fun `distingue lo danado de lo que es mas nuevo`() {
        val pagina = Formato.pagina(ContenidoPagina("p", "c", 1, FECHA, listOf(trazo("a"))))
        assertThrows(ArchivoDanado::class.java) { Formato.leerPagina(pagina.copyOf(pagina.size / 2)) }
        assertThrows(ArchivoDanado::class.java) { Formato.leerPagina(ByteArray(0)) }
        assertThrows(ArchivoDanado::class.java) { Formato.leerBiblioteca("{}".toByteArray()) }
        assertThrows(VersionMasNueva::class.java) { Formato.leerPagina(Formato.comprimir("""{"formato":99}""".toByteArray())) }
    }

    @Test
    fun `rechaza un identificador que saldria de la carpeta`() {
        val pagina = Formato.descomprimir(Formato.pagina(ContenidoPagina("p", "c", 1, FECHA, emptyList())))
        val manipulada = String(pagina).replace("\"paginaId\":\"p\"", "\"paginaId\":\"../p\"")
        assertTrue(manipulada.contains("../p"))
        assertThrows(ArchivoDanado::class.java) { Formato.leerPagina(Formato.comprimir(manipulada.toByteArray())) }
    }
}
