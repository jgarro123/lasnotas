package io.github.jgarro123.lasnotas

import io.github.jgarro123.lasnotas.almacen.Puntos
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

class CorteTest {
    private val pluma = Punta(4f, 4f)

    /** Una recta horizontal desde el origen, con un punto cada [paso] unidades. */
    private fun recta(cantidad: Int, paso: Float = 10f) = Puntos(
        FloatArray(cantidad) { it * paso }, FloatArray(cantidad), IntArray(cantidad) { it * 5 },
    )

    private fun toque(x: Float, y: Float, radio: Float) = Pasada(x, y, x, y, radio)
    private fun Recorrido.borrar(vararg pasadas: Pasada) =
        quedan(pasadas.fold(emptyList()) { borrado, pasada -> borrado.unir(tocado(pasada)) })

    private fun assertTramos(esperados: List<Pair<Float, Float>>, reales: List<Tramo>) {
        assertEquals("$reales", esperados.size, reales.size)
        esperados.zip(reales).forEach { (e, r) ->
            assertEquals(e.first, r.desde, 0.001f)
            assertEquals(e.second, r.hasta, 0.001f)
        }
    }

    // --- Dónde se corta ---

    @Test fun elCorteDejaLaTintaJustoFueraDelCirculo() {
        // El círculo va de 45 a 55; con la punta redonda de radio 2, los centros quedan en 43 y 57.
        assertTramos(listOf(0f to 4.3f, 5.7f to 10f), Recorrido(recta(11), pluma).borrar(toque(50f, 0f, 5f)))
    }

    @Test fun cortaEntreDosPuntosMuySeparados() {
        assertTramos(listOf(0f to 0.43f, 0.57f to 1f), Recorrido(recta(2, 100f), pluma).borrar(toque(50f, 0f, 5f)))
    }

    @Test fun unRoceSinTocarNoCortaNada() {
        val recorrido = Recorrido(recta(11), pluma)
        assertTrue(recorrido.tocado(toque(50f, 7.01f, 5f)).isEmpty())
        assertEquals(1, recorrido.tocado(toque(50f, 6.99f, 5f)).size)
        assertEquals(listOf(recorrido.entero), recorrido.quedan(emptyList()))
    }

    @Test fun unMovimientoRapidoNoSeSaltaNada() {
        val recorrido = Recorrido(recta(2, 100f), pluma)
        assertTramos(listOf(0f to 0.43f, 0.57f to 1f), recorrido.borrar(Pasada(50f, -500f, 50f, 500f, 5f)))
    }

    @Test fun borrarUnaPuntaDejaUnSoloPedazo() {
        assertTramos(listOf(0.7f to 10f), Recorrido(recta(11), pluma).borrar(toque(0f, 0f, 5f)))
    }

    @Test fun pasarPorTodoElTrazoNoDejaNada() {
        assertTrue(Recorrido(recta(11), pluma).borrar(Pasada(0f, 0f, 100f, 0f, 1f)).isEmpty())
    }

    @Test fun enUnCruceSeCortanLasDosRamas() {
        // Va hacia la derecha, sube y vuelve a cruzar la línea por x = 50.
        val lazo = Puntos(floatArrayOf(0f, 100f, 50f, 50f), floatArrayOf(0f, 0f, 50f, -50f), intArrayOf(0, 5, 10, 15))
        val quedan = Recorrido(lazo, pluma).borrar(toque(50f, 0f, 5f))
        assertTramos(listOf(0f to 0.43f, 0.57f to 2.43f, 2.57f to 3f), quedan)
    }

    @Test fun variasPasadasSeSumanYElOrdenNoImporta() {
        val a = toque(30f, 0f, 5f)
        val b = toque(70f, 0f, 5f)
        val recorrido = Recorrido(recta(11), pluma)
        assertTramos(listOf(0f to 2.3f, 3.7f to 6.3f, 7.7f to 10f), recorrido.borrar(a, b))
        assertEquals(recorrido.borrar(a, b), recorrido.borrar(b, a))
    }

