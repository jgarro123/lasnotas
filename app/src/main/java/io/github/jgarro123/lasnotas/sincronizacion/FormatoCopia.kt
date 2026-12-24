package io.github.jgarro123.lasnotas.sincronizacion

import io.github.jgarro123.lasnotas.almacen.ArchivoDanado
import io.github.jgarro123.lasnotas.almacen.Biblioteca
import io.github.jgarro123.lasnotas.almacen.Formato
import io.github.jgarro123.lasnotas.almacen.Formato.objetos
import io.github.jgarro123.lasnotas.almacen.VersionMasNueva
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.time.DateTimeException
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** Una copia con fecha, con lo que ya dice su nombre: para elegir no hay que bajar ninguna. */
data class CopiaFechada(
    val id: String,
    val fecha: Instant,
    /** Resume su contenido: dos copias con la misma son iguales. */
    val raiz: String,
    /** Los que se veían ese día, sin la papelera. */
    val cuadernos: Int,
    val paginas: Int,
)

/** Los nombres de las copias con fecha. Ninguno se parece a los de siempre: una versión anterior no los mira. */
object RutasCopia {
    const val PREFIJO = "copias/"
    const val CONTENIDO = "copias/contenido/"

    fun contenido(huella: String) = "$CONTENIDO$huella.json.gz"
    fun lista(fecha: Instant, raiz: String, cuadernos: Int, paginas: Int) = "copias/lista/${FECHA.format(fecha)}_${raiz}_${cuadernos}_$paginas.json.gz"

    private val DE_CONTENIDO = Regex("copias/contenido/([0-9a-f]{64})\\.json\\.gz")
    fun huellaDe(ruta: String) = DE_CONTENIDO.matchEntire(ruta)?.groupValues?.get(1)

    private val DE_LISTA = Regex("copias/lista/([0-9TZ-]{20})_([0-9a-f]{12})_(\\d{1,9})_(\\d{1,9})\\.json\\.gz")
    fun listaDe(archivo: ArchivoRemoto): CopiaFechada? {
        val (fecha, raiz, cuadernos, paginas) = (DE_LISTA.matchEntire(archivo.ruta) ?: return null).destructured
        return try {
            CopiaFechada(archivo.id, Instant.from(FECHA.parse(fecha)), raiz, cuadernos.toInt(), paginas.toInt())
        } catch (_: DateTimeException) {
            null
        }
    }

    private val FECHA = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH-mm-ss'Z'").withZone(ZoneOffset.UTC)
}

/** Lo que dice la lista de una copia: qué cuadernos había y con qué huella encontrar cada uno. */
class ListaCopia(
    val fecha: Instant,
    /** Solo sus carpetas. */
    val carpetas: Biblioteca,
    val cuadernos: List<CuadernoEnLista>,
    /** Nombre del archivo en conflictos/ y huella de su contenido. */
    val conflictos: Map<String, String>,
)

data class CuadernoEnLista(val id: String, val nombre: String, val paginas: Int, val enPapelera: Boolean, val huella: String)

/** Un cuaderno de una copia: su ficha, las de sus páginas y la huella del contenido de cada una. */
class CuadernoCopiado(val biblioteca: Biblioteca, val huellas: Map<String, String>)

/**
 * Los archivos de las copias con fecha. Por dentro usan el formato de la biblioteca tal cual, así que también
 * heredan su aviso de versión más nueva. No cambian el formato de las notas.
 */
internal object FormatoCopia {
    private const val VERSION = 1

    /** La biblioteca necesita que alguien la firme. Siempre igual: si no, el mismo cuaderno tendría dos huellas. */
    private const val NADIE = "copia"

    fun cuaderno(c: CuadernoCopiado): ByteArray = Formato.comprimir(
        JSONObject().put("formatoCopia", VERSION).put("tipo", "cuaderno")
            .put("fichas", JSONObject(String(Formato.biblioteca(c.biblioteca, NADIE))))
            .put("huellas", ordenado(c.huellas))
            .toString().toByteArray(),
    )

    fun leerCuaderno(datos: ByteArray): CuadernoCopiado = leer("Un cuaderno de la copia", "cuaderno", datos) { json ->
        CuadernoCopiado(fichas(json), textos(json.getJSONObject("huellas")))
    }

    fun lista(l: ListaCopia): ByteArray = Formato.comprimir(
        JSONObject().put("formatoCopia", VERSION).put("tipo", "copia").put("fecha", l.fecha.toString())
            .put("fichas", JSONObject(String(Formato.biblioteca(l.carpetas, NADIE))))
            .put("cuadernos", Formato.lista(l.cuadernos) {
                JSONObject().put("id", it.id).put("nombre", it.nombre).put("paginas", it.paginas)
                    .put("enPapelera", it.enPapelera).put("huella", it.huella)
            })
            .put("conflictos", ordenado(l.conflictos))
            .toString().toByteArray(),
    )

    fun leerLista(datos: ByteArray): ListaCopia = leer("La lista de la copia", "copia", datos) { json ->
        ListaCopia(
            Instant.parse(json.getString("fecha")),
            fichas(json),
            json.getJSONArray("cuadernos").objetos {
                CuadernoEnLista(
                    Formato.identificador(it.getString("id")), it.getString("nombre"), it.getInt("paginas"),
                    it.getBoolean("enPapelera"), it.getString("huella"),
                )
            },
            textos(json.getJSONObject("conflictos")),
        )
    }

    private fun fichas(json: JSONObject) = Formato.leerBiblioteca(json.getJSONObject("fichas").toString().toByteArray()).biblioteca

    private fun ordenado(textos: Map<String, String>) = JSONObject().also { j -> for ((clave, valor) in textos.toSortedMap()) j.put(clave, valor) }

    private fun textos(json: JSONObject): Map<String, String> {
        val textos = HashMap<String, String>()
        for (clave in json.keys()) textos[clave] = json.getString(clave)
        return textos
    }

    private fun <T> leer(que: String, tipo: String, datos: ByteArray, convertir: (JSONObject) -> T): T = try {
        val json = JSONObject(String(Formato.descomprimir(datos)))
        if (json.getInt("formatoCopia") > VERSION) throw VersionMasNueva(que)
        require(json.getString("tipo") == tipo) { "Tipo inesperado" }
        convertir(json)
    } catch (e: JSONException) {
        throw ArchivoDanado(que, e)
    } catch (e: IllegalArgumentException) {
        throw ArchivoDanado(que, e)
    } catch (e: DateTimeException) {
        throw ArchivoDanado(que, e)
    } catch (e: IOException) {
        throw ArchivoDanado(que, e)
    }
}
