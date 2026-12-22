package io.github.jgarro123.lasnotas

import android.content.Context
import org.json.JSONException
import org.json.JSONObject

/** El radio va en dp: el borrador mide lo mismo en pantalla con cualquier ampliación. */
enum class TamanoBorrador(val nombre: String, val radio: Float) {
    PEQUENO("Pequeño", 5f),
    MEDIANO("Mediano", 10f),
    GRANDE("Grande", 24f),
}

/** Cómo borra. Vale para la herramienta, el botón del lápiz y su punta de borrador. */
data class AjusteBorrador(
    val tamano: TamanoBorrador = TamanoBorrador.MEDIANO,
    /** Se rodea una zona y, al levantar, se borra lo de dentro. No usa [tamano] ni [parcial]. */
    val rodear: Boolean = false,
    /** Quita solo lo que toca, en vez del trazo entero. */
    val parcial: Boolean = false,
    val soloResaltador: Boolean = false,
    /** Al levantarlo, vuelve al pincel. */
    val volver: Boolean = false,
) {
    fun aTexto(): String = JSONObject()
        .put("tamano", tamano.name)
        .put("rodear", rodear)
        .put("parcial", parcial)
        .put("soloResaltador", soloResaltador)
        .put("volver", volver)
        .toString()

    fun guardar(contexto: Context) = preferencias(contexto).edit().putString(CLAVE, aTexto()).apply()

    companion object {
        private const val CLAVE = "ajuste"
        private fun preferencias(contexto: Context) = contexto.getSharedPreferences("borrador", Context.MODE_PRIVATE)

        fun leer(contexto: Context) = deTexto(preferencias(contexto).getString(CLAVE, null))

        /** Lo que no se entienda queda como de fábrica. */
        fun deTexto(texto: String?): AjusteBorrador {
            if (texto == null) return AjusteBorrador()
            return try {
                val json = JSONObject(texto)
                AjusteBorrador(
                    TamanoBorrador.entries.find { it.name == json.optString("tamano") } ?: TamanoBorrador.MEDIANO,
                    json.optBoolean("rodear"),
                    json.optBoolean("parcial"),
                    json.optBoolean("soloResaltador"),
                    json.optBoolean("volver"),
                )
            } catch (_: JSONException) {
                AjusteBorrador()
            }
        }
    }
}
