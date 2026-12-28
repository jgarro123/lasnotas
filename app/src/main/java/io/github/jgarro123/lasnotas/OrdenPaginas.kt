package io.github.jgarro123.lasnotas

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Los números cambian mientras se organiza. La selección, los enlaces y la hoja abierta siguen el id. */
internal class OrdenPaginas(
    val cuadernoId: String,
    val nombre: String,
    val originales: List<String>,
    val activa: String,
) {
    private class Paso(val id: String, val desde: Int, val borrada: Boolean, val anterior: String?)
    private val pasos = mutableStateListOf<Paso>()
    val puedeDeshacer get() = pasos.isNotEmpty()
    var ids by mutableStateOf(originales)
        private set
    var elegida by mutableStateOf(activa.takeIf { it in originales } ?: originales.lastOrNull())
        private set
    val indice get() = elegida?.let(ids::indexOf) ?: -1
    val eliminadas get() = originales.size - ids.size
    val cambios get() = ids != originales

    /** Si se elimina la hoja de escritura se abre la siguiente, o la anterior si era la última. */
    var volverA by mutableStateOf<String?>(activa)
        private set

    fun elegir(id: String) {
        if (id in ids) elegida = id
    }

    /** Destino en el orden final, contando desde cero. Un arrastre completo es un paso. */
    fun mover(destino: Int) {
        val desde = indice
        if (desde < 0 || destino !in ids.indices || desde == destino) return
        pasos.add(Paso(ids[desde], desde, false, volverA))
        ids = ids.toMutableList().apply { add(destino, removeAt(desde)) }
    }

    fun posicion(texto: String): Int? = texto.trim().toIntOrNull()?.takeIf { it in 1..ids.size }?.minus(1)

    fun eliminar() {
        val desde = indice
        val id = ids.getOrNull(desde) ?: return
        pasos.add(Paso(id, desde, true, volverA))
        ids = ids.toMutableList().apply { removeAt(desde) }
        elegida = ids.getOrNull(desde) ?: ids.lastOrNull()
        if (volverA == id || ids.isEmpty()) volverA = elegida
    }

    fun deshacer() {
        val paso = pasos.removeLastOrNull() ?: return
        ids = ids.toMutableList().apply {
            if (!paso.borrada) remove(paso.id)
            add(paso.desde, paso.id)
        }
        elegida = paso.id
        volverA = paso.anterior
    }

    fun aPapelera(): Set<String> = originales.toSet() - ids.toSet()
}
