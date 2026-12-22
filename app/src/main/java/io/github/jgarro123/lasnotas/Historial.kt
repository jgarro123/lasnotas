package io.github.jgarro123.lasnotas

/** Qué apareció y qué desapareció de la página, para guardarlo. */
class Cambio<T>(val entraron: List<T>, val salieron: List<T>)

/**
 * Lista de elementos con deshacer y rehacer.
 * Guarda solo lo que cambió en cada paso, no una copia de la página entera.
 */
class Historial<T>(iniciales: List<T> = emptyList()) {
    private sealed interface Paso<T> {
        /** Lo que entra y sale al hacer este paso. Al deshacerlo, es al revés. */
        val cambio: Cambio<T>

        class Agregar<T>(val nuevos: List<T>) : Paso<T> {
            override val cambio get() = Cambio(nuevos, emptyList())
        }
        class Borrar<T>(val quitados: List<IndexedValue<T>>) : Paso<T> {
            override val cambio get() = Cambio(emptyList(), quitados.map { it.value })
        }
    }

    private val actuales = iniciales.toMutableList()
    private val hechos = ArrayDeque<Paso<T>>()
    private val deshechos = ArrayDeque<Paso<T>>()

    val elementos: List<T> get() = actuales
    val puedeDeshacer get() = hechos.isNotEmpty()
    val puedeRehacer get() = deshechos.isNotEmpty()

    // Cada operación devuelve lo que cambió, o null si no cambió nada.

    fun agregar(nuevos: List<T>): Cambio<T>? =
        if (nuevos.isEmpty()) null else registrar(Paso.Agregar(nuevos.toList()))

    fun borrar(quitar: Set<T>): Cambio<T>? {
        val quitados = actuales.withIndex().filter { it.value in quitar }
        return if (quitados.isEmpty()) null else registrar(Paso.Borrar(quitados))
    }

    fun deshacer(): Cambio<T>? {
        val paso = hechos.removeLastOrNull() ?: return null
        when (paso) {
            // Los pasos se revierten en orden inverso, así que lo agregado está al final.
            is Paso.Agregar -> repeat(paso.nuevos.size) { actuales.removeAt(actuales.lastIndex) }
            // De menor a mayor posición, cada elemento vuelve a su sitio exacto.
            is Paso.Borrar -> paso.quitados.forEach { actuales.add(it.index, it.value) }
        }
        deshechos.addLast(paso)
        return paso.cambio.let { Cambio(it.salieron, it.entraron) }
    }

    fun rehacer(): Cambio<T>? {
        val paso = deshechos.removeLastOrNull() ?: return null
        aplicar(paso)
        hechos.addLast(paso)
        return paso.cambio
    }

    private fun registrar(paso: Paso<T>): Cambio<T> {
        aplicar(paso)
        hechos.addLast(paso)
        deshechos.clear()
        return paso.cambio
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
