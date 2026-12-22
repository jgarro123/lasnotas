package io.github.jgarro123.lasnotas.almacen

import io.github.jgarro123.lasnotas.Recuadro
import org.json.JSONObject
import kotlin.math.roundToInt

/** Lo que hay dentro de un objeto de la página. */
sealed interface Contenido

/** [archivo]: su nombre en `imagenes/`, que es su SHA-256 y su formato. */
data class Imagen(val archivo: String) : Contenido {
    companion object {
        private val NOMBRE = Regex("[0-9a-f]{64}\\.[a-z0-9]{2,5}")

        /** Forma el nombre de un archivo: uno manipulado no debe poder salir de la carpeta. */
        fun esNombre(texto: String) = NOMBRE.matches(texto)
    }
}

/** [tamano] es la altura de la letra en unidades de página; [color], ARGB. */
data class Texto(val texto: String, val tamano: Float, val color: Int) : Contenido {
    companion object {
        val TAMANOS = 8f..300f
    }
}

/**
 * Algo puesto en la página que no es tinta. Es inmutable: cambiarlo da otro con el mismo [id].
 *
 * Se conserva el JSON original y [con] solo toca lo que cambia. Así, lo que esta versión no entienda no
 * se pierde, y un objeto dañado no impide abrir la página: se queda sin [marco] o sin [contenido].
 */
class Objeto(val json: String) {
    val id: String

    /** Decide cuál queda encima. Es propio de los objetos: la tinta siempre va por encima de todos. */
    val orden: Long

    /** Dónde está. Null si no se entiende: entonces no se ve ni se puede tocar. */
    val marco: Recuadro?

    /** Null si es de un tipo desconocido o está dañado. */
    val contenido: Contenido?

    init {
        val datos = JSONObject(json)
        id = datos.optString("id").takeIf(Formato::esIdentificador) ?: "ilegible-${huella(json.toByteArray()).take(16)}"
        orden = datos.optLong("orden")
        marco = leerMarco(datos)
        contenido = when (datos.optString("tipo")) {
            IMAGEN -> datos.optString("imagen").takeIf(Imagen::esNombre)?.let(::Imagen)
            TEXTO -> leerTexto(datos)
            else -> null
        }
    }

    constructor(id: String, creadoEn: String, marco: Recuadro, contenido: Contenido, orden: Long = 0) : this(
        JSONObject().put("id", id).put("creadoEn", creadoEn).escribir(orden, marco, contenido).toString(),
    )

    fun con(marco: Recuadro? = this.marco, contenido: Contenido? = this.contenido, orden: Long = this.orden) =
        Objeto(JSONObject(json).put("id", id).escribir(orden, marco, contenido).toString())

    val imagen get() = (contenido as? Imagen)?.archivo

    private companion object {
        const val IMAGEN = "imagen"
        const val TEXTO = "texto"
        const val GRADOS = (180 / Math.PI).toFloat()

        fun JSONObject.escribir(orden: Long, marco: Recuadro?, contenido: Contenido?): JSONObject {
            put("orden", orden)
            if (marco != null) {
                put("x", centesimas(marco.centroX)).put("y", centesimas(marco.centroY))
                put("ancho", centesimas(marco.ancho)).put("alto", centesimas(marco.alto)).put("giro", centesimas(marco.giro * GRADOS))
            }
            when (contenido) {
                is Imagen -> put("tipo", IMAGEN).put("imagen", contenido.archivo)
                is Texto -> put("tipo", TEXTO).put("texto", contenido.texto).put("tamano", centesimas(contenido.tamano))
                    .put("color", Formato.color(contenido.color))
                null -> Unit
            }
            return this
        }

        fun leerMarco(j: JSONObject): Recuadro? {
            fun numero(clave: String) = j.optDouble(clave).toFloat()
            val marco = Recuadro(numero("x"), numero("y"), numero("ancho"), numero("alto"), j.optDouble("giro", 0.0).toFloat() / GRADOS)
            val valido = listOf(marco.centroX, marco.centroY, marco.ancho, marco.alto, marco.giro).all { it.isFinite() } &&
                marco.ancho > 0 && marco.alto > 0
            return marco.takeIf { valido }
        }

        fun leerTexto(j: JSONObject): Texto? {
            val texto = j.optString("texto").ifEmpty { return null }
            val tamano = j.optDouble("tamano").toFloat().takeIf { it.isFinite() } ?: return null
            return Texto(texto, tamano.coerceIn(Texto.TAMANOS), Formato.leerColor(j) ?: 0xFF000000.toInt())
        }

        /** Más fino de lo que se distingue con la ampliación máxima. */
        fun centesimas(v: Float) = (v * 100).roundToInt() / 100.0
    }
}
