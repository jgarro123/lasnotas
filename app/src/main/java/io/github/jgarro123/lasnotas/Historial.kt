package io.github.jgarro123.lasnotas

/** Qué apareció y qué desapareció de la página, para guardarlo. */
class Cambio<T>(val entraron: List<T>, val salieron: List<T>)

/**
 * Lista de elementos con deshacer y rehacer.
 * Guarda solo lo que cambió en cada paso, no una copia de la página entera.
 */
class Historial<T>(iniciales: List<T> = emptyList()) {
    /** Unos elementos salen de sus posiciones y otros entran en las suyas. Agregar y borrar son casos de esto. */
    private class Paso<T>(
        /** Posiciones antes del paso, de menor a mayor. */
        val quitados: List<IndexedValue<T>>,
        /** Posiciones después del paso, de menor a mayor. */
        val puestos: List<IndexedValue<T>>,
    )

    private val actuales = iniciales.toMutableList()
    private val hechos = ArrayDeque<Paso<T>>()
    private val deshechos = ArrayDeque<Paso<T>>()

    val elementos: List<T> get() = actuales

    /** Cuántas veces la lista cambió de otra forma que creciendo por el final. */
    var reordenes = 0
        private set
    val puedeDeshacer get() = hechos.isNotEmpty()
    val puedeRehacer get() = deshechos.isNotEmpty()

    // Cada operación devuelve lo que cambió, o null si no cambió nada.

    fun agregar(nuevos: List<T>): Cambio<T>? = if (nuevos.isEmpty()) null
    else registrar(Paso(emptyList(), nuevos.mapIndexed { i, nuevo -> IndexedValue(actuales.size + i, nuevo) }))

    fun borrar(quitar: Set<T>): Cambio<T>? = reemplazar(quitar.associateWith { emptyList() })

    /**
     * Cambia cada elemento por los de su lista, en su mismo lugar y en un solo paso de deshacer. Sirve
     * para mover, cambiar de color o partir. Una lista vacía lo borra.
     */
    fun reemplazar(cambios: Map<T, List<T>>): Cambio<T>? {
        val quitados = ArrayList<IndexedValue<T>>()
        val puestos = ArrayList<IndexedValue<T>>()
        actuales.forEachIndexed { i, actual ->
            val nuevos = cambios[actual] ?: return@forEachIndexed
            nuevos.forEach { puestos += IndexedValue(i - quitados.size + puestos.size, it) }
            quitados += IndexedValue(i, actual)
        }
        return if (quitados.isEmpty()) null else registrar(Paso(quitados, puestos))
    }

    fun deshacer(): Cambio<T>? {
        val paso = hechos.removeLastOrNull() ?: return null
        deshechos.addLast(paso)
        return cambiar(sacar = paso.puestos, meter = paso.quitados)
    }

    fun rehacer(): Cambio<T>? {
        val paso = deshechos.removeLastOrNull() ?: return null
        hechos.addLast(paso)
        return cambiar(sacar = paso.quitados, meter = paso.puestos)
    }

    private fun registrar(paso: Paso<T>): Cambio<T> {
        hechos.addLast(paso)
        deshechos.clear()
        return cambiar(sacar = paso.quitados, meter = paso.puestos)
    }

    private fun cambiar(sacar: List<IndexedValue<T>>, meter: List<IndexedValue<T>>): Cambio<T> {
        if (sacar.isNotEmpty() || meter.isNotEmpty() && meter.first().index < actuales.size) reordenes++
        if (sacar.isNotEmpty()) {
            val posiciones = sacar.mapTo(HashSet()) { it.index }
            var i = 0
            actuales.removeAll { i++ in posiciones }
        }
        // De menor a mayor posición, cada elemento cae en su sitio exacto.
        meter.forEach { actuales.add(it.index, it.value) }
        return Cambio(meter.map { it.value }, sacar.map { it.value })
    }
}
