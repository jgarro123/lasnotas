package io.github.jgarro123.lasnotas

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.jgarro123.lasnotas.almacen.Biblioteca
import io.github.jgarro123.lasnotas.almacen.AlmacenNotas
import io.github.jgarro123.lasnotas.almacen.Operacion
import io.github.jgarro123.lasnotas.almacen.Cuaderno
import io.github.jgarro123.lasnotas.almacen.EnlaceInterno
import io.github.jgarro123.lasnotas.almacen.Objeto
import io.github.jgarro123.lasnotas.almacen.PaginaGuardada
import io.github.jgarro123.lasnotas.almacen.Referencia
import java.time.Instant
import java.util.UUID

/** En la hoja de origen se busca el objeto por id, por si se movió. En la otra, la zona que guarda ese objeto. */
internal data class Extremo(val paginaId: String, val objetoId: String? = null, val zona: Recuadro? = null) {
    fun marcoEn(hoja: Hoja<*>) = if (hoja.paginaId != paginaId) null else
        zona?.let(hoja.zona::meter) ?: hoja.objetos.find { it.id == objetoId && it.referencia != null }?.marco
}

internal data class Salto(val desde: Extremo, val hasta: Extremo, val marco: Recuadro, val enlace: EnlaceInterno) {
    val esVuelta get() = desde.objetoId == null
    val icono get() = if (esVuelta) enlace.iconoVuelta else enlace.icono

    /** El objeto puede haber cambiado desde que se abrió el diálogo. Nunca recuperar uno borrado. */
    fun origenEn(objetos: List<Objeto>) = objetos.find {
        esVuelta && it.id == hasta.objetoId && !it.bloqueado && it.referencia?.enlace == enlace
    }
}

internal fun AlmacenNotas.moverVuelta(salto: Salto, nuevo: Recuadro): List<Referencia>? {
    val id = salto.hasta.paginaId
    if (biblioteca.disponible(id) == null || biblioteca.disponible(salto.desde.paginaId) == null) return null
    val origen = salto.origenEn(leerPagina(id).objetos) ?: return null
    val cambiado = origen.con(contenido = salto.enlace.copy(vuelta = nuevo))
    anotar(id, listOf(Operacion.Poner(listOf(cambiado))))
    consolidar(id)
    return biblioteca.paginas.getValue(id).enlaces
}

internal class EdicionEnlace(
    val origen: String, val marco: Recuadro, val anterior: Objeto? = null, val ajuste: AjusteEnlace = AjusteEnlace(),
) {
    var cuaderno by mutableStateOf<String?>(null)
    var explorando by mutableStateOf(false)
    var carpeta by mutableStateOf<String?>(null)
    var busqueda by mutableStateOf("")
    fun carpetaActual(b: Biblioteca, actual: String) = if (explorando) carpeta else b.cuadernos[actual]?.carpetaId
    fun mostrarHistorial(sugerencias: List<Sugerencia>) = sugerencias.isNotEmpty() && !explorando
    fun explorar(id: String?) {
        carpeta = id
        explorando = true
        busqueda = ""
    }
    var destino by mutableStateOf<String?>(null)
    var visor: Pagina? = null
    var marca by mutableStateOf<Recuadro?>(null)
    private val previo = anterior?.referencia?.enlace
    var vuelta by mutableStateOf(if (previo == null) ajuste.copy(icono = true)
        else previo.ajusteDeVuelta())

    fun enlace(destino: String, marca: Recuadro) = previo?.copy(destino = destino, vuelta = marca, iconoVuelta = vuelta.icono)
        ?: EnlaceInterno(destino, marca, ajuste.icono, ajuste.grosor, vuelta.icono, ajuste.color, ajuste.borde, ajuste.ladoMarca)

    fun primeraHoja(hojas: List<PaginaGuardada>, ultima: String?): PaginaGuardada? =
        listOfNotNull(previo?.destino, ultima).firstNotNullOfOrNull { id -> hojas.find { it.id == id && id != origen } }
            ?: hojas.firstOrNull { it.id != origen }

    fun elegir(pagina: PaginaGuardada) {
        cuaderno = pagina.cuadernoId
        if (destino == pagina.id) return
        visor = null
        destino = pagina.id
        marca = previo?.takeIf { it.destino == pagina.id && it.iconoVuelta == vuelta.icono }?.vuelta
    }
}

