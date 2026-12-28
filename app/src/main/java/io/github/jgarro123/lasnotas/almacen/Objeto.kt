package io.github.jgarro123.lasnotas.almacen

import io.github.jgarro123.lasnotas.Recuadro
import org.json.JSONObject
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Lo que hay dentro de un objeto de la página. */
sealed interface Contenido

/**
 * Qué parte de una imagen se ve, de 0 a 1 desde su esquina superior izquierda. Es solo una forma de mirarla:
 * el original sigue entero.
 */
data class Recorte(val izquierda: Float, val arriba: Float, val derecha: Float, val abajo: Float) {
    val ancho get() = derecha - izquierda
    val alto get() = abajo - arriba

    /** Falso con valores imposibles o con un recorte tan fino que no se vería. */
    val vale get() = izquierda >= 0 && arriba >= 0 && derecha <= 1 && abajo <= 1 && ancho >= MINIMO && alto >= MINIMO

    /** Null si no quita nada. */
    fun oNada() = takeIf { ancho < 1 || alto < 1 }

    /** El marco de lo que se ve, a partir del marco de la imagen [entera]. */
    fun parteDe(entera: Recuadro) =
        entera.copy(ancho = entera.ancho * ancho, alto = entera.alto * alto).corrido(entera.ancho, entera.alto, 1)

    /** Al revés que [parteDe]: dónde quedaría la imagen entera. */
    fun enteraDe(parte: Recuadro): Recuadro {
        val entera = parte.copy(ancho = parte.ancho / ancho, alto = parte.alto / alto)
        return entera.corrido(entera.ancho, entera.alto, -1)
    }

    /** Del centro de la imagen al centro de lo que se ve, siguiendo su giro. */
    private fun Recuadro.corrido(anchoEntera: Float, altoEntera: Float, sentido: Int): Recuadro {
        val dx = ((izquierda + derecha) / 2 - 0.5f) * anchoEntera * sentido
        val dy = ((arriba + abajo) / 2 - 0.5f) * altoEntera * sentido
        return copy(centroX = centroX + dx * cos(giro) - dy * sin(giro), centroY = centroY + dx * sin(giro) + dy * cos(giro))
    }

    companion object {
        const val MINIMO = 0.01f
    }
}

/** [archivo]: su nombre en `imagenes/`, que es su SHA-256 y su formato. [recorte]: null si se ve entera. */
data class Imagen(val archivo: String, val recorte: Recorte? = null) : Contenido {
    companion object {
        private val NOMBRE = Regex("[0-9a-f]{64}\\.[a-z0-9]{2,5}")

        /** Forma el nombre de un archivo: uno manipulado no debe poder salir de la carpeta. */
        fun esNombre(texto: String) = NOMBRE.matches(texto)
    }
}

/** [tamano] es la altura de la letra en unidades de página; [color], ARGB. [cursiva] y [fuente] no se guardan: solo las usan las citas. */
data class Texto(val texto: String, val tamano: Float, val color: Int, val cursiva: Boolean = false, val fuente: String? = null) : Contenido {
    companion object {
        val TAMANOS = 8f..300f
    }
}

/**
 * Algo puesto en la página que no es tinta. Es inmutable: cambiarlo da otro con el mismo [id].
 *
 * Se conserva el JSON original y [con] solo toca lo que cambia. Así, lo que esta versión no entienda no
 * se pierde, y un objeto dañado no impide abrir la página: se queda sin [marco] o sin [contenido].
 */
class Objeto(val json: String) {
    val id: String

    /** Decide cuál queda encima. Es propio de los objetos: la tinta siempre va por encima de todos. */
    val orden: Long

    /** Dónde está lo que se ve de él. Null si no se entiende: entonces no se ve ni se puede tocar. */
    val marco: Recuadro?

    /** Null si es de un tipo desconocido o está dañado. */
    val contenido: Contenido?
    val referencia: Referencia?

    /** No se mueve, no cambia y no se borra hasta desbloquearlo. */
    val bloqueado: Boolean

