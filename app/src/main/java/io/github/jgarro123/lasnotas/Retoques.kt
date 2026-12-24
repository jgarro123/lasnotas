package io.github.jgarro123.lasnotas

import io.github.jgarro123.lasnotas.almacen.PincelGuardado
import io.github.jgarro123.lasnotas.almacen.Puntos
import io.github.jgarro123.lasnotas.almacen.TrazoGuardado
import org.json.JSONObject
import java.util.UUID
import kotlin.math.PI
import kotlin.math.min

// Cambios sobre los datos originales de un trazo. Siempre dan uno nuevo, con otro id: el anterior
// queda intacto para poder deshacer.

/** Mueve los puntos; el grosor cambia con el tamaño, y la orientación del lápiz, con el giro. */
fun TrazoGuardado.transformado(t: Transformacion) = conCambios(
    pincel = if (t.escala == 1f) pincel else pincel.escalado(t.escala),
    puntos = Puntos(
        FloatArray(puntos.cantidad) { t.x(puntos.x[it], puntos.y[it]) },
        FloatArray(puntos.cantidad) { t.y(puntos.x[it], puntos.y[it]) },
        puntos.tiempo,
        puntos.presion,
        puntos.inclinacion,
        puntos.orientacion?.let { o -> FloatArray(o.size) { (o[it] + t.giro).mod(VUELTA) } },
    ),
)

fun TrazoGuardado.conColor(color: Int) = conCambios(pincel = pincel.conColor(color))

fun TrazoGuardado.conCambios(
    pincel: PincelGuardado = this.pincel,
    puntos: Puntos = this.puntos,
    creadoEn: String = this.creadoEn,
) = TrazoGuardado(UUID.randomUUID().toString(), orden, creadoEn, pincel, puntos, entrada, semilla, cmPorUnidad)

private const val VUELTA = (2 * PI).toFloat()

/**
 * Se cambia solo ese dato: lo demás sigue igual, también en un pincel que esta versión no conoce.
 * Al dibujar, cada pincel limita el grosor; aquí se guarda el que toca, para que reducir algo y
 * volver a ampliarlo no lo engorde.
 */
private fun PincelGuardado.escalado(escala: Float): PincelGuardado {
    val datos = JSONObject(json)
    val grosor = datos.optDouble("grosor") * escala
    return if (grosor.isFinite()) PincelGuardado(datos.put("grosor", grosor).toString()) else this
}

/** Conserva la transparencia que tuviera. */
private fun PincelGuardado.conColor(color: Int): PincelGuardado {
    val nuevo = color and 0x00FFFFFF or (ajuste.color and 0xFF000000.toInt())
    return PincelGuardado(JSONObject(json).put("color", "#%08X".format(nuevo)).toString())
}

/** El mismo, contado en otra hoja. Todas se ven igual de anchas: así no cambia de tamaño a la vista. */
fun Recuadro.enOtraHoja(anchoDe: Float, anchoA: Float): Recuadro {
    val f = anchoA / anchoDe
    return if (f == 1f) this else Recuadro(centroX * f, centroY * f, ancho * f, alto * f, giro)
}

private fun Recuadro.escalaParaCaber(hoja: Limites): Float {
    val l = limites()
    fun cabe(medida: Float, espacio: Float) = if (medida > espacio) espacio / medida else 1f
    return min(cabe(l.ancho, hoja.ancho), cabe(l.alto, hoja.alto))
}

/** Movido lo justo para que nada quede fuera. */
fun Recuadro.dentroDe(hoja: Limites): Recuadro {
    val l = limites()
    fun mover(desde: Float, hasta: Float, inicio: Float, fin: Float) = when {
        hasta - desde >= fin - inicio -> (inicio + fin - desde - hasta) / 2
        desde < inicio -> inicio - desde
        hasta > fin -> fin - hasta
        else -> 0f
    }
    return copy(
        centroX = centroX + mover(l.izquierda, l.derecha, hoja.izquierda, hoja.derecha),
        centroY = centroY + mover(l.arriba, l.abajo, hoja.arriba, hoja.abajo),
    )
}

/** Una copia con el centro en [punto], entera dentro de la hoja. Si no cabe, se reduce. */
fun Recuadro.paraCopiaEn(punto: Punto, hoja: Limites): Recuadro {
    val escala = escalaParaCaber(hoja)
    return copy(punto.x, punto.y, ancho * escala, alto * escala).dentroDe(hoja)
}

/**
 * Dónde poner una copia: en el mismo sitio si está a la vista y, si no, en el centro de lo que se ve.
 * [vez] cuenta las que ya hay en esta hoja: cada una queda un poco corrida para que no se tapen.
 * Si no cabe en la hoja, se reduce.
 */
fun Recuadro.paraCopia(visible: Limites, hoja: Limites, vez: Int): Recuadro {
    val l = limites()
    val escala = escalaParaCaber(hoja)
    val aLaVista = escala == 1f && l.izquierda >= visible.izquierda && l.derecha <= visible.derecha &&
        l.arriba >= visible.arriba && l.abajo <= visible.abajo
    val x = if (aLaVista) centroX else (visible.izquierda + visible.derecha) / 2
    val y = if (aLaVista) centroY else (visible.arriba + visible.abajo) / 2
    val corrido = CORRIDO * (vez % 10)
    fun correr(centro: Float, medida: Float, fin: Float) =
        if (centro + medida * escala / 2 + corrido <= fin) centro + corrido else centro - corrido
    return copy(correr(x, l.ancho, visible.derecha), correr(y, l.alto, visible.abajo), ancho * escala, alto * escala).dentroDe(hoja)
}

private const val CORRIDO = 24f
