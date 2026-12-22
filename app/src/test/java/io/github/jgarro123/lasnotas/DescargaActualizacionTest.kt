package io.github.jgarro123.lasnotas

import android.content.pm.PackageInstaller
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DescargaActualizacionTest {
    @get:Rule val temporal = TemporaryFolder()
    private val carpeta by lazy { File(temporal.root, "actualizacion") }
    private val datos = ByteArray(300_000) { (it % 251).toByte() }
    private val inicial = "https://github.com/jgarro123/lasnotas/releases/download/v0.2.0/lasnotas-0.2.0.apk"
    private val almacen = "https://release-assets.githubusercontent.com/archivo?firma=1"
    private val nueva = Actualizacion(
        "0.2.0", inicial, datos.size.toLong(), MessageDigest.getInstance("SHA-256").digest(datos).enHex(), "",
    )
    private val pedidas = mutableListOf<String>()
    private var cerradas = 0

    private fun respuesta(codigo: Int, cuerpo: InputStream = InputStream.nullInputStream(), vararg cabeceras: Pair<String, String>) =
        RespuestaHttp(codigo, cabeceras.toMap()::get, { cuerpo }) { cerradas++ }

    /** GitHub: redirige a su almacén, y este entrega [cuerpo]. */
    private fun red(cuerpo: ByteArray = datos, destino: String = almacen, vararg cabeceras: Pair<String, String>) = Conexion { url ->
        pedidas += url
        if (url == inicial) respuesta(302, cabeceras = arrayOf("Location" to destino))
        else respuesta(200, ByteArrayInputStream(cuerpo), *cabeceras)
    }

    private fun bajar(red: Conexion, que: Actualizacion = nueva, avance: (Long) -> Unit = {}, comprobar: () -> Unit = {}) =
        descargarApk(que, carpeta, red, { Long.MAX_VALUE }, avance, comprobar)

    private fun falla(red: Conexion, que: Actualizacion = nueva): String {
        val e = assertThrows(FalloAlActualizar::class.java) { bajar(red, que) }
        assertEquals("no queda nada a medias", emptyList<File>(), carpeta.listFiles().orEmpty().toList())
        return e.message.orEmpty()
    }

    @Test fun bajaElArchivoCompletoYCuentaElAvance() {
        val avances = mutableListOf<Long>()
        val archivo = bajar(red(cabeceras = arrayOf("Content-Length" to "${datos.size}")), avance = avances::add)
        assertArrayEquals(datos, archivo.readBytes())
        assertEquals(listOf(archivo), carpeta.listFiles()!!.toList())
        assertEquals(datos.size.toLong(), avances.last())
        assertEquals(avances.sorted(), avances)
        assertEquals(listOf(inicial, almacen), pedidas)
        assertEquals("cierra las dos conexiones", 2, cerradas)
    }

    @Test fun noBajaDosVecesElMismoArchivo() {
        bajar(red())
        pedidas.clear()
        bajar(red())
        assertEquals(emptyList<String>(), pedidas)
    }

    @Test fun vuelveABajarSiElArchivoSeDano() {
        bajar(red()).writeBytes(ByteArray(datos.size))
        assertArrayEquals(datos, bajar(red()).readBytes())
    }

    @Test fun soloSigueRedireccionesDeGitHubPorHttps() = listOf(
        "https://ejemplo.com/app.apk",
        "http://release-assets.githubusercontent.com/app.apk",
        "https://githubusercontent.com.ejemplo.com/app.apk",
        "https://malgithubusercontent.com/app.apk",
        "https://release-assets.githubusercontent.com@ejemplo.com/app.apk",
        "https://release-assets.githubusercontent.com:8443/app.apk",
        "file:///data/app.apk",
        "https://una mala/",
    ).forEach { destino ->
        pedidas.clear()
        assertTrue(destino, "no es de GitHub" in falla(red(destino = destino)))
        assertEquals(destino, listOf(inicial), pedidas)
    }

    @Test fun noDaVueltasSinFin() {
        falla(Conexion { pedidas += it; respuesta(302, cabeceras = arrayOf("Location" to almacen)) })
        assertEquals(6, pedidas.size)
        assertEquals(6, cerradas)
    }

    @Test fun explicaCuandoGitHubNoEntrega() = assertTrue("404" in falla(Conexion { respuesta(404) }))

    @Test fun rechazaUnArchivoDistinto() {
        assertTrue("no es el que publicó" in falla(red(ByteArray(datos.size))))
        assertTrue("no es el que publicó" in falla(red(datos + 1)))
        assertTrue("no es el que publicó" in falla(red(cabeceras = arrayOf("Content-Length" to "12"))))
    }

    @Test fun sinSumaCompruebaElTamano() {
        val sinSuma = nueva.copy(sha256 = null)
        assertTrue("se cortó" in falla(red(datos.copyOf(1000)), sinSuma))
        assertArrayEquals(datos, bajar(red(), sinSuma).readBytes())
    }

    @Test fun unCorteNoDejaNada() {
        assertTrue("se cortó" in falla(red(datos.copyOf(100_000))))
        val seCorta = object : InputStream() {
            private var leidos = 0
            override fun read() = if (leidos++ < 100_000) 1 else throw SocketTimeoutException()
        }
        assertTrue("se cortó" in falla(Conexion { respuesta(200, seCorta) }))
        assertTrue("internet" in falla(Conexion { throw UnknownHostException() }))
    }

    @Test fun cancelarNoDejaNada() {
        var veces = 0
        assertThrows(CancellationException::class.java) { bajar(red(), comprobar = { if (++veces == 3) throw CancellationException() }) }
        assertEquals(emptyList<File>(), carpeta.listFiles()!!.toList())
        assertEquals(2, cerradas)
    }

    @Test fun compruebaElEspacioAntesDeBajar() {
        val e = assertThrows(FalloAlActualizar::class.java) { descargarApk(nueva, carpeta, red(), { datos.size.toLong() }) }
        assertTrue("espacio" in e.message.orEmpty())
        assertEquals(emptyList<String>(), pedidas)
        assertTrue("espacio" in falla(Conexion { throw IOException("write failed: ENOSPC") }))
    }

    // --- Comprobar el APK ---

    private val instalada = FichaApk("app", 7_000, setOf("clave"))

    @Test fun aceptaLaVersionSiguienteDeLaMismaApp() = comprobarFicha(instalada, instalada.copy(codigo = 8_000))

    @Test fun rechazaLoQueNoPuedeReemplazarla() = listOf(
        null to "dañado",
        FichaApk("app.pruebas", 8_000, setOf("clave")) to "otra aplicación",
        FichaApk("app", 8_000, setOf("otra")) to "misma clave",
        FichaApk("app", 8_000, setOf("clave", "otra")) to "misma clave",
        FichaApk("app", 8_000, emptySet()) to "misma clave",
        FichaApk("app", 7_000, setOf("clave")) to "más nuevo",
    ).forEach { (ficha, motivo) ->
        val e = assertThrows(FalloAlActualizar::class.java) { comprobarFicha(instalada, ficha) }
        assertTrue(e.message, motivo in e.message.orEmpty())
    }

    @Test fun sinFirmasLegiblesTampoco() {
        assertThrows(FalloAlActualizar::class.java) {
            comprobarFicha(instalada.copy(firmas = emptySet()), instalada.copy(codigo = 8_000, firmas = emptySet()))
        }
    }

    @Test fun decirQueNoEnAndroidNoEsUnFallo() {
        assertNull(textoDelInstalador(PackageInstaller.STATUS_FAILURE_ABORTED, sinVerificar = false))
        assertNotNull(textoDelInstalador(PackageInstaller.STATUS_FAILURE_ABORTED, sinVerificar = true))
        assertNotNull(textoDelInstalador(PackageInstaller.STATUS_FAILURE, sinVerificar = false))
    }
}
