package io.github.jgarro123.lasnotas

import io.github.jgarro123.lasnotas.almacen.ContenidoPagina
import io.github.jgarro123.lasnotas.almacen.Lado
import io.github.jgarro123.lasnotas.almacen.Margen
import io.github.jgarro123.lasnotas.almacen.Objeto
import io.github.jgarro123.lasnotas.almacen.PaginaGuardada
import io.github.jgarro123.lasnotas.almacen.TrazoGuardado
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/*
 * Las cuentas de ampliar y achicar. Lo que elige el usuario va en partes del original, de 0 a 1: así «media»
 * vale lo mismo en un cuaderno con hojas de distinto tamaño.
 */

/** Cuánto mide ese lado, en partes del original. */
fun Margen.parte(lado: Lado, ancho: Float, alto: Float) = this[lado] / if (lado.horizontal) ancho else alto

/** Con ese lado a [parte] del original, sin pasar del tope. Uno que ya pasaba no se achica por eso. */
fun Margen.conParte(lado: Lado, parte: Float, ancho: Float, alto: Float): Margen {
    val largo = if (lado.horizontal) ancho else alto
    val cabe = max(tope(lado, ancho, alto) * largo, this[lado])
    return con(lado, min(parte.coerceAtLeast(0f) * largo, cabe))
}

/** Lo que pone el siguiente toque: media, entera o nada, saltando lo que no quepa. */
fun siguienteParte(actual: Float, tope: Float) = MEDIDAS.firstOrNull { it > actual + 0.005f && it <= tope + 0.001f } ?: 0f

/** Al arrastrar se pega a nada, media y entera, y va de uno en uno por ciento. Nunca pasa del [tope]. */
fun parteArrastrada(quiere: Float, tope: Float): Float {
    val dentro = quiere.coerceIn(0f, tope)
    (listOf(0f) + MEDIDAS).firstOrNull { it <= tope && abs(it - dentro) < IMAN }?.let { return it }
    return floor(dentro * 100 + 0.001f) / 100
}

/** Un paso más o menos, de 5 en 5 por ciento: aquí no se pega a nada, o no se saldría de media. */
fun partePorPasos(actual: Float, sube: Boolean, tope: Float): Float {
    val pasos = actual / PASO
    val nuevo = if (sube) floor(pasos + 0.01f) + 1 else ceil(pasos - 0.01f) - 1
    return (nuevo * PASO).coerceIn(0f, max(tope, 0f))
}

fun nombreParte(parte: Float) = when ((parte * 100).roundToInt()) {
    0 -> "Nada"
    50 -> "Media"
    100 -> "Entera"
    else -> "${(parte * 100).roundToInt()} %"
}

private val MEDIDAS = listOf(0.5f, 1f)
private const val IMAN = 0.05f
private const val PASO = 0.05f

// --- Achicar sin esconder nada ---

/** Lo que asoma menos que esto fuera de la hoja se sigue viendo, como siempre al rozar el borde. */
private const val ASOMA = 7f

/** Aire entre lo último escrito y el borde, para que no quede pegado. */
private const val AIRE = 15f

/**
 * Lo más parecido a [quiere] sin dejar fuera nada de lo [ocupado], partiendo de este margen. Un lado que crece
 * queda como se pidió.
 */
fun Margen.achicadoA(quiere: Margen, ocupado: Limites?, ancho: Float, alto: Float): Margen {
    if (ocupado == null) return quiere
    return Lado.entries.fold(quiere) { m, lado ->
        val sobresale = when (lado) {
            Lado.IZQUIERDA -> -ocupado.izquierda
            Lado.ARRIBA -> -ocupado.arriba
            Lado.DERECHA -> ocupado.derecha - ancho
            Lado.ABAJO -> ocupado.abajo - alto
        }
        if (quiere[lado] >= this[lado] || sobresale - quiere[lado] <= ASOMA) m
        else m.con(lado, min(this[lado], max(quiere[lado], sobresale + AIRE)))
    }
}

fun Margen.achicaAlgo(nuevo: Margen) = Lado.entries.any { nuevo[it] < this[it] }

private fun unir(todos: Sequence<Limites>): Limites? =
    todos.reduceOrNull { a, b -> Limites(min(a.izquierda, b.izquierda), min(a.arriba, b.arriba), max(a.derecha, b.derecha), max(a.abajo, b.abajo)) }

/** Lo que ocupa todo lo de la página. Con el grosor entero a cada lado: mejor de más que esconder un borde. */
fun ContenidoPagina.ocupado(): Limites? = unir(
    sequenceOf(trazos.ocupado()).filterNotNull() + objetos.limites(),
)

fun List<TrazoGuardado>.ocupado(): Limites? = unir(
    asSequence().filter { it.puntos.cantidad > 0 }.map {
        val g = it.pincel.ajuste.grosor
        Limites(it.puntos.x.min() - g, it.puntos.y.min() - g, it.puntos.x.max() + g, it.puntos.y.max() + g)
    },
)

/** Lo mismo con lo que hay en la pantalla, aunque aún no esté en el disco. */
fun Hoja<Trazo>.ocupado(): Limites? =
    unir(trazos.asSequence().mapNotNull { t -> t.contorno?.let { Limites(it.left, it.top, it.right, it.bottom) } } + objetos.limites() + listOfNotNull(escondido))

private fun List<Objeto>.limites() = asSequence().mapNotNull { it.marco?.limites() }

/** Qué margen queda en cada página, y en cuántas no se pudo lo que se pedía. */
internal class Margenes(val nuevos: Map<String, Margen>, val retenidas: Int)

/**
 * Lo que de verdad se puede hacer de lo pedido. [ocupado]: lo que hay en cada página, según la pantalla o el disco.
 * Las [ilegibles] no se tocan: no se sabe qué habría que respetar.
 */
internal fun resolverMargenes(
    fichas: Map<String, PaginaGuardada>, pedidos: Map<String, Margen>, ilegibles: Set<String> = emptySet(), ocupado: (String) -> Limites?,
): Margenes {
    val seguros = pedidos.filterKeys { it in fichas && it !in ilegibles }.mapValues { (id, pedido) ->
        val p = fichas.getValue(id)
        p.margen.achicadoA(pedido, ocupado(id), p.ancho, p.alto)
    }
    return Margenes(
        seguros.filter { (id, m) -> fichas.getValue(id).margen != m },
        seguros.count { (id, m) -> m != pedidos[id] } + ilegibles.size,
    )
}
