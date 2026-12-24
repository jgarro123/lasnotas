package io.github.jgarro123.lasnotas

import io.github.jgarro123.lasnotas.almacen.Enlace
import io.github.jgarro123.lasnotas.almacen.Etiqueta
import io.github.jgarro123.lasnotas.almacen.Objeto
import io.github.jgarro123.lasnotas.almacen.Texto
import io.github.jgarro123.lasnotas.almacen.conOtraForma
import io.github.jgarro123.lasnotas.almacen.enOrdenDeLectura
import io.github.jgarro123.lasnotas.almacen.esEnlazado
import io.github.jgarro123.lasnotas.almacen.laQueVale
import java.time.Instant
import java.util.UUID
import kotlin.math.max
import kotlin.math.min

/*
 * Los enlaces a MI lector en la hoja abierta: dónde se ponen, cómo se señalan y adónde llevan. Lo que se guarda y se
 * dibuja está en almacen/Enlace.kt.
 */

/** Del borde del original a la etiqueta. */
private const val MARGEN = 70f
private const val ANCHO_MAXIMO = 860f

/** Entre lo último escrito y la etiqueta. En medio queda su raya. */
private const val AIRE = 50f

/** Lo que debe quedar libre debajo para escribir con comodidad: unos 5 cm en un A4. */
private const val PARA_ESCRIBIR = 260f

/**
 * A qué altura va una etiqueta de ese [alto]: debajo de todo lo [ocupado]. Null si después no quedaría sitio cómodo
 * para escribir.
 */
internal fun alturaParaEnlace(zona: Limites, ocupado: Limites?, alto: Float): Float? {
    val arriba = max(zona.arriba + MARGEN, if (ocupado == null) zona.arriba else ocupado.abajo + AIRE)
    return arriba.takeIf { it + alto + PARA_ESCRIBIR <= zona.abajo }
}

/** Ancho y alto de una etiqueta nueva, con la cita entera, sin pasar de [maximo] a lo ancho. */
fun medirEnlace(enlace: Enlace, maximo: Float): Pair<Float, Float> {
    val s = enlace.tamano
    val paraTexto = (maximo - Etiqueta.SOBRA * s).coerceAtLeast(s)
    val ancho = anchoNatural(enlace.letra, paraTexto)
    return ancho + Etiqueta.SOBRA * s to maquetar(enlace.letra, ancho).height + 2 * Etiqueta.ARRIBA * s
}

/** Uno que queda entero fuera de la hoja no cuenta, igual que en `enlacesDe`: señalarlo no mostraría nada. */
private fun Hoja<Trazo>.enlaces(id: String): List<Objeto> = objetos.enOrdenDeLectura().filter { objeto ->
    val l = objeto.marco?.limites()
    (objeto.contenido as? Enlace)?.enlaceId == id && l != null &&
        l.derecha > zona.izquierda && l.izquierda < zona.derecha && l.abajo > zona.arriba && l.arriba < zona.abajo
}

private val Objeto.esCuadro get() = (contenido as? Enlace)?.esCuadro == true

/** Con una letra que ocupe muchísimo, ni una hoja vacía bastaría: antes que no poner el enlace, se encoge. */
private val REDUCCIONES = listOf(1f, 0.8f, 0.6f, 0.5f)

/** Dónde iría [enlace] en esta hoja, o null si no cabe o es de un PDF. */
private fun Hoja<Trazo>.marcoPara(enlace: Enlace, medir: (Enlace, Float) -> Pair<Float, Float>): Recuadro? {
    if (fondo != null) return null
    val (largo, alto) = medir(enlace, min(ANCHO_MAXIMO, ancho - 2 * MARGEN))
    val arriba = alturaParaEnlace(zona, ocupado(), alto) ?: return null
    return Recuadro.entre(MARGEN, arriba, MARGEN + largo, arriba + alto)
}

/**
 * Lleva al enlace que pide MI lector y lo señala. Si no está en ninguna hoja cargada lo pone en la activa o, si ahí
 * no queda sitio, en la hoja en blanco del final. Deja el lápiz listo. Falso si no se pudo poner.
 */
fun Pagina.atenderEnlace(enlace: Enlace, medir: (Enlace, Float) -> Pair<Float, Float> = ::medirEnlace): Boolean {
    val activa = hoja ?: return false
    objetoElegido = null
    // Todas en el orden del cuaderno, también la activa: con copias se elige la misma que en `abrirConEnlace`.
    val hojas = (cargadas.values + activa).distinct().sortedBy { tira.indiceDe(it.paginaId) }
    val puesta = hojas.flatMap { hoja -> hoja.enlaces(enlace.enlaceId).map { hoja to it } }.laQueVale { (_, copia) -> copia.esCuadro }
    val destino = puesta?.first ?: activa.takeIf { it.marcoPara(enlace, medir) != null } ?: estreno ?: return false
    if (puesta == null) {
        val (puesto, marco) = REDUCCIONES.asSequence().map { enlace.copy(tamano = (enlace.tamano * it).coerceIn(Texto.TAMANOS)) }
            .firstNotNullOfOrNull { menor -> destino.marcoPara(menor, medir)?.let { menor to it } } ?: return false
        if (destino !== activa) saltar(destino)
        agregarObjeto(Objeto(UUID.randomUUID().toString(), Instant.now().toString(), marco, puesto))
    } else if (destino !== activa) {
        saltar(destino)
    }
    herramienta = Herramienta.LAPIZ
    (puesta?.second ?: destino.enlaces(enlace.enlaceId).firstOrNull())?.marco?.let { senalar(it.limites()) }
    return true
}

/** De cita a cuadrito, o al revés. Es un solo paso de «Deshacer». */
fun Pagina.cambiarForma(objeto: Objeto) {
    val zona = hoja?.zona ?: return
    objeto.conOtraForma(zona)?.let { cambiarObjeto(objeto, it) }
}

/** El cuaderno que se le dice a MI lector: el abierto, si es de ese libro; si no, el general del libro. */
internal fun cuadernoDelEnlace(abierto: String, libroDelAbierto: String?, enlace: Enlace): String {
    val general = "milector-general-${enlace.libroId}"
    return if (esEnlazado(abierto) && (abierto == general || libroDelAbierto == enlace.libroId)) abierto else general
}
