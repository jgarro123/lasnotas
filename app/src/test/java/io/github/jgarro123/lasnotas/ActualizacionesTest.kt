package io.github.jgarro123.lasnotas

import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import org.json.JSONException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

private const val APK = "https://github.com/jgarro123/lasnotas/releases/download/v0.2.0/lasnotas-0.2.0.apk"
private const val MINUTO = 60_000L
private const val HORA = 60 * MINUTO

class ActualizacionesTest {
    private val suma = "ab".repeat(32)
    private val ahora = 1_800_000_000_000L

    private fun respuesta(
        url: String = APK, tamano: Long = 1000, digest: Any? = "sha256:$suma", estado: String = "uploaded",
        etiqueta: String = "v0.2.0", notas: Any? = "Novedades",
    ) = JSONObject()
        .put("tag_name", etiqueta)
        .put("body", notas ?: JSONObject.NULL)
        .put(
            "assets",
            listOf(
                mapOf("browser_download_url" to "https://github.com/jgarro123/lasnotas/releases/download/v0.2.0/otro.zip", "state" to "uploaded", "size" to 5),
                mapOf("browser_download_url" to url, "state" to estado, "size" to tamano, "digest" to (digest ?: JSONObject.NULL)),
            ),
        ).toString()

    private fun red(codigo: Int, cuerpo: String = "", vararg cabeceras: Pair<String, String>) =
        Conexion { RespuestaHttp(codigo, cabeceras.toMap()::get, { ByteArrayInputStream(cuerpo.toByteArray()) }) }

    private fun consultar(red: Conexion) = consultarGitHub("0.1.0", ahora, red).consulta

    // --- Elegir versión ---

    @Test fun comparaPorNumerosYNoPorTexto() {
        assertTrue(esMasNueva("0.10.0", "0.9.0"))
        assertFalse(esMasNueva("0.9.0", "0.10.0"))
        assertFalse(esMasNueva("1.0.0", "1.0.0"))
    }

    @Test fun ofreceElApkDeUnaVersionNueva() = assertEquals(
        Consulta.Nueva(Actualizacion("0.2.0", APK, 1000, suma, "Novedades")),
        elegirActualizacion(respuesta(), "0.1.0"),
    )

    @Test fun callaSiYaEstaInstaladaOEsMasVieja() {
        assertEquals(Consulta.AlDia, elegirActualizacion(respuesta(), "0.2.0"))
        assertEquals(Consulta.AlDia, elegirActualizacion(respuesta(), "0.3.0"))
    }

    @Test fun rechazaArchivosDeOtroSitioODeOtraVersion() = listOf(
        "https://ejemplo.com/lasnotas-0.2.0.apk",
        APK.replace("https", "http"),
        APK.replace("jgarro123/lasnotas", "otro/lasnotas"),
        APK.replace("v0.2.0", "v0.1.5"),
        APK.replace(".apk", ".zip"),
        "$APK?x=1",
    ).forEach { assertEquals(it, Consulta.Incompleta("0.2.0"), elegirActualizacion(respuesta(it), "0.1.0")) }

    @Test fun esperaAQueElArchivoEsteSubido() {
        assertEquals(Consulta.Incompleta("0.2.0"), elegirActualizacion(respuesta(estado = "starter"), "0.1.0"))
        assertEquals(Consulta.Incompleta("0.2.0"), elegirActualizacion(respuesta(tamano = 0), "0.1.0"))
        assertEquals(Consulta.Incompleta("0.2.0"), elegirActualizacion(respuesta(digest = "sha256:corto"), "0.1.0"))
    }

    @Test fun admiteQueGitHubNoDeLaSuma() {
        val nueva = elegirActualizacion(respuesta(digest = null, notas = null), "0.1.0") as Consulta.Nueva
        assertNull(nueva.actualizacion.sha256)
        assertEquals("", nueva.actualizacion.notas)
    }

    @Test fun noAdmiteEtiquetasRaras() {
        listOf("v../0.2.0", "borrador", "v9").forEach { etiqueta ->
            assertThrows(JSONException::class.java) { elegirActualizacion(respuesta(etiqueta = etiqueta), "0.1.0") }
        }
    }

    // --- Notas ---

    @Test fun lasNotasQuedanEnTextoPlano() = assertEquals(
        "Novedades\n• Mejor lápiz y goma\n• Ver más",
        notasEnTextoPlano("## Novedades\r\n\r\n- Mejor **lápiz** y `goma`\r\n* [Ver más](https://ejemplo.com)<br><!-- oculto -->\u202E"),
    )

