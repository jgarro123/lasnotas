package io.github.jgarro123.lasnotas

import androidx.ink.brush.InputToolType
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/**
 * Usa el motor nativo de androidx.ink, que en el PC solo existe para Linux: en Windows se omite.
 * Cómo ejecutarla: docs/pinceles.md.
 */
class FamiliasPincelTest {
    @Before fun soloConElMotor() = assumeTrue(
        try {
            System.loadLibrary("ink")
            true
        } catch (_: UnsatisfiedLinkError) {
            false
        },
    )

    private val puntos by lazy {
        MutableStrokeInputBatch().apply {
            repeat(20) { add(InputToolType.STYLUS, it * 5f, it * it * 0.5f, it * 5L, pressure = it / 20f, tiltRadians = 1f) }
        }
    }

    /** androidx.ink rechaza valores imposibles con una excepción: cerraría la app al elegir el pincel. */
    @Test fun cualquierCombinacionValidaSePuedeDibujar() {
        for (tipo in TipoPincel.entries) {
            val formas = if (tipo.admiteForma) listOf(0f, 0.5f, 0.95f) else listOf(0f)
            for (presion in listOf(0f, 0.5f, 1f)) for (forma in formas) for (angulo in listOf(0f, 180f)) for (suavizado in listOf(0f, 1f)) {
                // Sin textura: Bitmap no existe fuera de Android.
                val rasgos = Rasgos(presion, forma, forma, angulo, 0.5f, suavizado, 0f).validosPara(tipo)
                assertNotNull("$tipo $rasgos", Stroke(AjustePincel(tipo, rasgos = rasgos).aBrush(), puntos).shape.computeBoundingBox())
            }
        }
    }

    @Test fun conElGrosorMinimoSaleEnteroYSinEngordar() {
        for (tipo in TipoPincel.entries - TipoPincel.DISCONTINUA) {
            val minimo = AjustePincel(tipo, grosor = tipo.grosores.start, rasgos = tipo.rasgos.copy(textura = 0f))
            val forma = Stroke(minimo.aBrush(), puntos).shape
            assertEquals(tipo.name, 1, forma.getOutlineCount(0))
            // Los puntos ocupan 95 de ancho: a cada lado sobra, como mucho, un grosor.
            assertEquals(tipo.name, 95f, forma.computeBoundingBox()!!.width, 2 * minimo.grosor)
        }
    }

    @Test fun laFamiliaSeReutiliza() {
        val pincel = AjustePincel(TipoPincel.CALIGRAFICA)
        val otro = pincel.copy(color = 0xFFFF0000.toInt(), grosor = 20f, rasgos = pincel.rasgos.copy(opacidad = 0.5f))
        assertSame(pincel.aBrush().family, otro.aBrush().family)
    }

    @Test fun personalizarEmpiezaDesdeElMismoAspecto() {
        for (tipo in TipoPincel.entries.filter { it.deLaBiblioteca }) {
            fun ancho(ajuste: AjustePincel) = Stroke(ajuste.aBrush(), puntos).shape.computeBoundingBox()!!.width
            val base = AjustePincel(tipo)
            val casiIgual = base.copy(rasgos = tipo.rasgos.copy(suavizado = 0.34f))
            assertEquals(tipo.name, ancho(base), ancho(casiIgual), base.grosor * 0.05f)
        }
    }
}
