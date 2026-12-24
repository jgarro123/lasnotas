package io.github.jgarro123.lasnotas.sincronizacion

import io.github.jgarro123.lasnotas.almacen.agregar
import io.github.jgarro123.lasnotas.almacen.almacenDePrueba
import io.github.jgarro123.lasnotas.almacen.huella
import io.github.jgarro123.lasnotas.almacen.trazo
import io.github.jgarro123.lasnotas.sincronizacion.RemotoNoDisponible.Motivo
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.net.URLDecoder

class RemotoDriveTest {
    @get:Rule val temporal = TemporaryFolder()

    /** Imita las respuestas de la API de Drive que usa la app. */
    private class DriveSimulado : Red {
        class Archivo(var ficha: JSONObject, var datos: ByteArray = ByteArray(0))

        val archivos = LinkedHashMap<String, Archivo>()
        val pedidos = ArrayList<String>()
        var porPagina = 1000

        /** Devuelve una respuesta para interrumpir el pedido, o null para atenderlo. */
        var antes: (metodo: String, url: String, token: String) -> Respuesta? = { _, _, _ -> null }
        var despues: (metodo: String, url: String) -> Unit = { _, _ -> }
        private var n = 0
        private var sesion: Pair<String, JSONObject>? = null

        override fun pedir(metodo: String, url: String, cabeceras: Map<String, String>, cuerpo: ByteArray?): Respuesta {
            pedidos += "$metodo ${url.substringBefore('?').substringAfter("googleapis.com")}"
            antes(metodo, url, cabeceras.getValue("Authorization").removePrefix("Bearer "))?.let { return it }
            return atender(metodo, url, cuerpo).also { despues(metodo, url) }
        }

        private fun atender(metodo: String, url: String, cuerpo: ByteArray?): Respuesta {
            val id = url.substringBefore('?').substringAfter("/files/", "")
            return when {
                "/about" in url -> bien(JSONObject().put("user", JSONObject().put("permissionId", "yo").put("emailAddress", "yo@ejemplo.test")))
                id == "generateIds" -> bien(JSONObject().put("ids", JSONArray(List(parametro(url, "count")!!.toInt()) { "id-${n++}" })))
                "sesion=" in url -> sesion!!.let { (destino, ficha) -> guardar(destino, ficha, cuerpo!!) }
                "uploadType=multipart" in url -> {
                    val texto = String(cuerpo!!, Charsets.ISO_8859_1)
                    val partes = texto.split(texto.substringBefore("\r\n"))
                    val ficha = JSONObject(String(partes[1].substringAfter("\r\n\r\n").toByteArray(Charsets.ISO_8859_1)))
                    guardar(id, ficha, partes[2].substringAfter("\r\n\r\n").removeSuffix("\r\n").toByteArray(Charsets.ISO_8859_1))
                }
                "uploadType=resumable" in url -> {
                    sesion = id to JSONObject(String(cuerpo!!))
                    Respuesta(200, ubicacion = "https://www.googleapis.com/upload/drive/v3/files?sesion=1")
                }
                metodo == "POST" -> guardar("", JSONObject(String(cuerpo!!)), ByteArray(0))
                "alt=media" in url -> Respuesta(200, archivos.getValue(id).datos)
                else -> {
                    val desde = parametro(url, "pageToken")?.toInt() ?: 0
                    val lista = archivos.values.drop(desde).take(porPagina).map {
                        JSONObject(it.ficha.toString()).put("sha256Checksum", huella(it.datos))
                    }
                    val r = JSONObject().put("files", JSONArray(lista))
                    if (desde + porPagina < archivos.size) r.put("nextPageToken", "${desde + porPagina}")
                    bien(r)
                }
            }
        }

