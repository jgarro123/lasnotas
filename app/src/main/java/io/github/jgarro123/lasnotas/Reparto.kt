package io.github.jgarro123.lasnotas

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Reparte los trazos en grupos de [porGrupo], con los que van [debajo] aparte. Al escribir solo mira lo
 * nuevo y rehace el último grupo: tarda lo mismo con diez trazos que con diez mil. Un grupo que no cambia
 * sigue siendo el mismo objeto, y así se sabe que no hay que volver a dibujarlo.
 */
class Reparto<T>(private val porGrupo: Int, private val vaDebajo: (T) -> Boolean) {
    private val gruposDebajo = ArrayList<List<T>>()
    private val gruposEncima = ArrayList<List<T>>()
    val debajo: List<List<T>> get() = gruposDebajo
    val encima: List<List<T>> get() = gruposEncima

    private var lista: List<T>? = null
    private var reordenes = 0
    private var vistos = 0

    /** [reordenes] cambia cuando a [elementos] le pasa algo que no sea crecer por el final. */
    fun actualizar(elementos: List<T>, reordenes: Int) {
        if (elementos !== lista || reordenes != this.reordenes || elementos.size < vistos) {
            gruposDebajo.clear()
            gruposEncima.clear()
            vistos = 0
            lista = elementos
            this.reordenes = reordenes
        }
        if (vistos == elementos.size) return
        val (abajo, arriba) = elementos.subList(vistos, elementos.size).partition(vaDebajo)
        anadir(gruposDebajo, abajo)
        anadir(gruposEncima, arriba)
        vistos = elementos.size
    }

    private fun anadir(grupos: MutableList<List<T>>, nuevos: List<T>) {
        if (nuevos.isEmpty()) return
        val incompleto = grupos.lastOrNull()?.takeIf { it.size < porGrupo }
        if (incompleto != null) grupos.removeAt(grupos.lastIndex)
        grupos += (incompleto.orEmpty() + nuevos).chunked(porGrupo)
    }
}

/** Un rectángulo en píxeles enteros. */
data class Caja(val izquierda: Int, val arriba: Int, val derecha: Int, val abajo: Int)

/**
 * Dónde queda un grupo de trazos con esa ampliación, con holgura. Android usa esta caja para no dibujar los que
 * no se ven, y recorta lo que se salga de ella: por eso, ante la menor duda, es null y se dibujan siempre.
 *
 * @param contornos en unidades de página; null si no se sabe.
 */
fun cajaDe(contornos: List<Limites?>, escala: Float, origenX: Float, origenY: Float): Caja? {
    if (contornos.isEmpty()) return null
    var izquierda = Float.POSITIVE_INFINITY
    var arriba = Float.POSITIVE_INFINITY
    var derecha = Float.NEGATIVE_INFINITY
    var abajo = Float.NEGATIVE_INFINITY
    for (c in contornos) {
        if (c == null) return null
        izquierda = min(izquierda, c.izquierda)
        arriba = min(arriba, c.arriba)
        derecha = max(derecha, c.derecha)
        abajo = max(abajo, c.abajo)
    }
    val lados = floatArrayOf(izquierda * escala + origenX, arriba * escala + origenY, derecha * escala + origenX, abajo * escala + origenY)
    if (!lados.all { abs(it) < LEJISIMOS }) return null // tampoco si alguno no es un número
    return Caja(
        floor(lados[0]).toInt() - HOLGURA_CAJA, floor(lados[1]).toInt() - HOLGURA_CAJA,
        ceil(lados[2]).toInt() + HOLGURA_CAJA, ceil(lados[3]).toInt() + HOLGURA_CAJA,
    )
}

/** Píxeles alrededor de los trazos: el suavizado de los bordes sale un poco de su contorno. */
internal const val HOLGURA_CAJA = 32
private const val LEJISIMOS = 1e7f
