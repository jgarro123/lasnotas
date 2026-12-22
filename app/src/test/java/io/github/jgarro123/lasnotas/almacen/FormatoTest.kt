package io.github.jgarro123.lasnotas.almacen

import io.github.jgarro123.lasnotas.AjustePincel
import io.github.jgarro123.lasnotas.TipoPincel
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FormatoTest {
    private fun idaYVuelta(t: TrazoGuardado) = Formato.leerTrazo(JSONObject(Formato.trazo(t).toString()))

    @Test
    fun `un trazo vuelve igual, con su pincel`() {
        val pincel = AjustePincel(TipoPincel.RESALTADOR, 0xFFFFCC00.toInt(), 24.3f)
        val puntos = Puntos(
            floatArrayOf(0f, 999.999f, -3.5f), floatArrayOf(1414f, 0.001f, 7f), intArrayOf(0, 3, 900),
            floatArrayOf(0f, 0.12f, 1f), floatArrayOf(0f, 0.7f, 1.5707f), floatArrayOf(0f, 3.1416f, 6.28f),
        )
        val leido = idaYVuelta(TrazoGuardado("a", 7, FECHA, PincelGuardado(pincel), puntos, Entrada.DEDO, -9, 0.0125f))
        assertEquals(pincel, leido.pincel.ajuste)
        assertTrue(leido.pincel.conocido)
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
    fun `los puntos se escriben como enteros y diferencias`() {
        val json = Formato.trazo(trazo("a"))
        assertEquals("100000 1250 1750", json.getString("x"))
        assertEquals("0 4 5", json.getString("t"))
    }

    @Test
    fun `los canales que faltan quedan vacios y un valor imposible no impide guardar`() {
        val puntos = Puntos(floatArrayOf(1f, Float.NaN, 3f), floatArrayOf(1f, 2f, Float.POSITIVE_INFINITY), intArrayOf(0, 1, 2))
        val leido = idaYVuelta(TrazoGuardado("a", 0, FECHA, PincelGuardado(AjustePincel(TipoPincel.PLUMA)), puntos)).puntos
        assertArrayEquals(floatArrayOf(1f, 1f, 3f), leido.x, 0f)
        assertArrayEquals(floatArrayOf(1f, 2f, 2f), leido.y, 0f)
        assertNull(leido.presion)
    }

    /** Lo que guardaría la app si leyera este pincel y luego consolidara la página. */
    private fun reguardar(pincel: Any?): Pair<PincelGuardado, JSONObject?> {
        val json = Formato.trazo(trazo("a")).put("pincel", pincel)
        val pagina = Formato.pagina(ContenidoPagina("p", "c", 1, FECHA, listOf(Formato.leerTrazo(json))))
        val leido = Formato.leerPagina(pagina).trazos.single()
        return leido.pincel to Formato.trazo(leido).optJSONObject("pincel")
    }

    @Test
    fun `un pincel desconocido conserva sus datos originales y se puede dibujar`() {
        val original = """{"tipo":"ACUARELA","color":"#FF102030","grosor":80,"humedad":{"agua":0.4}}"""
        val (pincel, guardado) = reguardar(JSONObject(original))
        assertFalse(pincel.conocido)
        assertEquals(AjustePincel(TipoPincel.PLUMA, 0xFF102030.toInt(), 80f), pincel.ajuste)
        assertEquals(JSONObject(original).toString(), guardado.toString())
    }

    @Test
    fun `un ajuste nuevo o fuera de rango de un pincel conocido tampoco se pierde`() {
        val original = """{"tipo":"PLUMA","color":"#FF102030","grosor":99,"suavizado":0.3}"""
        val (pincel, guardado) = reguardar(JSONObject(original))
        assertEquals(15f, pincel.ajuste.grosor) // lo que se dibuja se corrige; lo guardado, no
        assertEquals(JSONObject(original).toString(), guardado.toString())
    }

    @Test
    fun `un pincel danado o ausente no pierde el trazo`() {
        for (roto in listOf(null, "texto", JSONObject(), JSONObject("""{"tipo":3,"color":"x","grosor":-1}"""))) {
            assertEquals(AjustePincel(TipoPincel.PLUMA), reguardar(roto).first.ajuste)
        }
    }

    @Test
    fun `una pagina vuelve igual`() {
        val leida = Formato.leerPagina(Formato.pagina(ContenidoPagina("p", "c", 4, FECHA, listOf(trazo("a"), trazo("b", 1)))))
        assertEquals(listOf("p", "c", 4, FECHA, 1000f, 1414f), listOf(leida.paginaId, leida.cuadernoId, leida.version, leida.escritoEn, leida.ancho, leida.alto))
        assertEquals(listOf("a", "b"), leida.trazos.map { it.id })
    }

    private val fondo = Fondo("ab".repeat(32), 3)
    private fun json(pagina: ByteArray) = JSONObject(String(Formato.descomprimir(pagina)))

    @Test
    fun `una pagina con fondo vuelve igual y exige una app que lo entienda`() {
        val datos = Formato.pagina(ContenidoPagina("p", "c", 4, FECHA, listOf(trazo("a")), 1415.126f, 1000f, fondo))
        val leida = Formato.leerPagina(datos)
        assertEquals(listOf(fondo, 1415.126f, 1000f), listOf(leida.fondo, leida.ancho, leida.alto))
        assertEquals(2, json(datos).getInt("formato"))
    }

    @Test
    fun `lo que no tiene fondo se guarda y se lee como antes`() {
        val datos = Formato.pagina(ContenidoPagina("p", "c", 4, FECHA, listOf(trazo("a"))))
        assertEquals(1, json(datos).getInt("formato"))
        assertFalse(json(datos).has("fondo"))
        assertNull(Formato.leerPagina(datos).fondo)
        val ficha = PaginaGuardada("p", "c", 0, creadoEn = FECHA)
        val biblioteca = JSONObject(String(Formato.biblioteca(Biblioteca(1, paginas = mapOf("p" to ficha)), "t")))
        assertEquals(1, biblioteca.getInt("formato"))
        assertEquals(
            setOf("id", "creadoEn", "actualizadoEn", "version", "cuadernoId", "orden", "versionContenido"),
            biblioteca.getJSONArray("paginas").getJSONObject(0).keys().asSequence().toSet(),
        )
    }

    @Test
    fun `la biblioteca pasa al formato 2 en cuanto una pagina tiene fondo`() {
        val b = Biblioteca(
            1,
            paginas = listOf(
                PaginaGuardada("p", "c", 0, creadoEn = FECHA),
                PaginaGuardada("q", "c", 1, creadoEn = FECHA, borradoEn = FECHA, ancho = 1415.126f, alto = 1000f, fondo = fondo),
            ).associateBy { it.id },
        )
        val datos = Formato.biblioteca(b, "t")
        assertEquals(2, JSONObject(String(datos)).getInt("formato"))
        assertEquals(b, Formato.leerBiblioteca(datos).biblioteca)
    }

    @Test
    fun `rechaza un fondo manipulado`() {
        val buena = json(Formato.pagina(ContenidoPagina("p", "c", 1, FECHA, emptyList(), fondo = fondo)))
        fun leer(cambio: (JSONObject) -> Unit) =
            Formato.leerPagina(Formato.comprimir(JSONObject(buena.toString()).also(cambio).toString().toByteArray()))
        assertThrows(ArchivoDanado::class.java) { leer { it.getJSONObject("fondo").put("documentoId", "../../otro") } }
        assertThrows(ArchivoDanado::class.java) { leer { it.getJSONObject("fondo").put("pagina", -1) } }
        assertThrows(ArchivoDanado::class.java) { leer { it.put("alto", 0) } }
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
