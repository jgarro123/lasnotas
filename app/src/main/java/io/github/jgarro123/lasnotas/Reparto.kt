package io.github.jgarro123.lasnotas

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