    // --- Casos cortos ---

    @Test fun unPuntoSueltoSeBorraEnteroONoSeToca() {
        val punto = Puntos(floatArrayOf(10f), floatArrayOf(10f), intArrayOf(0))
        assertEquals(1, Recorrido(punto, pluma).borrar(toque(17.1f, 10f, 5f)).size)
        assertTrue(Recorrido(punto, pluma).borrar(toque(16.9f, 10f, 5f)).isEmpty())
    }

    @Test fun unToqueDelLapizConVariosPuntosJuntosNoDejaMotas() {
        val toque = Puntos(floatArrayOf(10f, 10.3f, 10.5f), floatArrayOf(10f, 10f, 10.1f), intArrayOf(0, 5, 10))
        assertTrue(Recorrido(toque, pluma).borrar(toque(3.4f, 10f, 5f)).isEmpty())
    }

    @Test fun elRestoDemasiadoCortoDesaparece() {
        // El círculo llega hasta 97,5: quedaría medio punto suelto.
        assertTramos(listOf(0f to 8.55f), Recorrido(recta(11), pluma).borrar(toque(92.5f, 0f, 5f)))
    }

    @Test fun puntosRepetidosNoRompenElCorte() {
        val p = Puntos(floatArrayOf(0f, 50f, 50f, 50f, 100f), FloatArray(5), intArrayOf(0, 5, 10, 15, 20))
        assertTramos(listOf(0f to 0.86f, 3.14f to 4f), Recorrido(p, pluma).borrar(toque(50f, 0f, 5f)))
    }

    // --- La forma de la tinta ---

    @Test fun elGrosorDibujadoCuentaMasQueElElegido() {
        // La presión engordó la línea al doble: de 2 a 4 a cada lado.
        val borde = floatArrayOf(-4f, 4f, 104f, 4f, 104f, -4f, -4f, -4f)
        val recorrido = Recorrido(recta(11), pluma, listOf(borde))
        assertTramos(listOf(0f to 4.1f, 5.9f to 10f), recorrido.borrar(toque(50f, 0f, 5f)))
        assertEquals(1, recorrido.tocado(toque(50f, 8.9f, 5f)).size)
        assertTrue(recorrido.tocado(toque(50f, 9.1f, 5f)).isEmpty())
    }

    @Test fun elBordeDeOtraRamaNoAdelgazaElTrazo() {
        // El borde propio está a 2 de cada lado; el de una rama que cruza, a 0,5.
        val propio = floatArrayOf(-2f, 2f, 102f, 2f, 102f, -2f, -2f, -2f)
        val otra = floatArrayOf(-2f, .5f, 102f, .5f, 102f, -.5f, -2f, -.5f)
        for (bordes in listOf(listOf(propio, otra), listOf(otra, propio))) {
            assertTramos(listOf(0f to 4.3f, 5.7f to 10f), Recorrido(recta(11), pluma, bordes).borrar(toque(50f, 0f, 5f)))
        }
    }

    @Test fun laPuntaDelResaltadorEsAltaYEstrecha() {
        // Como si fuera vertical: 6 de ancho y 24 de alto.
        val recorrido = Recorrido(recta(11), Punta(6f, 24f))
        assertTramos(listOf(0f to 4.2f, 5.8f to 10f), recorrido.borrar(toque(50f, 0f, 5f)))
        assertEquals(1, recorrido.tocado(toque(50f, 16.9f, 5f)).size)
        assertTrue(recorrido.tocado(toque(50f, 17.1f, 5f)).isEmpty())
    }

    @Test fun unRoceNoManchaElResaltador() {
        val opaco = Recorrido(recta(11), Punta(20f, 20f))
        val translucido = Recorrido(recta(11), Punta(20f, 20f), translucido = true)
        val roce = toque(50f, 14.5f, 5f)
        assertEquals(2, opaco.borrar(roce).size)
        assertEquals(listOf(translucido.entero), translucido.borrar(roce))
        assertEquals(2, translucido.borrar(toque(50f, 0f, 5f)).size)
    }

