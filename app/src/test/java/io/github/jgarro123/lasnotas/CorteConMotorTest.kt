package io.github.jgarro123.lasnotas

import androidx.ink.brush.InputToolType
import androidx.ink.geometry.ImmutableBox
import androidx.ink.geometry.ImmutableVec
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import io.github.jgarro123.lasnotas.almacen.Puntos
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Compara el corte con la tinta que dibuja androidx.ink de verdad. Su motor solo existe en el PC para
 * Linux: en Windows se omite. Cómo ejecutarla: docs/borradores.md.
 */
class CorteConMotorTest {
    @Before fun soloConElMotor() = assumeTrue(
        try {
            System.loadLibrary("ink")
            true
        } catch (_: UnsatisfiedLinkError) {
            false
        },
    )

    /** Letra manuscrita: rizos que se cruzan, con la presión subiendo y bajando. */
    private fun rizos(cantidad: Int) = Puntos(
        FloatArray(cantidad) { 60 + it * 1.1f + 14 * sin(it / 9f) },
        FloatArray(cantidad) { 60 + 16 * cos(it / 9f) },
        IntArray(cantidad) { it * 5 },
        FloatArray(cantidad) { .6f + .4f * sin(it / 25f) },
        FloatArray(cantidad) { .5f },
        FloatArray(cantidad) { 1f },
    )

    private fun ondas(cantidad: Int) = Puntos(
        FloatArray(cantidad) { 40 + it * 2f },
        FloatArray(cantidad) { 60 + 12 * sin(it / 14f) },
        IntArray(cantidad) { it * 5 },
        FloatArray(cantidad) { .6f + .4f * sin(it / 25f) },
    )

    private fun Puntos.aTinta(ajuste: AjustePincel): Stroke {
        val lote = MutableStrokeInputBatch()
        for (i in 0 until cantidad) {
            lote.add(
                InputToolType.STYLUS, x[i], y[i], tiempo[i].toLong(), 0.01f,
                presion?.get(i) ?: -1f, inclinacion?.get(i) ?: -1f, orientacion?.get(i) ?: -1f,
            )
        }
        return Stroke(ajuste.aBrush(), lote)
    }

    /** Si hay tinta en un cuadrito alrededor de ese punto. */
    private fun Stroke.hayTinta(x: Float, y: Float, lado: Float = .02f) =
        shape.computeCoverageIsGreaterThan(ImmutableBox.fromCenterAndDimensions(ImmutableVec(x, y), lado, lado), 0f)

    /** Lo peor que ocurre, en unidades de página, al cortar por muchos sitios. */
    private class Errores(var quedaDentro: Float = 0f, var seFueDeMas: Float = 0f, var tintaNueva: Int = 0, var tinta: Int = 0)

    private fun medir(puntos: Puntos, ajuste: AjustePincel, radio: Float): Errores {
        val original = puntos.aTinta(ajuste)
        val errores = Errores()
        for (corte in 0 until 12) {
            val i = puntos.cantidad * (corte + 1) / 14
            // Unas veces pasa por el centro de la línea y otras solo la roza.
            val cx = puntos.x[i]
            val cy = puntos.y[i] + (corte % 4 - 1.5f) * radio * .6f
            val recorrido = original.aRecorrido(puntos)
            val pedazos = recorrido.quedan(recorrido.tocado(Pasada(cx, cy, cx, cy, radio))).map { puntos.de(it).aTinta(ajuste) }
            val lejos = radio + 3 * ajuste.grosor + 4
            val paso = lejos / 25
            for (fx in -25..25) for (fy in -25..25) {
                val x = cx + fx * paso
                val y = cy + fy * paso
                val antes = original.hayTinta(x, y)
                val despues = pedazos.any { it.hayTinta(x, y) }
                val distancia = hypot(x - cx, y - cy)
                if (!antes && !despues) continue
                // Un cambio de menos de media unidad en el borde no se ve.
                val perdida = antes && pedazos.none { it.hayTinta(x, y, 1f) }
                val nueva = despues && !original.hayTinta(x, y, 1f)
                errores.tinta++
                if (despues && distancia < radio) errores.quedaDentro = maxOf(errores.quedaDentro, radio - distancia)
                if (perdida && distancia > radio) errores.seFueDeMas = maxOf(errores.seFueDeMas, distancia - radio)
                if (nueva) errores.tintaNueva++
            }
        }
        return errores
    }

    @Test fun elCorteCoincideConElCirculo() {
        for (tipo in TipoPincel.entries) for ((forma, puntos) in listOf("rizos" to rizos(200), "ondas" to ondas(120))) for (radio in listOf(6f, 12f, 30f)) {
            val e = medir(puntos, AjustePincel(tipo), radio)
            println("%-12s %s r=%2.0f: dentro %.2f, de más %.2f, nueva %.2f %%".format(tipo, forma, radio, e.quedaDentro, e.seFueDeMas, 100f * e.tintaNueva / e.tinta))
            // En lo translúcido se perdona un roce leve: cortarlo dejaría una mancha.
            assertTrue("$tipo: queda tinta dentro del círculo", e.quedaDentro < if (tipo == TipoPincel.RESALTADOR) 3f else 0.5f)
            // Los extremos son redondos (o inclinados, en el resaltador): algo de tinta se va con ellos.
            assertTrue("$tipo: se borró muy lejos del círculo", e.seFueDeMas < AjustePincel(tipo).grosor + 12)
            assertTrue("$tipo: los pedazos engordan", e.tintaNueva < e.tinta * 0.005f)
        }
    }

    @Test fun costoDeRehacerUnPedazo() {
        for (tipo in TipoPincel.entries) for (n in listOf(60, 500, 2000)) {
            val puntos = rizos(n)
            val tinta = puntos.aTinta(AjustePincel(tipo))
            fun ms(accion: () -> Unit) = List(7) { System.nanoTime().let { t -> accion(); (System.nanoTime() - t) / 1e6 } }.sorted()[3]
            println("%-12s %4d puntos: preparar %.2f ms, rehacer %.2f ms".format(tipo, n, ms { tinta.aRecorrido(puntos) }, ms { puntos.de(Tramo(0f, n - 1.5f)).aTinta(AjustePincel(tipo)) }))
        }
    }

    @Test fun losGuionesTienenBordePropio() {
        val puntos = ondas(120)
        val tinta = puntos.aTinta(AjustePincel(TipoPincel.DISCONTINUA))
        val largo = (1 until puntos.cantidad).sumOf { hypot(puntos.x[it] - puntos.x[it - 1], puntos.y[it] - puntos.y[it - 1]).toDouble() }
        val esperados = largo / (3 * AjustePincel(TipoPincel.DISCONTINUA).grosor)
        assertEquals(esperados, tinta.shape.getOutlineCount(0).toDouble(), 2.0)
    }
}
