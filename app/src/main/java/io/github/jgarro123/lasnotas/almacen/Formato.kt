package io.github.jgarro123.lasnotas.almacen

import io.github.jgarro123.lasnotas.Recuadro
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.math.roundToInt

/** Convierte el modelo en JSON y al revés. El formato está descrito en docs/almacenamiento-y-drive.md. */
object Formato {
    /** La biblioteca y quién la escribió. */
    class CopiaBiblioteca(val dispositivoId: String, val biblioteca: Biblioteca)

    fun biblioteca(b: Biblioteca, dispositivoId: String): ByteArray = JSONObject()
        .put(
            "formato",
            formato(
                conFondo = b.paginas.values.any { it.fondo != null },
                conLoNuevo = b.cuadernos.values.any { it.papel != null } ||
                    b.paginas.values.any { it.papel != null || it.objetos > 0 },
                conTamano = b.paginas.values.any { !it.margen.esNada || it.otroTamano },
            ),
        )
        .put("tipo", "biblioteca")
        .put("dispositivoId", dispositivoId)
        .put("revision", b.revision)
        .put("carpetas", lista(b.carpetas.values) { ficha(it).put("nombre", it.nombre).putOpt("carpetaId", it.carpetaId).putOpt("imagen", it.imagen) })
        .put("cuadernos", lista(b.cuadernos.values) {
            ficha(it).put("nombre", it.nombre).putOpt("carpetaId", it.carpetaId).putOpt("papel", it.papel?.let(::papel)).putOpt("imagen", it.imagen)
        })
        .put("paginas", lista(b.paginas.values) {
            ficha(it).put("cuadernoId", it.cuadernoId).put("orden", it.orden).put("versionContenido", it.versionContenido)
                .apply { if (it.fondo != null || it.otroTamano) put("ancho", decimal(it.ancho)).put("alto", decimal(it.alto)) }
                .putOpt("fondo", it.fondo?.let(::fondo))
                .putOpt("papel", it.papel?.let(::papel))
                .apply { if (it.objetos > 0) put("objetos", it.objetos) }
                .apply { if (it.enlaces.isNotEmpty()) put("enlaces", lista(it.enlaces) { r ->
                    escribirInterno(JSONObject().put("id", r.id).put("creadoEn", r.creadoEn), r.enlace)
                }) }
                .apply { if (it.imagenes.isNotEmpty()) put("imagenes", lista(it.imagenes) { nombre -> nombre }) }
                .putOpt("margen", margen(it.margen))
        })
        .toString().toByteArray()

    /** En Drive va comprimida; en la tableta, no. */
    fun leerBiblioteca(datos: ByteArray, comprimida: Boolean = false): CopiaBiblioteca = leer("La biblioteca", "biblioteca", datos, comprimida) { json ->
        CopiaBiblioteca(
            identificador(json.getString("dispositivoId")),
            Biblioteca(
                json.getLong("revision"),
                json.getJSONArray("carpetas").objetos {
                    Carpeta(
                        id(it), it.getString("nombre"), carpetaId(it), it.getString("creadoEn"),
                        it.getString("actualizadoEn"), it.getInt("version"), it.texto("borradoEn"), leerImagen(it),
                    )
                }.associateBy { it.id },
                json.getJSONArray("cuadernos").objetos {
                    Cuaderno(
                        id(it), it.getString("nombre"), carpetaId(it), it.getString("creadoEn"),
                        it.getString("actualizadoEn"), it.getInt("version"), it.texto("borradoEn"), leerPapel(it), leerImagen(it),
                    )
                }.associateBy { it.id },
                json.getJSONArray("paginas").objetos {
                    val ficha = PaginaGuardada(
                        id(it), identificador(it.getString("cuadernoId")), it.getInt("orden"),
                        it.getInt("versionContenido"), it.getString("creadoEn"),
                        it.getString("actualizadoEn"), it.getInt("version"), it.texto("borradoEn"), papel = leerPapel(it),
                        objetos = it.optInt("objetos"), imagenes = leerImagenes(it), margen = leerMargen(it),
                        enlaces = leerReferencias(it),
                    )
                    val fondo = leerFondo(it)
                    if (fondo == null) conTamano(ficha, it) else ficha.copy(ancho = medida(it, "ancho"), alto = medida(it, "alto"), fondo = fondo)
                }.associateBy { it.id },
            ),
        )
    }