internal fun EnlaceInterno.ajusteDeVuelta() = AjusteEnlace(iconoVuelta, if (iconoVuelta) vuelta.ancho else 16f,
    grosor, color, borde, ladoMarca)

internal fun Pagina.actualizarPropuesta(ajuste: AjusteEnlace) {
    val anterior = propuestaEnlace ?: return
    val hoja = hoja?.takeIf { it.paginaId == anterior.paginaId } ?: return
    val lado = if (ajuste.icono) ajuste.lado else 36f
    val marco = if (ajuste.icono || anterior.ajuste.icono) hoja.zona.meter(anterior.marco.copy(ancho = lado, alto = lado))
        else anterior.marco
    propuestaEnlace = anterior.copy(marco = marco, ajuste = ajuste)
}

/** Segundo Listo. La página real de la marca manda aunque se haya empezado a navegar desde otra. */
internal fun Pagina.confirmarDestino(edicion: EdicionEnlace, punto: PropuestaEnlace): Salto? {
    if (edicionEnlace !== edicion) return null
    val ficha = conexiones.biblioteca.disponible(punto.paginaId) ?: return null
    if (ficha.cuadernoId != edicion.cuaderno || ficha.id == edicion.origen) return null
    edicion.vuelta = punto.ajuste
    return guardarEnlace(edicion, edicion.enlace(ficha.id, punto.marco))?.also {
        propuestaEnlace = null
        edicionEnlace = null
    }
}

/** Empezar por la esquina superior derecha y dejar accesibles las demás vueltas. */
internal fun proponerVuelta(zona: Limites, ocupadas: List<Recuadro>, tamano: Float = 36f): Recuadro {
    val lado = minOf(tamano, zona.ancho, zona.alto)
    val paso = maxOf(36f, lado) * 1.4f
    val filas = maxOf(1, (zona.alto / paso).toInt())
    val columnas = maxOf(1, (zona.ancho / paso).toInt())
    val primera = zona.meter(Recuadro(zona.derecha - paso * 0.6f, zona.arriba + paso * 0.6f, lado, lado))
    for (i in 0 until minOf(filas.toLong() * columnas, 256L).toInt()) {
        val candidata = primera.copy(centroX = primera.centroX - (i % columnas) * paso, centroY = primera.centroY + (i / columnas) * paso)
        if (ocupadas.none { it.holgado(maxOf(18f, lado / 2)).contiene(candidata.centroX, candidata.centroY) }) return candidata
    }
    return primera
}
internal data class Sugerencia(val cuaderno: Cuaderno, val veces: Int, val ultima: Referencia)

/** Solo los saltos de la sesión. Se añade un paso cuando la otra hoja ya se ha abierto. */
internal class RutaEnlaces {
    private val pasos = mutableStateListOf<Salto>()
    val ultimo get() = pasos.lastOrNull()

    fun llegar(salto: Salto) {
        val previo = ultimo
        // La posición de vuelta puede cambiar mientras estamos en el destino. El id del objeto sigue siendo el mismo.
        if (previo != null && salto.desde.copy(zona = null) == previo.hasta.copy(zona = null) &&
            salto.hasta.copy(zona = null) == previo.desde.copy(zona = null)) volver()
        else pasos.add(salto)
    }

    fun volver() { if (pasos.isNotEmpty()) pasos.removeAt(pasos.lastIndex) }
    fun cerrar() = pasos.clear()
}

internal fun Biblioteca.disponible(id: String): PaginaGuardada? {
    val p = paginas[id] ?: return null
    return p.takeIf { it.borradoEn == null && cuadernos[it.cuadernoId]?.let(::visible) == true }
}

internal fun Biblioteca.nombrePagina(id: String): String {
    val p = disponible(id) ?: return "Página no disponible"
    val numero = paginasDe(p.cuadernoId).indexOfFirst { it.id == id } + 1
    return "${cuadernos.getValue(p.cuadernoId).nombre} · pág. $numero"
}

internal fun Biblioteca.opcionesDeEnlace(actual: String, origen: String) = cuadernos.values
    .filter { visible(it) && paginasDe(it.id).any { p -> p.id != origen } }
    .map { it to if (it.carpetaId == null) it.nombre else "${camino(it.carpetaId)} › ${it.nombre}" }
    .sortedWith(compareBy({ it.first.id != actual }, { it.second.lowercase() }))

