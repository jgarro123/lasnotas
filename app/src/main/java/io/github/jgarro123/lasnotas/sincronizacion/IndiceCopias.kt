package io.github.jgarro123.lasnotas.sincronizacion

import io.github.jgarro123.lasnotas.almacen.escribirAtomico
import org.json.JSONException
import org.json.JSONObject
import java.io.File

/**
 * Cómo era la última copia con fecha, para notar si de golpe falta algo. Es prescindible: si se pierde, la próxima
 * copia se hace igual y solo deja de compararse esa vez. Debe vivir en `noBackupFilesDir`.
 */
internal class IndiceCopias(private val archivo: File) {
    var raiz: String? = null

    /** Ver [EstadoCopia.marcaDe]. */
    var marca: String? = null

    /** La huella de cada página de la última copia. */
    var paginas: Map<String, String> = emptyMap()

    /** Cuántos trazos y objetos hay en el contenido con esa huella, o [DANADA]. */
    val cuantos = HashMap<String, Int>()

    init {
        if (archivo.exists()) {
            try {
                val json = JSONObject(archivo.readText())
                val leidas = json.getJSONObject("paginas")
                paginas = HashMap<String, String>().also { m -> for (id in leidas.keys()) m[id] = leidas.getString(id) }
                val medidas = json.getJSONObject("cuantos")
                for (huella in medidas.keys()) cuantos[huella] = medidas.getInt(huella)
                raiz = json.optString("raiz").ifEmpty { null }
                marca = json.optString("marca").ifEmpty { null }
            } catch (_: JSONException) {
                paginas = emptyMap()
                cuantos.clear()
            }
        }
    }

    fun guardar() = escribirAtomico(
        archivo,
        JSONObject().putOpt("raiz", raiz).putOpt("marca", marca)
            .put("paginas", JSONObject().also { j -> paginas.forEach { (id, huella) -> j.put(id, huella) } })
            .put("cuantos", JSONObject().also { j -> cuantos.forEach { (huella, n) -> j.put(huella, n) } })
            .toString().toByteArray(),
    )

    companion object {
        const val DANADA = -1
    }
}
