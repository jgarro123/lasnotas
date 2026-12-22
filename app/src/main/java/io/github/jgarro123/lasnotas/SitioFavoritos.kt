package io.github.jgarro123.lasnotas

import org.json.JSONObject
import kotlin.math.roundToInt

/** Cómo quiere el usuario la nube, la barra flotante de favoritos. */
data class AjustesFavoritos(
    val visible: Boolean = true,
    val plegada: Boolean = false,
    val horizontal: Boolean = false,
    /** Dónde está dentro del espacio libre, de 0 (izquierda, arriba) a 1. Así sirve para cualquier pantalla. */
    val x: Float = 1f,
    val y: Float = 0.5f,
) {
    fun aJson(): JSONObject = JSONObject()
        .put("visible", visible).put("plegada", plegada).put("horizontal", horizontal)
        .put("x", x.toString().toDouble()).put("y", y.toString().toDouble())

    companion object {
        fun deJson(json: JSONObject?): AjustesFavoritos {
            val base = AjustesFavoritos()
            if (json == null) return base
            fun parte(clave: String, siNo: Float) = json.optDouble(clave).toFloat().let { if (it.isFinite()) it.coerceIn(0f, 1f) else siNo }
            return AjustesFavoritos(
                json.optBoolean("visible", base.visible), json.optBoolean("plegada", base.plegada),
                json.optBoolean("horizontal", base.horizontal), parte("x", base.x), parte("y", base.y),
            )
        }
    }
}

/** Un rectángulo en píxeles. */
data class Zona(val izquierda: Int, val arriba: Int, val derecha: Int, val abajo: Int) {
    val ancho get() = derecha - izquierda
    val alto get() = abajo - arriba
}

/**
 * Coloca la barra flotante. No sabe de Android.
 *
 * @param libre lo que dejan las barras del sistema.
 * @param obstaculos lo que no se puede tapar. Todos cuelgan del borde de arriba.
 */
class SitioFavoritos(private val libre: Zona, private val obstaculos: List<Zona>) {
    private val finObstaculos = obstaculos.maxOfOrNull { it.abajo } ?: libre.arriba

    /** Lo más grande que puede ser para caber siempre por debajo de los obstáculos. */
    val anchoMaximo = libre.ancho.coerceAtLeast(0)
    val altoMaximo = (libre.abajo - maxOf(libre.arriba, finObstaculos)).coerceAtLeast(0)

    /** La esquina de una barra de ese tamaño guardada en ([x], [y]). Solo se aparta si taparía algo. */
    fun esquina(ancho: Int, alto: Int, x: Float, y: Float): Pair<Int, Int> =
        limitar(ancho, alto, libre.izquierda + ((libre.ancho - ancho) * x).roundToInt(), libre.arriba + ((libre.alto - alto) * y).roundToInt())

    fun limitar(ancho: Int, alto: Int, izquierda: Int, arriba: Int): Pair<Int, Int> {
        val x = izquierda.coerceAtMost(libre.derecha - ancho).coerceAtLeast(libre.izquierda)
        val tope = obstaculos.filter { it.izquierda < x + ancho && it.derecha > x }.maxOfOrNull { it.abajo } ?: libre.arriba
        val minimo = maxOf(tope, libre.arriba)
        return x to arriba.coerceAtMost(libre.abajo - alto).coerceAtLeast(minimo)
    }

    /** Lo que hay que guardar para volver a esa esquina. Sin espacio libre se queda como estaba. */
    fun partes(ancho: Int, alto: Int, izquierda: Int, arriba: Int, antes: AjustesFavoritos): AjustesFavoritos {
        fun parte(hueco: Int, desde: Int, siNo: Float) = if (hueco > 0) (desde.toFloat() / hueco).coerceIn(0f, 1f) else siNo
        return antes.copy(
            x = parte(libre.ancho - ancho, izquierda - libre.izquierda, antes.x),
            y = parte(libre.alto - alto, arriba - libre.arriba, antes.y),
        )
    }

    /**
     * Lo que hay que guardar al soltarla. Con el [dedo] a menos de [orilla] de un lado queda de pie y pegada a
     * él; si no, acostada. Al cambiar de postura, el asa se queda donde estaba.
     */
    fun soltada(ancho: Int, alto: Int, izquierda: Int, arriba: Int, dedo: Int, orilla: Int, antes: AjustesFavoritos): AjustesFavoritos {
        val lado = if (dedo < libre.izquierda + orilla) 0f else if (dedo > libre.derecha - orilla) 1f else null
        val horizontal = lado == null
        // Plegada mide lo mismo en las dos posturas.
        val gira = horizontal != antes.horizontal
        val nuevos = if (gira) partes(alto, ancho, izquierda, arriba, antes) else partes(ancho, alto, izquierda, arriba, antes)
        return nuevos.copy(horizontal = horizontal, x = lado ?: nuevos.x)
    }
}
