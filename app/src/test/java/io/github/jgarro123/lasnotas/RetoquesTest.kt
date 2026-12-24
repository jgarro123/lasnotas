package io.github.jgarro123.lasnotas

import io.github.jgarro123.lasnotas.almacen.Entrada
import io.github.jgarro123.lasnotas.almacen.PincelGuardado
import io.github.jgarro123.lasnotas.almacen.Puntos
import io.github.jgarro123.lasnotas.almacen.TrazoGuardado
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

class RetoquesTest {
    private val hoja = Limites(0f, 0f, 1000f, 1414f)
    private val r = Recuadro.entre(100f, 100f, 200f, 200f)

    private fun trazo(pincel: String) = TrazoGuardado(
        "a", 7, "2026-12-21T10:00:00Z", PincelGuardado(pincel),
        Puntos(floatArrayOf(100f, 200f), floatArrayOf(100f, 100f), intArrayOf(0, 8), floatArrayOf(.2f, .9f), floatArrayOf(.3f, .4f), floatArrayOf(0f, 6f)),
        Entrada.DEDO, semilla = 42, cmPorUnidad = 0.02f,
    )

    private val pluma = trazo("""{"tipo":"PLUMA","color":"#FF1B2440","grosor":3.5}""")
    private val raro = trazo("""{"tipo":"ACUARELA","color":"#80112233","grosor":10,"agua":{"nivel":3}}""")
    private fun TrazoGuardado.dato(clave: String) = JSONObject(pincel.json).get(clave)

    @Test fun moverSoloCambiaElLugar() {
        val n = raro.transformado(Transformacion(r, r.copy(centroX = 160f, centroY = 140f)))
        assertArrayEquals(floatArrayOf(110f, 210f), n.puntos.x, 0.001f)
        assertArrayEquals(floatArrayOf(90f, 90f), n.puntos.y, 0.001f)
        assertSame(raro.pincel, n.pincel)
        assertNotEquals(raro.id, n.id)
        assertEquals(listOf(7L, raro.creadoEn, Entrada.DEDO, 42, 0.02f), listOf(n.orden, n.creadoEn, n.entrada, n.semilla, n.cmPorUnidad))
        assertArrayEquals(raro.puntos.tiempo, n.puntos.tiempo)
        assertArrayEquals(raro.puntos.presion, n.puntos.presion, 0f)
        assertArrayEquals(raro.puntos.inclinacion, n.puntos.inclinacion, 0f)
        assertArrayEquals(raro.puntos.orientacion, n.puntos.orientacion, 0.0001f)
        // El original no se toca: es a lo que vuelve «Deshacer».
        assertArrayEquals(floatArrayOf(100f, 200f), raro.puntos.x, 0f)
    }

    @Test fun escalarCambiaElGrosorTambienDeUnPincelDesconocido() {
        val doble = Transformacion(r, Recuadro.entre(100f, 100f, 300f, 300f))
        assertEquals(7f, pluma.transformado(doble).pincel.ajuste.grosor, 0.001f)
        val n = raro.transformado(doble)
        assertEquals(20.0, (n.dato("grosor") as Number).toDouble(), 0.001)
        assertEquals("ACUARELA", n.dato("tipo"))
        assertEquals(3, (n.dato("agua") as JSONObject).getInt("nivel"))
        assertFalse(n.pincel.conocido)
    }

    @Test fun reducirYVolverAAmpliarDevuelveElGrosor() {
        val chico = Recuadro.entre(100f, 100f, 110f, 110f)
        val reducido = pluma.transformado(Transformacion(r, chico))
        assertEquals("el pincel limita lo que dibuja", 1f, reducido.pincel.ajuste.grosor, 0f)
        assertEquals(3.5f, reducido.transformado(Transformacion(chico, r)).pincel.ajuste.grosor, 0.001f)
    }

    @Test fun girarTambienGiraElLapiz() {
        val cuarto = (PI / 2).toFloat()
        val n = pluma.transformado(Transformacion(r, r.copy(giro = cuarto)))
        assertArrayEquals(floatArrayOf(200f, 200f), n.puntos.x, 0.001f)
        assertArrayEquals(floatArrayOf(100f, 200f), n.puntos.y, 0.001f)
        assertArrayEquals(floatArrayOf(cuarto, 6f + cuarto - (2 * PI).toFloat()), n.puntos.orientacion, 0.001f)
        val atras = pluma.transformado(Transformacion(r, r.copy(giro = -0.1f))).puntos.orientacion!!
        assertTrue(atras.all { it >= 0 && it < 2 * PI })
        val sinLapiz = TrazoGuardado("b", 0, "", pluma.pincel, Puntos(floatArrayOf(1f), floatArrayOf(1f), intArrayOf(0)))
        assertEquals(null, sinLapiz.transformado(Transformacion(r, r.copy(giro = 1f))).puntos.orientacion)
    }

    @Test fun elColorConservaLaTransparenciaYLoDemas() {
        val rojo = 0xFFD32F2F.toInt()
        assertEquals("#FFD32F2F", pluma.conColor(rojo).dato("color"))
        val n = raro.conColor(rojo)
        assertEquals("#80D32F2F", n.dato("color"))
        assertEquals("ACUARELA", n.dato("tipo"))
        assertEquals(10, n.dato("grosor"))
        assertSame(raro.puntos, n.puntos)
    }

    @Test fun unPincelSinDatosNoImpideTransformar() {
        val n = trazo("{}").transformado(Transformacion(r, Recuadro.entre(0f, 0f, 300f, 300f)))
        assertEquals("{}", n.pincel.json)
        assertEquals(2, n.puntos.cantidad)
    }