    /**
     * Comprimido con gzip: los navegadores también lo saben abrir. Con [aunqueNoLoUse] lleva el formato
     * de los objetos, para que una versión anterior se detenga ante lo que se va a anotar en el diario.
     */
    fun pagina(c: ContenidoPagina, aunqueNoLoUse: Boolean = false): ByteArray = comprimir(
        JSONObject()
            .put("formato", formato(conFondo = c.fondo != null, conLoNuevo = aunqueNoLoUse || !c.papel.esBlanca || c.objetos.isNotEmpty(), conTamano = !c.margen.esNada || c.fondo == null && !esHojaDeSiempre(c.ancho, c.alto)))
            .put("tipo", "pagina")
            .put("paginaId", c.paginaId)
            .put("cuadernoId", c.cuadernoId)
            .put("version", c.version)
            .put("escritoEn", c.escritoEn)
            .put("ancho", decimal(c.ancho))
            .put("alto", decimal(c.alto))
            .putOpt("margen", margen(c.margen))
            .putOpt("fondo", c.fondo?.let(::fondo))
            .putOpt("papel", c.papel.takeUnless { it.esBlanca }?.let(::papel))
            .apply { if (c.objetos.isNotEmpty()) put("objetos", objetos(c.objetos)) }
            .put("trazos", lista(c.trazos, ::trazo))
            .toString().toByteArray(),
    )

    fun leerPagina(datos: ByteArray): ContenidoPagina = leer("Una página", "pagina", datos, comprimido = true) { json ->
        ContenidoPagina(
            identificador(json.getString("paginaId")),
            identificador(json.getString("cuadernoId")),
            json.getInt("version"),
            json.getString("escritoEn"),
            json.getJSONArray("trazos").objetos(::leerTrazo),
            medida(json, "ancho"),
            medida(json, "alto"),
            leerFondo(json),
            leerPapel(json) ?: Papel.BLANCA,
            leerObjetos(json),
            leerMargen(json),
        )
    }

    /**
     * La marca de una página que llegó en un paquete y sigue igual. Va al principio del archivo, y se pierde sola la
     * primera vez que esta app lo vuelve a escribir: así se sabe si se puede cambiar por una más nueva.
     */
    fun sinTocar(datos: ByteArray): Boolean = try {
        val inicio = ByteArray(200)
        var n = 0
        GZIPInputStream(datos.inputStream()).use {
            while (n < inicio.size) n += it.read(inicio, n, inicio.size - n).takeIf { leidos -> leidos > 0 } ?: break
        }
        "\"importada\":true" in String(inicio, 0, n, Charsets.ISO_8859_1).substringBefore("\"trazos\"")
    } catch (_: IOException) {
        false
    }

    /**
     * La misma página con otro id y en otro cuaderno. Se cambia sobre el JSON: lo que esta versión no entienda se
     * conserva. Deja de ser una importada sin tocar, porque ya no es la del paquete.
     */
    internal fun conOtroId(datos: ByteArray, paginaId: String, cuadernoId: String, nuevosIds: Map<String, String>): ByteArray {
        val json = JSONObject(String(descomprimir(datos)))
        json.optJSONArray("objetos")?.let { lista ->
            for (i in 0 until lista.length()) {
                val objeto = lista.optJSONObject(i) ?: continue
                if (objeto.optString("tipo") != "enlace") continue
                val enlace = leerInterno(objeto) ?: continue
                nuevosIds[enlace.destino]?.let { objeto.put("destino", it) }
            }
        }
        json.remove("importada")
        return comprimir(json.put("paginaId", identificador(paginaId)).put("cuadernoId", identificador(cuadernoId)).toString().toByteArray())
    }

    fun trazo(t: TrazoGuardado): JSONObject = JSONObject()
        .put("id", t.id)
        .put("orden", t.orden)
        .put("creadoEn", t.creadoEn)
        .put("entrada", t.entrada.clave)
        .put("semilla", t.semilla)
        .putOpt("cmPorUnidad", t.cmPorUnidad?.let(::decimal))
        .put("pincel", JSONObject(t.pincel.json))
        .put("x", serie(t.puntos.x, ESCALA_POSICION))
        .put("y", serie(t.puntos.y, ESCALA_POSICION))
        .put("t", serie(t.puntos.tiempo))
        .putOpt("presion", t.puntos.presion?.let { serie(it, ESCALA_LAPIZ) })
        .putOpt("inclinacion", t.puntos.inclinacion?.let { serie(it, ESCALA_LAPIZ) })
        .putOpt("orientacion", t.puntos.orientacion?.let { serie(it, ESCALA_LAPIZ) })