    @Test fun losGuionesSeQuitanEnterosYLosDemasNoSeMueven() {
        // Guiones de 8 x 4 cada 12 unidades: posiciones 0, 1.2, 2.4…
        val guiones = List(9) { it * 1.2f }
        val recorrido = Recorrido(recta(11), Punta(8f, 4f), guiones = guiones)
        // Toca solo el guion de 48, que ocupa de 44 a 52.
        assertTramos(listOf(0f to 4.3f, 6f to 10f), recorrido.borrar(toque(48f, 0f, 1f)))
        // En el hueco no hay tinta que quitar: todos los guiones siguen.
        val enElHueco = recorrido.borrar(toque(54f, 0f, 1f))
        assertEquals(guiones, guiones.filter { g -> enElHueco.any { g >= it.desde - 0.001f && g <= it.hasta + 0.001f } })
    }

    @Test fun cadaGuionSeUbicaAunqueElTrazoSeCruce() {
        val lazo = Puntos(floatArrayOf(0f, 100f, 50f, 50f), floatArrayOf(0f, 0f, 50f, -50f), intArrayOf(0, 5, 10, 15))
        val centros = listOf(0f to 0f, 50f to 0f, 100f to 0f, 50f to 50f, 50f to 0f, 50f to -50f)
        assertArrayEquals(floatArrayOf(0f, .5f, 1f, 2f, 2.5f, 3f), lazo.posicionesDe(centros, 50f).toFloatArray(), 0.001f)
    }

    @Test fun alMoverElCorteSoloCambiaUnBloque() {
        val recorrido = Recorrido(recta(1000, 1f), pluma)
        val antes = recorrido.enBloques(Tramo(0f, 730.5f))
        val despues = recorrido.enBloques(Tramo(0f, 725.25f))
        assertEquals(1, (despues - antes.toSet()).size)
        assertEquals(0f, antes.first().desde)
        assertEquals(730.5f, antes.last().hasta)
        antes.zipWithNext().forEach { (a, b) -> assertTrue("$a y $b", a.hasta >= b.desde + 8 || a.hasta >= 730) }
        // Un pedazo corto no se divide, y uno translúcido tampoco: se vería la unión.
        assertEquals(1, recorrido.enBloques(Tramo(5f, 90f)).size)
        assertEquals(1, Recorrido(recta(1000, 1f), pluma, translucido = true).enBloques(Tramo(0f, 730f)).size)
    }

    // --- Los canales ---

    @Test fun elCorteInterpolaTodosLosCanales() {
        val vuelta = (2 * PI).toFloat()
        val p = Puntos(
            floatArrayOf(0f, 100f), floatArrayOf(0f, 40f), intArrayOf(10, 20),
            floatArrayOf(.2f, .6f), floatArrayOf(.1f, .5f), floatArrayOf(vuelta - .2f, .2f),
        ).de(Tramo(.25f, .75f))
        assertArrayEquals(floatArrayOf(25f, 75f), p.x, 0.001f)
        assertArrayEquals(floatArrayOf(10f, 30f), p.y, 0.001f)
        assertArrayEquals(floatArrayOf(.3f, .5f), p.presion, 0.001f)
        assertArrayEquals(floatArrayOf(.2f, .4f), p.inclinacion, 0.001f)
        // De 349° a 11° se pasa por 0°, no por 180°.
        assertArrayEquals(floatArrayOf(vuelta - .1f, .1f), p.orientacion, 0.001f)
        assertArrayEquals(intArrayOf(0, 6), p.tiempo) // de 12 a 18
    }

    @Test fun losCanalesQueFaltanSiguenFaltando() {
        val p = recta(5).de(Tramo(1.5f, 3f))
        assertNull(p.presion)
        assertNull(p.inclinacion)
        assertNull(p.orientacion)
        assertArrayEquals(floatArrayOf(15f, 20f, 30f), p.x, 0f)
    }

