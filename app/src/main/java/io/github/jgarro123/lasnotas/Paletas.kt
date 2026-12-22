package io.github.jgarro123.lasnotas

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

data class Paleta(val nombre: String, val colores: List<Int>)

internal val coloresPincel = listOf(
    "Azul oscuro" to 0xFF1B2440,
    "Negro" to 0xFF000000,
    "Gris" to 0xFF757575,
    "Azul" to 0xFF1E66D0,
    "Verde" to 0xFF2E8B57,
    "Rojo" to 0xFFD32F2F,
    "Naranja" to 0xFFF57C00,
    "Amarillo" to 0xFFFFD600,
    "Rosa" to 0xFFEC5FA0,
    "Morado" to 0xFF7E57C2,
    "Café" to 0xFF8D5A3B,
    "Esmeralda" to 0xFF048464,
).map { (nombre, color) -> nombre to color.toInt() }

/** Las que trae la app. No se pueden cambiar. */
internal val paletasDeFabrica = listOf(
    Paleta("Tintas", coloresPincel.map { it.second }),
    paleta("Huerta", 0x0C544C, 0x048464, 0x5B8C3A, 0xA9B665, 0xC9A227, 0xB5651D, 0x8D5A3B, 0x7A2E1D, 0xD9572B, 0xE8A0A0, 0x6B7F94, 0x2F3B2A),
    paleta("Suaves", 0xFFF3A3, 0xFFD9A8, 0xFFC2C7, 0xF3C4E8, 0xD9C8F5, 0xBFD8FF, 0xBDEBF0, 0xBFEBD0, 0xDDEFB2, 0xE8E1D3, 0xD5D9DE, 0xC9BBB0),
)

private fun paleta(nombre: String, vararg rgb: Int) = Paleta(nombre, rgb.map(::opaco))

internal fun opaco(color: Int) = color or (0xFF shl 24)

/** «#1E66D0» */
internal fun codigoDe(color: Int) = "#%06X".format(color and 0xFFFFFF)

/** El color de un código de seis cifras, con o sin «#». Null si no está completo. */
internal fun colorDeCodigo(codigo: String): Int? {
    val cifras = codigo.trim().removePrefix("#")
    if (cifras.length != 6 || cifras.any { it.digitToIntOrNull(16) == null }) return null
    return opaco(cifras.toInt(16))
}

/** Para leerlo en voz alta: su nombre si lo tiene; si no, su código. */
internal fun nombreDeColor(color: Int) = coloresPincel.find { it.second == opaco(color) }?.first?.lowercase() ?: codigoDe(color)

/** Los últimos colores usados y las paletas creadas por el usuario. Se conservan al cerrar la app. */
data class Paletas(val recientes: List<Int> = emptyList(), val propias: List<Paleta> = emptyList()) {
    fun usado(color: Int) = copy(recientes = (listOf(opaco(color)) + (recientes - opaco(color))).take(RECIENTES))

    fun nombreValido(nombre: String) = nombre.trim().take(LARGO_NOMBRE).trim()
        .takeIf { limpio -> limpio.isNotEmpty() && (paletasDeFabrica + propias).none { it.nombre.equals(limpio, ignoreCase = true) } }

    /** No cambia nada si el nombre está vacío o ya existe. */
    fun crear(nombre: String, color: Int) =
        nombreValido(nombre)?.let { copy(propias = propias + Paleta(it, listOf(opaco(color)))) } ?: this

    /** Pone o quita un color de una paleta propia. */
    fun alternar(nombre: String, color: Int) = copy(
        propias = propias.map {
            if (it.nombre != nombre) it
            else it.copy(colores = if (opaco(color) in it.colores) it.colores - opaco(color) else it.colores + opaco(color))
        },
    )

    fun borrar(nombre: String) = copy(propias = propias.filter { it.nombre != nombre })

    fun aTexto(): String = JSONObject()
        .put("recientes", JSONArray(recientes.map(::codigoDe)))
        .put("propias", JSONArray(propias.map { JSONObject().put("nombre", it.nombre).put("colores", JSONArray(it.colores.map(::codigoDe))) }))
        .toString()

    companion object {
        const val RECIENTES = 6
        const val LARGO_NOMBRE = 20

        /** Lo que no se entienda se omite. */
        fun deTexto(texto: String?): Paletas = try {
            val json = JSONObject(texto ?: "{}")
            val propias = json.optJSONArray("propias")
            Paletas(
                colores(json.optJSONArray("recientes")).take(RECIENTES),
                (0 until (propias?.length() ?: 0)).mapNotNull { propias!!.optJSONObject(it) }
                    .mapNotNull { una -> una.optString("nombre").ifBlank { null }?.let { Paleta(it, colores(una.optJSONArray("colores"))) } }
                    .distinctBy { it.nombre },
            )
        } catch (_: JSONException) {
            Paletas()
        }

        private fun colores(lista: JSONArray?) =
            (0 until (lista?.length() ?: 0)).mapNotNull { colorDeCodigo(lista!!.optString(it)) }.distinct()
    }
}
