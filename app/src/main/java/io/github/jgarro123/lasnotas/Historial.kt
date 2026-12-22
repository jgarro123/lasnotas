package io.github.jgarro123.lasnotas

/**
 * Lista de elementos con deshacer y rehacer.
 * Guarda solo lo que cambió en cada paso, no una copia de la página entera.
 */
class Historial<T> {
    private sealed interface Paso<T> {
        class Agregar<T>(val nuevos: List<T>) : Paso<T>
        class Borrar<T>(val quitados: List<IndexedValue<T>>) : Paso<T>
    }

    private val actuales = mutableListOf<T>()
    private val hechos = ArrayDeque<Paso<T>>()
    private val deshechos = ArrayDeque<Paso<T>>()

    val elementos: List<T> get() = actuales
    val puedeDeshacer get() = hechos.isNotEmpty()
    val puedeRehacer get() = deshechos.isNotEmpty()

    fun agregar(nuevos: List<T>) {
        if (nuevos.isNotEmpty()) registrar(Paso.Agregar(nuevos.toList()))
    }

    fun borrar(quitar: Set<T>) {
        val quitados = actuales.withIndex().filter { it.value in quitar }
        if (quitados.isNotEmpty()) registrar(Paso.Borrar(quitados))
    }

    fun deshacer() {
        val paso = hechos.removeLastOrNull() ?: return
        when (paso) {
            // Los pasos se revierten en orden inverso, así que lo agregado está al final.
            is Paso.Agregar -> repeat(paso.nuevos.size) { actuales.removeAt(actuales.lastIndex) }
            // De menor a mayor posición, cada elemento vuelve a su sitio exacto.
            is Paso.Borrar -> paso.quitados.forEach { actuales.add(it.index, it.value) }
        }
        deshechos.addLast(paso)
    }

    fun rehacer() {
        val paso = deshechos.removeLastOrNull() ?: return
        aplicar(paso)
        hechos.addLast(paso)
    }

    private fun registrar(paso: Paso<T>) {
        aplicar(paso)
        hechos.addLast(paso)
        deshechos.clear()
    }

    private fun aplicar(paso: Paso<T>) {
        when (paso) {
            is Paso.Agregar -> actuales.addAll(paso.nuevos)
            is Paso.Borrar -> {
                val posiciones = paso.quitados.mapTo(HashSet()) { it.index }
                var i = 0
                actuales.removeAll { i++ in posiciones }
            }
        }
    }
}
