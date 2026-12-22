package io.github.jgarro123.lasnotas

import io.github.jgarro123.lasnotas.almacen.Biblioteca

private val numeros = listOf(
    "cero", "un", "dos", "tres", "cuatro", "cinco", "seis", "siete", "ocho", "nueve", "diez", "once", "doce", "trece", "catorce",
    "quince", "dieciséis", "diecisiete", "dieciocho", "diecinueve", "veinte",
)

private fun enLetras(n: Int, uno: String, varios: String, femenino: Boolean = false) = when (n) {
    1 -> (if (femenino) "una " else "un ") + uno
    else -> "${numeros.getOrNull(n) ?: n} $varios"
}

/** «Seis carpetas, quince cuadernos, una sola mano.» Cuenta lo que no está en la papelera. */
internal fun tituloInicio(biblioteca: Biblioteca): String {
    val carpetas = biblioteca.carpetas.keys.count(biblioteca::carpetaVisible)
    val cuadernos = biblioteca.cuadernos.values.count(biblioteca::visible)
    if (carpetas + cuadernos == 0) return "Tu primera hoja te espera."
    val partes = listOfNotNull(
        enLetras(carpetas, "carpeta", "carpetas", femenino = true).takeIf { carpetas > 0 },
        enLetras(cuadernos, "cuaderno", "cuadernos").takeIf { cuadernos > 0 },
        "una sola mano.",
    )
    return partes.joinToString(", ").replaceFirstChar { it.uppercase() }
}

/** «6 carpetas, 15 cuadernos»: lo mismo en pequeño, para cuando arriba va la animación. */
internal fun resumenInicio(biblioteca: Biblioteca): String {
    val carpetas = biblioteca.carpetas.keys.count(biblioteca::carpetaVisible)
    val cuadernos = biblioteca.cuadernos.values.count(biblioteca::visible)
    if (carpetas + cuadernos == 0) return tituloInicio(biblioteca)
    return listOfNotNull(
        (if (carpetas == 1) "1 carpeta" else "$carpetas carpetas").takeIf { carpetas > 0 },
        (if (cuadernos == 1) "1 cuaderno" else "$cuadernos cuadernos").takeIf { cuadernos > 0 },
    ).joinToString(", ")
}

internal fun paginasEnLetras(n: Int) = if (n == 1) "1 página" else "$n páginas"

/** Lo que hay dentro de cada carpeta, contando también sus subcarpetas. */
internal fun detalleCarpetas(biblioteca: Biblioteca): Map<String, String> {
    val cuadernos = HashMap<String, Int>()
    biblioteca.cuadernos.values.filter(biblioteca::visible).forEach { c -> biblioteca.ruta(c.carpetaId).forEach { cuadernos.merge(it.id, 1, Int::plus) } }
    return biblioteca.carpetas.keys.associateWith { id ->
        val n = cuadernos[id] ?: 0
        val dentro = biblioteca.carpetasEn(id).size
        when {
            n > 0 -> if (n == 1) "1 cuaderno" else "$n cuadernos"
            dentro > 0 -> if (dentro == 1) "1 carpeta" else "$dentro carpetas"
            else -> "Vacía"
        }
    }
}