    fun leerTrazo(j: JSONObject): TrazoGuardado {
        val entrada = j.getString("entrada")
        return TrazoGuardado(
            id = id(j),
            orden = j.getLong("orden"),
            creadoEn = j.getString("creadoEn"),
            // Un pincel ausente o extraño no debe impedir leer el trazo.
            pincel = PincelGuardado((j.optJSONObject("pincel") ?: JSONObject()).toString()),
            puntos = Puntos(
                decimales(j.getString("x"), ESCALA_POSICION),
                decimales(j.getString("y"), ESCALA_POSICION),
                enteros(j.getString("t")),
                j.texto("presion")?.let { decimales(it, ESCALA_LAPIZ) },
                j.texto("inclinacion")?.let { decimales(it, ESCALA_LAPIZ) },
                j.texto("orientacion")?.let { decimales(it, ESCALA_LAPIZ) },
            ),
            entrada = Entrada.entries.find { it.clave == entrada } ?: Entrada.OTRA,
            semilla = j.getInt("semilla"),
            cmPorUnidad = if (j.has("cmPorUnidad")) j.getDouble("cmPorUnidad").toFloat() else null,
        )
    }

    // --- Series de números ---
    // Cada canal es un texto de enteros: el primero completo y los demás como diferencia con el
    // anterior ("40000 13 12"). Ocupa poco, se lee rápido y en JavaScript basta un split(" ").

    private const val ESCALA_POSICION = 1000f
    private const val ESCALA_LAPIZ = 10_000f

    private fun serie(valores: FloatArray, escala: Float): String {
        // Un valor imposible repite el anterior: nunca debe impedir que se guarde el resto del trazo.
        var ultimo = 0
        return serie(IntArray(valores.size) { i ->
            val v = valores[i]
            if (v.isFinite()) ultimo = (v * escala).roundToInt()
            ultimo
        })
    }

    private fun serie(valores: IntArray) = buildString(valores.size * 4) {
        var anterior = 0
        valores.forEachIndexed { i, v ->
            if (i > 0) append(' ')
            append(v - anterior)
            anterior = v
        }
    }

    private fun enteros(serie: String): IntArray {
        if (serie.isEmpty()) return IntArray(0)
        var suma = 0
        return serie.split(' ').let { partes -> IntArray(partes.size) { suma += partes[it].toInt(); suma } }
    }

    private fun decimales(serie: String, escala: Float): FloatArray =
        enteros(serie).let { e -> FloatArray(e.size) { e[it] / escala } }

    // --- Ayudas ---

    private val IDENTIFICADOR = Regex("[A-Za-z0-9_-]{1,100}")

    /** Los id forman nombres de archivo: uno manipulado no debe poder salir de la carpeta. */
    fun identificador(id: String): String {
        require(esIdentificador(id)) { "Identificador inválido" }
        return id
    }

    fun esIdentificador(id: String) = IDENTIFICADOR.matches(id)

    private fun id(j: JSONObject) = identificador(j.getString("id"))
    private fun carpetaId(j: JSONObject) = j.texto("carpetaId")?.let(::identificador)
    private fun JSONObject.texto(clave: String): String? = if (isNull(clave)) null else getString(clave)

    /** El menor que protege lo que lleva el archivo: ver [FORMATO]. */
    private fun formato(conFondo: Boolean, conLoNuevo: Boolean, conTamano: Boolean) = when {
        conTamano -> FORMATO
        conLoNuevo -> FORMATO_CON_OBJETOS
        conFondo -> FORMATO_CON_FONDO
        else -> FORMATO_SIN_FONDO
    }

    /** El grosor y el color de la hoja solo se escriben si no son los de siempre. */
    internal fun papel(p: Papel): JSONObject = JSONObject()
        .put("tipo", p.clave).put("separacion", decimal(p.separacion)).put("color", color(p.color))
        .apply { if (p.grosor != Papel.GROSOR) put("grosor", decimal(p.grosor)) }
        .apply { if (p.colorHoja != Papel.BLANCO) put("colorHoja", color(p.colorHoja)) }

