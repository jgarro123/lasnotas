// La punta de un pincel es API restringida en androidx.ink 1.0.0. Aquí solo se lee, para saber qué
// forma tiene la tinta que se va a cortar.
@file:SuppressLint("RestrictedApi")
@file:OptIn(ExperimentalInkCustomBrushApi::class)

package io.github.jgarro123.lasnotas

import android.annotation.SuppressLint
import androidx.ink.brush.ExperimentalInkCustomBrushApi
import androidx.ink.geometry.MutableVec
import androidx.ink.strokes.Stroke
import io.github.jgarro123.lasnotas.almacen.Puntos
import io.github.jgarro123.lasnotas.almacen.TrazoGuardado
import java.util.UUID

/** El paso entre los trazos de androidx.ink y la geometría de Corte.kt. */
fun Stroke.aRecorrido(puntos: Puntos): Recorrido {
    val punta = brush.family.coats.first().tip
    val grosor = brush.size
    val contorno = bordes()
    // En las líneas discontinuas, cada guion tiene su propio borde.
    val separacion = maxOf(punta.particleGapDistanceScale * grosor, 0f)
    return Recorrido(
        puntos,
        Punta(punta.scaleX * grosor, punta.scaleY * grosor, punta.rotationDegrees),
        contorno,
        guiones = if (separacion > 0) puntos.posicionesDe(contorno.map(::centro), separacion) else null,
        translucido = brush.colorIntArgb ushr 24 < 255,
    )
}

/** El centro de la caja que lo encierra. */
private fun centro(borde: FloatArray): Pair<Float, Float> {
    var izquierda = borde[0]
    var derecha = borde[0]
    var arriba = borde[1]
    var abajo = borde[1]
    for (i in borde.indices step 2) {
        izquierda = minOf(izquierda, borde[i])
        derecha = maxOf(derecha, borde[i])
        arriba = minOf(arriba, borde[i + 1])
        abajo = maxOf(abajo, borde[i + 1])
    }
    return (izquierda + derecha) / 2 to (arriba + abajo) / 2
}

private fun Stroke.bordes(): List<FloatArray> {
    val vertice = MutableVec()
    return (0 until shape.getRenderGroupCount()).flatMap { grupo ->
        (0 until shape.getOutlineCount(grupo)).map { linea ->
            FloatArray(shape.getOutlineVertexCount(grupo, linea) * 2).also { borde ->
                for (i in 0 until borde.size / 2) {
                    shape.populateOutlinePosition(grupo, linea, i, vertice)
                    borde[i * 2] = vertice.x
                    borde[i * 2 + 1] = vertice.y
                }
            }
        }
    }.filter { it.isNotEmpty() }
}

/**
 * Un trazo nuevo con una parte de este. Conserva el pincel tal como se guardó, aunque esta versión no
 * lo conozca. Null si androidx.ink no lo acepta.
 */
fun Trazo.pedazo(guardado: TrazoGuardado, tramo: Tramo): Trazo? {
    val parte = TrazoGuardado(
        id = UUID.randomUUID().toString(),
        orden = guardado.orden, // al guardarlo, la hoja pone el del trazo que reemplaza
        creadoEn = guardado.creadoEn,
        pincel = guardado.pincel,
        puntos = guardado.puntos.de(tramo),
        entrada = guardado.entrada,
        semilla = guardado.semilla,
        cmPorUnidad = guardado.cmPorUnidad,
    )
    val trazo = parte.aTrazo() ?: return null
    return if (seGuarda) trazo else Trazo(trazo.tinta, trazo.pincel, parte, seGuarda = false)
}
