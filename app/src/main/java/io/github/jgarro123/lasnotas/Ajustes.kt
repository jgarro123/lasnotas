package io.github.jgarro123.lasnotas

import io.github.jgarro123.lasnotas.almacen.Formato
import io.github.jgarro123.lasnotas.almacen.Papel
import org.json.JSONException
import org.json.JSONObject

enum class LadoBarra(val nombre: String) { ARRIBA("Arriba"), IZQUIERDA("A la izquierda"), DERECHA("A la derecha") }

/** Qué se usa mientras se mantiene pulsado el botón del lápiz. La punta de borrador siempre borra. */
enum class BotonLapiz(val nombre: String, val herramienta: Herramienta) {
    BORRADOR("Borrador", Herramienta.BORRADOR),
    LAZO("Lazo", Herramienta.LAZO),
    ULTIMO_PINCEL("Último pincel", Herramienta.LAPIZ),
}

/** Cómo le gusta escribir al usuario. Se conserva al cerrar la app. */
data class Ajustes(
    val lado: LadoBarra = LadoBarra.ARRIBA,
    val boton: BotonLapiz = BotonLapiz.BORRADOR,
    val zoomFijo: Boolean = false,
    val pasarDeslizando: Boolean = true,
    /** Si se ven las opciones de la herramienta elegida. */
    val opciones: Boolean = true,
    /** La hoja con que empiezan los cuadernos nuevos, o null si es la blanca. */
    val hojaNueva: Papel? = null,
    val favoritos: AjustesFavoritos = AjustesFavoritos(),
) {
    fun aTexto(): String = JSONObject()
        .put("lado", lado.name)
        .put("boton", boton.name)
        .put("zoomFijo", zoomFijo)
        .put("pasarDeslizando", pasarDeslizando)
        .put("opciones", opciones)
        .putOpt("hojaNueva", hojaNueva?.let(Formato::papel))
        .put("favoritos", favoritos.aJson())
        .toString()

    companion object {
        /** Lo que falte o no se entienda queda como viene de fábrica. */
        fun deTexto(texto: String?): Ajustes {
            val json = try {
                JSONObject(texto ?: return Ajustes())
            } catch (_: JSONException) {
                return Ajustes()
            }
            val base = Ajustes()
            return Ajustes(
                lado = LadoBarra.entries.find { it.name == json.optString("lado") } ?: base.lado,
                boton = BotonLapiz.entries.find { it.name == json.optString("boton") } ?: base.boton,
                zoomFijo = json.optBoolean("zoomFijo", base.zoomFijo),
                pasarDeslizando = json.optBoolean("pasarDeslizando", base.pasarDeslizando),
                opciones = json.optBoolean("opciones", base.opciones),
                hojaNueva = Formato.leerPapel(json, "hojaNueva"),
                favoritos = AjustesFavoritos.deJson(json.optJSONObject("favoritos")),
            )
        }
    }
}

/** Recuerda con qué se ha escrito, para que el botón del lápiz pueda volver al pincel de antes. */
class PincelesUsados {
    private var ultimo: AjustePincel? = null
    private var anterior: AjustePincel? = null

    fun usar(pincel: AjustePincel) {
        if (pincel == ultimo) return
        anterior = ultimo
        ultimo = pincel
    }

    /** El último pincel usado que no sea [elegido] o, si no hay otro, el mismo. */
    fun antesDe(elegido: AjustePincel): AjustePincel =
        ultimo?.takeIf { it != elegido } ?: anterior?.takeIf { it != elegido } ?: elegido
}