    internal fun objetos(objetos: List<Objeto>) = lista(objetos) { JSONObject(it.json) }

    internal fun escribirInterno(json: JSONObject, enlace: EnlaceInterno): JSONObject = with(enlace.vuelta) {
        json.put("icono", enlace.icono).put("iconoVuelta", enlace.iconoVuelta).put("grosor", decimal(enlace.grosor))
            .put("colorEnlace", color(enlace.color)).put("borde", enlace.borde.name).put("ladoMarca", decimal(enlace.ladoMarca))
            .put("destino", enlace.destino).put("vuelta", JSONObject()
            .put("x", decimal(centroX)).put("y", decimal(centroY)).put("ancho", decimal(ancho)).put("alto", decimal(alto)))
    }

    /** Una zona dañada o un destino desconocido nunca se interpretan como una petición al lector. */
    internal fun leerInterno(j: JSONObject): EnlaceInterno? {
        if (j.has("libroId") || j.has("enlaceId")) return null
        val destino = (j.opt("destino") as? String)?.takeIf(::esIdentificador) ?: return null
        val v = j.optJSONObject("vuelta") ?: return null
        fun numero(clave: String) = v.optDouble(clave).toFloat()
        val marco = Recuadro(numero("x"), numero("y"), numero("ancho"), numero("alto"))
        if (!marco.centroX.isFinite() || !marco.centroY.isFinite() || !sirveDeLado(marco.ancho) || !sirveDeLado(marco.alto)) return null
        val icono = j.optBoolean("icono", false)
        return EnlaceInterno(destino, marco, icono, j.optDouble("grosor", 2.0).toFloat().coerceIn(0.25f, 8f),
            j.optBoolean("iconoVuelta", icono), leerColor(j, "colorEnlace") ?: COLOR_ENLACE,
            BordeEnlace.leer(j.optString("borde")), j.optDouble("ladoMarca", 10.0).toFloat().coerceIn(2f, 36f))
    }

    private fun leerReferencias(j: JSONObject): List<Referencia> {
        val lista = j.optJSONArray("enlaces") ?: return emptyList()
        return (0 until lista.length()).mapNotNull { i ->
            val r = lista.optJSONObject(i) ?: return@mapNotNull null
            val id = r.optString("id").takeIf(::esIdentificador) ?: return@mapNotNull null
            leerInterno(r)?.let { Referencia(id, r.optString("creadoEn"), it) }
        }
    }

    /** Nunca falla: un objeto que no se entienda no puede impedir leer los trazos. */
    internal fun leerObjetos(j: JSONObject): List<Objeto> {
        val lista = j.optJSONArray("objetos") ?: return emptyList()
        return (0 until lista.length()).mapNotNull { i -> lista.optJSONObject(i)?.let { Objeto(it.toString()) } }
    }

    /** La elegida para una carpeta o un cuaderno. Es un adorno: si no se entiende, se ve la de siempre. */
    private fun leerImagen(j: JSONObject): String? = j.optString("imagen").takeIf(Imagen::esNombre)

    private fun leerImagenes(j: JSONObject): List<String> {
        val lista = j.optJSONArray("imagenes") ?: return emptyList()
        return (0 until lista.length()).map { lista.optString(it) }.filter(Imagen::esNombre)
    }

    internal fun color(argb: Int) = "#%08X".format(argb)

    /** Es solo el aspecto de la hoja: si no se entiende, se ignora y lo escrito se abre igual. */
    internal fun leerPapel(j: JSONObject, campo: String = "papel"): Papel? {
        val papel = j.optJSONObject(campo) ?: return null
        val clave = papel.optString("tipo").ifEmpty { return null }
        fun medida(clave: String, habitual: Float) = papel.optDouble(clave).toFloat().takeIf { it.isFinite() && it > 0 } ?: habitual
        return Papel(
            clave,
            medida("separacion", Papel.SEPARACION),
            leerColor(papel) ?: Papel.COLOR,
            medida("grosor", Papel.GROSOR),
            leerColor(papel, "colorHoja")?.let { it or (0xFF shl 24) } ?: Papel.BLANCO,
        )
    }