    init {
        val datos = JSONObject(json)
        id = datos.optString("id").takeIf(Formato::esIdentificador) ?: "ilegible-${huella(json.toByteArray()).take(16)}"
        orden = datos.optLong("orden")
        bloqueado = datos.optBoolean("bloqueado")
        val recorte = leerRecorte(datos)
        val entero = leerMarco(datos)
        contenido = when (datos.optString("tipo")) {
            IMAGEN -> datos.optString("imagen").takeIf(Imagen::esNombre)?.let { Imagen(it, recorte) }
            TEXTO -> leerTexto(datos)
            ENLACE -> if (datos.has("destino")) Formato.leerInterno(datos) else leerEnlace(datos, entero)
            else -> null
        }
        referencia = if (contenido is EnlaceInterno && entero != null) Referencia(id, datos.optString("creadoEn"), contenido) else null
        marco = when {
            contenido is Imagen && recorte != null -> entero?.let(recorte::parteDe)
            contenido is Enlace && contenido.esCuadro -> leerCuadro(datos)?.let { lado -> entero?.desdeSuEsquina(lado, lado) }
            else -> entero
        }
    }

    constructor(id: String, creadoEn: String, marco: Recuadro, contenido: Contenido, orden: Long = 0) : this(
        JSONObject().put("id", id).put("creadoEn", creadoEn).escribir(orden, marco, contenido).toString(),
    )

    fun con(
        marco: Recuadro? = this.marco,
        contenido: Contenido? = this.contenido,
        orden: Long = this.orden,
        bloqueado: Boolean = this.bloqueado,
    ): Objeto {
        val datos = JSONObject(json).put("id", id).escribir(orden, marco, contenido)
        if (bloqueado) datos.put("bloqueado", true) else if (this.bloqueado) datos.remove("bloqueado")
        return Objeto(datos.toString())
    }

    /** El mismo, con todo lo suyo, para que viva en otra página. */
    fun conId(nuevo: String) = Objeto(JSONObject(json).put("id", nuevo).toString())

    /** Otro igual en otro sitio, suelto aunque este esté bloqueado. Usa el mismo archivo de imagen. */
    fun copia(id: String, creadoEn: String, marco: Recuadro) =
        Objeto(JSONObject(json).put("id", id).put("creadoEn", creadoEn).toString()).con(marco, bloqueado = false)

    val imagen get() = (contenido as? Imagen)?.archivo

    /** Dónde estaría sin el recorte. */
    val marcoEntero get() = marco?.let { visible -> (contenido as? Imagen)?.recorte?.enteraDe(visible) ?: visible }