    @Test fun lasNotasLargasSeRecortanEntrePalabras() {
        val texto = notasEnTextoPlano("palabra ".repeat(500))
        assertTrue(texto.length <= 601)
        assertTrue(texto.endsWith("palabra…"))
    }

    // --- Respuesta de GitHub ---

    @Test fun distingueCadaFallo() {
        assertEquals(Consulta.SinInternet, consultar { throw UnknownHostException() })
        assertEquals(Consulta.SinRespuesta, consultar { throw SocketTimeoutException() })
        assertEquals(Consulta.SinRespuesta, consultar { throw IOException() })
        assertEquals(Consulta.SinRespuesta, consultar(red(500)))
        assertEquals(Consulta.SinRespuesta, consultar(red(200, "<html>Inicia sesión en la wifi</html>")))
        assertEquals(Consulta.SinRespuesta, consultar(red(302)))
        assertEquals(Consulta.AlDia, consultar(red(404)))
    }

    @Test fun recuerdaSoloLasRespuestasBuenas() {
        assertEquals(respuesta(), consultarGitHub("0.1.0", ahora, red(200, respuesta())).texto)
        assertNull(consultarGitHub("0.1.0", ahora, red(200, "nada")).texto)
        assertNull(consultarGitHub("0.1.0", ahora, red(500)).texto)
    }

    @Test fun noLeeUnaRespuestaEnorme() =
        assertEquals(Consulta.SinRespuesta, consultar(red(200, " ".repeat(2 shl 20))))

    @Test fun respetaLaEsperaDeGitHub() {
        assertEquals(Consulta.Esperar(ahora + 5 * MINUTO), consultar(red(429, "", "Retry-After" to "300")))
        val reinicio = ahora + 30 * MINUTO
        assertEquals(
            Consulta.Esperar(reinicio),
            consultar(red(403, "", "X-RateLimit-Remaining" to "0", "X-RateLimit-Reset" to "${reinicio / 1000}")),
        )
        assertEquals(Consulta.Esperar(ahora + MINUTO), consultar(red(403)))
        // Con el reloj de la tableta mal puesto, como mucho una hora.
        assertEquals(
            Consulta.Esperar(ahora + HORA),
            consultar(red(403, "", "X-RateLimit-Remaining" to "0", "X-RateLimit-Reset" to "9999999999999999")),
        )
    }

    // --- Cuándo preguntar ---

    @Test fun preguntaAlAbrirYAlVolverTrasUnRato() {
        assertTrue(tocaConsultar(ahora, 0, alAbrir = true))
        assertFalse(tocaConsultar(ahora, ahora - MINUTO, alAbrir = true))
        assertTrue(tocaConsultar(ahora, ahora - 10 * MINUTO, alAbrir = true))
        assertFalse(tocaConsultar(ahora, ahora - HORA, alAbrir = false))
        assertTrue(tocaConsultar(ahora, ahora - 5 * HORA, alAbrir = false))
        assertTrue("con el reloj atrasado", tocaConsultar(ahora, ahora + 5 * HORA, alAbrir = false))
    }

    @Test fun ahoraNoDuraUnDiaYSoloParaEsaVersion() {
        assertTrue(estaPospuesta("0.2.0", "0.2.0", ahora, ahora + HORA))
        assertFalse(estaPospuesta("0.2.0", "0.2.0", ahora, ahora + 25 * HORA))
        assertFalse(estaPospuesta("0.3.0", "0.2.0", ahora, ahora + HORA))
        assertFalse(estaPospuesta("0.2.0", null, 0, ahora))
    }

    @Test fun unaEsperaVencidaOImposibleNoBloquea() {
        assertTrue(hayQueEsperar(ahora, ahora + MINUTO))
        assertFalse(hayQueEsperar(ahora, ahora))
        assertFalse(hayQueEsperar(ahora, ahora + 48 * HORA))
    }

    @Test fun cadaRespuestaTieneSuTexto() {
        assertEquals("Estás al día.", textoDeConsulta(Consulta.AlDia, ahora))
        assertEquals("GitHub pide esperar antes de volver a buscar. Prueba en 1 minuto.", textoDeConsulta(Consulta.Esperar(ahora + 1), ahora))
        assertEquals("GitHub pide esperar antes de volver a buscar. Prueba en 3 minutos.", textoDeConsulta(Consulta.Esperar(ahora + 150_000), ahora))
    }
}