    internal fun leerColor(j: JSONObject, clave: String = "color"): Int? = j.optString(clave).removePrefix("#").toLongOrNull(16)?.toInt()

    private fun margen(m: Margen) = if (m.esNada) null else JSONObject().apply {
        for (lado in Lado.entries) if (m[lado] > 0) put(lado.name.lowercase(), decimal(m[lado]))
    }

    /** Un lado que no se entienda vale 0: la página se abre igual y lo escrito sigue en el archivo. */
    private fun leerMargen(j: JSONObject): Margen {
        val margen = j.optJSONObject("margen") ?: return Margen.NADA
        return Lado.entries.fold(Margen.NADA) { m, lado ->
            m.con(lado, margen.optDouble(lado.name.lowercase()).toFloat().takeIf { it.isFinite() && it > 0 } ?: 0f)
        }
    }

    private fun fondo(f: Fondo) = JSONObject().put("documentoId", f.documentoId).put("pagina", f.pagina)

    private fun leerFondo(j: JSONObject): Fondo? = if (j.isNull("fondo")) null else j.getJSONObject("fondo").let {
        Fondo(documentoId(it.getString("documentoId")), it.getInt("pagina").also { n -> require(n >= 0) { "Página inválida" } })
    }

    private val DOCUMENTO = Regex("[0-9a-f]{64}")
    fun esDocumentoId(id: String) = DOCUMENTO.matches(id)
    private fun documentoId(id: String) = id.also { require(esDocumentoId(it)) { "Documento inválido" } }

    /** El de una hoja sin PDF. Si falta o no se entiende, es la de siempre: nunca impide abrir la biblioteca. */
    private fun conTamano(ficha: PaginaGuardada, j: JSONObject): PaginaGuardada {
        fun lado(clave: String) = j.optDouble(clave).toFloat().takeIf(::sirveDeLado)
        return ficha.copy(ancho = lado("ancho") ?: return ficha, alto = lado("alto") ?: return ficha)
    }

    /** Para una hoja sin PDF, venga de la biblioteca o de un archivo suelto. */
    internal fun sirveDeLado(v: Float) = v > 0 && v <= LADO_MAXIMO

    /** Cien hojas de largo. Más que eso es un archivo dañado. */
    private const val LADO_MAXIMO = 141_400f

    private fun medida(j: JSONObject, clave: String) =
        j.getDouble(clave).toFloat().also { require(it.isFinite() && it > 0) { "Medida inválida" } }

    /** 0.05f se escribe 0.05, no 0.05000000074505806. */
    internal fun decimal(v: Float) = v.toString().toDouble()

    private fun ficha(f: Ficha): JSONObject = JSONObject()
        .put("id", f.id)
        .put("creadoEn", f.creadoEn)
        .put("actualizadoEn", f.actualizadoEn)
        .put("version", f.version)
        .putOpt("borradoEn", f.borradoEn)

    fun <T> lista(elementos: Iterable<T>, convertir: (T) -> Any) =
        JSONArray().also { json -> elementos.forEach { json.put(convertir(it)) } }

    fun <T> JSONArray.objetos(leer: (JSONObject) -> T): List<T> = List(length()) { leer(getJSONObject(it)) }

    fun comprimir(datos: ByteArray): ByteArray =
        ByteArrayOutputStream().also { salida -> GZIPOutputStream(salida).use { it.write(datos) } }.toByteArray()

    fun descomprimir(datos: ByteArray): ByteArray = GZIPInputStream(datos.inputStream()).use { it.readBytes() }

    private fun <T> leer(que: String, tipo: String, datos: ByteArray, comprimido: Boolean = false, convertir: (JSONObject) -> T): T =
        try {
            val json = JSONObject(String(if (comprimido) descomprimir(datos) else datos))
            if (json.getInt("formato") > FORMATO) throw VersionMasNueva(que)
            require(json.getString("tipo") == tipo) { "Tipo inesperado" }
            convertir(json)
        } catch (e: JSONException) {
            throw ArchivoDanado(que, e)
        } catch (e: IllegalArgumentException) {
            throw ArchivoDanado(que, e)
        } catch (e: IOException) { // gzip incompleto o alterado
            throw ArchivoDanado(que, e)
        }
}