/**
 * Cada unión se guarda una vez. Las vueltas se deducen de las fichas y de los cambios de esta sesión.
 * Así deshacer, borrar y editar no requieren una segunda escritura en el cuaderno de destino.
 */
internal class Conexiones(val biblioteca: Biblioteca = Biblioteca(), private val cambios: Map<String, List<Referencia>> = emptyMap()) {
    private val salidas = biblioteca.conEnlaces + cambios
    private val entradas = buildMap<String, MutableList<Salto>> {
        for ((origen, enlaces) in salidas) {
            if (enlaces.isEmpty() || biblioteca.disponible(origen) == null) continue
            for ((id, _, enlace) in enlaces) {
                val destino = biblioteca.disponible(enlace.destino) ?: continue
                if (destino.id == origen) continue
                val marco = destino.margen.zona(destino.ancho, destino.alto).meter(enlace.vuelta)
                getOrPut(destino.id) { mutableListOf() }.add(Salto(Extremo(destino.id, zona = marco), Extremo(origen, id), marco, enlace))
            }
        }
    }

    fun actualizar(nueva: Biblioteca) = if (nueva === biblioteca) this else Conexiones(nueva, cambios)

    fun cambiar(origen: String, enlaces: List<Referencia>) =
        if (salidas[origen].orEmpty() == enlaces) this else Conexiones(biblioteca, cambios + (origen to enlaces))

    fun vueltas(id: String): List<Salto> = entradas[id].orEmpty()

    fun de(hoja: Hoja<*>): List<Salto> = hoja.objetos.mapNotNull { objeto ->
        val enlace = objeto.contenido as? EnlaceInterno ?: return@mapNotNull null
        Salto(Extremo(hoja.paginaId, objeto.id), Extremo(enlace.destino, zona = enlace.vuelta), objeto.marco ?: return@mapNotNull null, enlace)
    } + vueltas(hoja.paginaId)

    fun en(hoja: Hoja<*>, x: Float, y: Float, dp: Float, lapiz: Boolean = false): List<Salto> {
        val cerca = de(hoja).filter {
            val alcance = if (lapiz) 8f else if (it.icono) 44f else 24f
            it.marco.holgado(0f, alcance * dp).contiene(x, y)
        }
        // Dos iconos muy próximos no obligan a elegir de una lista si se tocó uno exactamente.
        return cerca.filter { it.marco.contiene(x, y) }.ifEmpty { cerca }
    }

    /** Solo los cuadernos que se han enlazado desde este. A igual frecuencia, el más reciente primero. */
    fun sugerencias(cuadernoId: String): List<Sugerencia> = salidas.asSequence()
        .filter { biblioteca.disponible(it.key)?.cuadernoId == cuadernoId }
        .flatMap { it.value.asSequence() }
        .mapNotNull { r -> biblioteca.disponible(r.enlace.destino)?.let { it.cuadernoId to r } }
        .groupBy({ it.first }, { it.second })
        .map { (id, grupo) -> Sugerencia(biblioteca.cuadernos.getValue(id), grupo.size, grupo.maxBy { it.creadoEn }) }
        .sortedWith(compareByDescending<Sugerencia> { it.veces }.thenByDescending { it.ultima.creadoEn })
}

internal fun Pagina.guardarEnlace(edicion: EdicionEnlace, enlace: EnlaceInterno): Salto? {
    val hoja = hoja ?: return null
    if (edicion.origen != hoja.paginaId || hoja.paginaId == enlace.destino || conexiones.biblioteca.disponible(enlace.destino) == null) return null
    val anterior = edicion.anterior
    val id = anterior?.id ?: UUID.randomUUID().toString()
    if (anterior == null) {
        agregarObjeto(Objeto(id, Instant.now().toString(), edicion.marco, enlace))
    } else {
        if (anterior !in hoja.objetos || anterior.bloqueado || anterior.referencia == null) return null
        if (anterior.contenido != enlace) cambiarObjeto(anterior, anterior.con(contenido = enlace))
    }
    objetoElegido = null
    return Salto(Extremo(edicion.origen, id), Extremo(enlace.destino, zona = enlace.vuelta), edicion.marco, enlace)
}
