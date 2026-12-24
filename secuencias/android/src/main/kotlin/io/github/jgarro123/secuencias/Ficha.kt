package io.github.jgarro123.secuencias

import org.json.JSONObject

/** Lo que mide un dibujo, o el espacio que se le reserva, en píxeles del dibujo. */
interface Medida {
    val ancho: Int
    val alto: Int
}

/** Lo que dice `secuencia.json`. Lo escribe `preparar.mjs`; el reproductor de la web lee el mismo archivo. */
class Ficha(
    override val ancho: Int,
    override val alto: Int,
    val fotogramas: Int,
    val porSegundo: Int,
    /** Falso: se ve una vez y se queda en el último. */
    val bucle: Boolean,
    /** El que se ve cuando no se puede mover, desde 1. */
    val quieto: Int,
) : Medida {
    init {
        require(ancho > 0 && alto > 0 && ancho.toLong() * alto <= MAXIMO_PIXELES) { "Medida no válida: $ancho x $alto." }
        require(fotogramas in 1..MAXIMO_FOTOGRAMAS) { "Número de imágenes no válido: $fotogramas." }
        require(porSegundo in 1..30) { "Velocidad no válida: $porSegundo." }
        require(quieto in 1..fotogramas) { "La imagen quieta no existe: $quieto." }
    }

    companion object {
        /** Con tres imágenes en memoria a la vez son, como mucho, unos 12 MB. */
        const val MAXIMO_PIXELES = 1_000_000L
        const val MAXIMO_FOTOGRAMAS = 2_000

        fun leer(texto: String): Ficha = JSONObject(texto).run {
            Ficha(getInt("ancho"), getInt("alto"), getInt("fotogramas"), getInt("porSegundo"), optBoolean("bucle", true), optInt("quieto", 1))
        }

        /** El archivo de la imagen [numero], desde 1. */
        fun archivo(numero: Int) = "${numero.toString().padStart(4, '0')}.png"
    }
}
