package io.github.jgarro123.lasnotas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ActualizacionesTest {
    private val apk = "https://github.com/jgarro123/lasnotas/releases/download/v0.2.0/lasnotas-0.2.0.apk"

    private fun respuesta(url: String) =
        """{"tag_name":"v0.2.0","assets":[{"browser_download_url":"$url"}]}"""

    @Test fun comparaPorNumerosYNoPorTexto() {
        assertTrue(esMasNueva("0.10.0", "0.9.0"))
        assertFalse(esMasNueva("0.9.0", "0.10.0"))
        assertFalse(esMasNueva("1.0.0", "1.0.0"))
    }

    @Test fun ofreceElApkDeUnaVersionNueva() =
        assertEquals(Actualizacion("0.2.0", apk), elegirActualizacion(respuesta(apk), "0.1.0"))

    @Test fun callaSiYaEstaInstalada() = assertNull(elegirActualizacion(respuesta(apk), "0.2.0"))

    @Test fun rechazaArchivosDeOtroSitio() =
        assertNull(elegirActualizacion(respuesta("https://ejemplo.com/lasnotas.apk"), "0.1.0"))

    @Test fun rechazaArchivosQueNoSonApk() =
        assertNull(elegirActualizacion(respuesta(apk.replace(".apk", ".zip")), "0.1.0"))
}
