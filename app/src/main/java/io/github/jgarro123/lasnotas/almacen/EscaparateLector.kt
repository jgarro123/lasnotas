package io.github.jgarro123.lasnotas.almacen

/** Sube si cambia cómo se dibuja una página: MI lector tiene que volver a pedir las imágenes. */
internal const val DIBUJO = 2

/**
 * Lo único que MI lector puede ver: sus propios cuadernos, solo para leer. Se usa siempre desde el hilo de
 * guardado, después de lo último que se haya escrito.
 *
 * Una `marca` cambia si cambia algo visible. Solo sirve para comparar.
 */
class EscaparateLector(private val almacen: AlmacenNotas) {
    class Nota(val cuadernoId: String, val enPapelera: Boolean, val marca: String)
    class Hoja(val paginaId: String, val enPapelera: Boolean, val marca: String, val escrita: Boolean)

    fun notas(): List<Nota> {
        almacen.biblioteca.cuadernos.keys.filter(::esEnlazado).forEach(::terminar)
        val biblioteca = almacen.biblioteca
        val suyas = biblioteca.paginas.values.groupBy { it.cuadernoId }
        return biblioteca.cuadernos.values.filter { esEnlazado(it.id) }.map { cuaderno ->
            val activas = biblioteca.paginasDe(cuaderno.id)
            Nota(
                cuaderno.id,
                enPapelera = !biblioteca.visible(cuaderno) || activas.isEmpty() && cuaderno.id in suyas,
                marca = resumir(activas.map { "${it.id} ${marca(it)}" }),
            )
        }
    }

    /** Primero las activas, en orden; después las de la papelera. Vacía si no es un cuaderno de MI lector. */
    fun hojas(cuadernoId: String): List<Hoja> {
        if (!esEnlazado(cuadernoId)) return emptyList()
        terminar(cuadernoId)
        val borradas = almacen.biblioteca.paginas.values.filter { it.cuadernoId == cuadernoId && it.borradoEn != null }.sortedBy { it.orden }
        return (almacen.biblioteca.paginasDe(cuadernoId) + borradas)
            .map { Hoja(it.id, it.borradoEn != null, marca(it), it.versionContenido > 0) }
    }

    /** Dónde está cada enlace al libro. Con copias de uno, salen todas y vale la primera. */
    fun enlaces(cuadernoId: String): List<EnlacePuesto> = if (esEnlazado(cuadernoId)) almacen.enlacesDe(cuadernoId) else emptyList()

    /** Una página y su marca, o null si no se puede ver. Cuenta el cuaderno en el que está ahora, no el de antes. */
    fun pagina(paginaId: String): Pair<ContenidoPagina, String>? {
        if (almacen.biblioteca.paginas[paginaId]?.let { esEnlazado(it.cuadernoId) } != true) return null
        almacen.consolidar(paginaId)
        return almacen.leerPagina(paginaId) to marca(almacen.biblioteca.paginas.getValue(paginaId))
    }

    /** Pasa al archivo lo último escrito. Una página con problemas no debe ocultar las demás. */
    private fun terminar(cuadernoId: String) = almacen.biblioteca.paginas.values.filter { it.cuadernoId == cuadernoId }.forEach {
        runCatching { almacen.consolidar(it.id) }
    }

    private fun marca(p: PaginaGuardada) = resumir(
        listOf(
            DIBUJO, almacen.huellaPagina(p.id), almacen.biblioteca.papelDe(p).visible, p.ancho, p.alto, p.fondo,
            // Un original que faltaba puede llegar después.
            p.fondo?.let { almacen.documento(it.documentoId) != null }, p.imagenes.map { almacen.imagen(it) != null },
        ) + listOfNotNull(p.margen.takeUnless { it.esNada }), // sin margen, la marca sigue siendo la de antes
    )

    private fun resumir(partes: List<Any?>) = huella(partes.joinToString("\n").toByteArray()).take(32)
}
