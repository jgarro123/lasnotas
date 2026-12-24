package io.github.jgarro123.lasnotas.almacen

import io.github.jgarro123.lasnotas.AjustePincel
import io.github.jgarro123.lasnotas.Recuadro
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
    return AlmacenNotas(raiz, dispositivo, { Instant.parse(FECHA).plusSeconds(segundos++) }, { "$prefijo-${++n}" }, LectorFalso, espacio) {
        if ("rota" in it.readText(Charsets.ISO_8859_1)) throw ImagenRechazada(ImagenRechazada.Motivo.NO_ES_IMAGEN)
        MedidaImagen(400, 300)
    }
}

/** Una «foto» de prueba: empieza como un JPEG. */
fun foto(contenido: String = "gato") = "\u00FF\u00D8\u00FF $contenido de prueba".toByteArray(Charsets.ISO_8859_1)
fun nombreDe(foto: ByteArray) = "${huella(foto)}.jpg"

fun imagen(id: String, foto: ByteArray = foto(), orden: Long = 0) =
    Objeto(id, FECHA, Recuadro(500f, 700f, 400f, 300f), Imagen(nombreDe(foto)), orden)
fun texto(id: String, texto: String = "Hola", orden: Long = 0) =
    Objeto(id, FECHA, Recuadro(300f, 100f, 200f, 40f), Texto(texto, 28f, 0xFF1B2440.toInt()), orden)
fun enlace(id: String, enlaceId: String, y: Float = 200f, orden: Long = 0) =
    Objeto(id, FECHA, Recuadro(500f, y, 400f, 40f), Enlace(enlaceId, "libro-1", "adarga antigua"), orden)

/** Una etiqueta con la cita entera. */
fun cita(id: String, enlaceId: String, texto: String = "adarga antigua", y: Float = 200f, orden: Long = 0) =
    Objeto(id, FECHA, Recuadro(500f, y, 400f, 40f), Enlace(enlaceId, "libro-1", texto, Enlace.TAMANO_COMPLETA, completa = true), orden)

/** Como las que se ponen ahora: la cita entera, más pequeña y con la letra del libro. */
fun citaConLetra(id: String, enlaceId: String, texto: String = "adarga antigua", y: Float = 200f, orden: Long = 0, fuente: String? = "literata") =
    Objeto(id, FECHA, Recuadro(500f, y, 400f, 40f), Enlace(enlaceId, "libro-1", texto, Enlace.TAMANO_NUEVA, completa = true, fuente = fuente), orden)
fun poner(vararg objetos: Objeto) = listOf(Operacion.Poner(objetos.toList()))

/** Un «PDF» de prueba: dice cuánto mide cada página. */
fun pdf(vararg medidas: String) = "pdf ${medidas.joinToString(" ")}".toByteArray()
const val VERTICAL = "595x842"
const val HORIZONTAL = "842x595"

object LectorFalso : LectorPdf {
    override fun cuantas(archivo: File) = paginas(archivo).size

    override fun medidas(archivo: File, cuales: List<Int>?, alMedir: (hechas: Int, total: Int) -> Unit): List<MedidaPdf> {
        val todas = paginas(archivo)
        val numeros = cuales ?: todas.indices.toList()
        return numeros.mapIndexed { i, numero ->
            alMedir(i, numeros.size)
            todas[numero].split('x').let { MedidaPdf(it[0].toInt(), it[1].toInt()) }
        }
    }

    private fun paginas(archivo: File): List<String> {
        val partes = archivo.readText().split(' ')
        if (partes[0] == "clave") throw PdfRechazado(PdfRechazado.Motivo.CON_CLAVE)
        if (partes[0] != "pdf") throw PdfRechazado(PdfRechazado.Motivo.DANADO)
        return partes.drop(1)
    }
}
