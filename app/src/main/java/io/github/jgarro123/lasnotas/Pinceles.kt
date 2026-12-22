package io.github.jgarro123.lasnotas

import androidx.ink.brush.Brush
import androidx.ink.brush.BrushFamily
import androidx.ink.brush.StockBrushes
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Los grosores están en unidades de página: 1000 equivalen al ancho de la hoja. */
enum class TipoPincel(val nombre: String, val grosores: ClosedFloatingPointRange<Float>, val inicial: Float, val color: Int) {
    PLUMA("Pluma", 1f..15f, 3.5f, 0xFF1B2440.toInt()),
    MARCADOR("Marcador", 1f..30f, 6f, 0xFF1B2440.toInt()),
    RESALTADOR("Resaltador", 8f..60f, 24f, 0xFFFFD600.toInt()),
    DISCONTINUA("Discontinua", 1f..15f, 4f, 0xFF1B2440.toInt()),
}

/**
 * Un pincel configurado. Son datos propios, no objetos de la biblioteca de tinta: así se pueden
 * guardar sin depender de sus cambios, y cada trazo recuerda con qué se hizo.
 */
data class AjustePincel(val tipo: TipoPincel, val color: Int = tipo.color, val grosor: Float = tipo.inicial) {
    /** El color con su transparencia. El resaltador siempre es translúcido, aunque el guardado sea opaco. */
    val colorVisible get() = if (tipo == TipoPincel.RESALTADOR) color and 0x00FFFFFF or 0x73000000 else color

    fun aJson(): JSONObject = JSONObject()
        .put("tipo", tipo.name)
        .put("color", "#%08X".format(color))
        .put("grosor", grosor.toDouble())

    companion object {
        /** Devuelve null si el pincel no se entiende, por ejemplo si lo creó una versión posterior. */
        fun deJson(json: JSONObject): AjustePincel? {
            val tipo = TipoPincel.entries.find { it.name == json.optString("tipo") } ?: return null
            val color = json.optString("color").removePrefix("#").toLongOrNull(16)?.toInt() ?: return null
            val grosor = json.optDouble("grosor").toFloat()
            return if (grosor.isNaN()) null else AjustePincel(tipo, color, grosor.coerceIn(tipo.grosores))
        }
    }
}

/** Los pinceles del usuario: cada tipo recuerda su último color y grosor. */
data class Estuche(
    val elegido: TipoPincel = TipoPincel.PLUMA,
    private val ajustes: Map<TipoPincel, AjustePincel> = emptyMap(),
    val favoritos: List<AjustePincel> = emptyList(),
) {
    val actual: AjustePincel get() = ajustes[elegido] ?: AjustePincel(elegido)
    val actualEsFavorito get() = actual in favoritos

    fun elegir(tipo: TipoPincel) = copy(elegido = tipo)
    fun usar(ajuste: AjustePincel) = copy(elegido = ajuste.tipo, ajustes = ajustes + (ajuste.tipo to ajuste))
    fun alternarFavorito() = copy(favoritos = if (actualEsFavorito) favoritos - actual else favoritos + actual)

    fun aTexto(): String = JSONObject()
        .put("version", 1)
        .put("elegido", elegido.name)
        .put("ajustes", JSONArray(ajustes.values.map { it.aJson() }))
        .put("favoritos", JSONArray(favoritos.map { it.aJson() }))
        .toString()

    companion object {
        /** Lo que no se entienda se omite: un dato dañado no debe impedir abrir la app. */
        fun deTexto(texto: String?): Estuche {
            if (texto == null) return Estuche()
            return try {
                val json = JSONObject(texto)
                Estuche(
                    elegido = TipoPincel.entries.find { it.name == json.optString("elegido") } ?: TipoPincel.PLUMA,
                    ajustes = leer(json.optJSONArray("ajustes")).associateBy { it.tipo },
                    favoritos = leer(json.optJSONArray("favoritos")).distinct(),
                )
            } catch (_: JSONException) {
                Estuche()
            }
        }

        private fun leer(lista: JSONArray?): List<AjustePincel> =
            (0 until (lista?.length() ?: 0)).mapNotNull { i -> lista!!.optJSONObject(i)?.let(AjustePincel::deJson) }
    }
}

private val familias: Map<TipoPincel, BrushFamily> by lazy {
    TipoPincel.entries.associateWith {
        when (it) {
            TipoPincel.PLUMA -> StockBrushes.pressurePen()
            TipoPincel.MARCADOR -> StockBrushes.marker()
            TipoPincel.RESALTADOR -> StockBrushes.highlighter()
            TipoPincel.DISCONTINUA -> StockBrushes.dashedLine()
        }
    }
}

/** Convierte nuestros datos en el pincel que entiende androidx.ink. */
fun AjustePincel.aBrush(): Brush = Brush.createWithColorIntArgb(
    family = familias.getValue(tipo),
    colorIntArgb = colorVisible,
    size = grosor,
    epsilon = 0.05f,
)
