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
fun almacenDePrueba(raiz: File, dispositivo: String = "tableta", prefijo: String = "id", espacio: () -> Long = { Long.MAX_VALUE }): AlmacenNotas {
    var segundos = 0L
    var n = 0
    return AlmacenNotas(raiz, dispositivo, { Instant.parse(FECHA).plusSeconds(segundos++) }, { "$prefijo-${++n}" }, LectorFalso, espacio)
}

/** Un «PDF» de prueba: dice cuánto mide cada página. */
fun pdf(vararg medidas: String) = "pdf ${medidas.joinToString(" ")}".toByteArray()
const val VERTICAL = "595x842"
const val HORIZONTAL = "842x595"

object LectorFalso : LectorPdf {
    override fun medidas(archivo: File, alMedir: (hechas: Int, total: Int) -> Unit): List<MedidaPdf> {
        val partes = archivo.readText().split(' ')
        if (partes[0] == "clave") throw PdfRechazado(PdfRechazado.Motivo.CON_CLAVE)
        if (partes[0] != "pdf") throw PdfRechazado(PdfRechazado.Motivo.DANADO)
        return partes.drop(1).mapIndexed { i, medida ->
            alMedir(i, partes.size - 1)
            medida.split('x').let { MedidaPdf(it[0].toInt(), it[1].toInt()) }
        }
    }
}