        private fun guardar(id: String, ficha: JSONObject, datos: ByteArray): Respuesta {
            if (id.isEmpty()) {
                if (ficha.getString("id") in archivos) return Respuesta(409)
                archivos[ficha.getString("id")] = Archivo(ficha, datos)
            } else {
                val a = archivos[id] ?: return Respuesta(404)
                a.ficha.put("name", ficha.getString("name"))
                a.datos = datos
            }
            return bien(JSONObject().put("sha256Checksum", huella(datos)))
        }

        private fun parametro(url: String, nombre: String) = url.substringAfter('?').split('&')
            .firstOrNull { it.startsWith("$nombre=") }?.substringAfter('=')?.let { URLDecoder.decode(it, "UTF-8") }

        private fun bien(json: JSONObject) = Respuesta(200, json.toString().toByteArray())
        fun nombres() = archivos.values.map { it.ficha.getString("name") }
    }

    private class LlaveFalsa : Llave {
        var numero = 1
        override fun obtener() = "t$numero"
        override fun descartar(token: String) { numero++ }
    }

    private val simulado = DriveSimulado()
    private val llave = LlaveFalsa()
    private val esperas = ArrayList<Long>()
    private fun remoto() = RemotoDrive(simulado, llave) { esperas += it }
    private fun error(codigo: Int, razon: String) =
        Respuesta(codigo, """{"error":{"code":$codigo,"errors":[{"reason":"$razon"}]}}""".toByteArray())

    private fun motivo(accion: () -> Unit) = assertThrows(RemotoNoDisponible::class.java, accion).motivo

    @Test fun cicloCompletoConElSincronizador() {
        val almacen = almacenDePrueba(File(temporal.root, "notas"))
        val p = almacen.crearPagina(almacen.crearCuaderno("Física ñ").id).id
        almacen.anotar(p, agregar(trazo("x")))
        almacen.consolidar(p)
        fun ciclo() = Sincronizador(almacen, remoto(), File(temporal.root, "sync.json"), pdf = { it.count().toString().toByteArray() }).sincronizar()

        assertEquals(Resultado.Terminado(4, emptyList()), ciclo())
        assertEquals(listOf("Las notas", "datos", "$p.json.gz", "$p.svg", "biblioteca.json.gz", "PDF", "Física ñ.pdf"), simulado.nombres())
        assertEquals(Resultado.Terminado(0, emptyList()), ciclo())

        almacen.renombrarCuaderno(almacen.biblioteca.cuadernos.keys.single(), "Química")
        assertEquals(Resultado.Terminado(2, emptyList()), ciclo())
        assertEquals(7, simulado.archivos.size) // nada duplicado
        assertTrue("Química.pdf" in simulado.nombres())
    }

    @Test fun lasCopiasVanEnSuCarpetaYElContenidoDentro() {
        val r = remoto()
        r.guardar("c", RutasCopia.contenido("0".repeat(64)), "c", byteArrayOf(1))
        r.guardar("l", "copias/lista/x", "l", byteArrayOf(2))
        fun madre(id: String) = simulado.archivos.getValue(id).ficha.getJSONArray("parents").getString(0)
        fun nombre(id: String) = simulado.archivos.getValue(id).ficha.getString("name")
        assertEquals("contenido", nombre(madre("c")))
        assertEquals(madre("l"), madre(madre("c")))
        assertEquals("copias", nombre(madre("l")))
        assertEquals("Las notas", nombre(madre(madre("l"))))
        assertEquals(listOf("c", "l"), remoto().listar().map { it.id }) // las carpetas no son archivos
    }

    /** Google no admite más de 124 bytes entre el nombre de la propiedad y su valor. */
    @Test fun losNombresDeLasCopiasCabenEnLaPropiedad() {
        val lista = RutasCopia.lista(java.time.Instant.EPOCH, "0".repeat(12), 999_999_999, 999_999_999)
        for (ruta in listOf(lista, RutasCopia.contenido("0".repeat(64)))) assertTrue("lasnotas$ruta".toByteArray().size <= 124)
    }