    @Test fun sePegaEnElMismoSitioSiEstaALaVista() {
        assertEquals(r, r.paraCopia(hoja, hoja, vez = 0))
        assertEquals(r.copy(centroX = 174f, centroY = 174f), r.paraCopia(hoja, hoja, vez = 1))
        val esquina = Recuadro.entre(890f, 1300f, 990f, 1400f)
        assertEquals("sin sitio, se corre hacia dentro", esquina.copy(centroX = 916f, centroY = 1326f), esquina.paraCopia(hoja, hoja, 1))
    }

    @Test fun siNoSeVeSePegaEnElCentroDeLoVisible() {
        val n = r.copy(giro = 0.5f).paraCopia(Limites(400f, 800f, 800f, 1200f), hoja, vez = 0)
        assertEquals(Recuadro(600f, 1000f, 100f, 100f, 0.5f), n)
    }

    @Test fun sePegaDondeSeTocaSinSalirseDeLaHoja() {
        assertEquals(r.copy(centroX = 400f, centroY = 900f), r.paraCopiaEn(Punto(400f, 900f), hoja))
        // Cerca del borde, o en la mesa, lo más cerca que quepa.
        assertEquals(r.copy(centroX = 950f, centroY = 50f), r.paraCopiaEn(Punto(1200f, 3f), hoja))
        // Una hoja ampliada por la izquierda y por arriba no empieza en 0,0.
        val ampliada = Limites(-500f, -300f, 1000f, 1414f)
        assertEquals(r.copy(centroX = -450f, centroY = -250f), r.paraCopiaEn(Punto(-490f, -290f), ampliada))
        val girado = Recuadro(0f, 0f, 200f, 100f, (PI / 2).toFloat()).paraCopiaEn(Punto(0f, 0f), hoja).limites()
        assertEquals(0f, girado.izquierda, 0.01f)
        assertEquals(0f, girado.arriba, 0.01f)
        assertEquals(100f, girado.derecha, 0.01f)
    }

    @Test fun loQueNoCabeSeReduceTambienAlTocar() {
        val n = Recuadro.entre(0f, 0f, 2000f, 1000f).paraCopiaEn(Punto(10f, 10f), hoja)
        assertEquals(1000f, n.ancho, 0.01f)
        assertEquals(500f, n.centroX, 0.01f)
        assertEquals(250f, n.centroY, 0.01f)
    }

    @Test fun enUnaHojaDeOtroAnchoSeVeDelMismoTamano() {
        assertEquals(Recuadro(300f, 300f, 200f, 200f, 0.3f), r.copy(giro = 0.3f).enOtraHoja(1000f, 2000f))
        assertEquals(r, r.enOtraHoja(700f, 700f))
        // Ida y vuelta: también el grosor.
        val ida = r.enOtraHoja(1000f, 1414f)
        val alli = pluma.transformado(Transformacion(r, ida))
        assertEquals(3.5f, alli.transformado(Transformacion(ida, ida.enOtraHoja(1414f, 1000f))).pincel.ajuste.grosor, 0.001f)
    }

    @Test fun elBotonPegarTampocoDejaNadaFuera() {
        val franja = Limites(0f, 1390f, 1000f, 1414f) // de la hoja solo asoma el final
        val n = r.paraCopia(franja, hoja, vez = 0).limites()
        assertEquals(1414f, n.abajo, 0.01f)
        assertEquals(1314f, n.arriba, 0.01f)
    }

    @Test fun loQueNoCabeEnLaHojaSeReduceSinDeformar() {
        val n = Recuadro.entre(0f, 0f, 1400f, 700f).paraCopia(hoja, hoja, vez = 0)
        assertEquals(1000f, n.ancho, 0.01f)
        assertEquals(500f, n.alto, 0.01f)
        assertEquals(500f, n.centroX, 0.01f)
    }

    @Test
    fun `la letra fina traida de otra app no engorda al copiarla, pintarla o cambiar su tamano`() {
        val fino = trazo("""{"tipo":"BOLIGRAFO","color":"#FF1B2440","grosor":0.35,"fino":true}""")
        val r = Recuadro(50f, 50f, 100f, 100f)
        fun a(lado: Float) = Transformacion(r, r.copy(ancho = lado, alto = lado))
        assertEquals(0.35f, fino.pincel.ajuste.grosor, 0f)
        assertEquals(0.35f, fino.conColor(0xFFD32F2F.toInt()).pincel.ajuste.grosor, 0f)
        assertEquals(0.35f, fino.conCambios().pincel.ajuste.grosor, 0f)
        assertEquals(0.7f, fino.transformado(a(200f)).pincel.ajuste.grosor, 0.001f)
        assertEquals(0.175f, fino.transformado(a(50f)).pincel.ajuste.grosor, 0.001f)
        assertEquals("nunca desaparece", 0.05f, fino.transformado(a(1f)).pincel.ajuste.grosor, 0f)
        assertEquals("sin la marca, como siempre", 1f, trazo("""{"tipo":"BOLIGRAFO","color":"#FF1B2440","grosor":0.35}""").pincel.ajuste.grosor, 0f)
    }

    @Test
    fun `el ajuste fino se conserva al escribirlo y el de la barra no cambia`() {
        val fino = AjustePincel(TipoPincel.BOLIGRAFO, grosor = 0.35f)
        assertEquals(fino, AjustePincel.deJson(fino.aJson()))
        assertFalse(AjustePincel(TipoPincel.BOLIGRAFO).aJson().has("fino"))
    }

    @Test
    fun `el detalle de la tinta solo cambia por debajo de una unidad`() {
        for (grosor in listOf(1f, 3.5f, 60f)) assertEquals(0.05f, detalle(grosor), 0f)
        assertEquals(0.0175f, detalle(0.35f), 0.0001f)
    }
}
