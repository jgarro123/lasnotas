package io.github.jgarro123.lasnotas

import io.github.jgarro123.lasnotas.almacen.Objeto

/**
 * Unos trazos, o un objeto, que pasaron de una hoja a otra. En cada una son distintos, con su propio id, y nunca deben
 * estar en las dos ni faltar en ambas.
 *
 * Cada hoja tiene su historial, así que hay un paso en cada una, y los dos llevan el mismo traslado. Al deshacer o
 * rehacer uno, [volver] pone de acuerdo a la otra hoja.
 */
class Traslado<T : Guardable>(
    val origen: String, val deOrigen: List<T>, val destino: String, val enDestino: List<T>,
    /** La hoja de origen, si es de un cuaderno ya cerrado. Nadie más la tiene abierta: se sigue guardando en ella. */
    val desdeFuera: Hoja<T>? = null,
    /** Lo que pasó, si no son trazos: como estaba en [origen] y como queda en [destino]. */
    val objeto: Pair<Objeto, Objeto>? = null,
) {
    fun de(id: String) = if (id == origen) deOrigen else enDestino
    fun objetoDe(id: String) = if (id == origen) objeto?.first else objeto?.second
    fun otra(id: String) = if (id == origen) destino else origen
}

/** Aparecen en [destino] y desaparecen de [origen]. En el disco, en ese orden: a mitad quedarían en las dos. */
fun <T : Guardable> pasar(t: Traslado<T>, origen: Hoja<T>, destino: Hoja<T>) {
    if (t.objeto != null) {
        destino.ponerObjeto(t)
        return origen.quitarObjeto(t, despuesDe = destino)
    }
    destino.agregar(t.enDestino, t)
    origen.borrar(t.deOrigen.toSet(), t, despuesDe = destino)
}

/**
 * Deshace el último paso de la hoja, o lo rehace. Si fue un traslado, también cambia la otra: devuelve cuál.
 * [buscar] siempre debería encontrarla, porque no se suelta mientras haga falta ([Pagina.sujetas]). Si no, no se
 * hace nada: lo que saliera de aquí no tendría a dónde volver.
 */
fun <T : Guardable> Hoja<T>.volver(atras: Boolean, buscar: (id: String) -> Hoja<T>?): Hoja<T>? {
    fun aqui(despuesDe: Hoja<T>? = null) = if (atras) deshacer(despuesDe) else rehacer(despuesDe)
    val t = if (atras) trasladoHecho else trasladoDeshecho
    if (t == null) {
        aqui()
        return null
    }
    val otra = buscar(t.otra(paginaId)) ?: t.desdeFuera?.takeIf { it !== this } ?: return null
    // Primero la que los recibe.
    if (tiene(t)) {
        otra.alinear(t, poner = true)
        aqui(despuesDe = otra)
    } else {
        aqui()
        otra.alinear(t, poner = false, despuesDe = this)
    }
    return otra
}