    @Test fun ignoraLoDeOtrasAppsYLeeTodasLasPaginas() {
        val r = remoto()
        repeat(3) { r.guardar("a$it", "paginas/a$it.json.gz", "a$it", byteArrayOf(it.toByte())) }
        simulado.archivos["libro"] = DriveSimulado.Archivo(JSONObject("""{"id":"libro","name":"x","appProperties":{"libroId":"1"}}"""))
        simulado.porPagina = 2
        assertEquals(listOf("a0", "a1", "a2"), remoto().listar().map { it.id })
        assertArrayEquals(byteArrayOf(2), remoto().leer("a2"))
    }

    @Test fun siSePierdeLaRespuestaNoDuplica() {
        var fallar = true
        simulado.despues = { _, url -> if ("multipart" in url && fallar) { fallar = false; throw IOException() } }
        assertEquals(Motivo.SIN_CONEXION, motivo { remoto().guardar("a", "paginas/a.json.gz", "a", byteArrayOf(1)) })
        assertEquals(huella(byteArrayOf(2)), remoto().guardar("a", "paginas/a.json.gz", "a", byteArrayOf(2)).huella)
        assertArrayEquals(byteArrayOf(2), simulado.archivos.getValue("a").datos)
    }

    @Test fun losArchivosGrandesUsanUnaSesion() {
        val grande = ByteArray(4_000_001) { it.toByte() }
        assertEquals(huella(grande), remoto().guardar("a", "pdf/a.pdf", "a.pdf", grande).huella)
        assertTrue(simulado.pedidos.last().startsWith("PUT"))
    }

    @Test fun unPdfImportadoVaYVuelveComoArchivo() {
        val original = File(temporal.root, "a.pdf").apply { writeBytes(ByteArray(5000) { it.toByte() }) }
        val ruta = "documentos/${huella(original)}.pdf"
        assertEquals(huella(original), remoto().guardar("a", ruta, "Libro (original).pdf", original).huella)
        assertEquals("application/pdf", simulado.archivos.getValue("a").ficha.getString("mimeType"))
        // Repetirlo, como tras perder la respuesta, no lo duplica.
        remoto().guardar("a", ruta, "Libro (original).pdf", original)
        assertEquals(1, simulado.nombres().count { it.startsWith("Libro") })

        val destino = File(temporal.root, "b.pdf")
        remoto().bajar("a", destino)
        assertEquals(huella(original), huella(destino))
        simulado.antes = { _, _, _ -> error(404, "notFound") }
        destino.delete()
        assertThrows(ErrorRemoto::class.java) { remoto().bajar("a", destino) }
        assertTrue(!destino.exists())
    }

    @Test fun renuevaLaLlaveUnaSolaVez() {
        simulado.antes = { _, _, token -> if (token == "t1") error(401, "authError") else null }
        assertEquals("yo", remoto().cuenta())
        simulado.antes = { _, _, _ -> error(401, "authError") }
        assertEquals(Motivo.SESION, motivo { remoto().cuenta() })
        assertEquals(3, llave.numero)
    }

    @Test fun reintentaSiDriveEstaOcupadoYLuegoSeRinde() {
        var fallos = 2
        simulado.antes = { _, _, _ -> if (fallos-- > 0) error(403, "userRateLimitExceeded") else null }
        assertEquals("yo", remoto().cuenta())
        assertEquals(listOf(1000L, 2000L), esperas)
        simulado.antes = { _, _, _ -> Respuesta(503) }
        assertEquals(Motivo.OCUPADO, motivo { remoto().cuenta() })
    }

    @Test fun distingueLosProblemasQueDebeResolverElUsuario() {
        for ((razon, esperado) in listOf(
            "storageQuotaExceeded" to Motivo.SIN_ESPACIO,
            "accessNotConfigured" to Motivo.CONFIGURACION,
            "insufficientPermissions" to Motivo.SESION,
        )) {
            simulado.antes = { _, _, _ -> error(403, razon) }
            assertEquals(esperado, motivo { remoto().listar() })
        }
    }
}