    private companion object {
        const val IMAGEN = "imagen"
        const val TEXTO = "texto"
        const val ENLACE = "enlace"
        const val GRADOS = (180 / Math.PI).toFloat()

        fun JSONObject.escribir(orden: Long, marco: Recuadro?, contenido: Contenido?): JSONObject {
            put("orden", orden)
            // Se guarda el marco de la imagen entera: una versión sin recorte la ve completa, pero no deformada.
            val recorte = (contenido as? Imagen)?.recorte
            // Lo mismo con un cuadrito: se guarda el de su cita, con la esquina en el mismo sitio. Una anterior la ve entera.
            val plegada = (contenido as? Enlace)?.plegada
            val entero = when {
                marco != null && recorte != null -> recorte.enteraDe(marco)
                marco != null && plegada != null -> marco.desdeSuEsquina(plegada.ancho, plegada.alto)
                else -> marco
            }
            if (entero != null) {
                put("x", centesimas(entero.centroX)).put("y", centesimas(entero.centroY))
                put("ancho", centesimas(entero.ancho)).put("alto", centesimas(entero.alto)).put("giro", centesimas(entero.giro * GRADOS))
            }
            when (contenido) {
                is Imagen -> {
                    put("tipo", IMAGEN).put("imagen", contenido.archivo)
                    if (recorte != null) put("recorte", escribir(recorte)) else if (leerRecorte(this) != null) remove("recorte")
                }
                is Texto -> put("tipo", TEXTO).put("texto", contenido.texto).put("tamano", centesimas(contenido.tamano))
                    .put("color", Formato.color(contenido.color))
                is EnlaceInterno -> Formato.escribirInterno(put("tipo", ENLACE), contenido)
                is Enlace -> {
                    put("tipo", ENLACE).put("enlaceId", contenido.enlaceId).put("libroId", contenido.libroId)
                    // La cita entera va aparte: una versión anterior recorta `texto` al mover la etiqueta, y `cita` ni la toca.
                    put("texto", contenido.texto.hasta(Enlace.MAXIMO_CORTO)).put("tamano", centesimas(contenido.tamano))
                    if (contenido.completa) put("cita", contenido.texto)
                    if (contenido.fuente != null) put("letra", contenido.fuente)
                    // Al llevar el icono mínimo a una hoja más estrecha, la escala puede dejarlo por debajo de 1.
                    if (contenido.esCuadro) marco?.let { put("cuadro", centesimas(it.ancho.coerceAtLeast(Cuadrito.MINIMO))) }
                    else if (leerCuadro(this) != null) remove("cuadro")
                }
                null -> Unit
            }
            return this
        }

        fun escribir(r: Recorte): JSONObject = JSONObject().put("izquierda", millonesimas(r.izquierda)).put("arriba", millonesimas(r.arriba))
            .put("derecha", millonesimas(r.derecha)).put("abajo", millonesimas(r.abajo))

        /** Si no se entiende, la imagen se ve entera. */
        fun leerRecorte(j: JSONObject): Recorte? {
            val datos = j.optJSONObject("recorte") ?: return null
            fun numero(clave: String) = datos.optDouble(clave).toFloat()
            return Recorte(numero("izquierda"), numero("arriba"), numero("derecha"), numero("abajo")).takeIf { it.vale }?.oNada()
        }

        fun leerMarco(j: JSONObject): Recuadro? {
            fun numero(clave: String) = j.optDouble(clave).toFloat()
            val marco = Recuadro(numero("x"), numero("y"), numero("ancho"), numero("alto"), j.optDouble("giro", 0.0).toFloat() / GRADOS)
            val valido = listOf(marco.centroX, marco.centroY, marco.ancho, marco.alto, marco.giro).all { it.isFinite() } &&
                marco.ancho > 0 && marco.alto > 0
            return marco.takeIf { valido }
        }

        fun leerTexto(j: JSONObject): Texto? {
            val texto = j.optString("texto").ifEmpty { return null }
            val tamano = j.optDouble("tamano").toFloat().takeIf { it.isFinite() } ?: return null
            return Texto(texto, tamano.coerceIn(Texto.TAMANOS), Formato.leerColor(j) ?: 0xFF000000.toInt())
        }

        /** El lado del cuadrito. Si no se entiende, se ve la cita. */
        fun leerCuadro(j: JSONObject): Float? = j.optDouble("cuadro").toFloat().takeIf { it.isFinite() && it >= Cuadrito.MINIMO }

        /** Sin `cita` es de las de antes, y se ve como siempre. [marcoCita]: el de la cita entera. */
        fun leerEnlace(j: JSONObject, marcoCita: Recuadro?): Enlace? {
            val cita = (j.opt("cita") as? String)?.takeIf { it.isNotBlank() }
            val habitual = if (cita == null) Enlace.TAMANO else Enlace.TAMANO_COMPLETA
            return Enlace.de(
                j.optString("enlaceId"), j.optString("libroId"), cita ?: j.optString("texto"),
                j.optDouble("tamano", habitual.toDouble()).toFloat(), completa = cita != null,
                fuente = if (cita == null) null else Enlace.fuenteDe(j.opt("letra") as? String),
            )?.copy(plegada = marcoCita?.takeIf { leerCuadro(j) != null }?.let { Enlace.Plegada(it.ancho, it.alto) })
        }

        fun millonesimas(v: Float) = (v * 1_000_000.0).roundToInt() / 1_000_000.0

        /** Más fino de lo que se distingue con la ampliación máxima. */
        fun centesimas(v: Float) = (v * 100).roundToInt() / 100.0
    }
}