    @Test fun elTrazoEnteroQuedaIgual() {
        val original = recta(5)
        val p = original.de(Recorrido(original, pluma).entero)
        assertArrayEquals(original.x, p.x, 0f)
        assertArrayEquals(original.tiempo, p.tiempo)
    }

    @Test fun cortarVariasVecesDaPedazosValidosYNoInventaTinta() {
        val azar = Random(7)
        repeat(300) {
            var tiempo = 0
            val n = azar.nextInt(2, 60)
            val original = Puntos(
                FloatArray(n) { i -> i * 3f + azar.nextFloat() }, FloatArray(n) { azar.nextFloat() * 40 },
                IntArray(n) { tiempo.also { tiempo += azar.nextInt(1, 9) } },
                FloatArray(n) { azar.nextFloat() }, null, FloatArray(n) { azar.nextFloat() * 6.28f },
            )
            var pedazos = listOf(original)
            repeat(3) {
                val pasada = Pasada(azar.nextFloat() * 180, azar.nextFloat() * 40, azar.nextFloat() * 180, azar.nextFloat() * 40, 4f)
                pedazos = pedazos.flatMap { p -> Recorrido(p, pluma).let { r -> r.quedan(r.tocado(pasada)).map(p::de) } }
                pedazos.forEach { p ->
                    assertEquals(0, p.tiempo[0])
                    assertEquals("Ningún punto se pierde al dibujar", p.cantidad, p.saneados().cantidad)
                    assertTrue(p.orientacion!!.all { it >= 0 && it < (2 * PI).toFloat() })
                    // Nada de lo que queda sigue dentro del borrador.
                    assertTrue(Recorrido(p, Punta(3.9f, 3.9f)).tocado(pasada).isEmpty())
                }
            }
        }
    }

    // --- Costo ---

    @Test fun elCostoNoCreceConLoQueNoSeToca() {
        // Un trazo larguísimo y mil cortos cerca del borrador: mucho peor que una página real.
        val largo = Puntos(FloatArray(5000) { it * .2f }, FloatArray(5000) { 700 + 300 * sin(it / 90f) }, IntArray(5000) { it * 4 })
        val cortos = List(1000) { n -> Puntos(FloatArray(30) { n % 40 * 25f + it * .8f }, FloatArray(30) { n / 40 * 40f + 9 * sin(it + n * 1f) }, IntArray(30) { it * 4 }) }
        val recorridos = (cortos + largo).map { Recorrido(it, pluma) }
        val pasadas = List(200) { Pasada(it * 5f, 500f, it * 5f + 5, 503f, 12f) }

        fun medir(): Double {
            val inicio = System.nanoTime()
            for (pasada in pasadas) for (r in recorridos) r.quedan(r.tocado(pasada))
            return (System.nanoTime() - inicio) / 1e6 / pasadas.size
        }
        repeat(3) { medir() }
        val ms = List(5) { medir() }.min()
        println("Borrador: %.3f ms por movimiento con 35.000 puntos revisados".format(ms))
        assertTrue("$ms ms", ms < 20) // holgado: solo detecta un cambio de orden de magnitud
    }

    @Test fun lasPreferenciasVuelvenIguales() {
        val ajuste = AjusteBorrador(TamanoBorrador.GRANDE, rodear = true, parcial = true, soloResaltador = true, volver = true)
        assertEquals(ajuste, AjusteBorrador.deTexto(ajuste.aTexto()))
        assertEquals(AjusteBorrador(), AjusteBorrador.deTexto(null))
        assertEquals(AjusteBorrador(), AjusteBorrador.deTexto("dañado"))
        assertEquals(AjusteBorrador(parcial = true), AjusteBorrador.deTexto("""{"tamano":"ENORME","parcial":true}"""))
    }
}
