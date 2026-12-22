package io.github.jgarro123.lasnotas.almacen

import io.github.jgarro123.lasnotas.AjustePincel
import io.github.jgarro123.lasnotas.TipoPincel
import java.io.File
import java.time.Instant

const val FECHA = "2026-12-21T10:00:00Z"

fun trazo(id: String, orden: Long = 0, desde: Float = 100f) = TrazoGuardado(
    id, orden, FECHA,
    PincelGuardado(AjustePincel(TipoPincel.PLUMA, 0xFF1B2440.toInt(), 3.5f)),
    Puntos(floatArrayOf(desde, desde + 1.25f, desde + 3f), floatArrayOf(50f, 51.5f, 49.125f), intArrayOf(0, 4, 9), floatArrayOf(0.1f, 0.5f, 0.9f)),
)

fun agregar(vararg trazos: TrazoGuardado) = listOf(Operacion.Agregar(trazos.toList()))
fun quitar(vararg ids: String) = listOf(Operacion.Quitar(ids.toList()))

/** Un reloj que avanza un segundo por consulta e identificadores previsibles. */
fun almacenDePrueba(raiz: File, dispositivo: String = "tableta", prefijo: String = "id"): AlmacenNotas {
    var segundos = 0L
    var n = 0
    return AlmacenNotas(raiz, dispositivo, { Instant.parse(FECHA).plusSeconds(segundos++) }, { "$prefijo-${++n}" })
}
