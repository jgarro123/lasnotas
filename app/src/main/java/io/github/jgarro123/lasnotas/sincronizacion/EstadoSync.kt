package io.github.jgarro123.lasnotas.sincronizacion

import io.github.jgarro123.lasnotas.almacen.escribirAtomico
import org.json.JSONException
import org.json.JSONObject
import java.io.File

/**
 * Qué se subió y dónde. Es privado de esta instalación y prescindible: si se pierde, la app
 * pide recuperar desde Drive, que combina sin borrar. Debe vivir en `noBackupFilesDir`.
 */
internal class EstadoSync(private val archivo: File) {
    /** [marca] identifica lo último subido; es null si el id está reservado y nada se confirmó. */
    data class Entrada(val id: String, val marca: String? = null, val huella: String? = null)

    var cuenta: String? = null
    val entradas = HashMap<String, Entrada>()

    init {
        if (archivo.exists()) {
            try {
                val json = JSONObject(archivo.readText())
                val leidas = json.getJSONObject("entradas")
                for (ruta in leidas.keys()) {
                    val e = leidas.getJSONObject(ruta)
                    entradas[ruta] = Entrada(e.getString("id"), e.texto("marca"), e.texto("huella"))
                }
                cuenta = json.texto("cuenta")
            } catch (_: JSONException) {
                entradas.clear()
            }
        }
    }

    fun guardar() {
        val json = JSONObject()
        entradas.forEach { (ruta, e) ->
            json.put(ruta, JSONObject().put("id", e.id).putOpt("marca", e.marca).putOpt("huella", e.huella))
        }
        escribirAtomico(archivo, JSONObject().putOpt("cuenta", cuenta).put("entradas", json).toString().toByteArray())
    }

    private fun JSONObject.texto(clave: String) = if (isNull(clave)) null else getString(clave)
}
