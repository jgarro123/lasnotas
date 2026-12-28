package io.github.jgarro123.lasnotas

import org.json.JSONObject

/**
 * Lo que se puede tener en la nube: un pincel tal como está ([AjustePincel]), un color ([Tinta]) u otra
 * herramienta de la barra ([Util]).
 */
sealed interface Favorito {
    fun aJson(): JSONObject
}

/** Un color suelto: al tocarlo, el pincel elegido pasa a tener ese color. */
data class Tinta(val color: Int) : Favorito {
    override fun aJson(): JSONObject = JSONObject().put("tinta", "#%08X".format(color))
}

/**
 * Las herramientas de la barra además de los pinceles, en el orden en que se ven. Para añadir una: su línea
 * aquí, su icono en [icono] y qué hace en [Mando.tocar]. Los nombres en mayúsculas se guardan: no se cambian.
 */
enum class Util(val nombre: String, val grupo: Int) : Favorito {
    BORRADOR("Borrador", 0),
    LAZO("Lazo", 1),
    IMAGEN("Imagen", 1),
    TEXTO("Texto", 1),
    ENLACE("Enlazar página", 1),
    INSERTAR_PDF("Insertar PDF", 1),
    COLOR("Color", 2),
    GROSOR("Grosor", 2),
    HOJA("Fondo de la página", 3),
    AMPLIAR("Ampliar la página", 3),
    NUEVA_PAGINA("Nueva página", 3),
    ZOOM("Bloquear zoom", 3),
    DEDO("Escribir con el dedo", 3),
    PDF("Exportar a PDF", 3),
    PANTALLA_COMPLETA("Pantalla completa", 3),
    ORGANIZAR_PAGINAS("Organizar páginas", 3),
    ;

    override fun aJson(): JSONObject = JSONObject().put("util", name)
}

/** Null si no se entiende, por ejemplo si lo guardó una versión posterior. Las anteriores solo guardaban pinceles. */
internal fun favoritoDeJson(json: JSONObject): Favorito? = when {
    json.has("util") -> Util.entries.find { it.name == json.optString("util") }
    json.has("tinta") -> json.optString("tinta").removePrefix("#").toLongOrNull(16)?.let { Tinta(it.toInt()) }
    else -> AjustePincel.deJson(json)
}
