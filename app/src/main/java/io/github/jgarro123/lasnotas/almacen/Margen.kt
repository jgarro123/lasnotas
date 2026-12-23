package io.github.jgarro123.lasnotas.almacen

import io.github.jgarro123.lasnotas.Limites
import kotlin.math.min

enum class Lado(val nombre: String, val horizontal: Boolean) {
    IZQUIERDA("Izquierda", true), ARRIBA("Arriba", false), DERECHA("Derecha", true), ABAJO("Abajo", false),
}

/**
 * El espacio añadido alrededor de una página, en sus unidades. El original no se mueve: su esquina sigue
 * siendo 0,0 y lo escrito a su izquierda o por encima tiene coordenadas negativas. Así, ampliar o achicar
 * nunca cambia un trazo.
 */
data class Margen(val izquierda: Float = 0f, val arriba: Float = 0f, val derecha: Float = 0f, val abajo: Float = 0f) {
    val esNada get() = this == NADA

    operator fun get(lado: Lado) = when (lado) {
        Lado.IZQUIERDA -> izquierda
        Lado.ARRIBA -> arriba
        Lado.DERECHA -> derecha
        Lado.ABAJO -> abajo
    }

    fun con(lado: Lado, cuanto: Float) = when (lado) {
        Lado.IZQUIERDA -> copy(izquierda = cuanto)
        Lado.ARRIBA -> copy(arriba = cuanto)
        Lado.DERECHA -> copy(derecha = cuanto)
        Lado.ABAJO -> copy(abajo = cuanto)
    }

    /** Toda la hoja: el original de [ancho] x [alto] y lo añadido. Restando de 0, sin margen da 0 y no -0.
     *
     * Ningún lado cuenta más de [VECES] el original, diga lo que diga el archivo: con uno dañado, un margen enorme
     * llenaría la memoria de guías. Lo guardado no cambia. Es más de lo que se puede elegir ([tope]) a propósito: una
     * hoja traída de otro sitio puede pasarse un poco, y se ve entera.
     */
    fun zona(ancho: Float, alto: Float) =
        Limites(0f - min(izquierda, VECES * ancho), 0f - min(arriba, VECES * alto), ancho + min(derecha, VECES * ancho), alto + min(abajo, VECES * alto))

    /**
     * Lo más que se puede elegir para ese lado, de 0 a 1 veces el original, contando lo que ya hay en los otros. Una
     * página que de por sí pase del tope no se amplía.
     */
    fun tope(lado: Lado, ancho: Float, alto: Float): Float {
        val sinEse = con(lado, 0f).zona(ancho, alto)
        val libre = if (lado.horizontal) SUPERFICIE / sinEse.alto - sinEse.ancho else SUPERFICIE / sinEse.ancho - sinEse.alto
        return (libre / if (lado.horizontal) ancho else alto).coerceIn(0f, 1f)
    }

    companion object {
        val NADA = Margen()

        private const val VECES = 2f

        /** Unas 4,2 hojas A4. Con más, lo que cabe escrito en una sola hoja ya podría frenar al lápiz. */
        const val SUPERFICIE = 6_000_000f
    }
}
