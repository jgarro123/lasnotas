package io.github.jgarro123.lasnotas

import io.github.jgarro123.lasnotas.almacen.Imagen
import io.github.jgarro123.lasnotas.almacen.MedidaImagen
import io.github.jgarro123.lasnotas.almacen.Recorte
import io.github.jgarro123.lasnotas.almacen.SesionPagina
import io.github.jgarro123.lasnotas.almacen.almacenDePrueba
import io.github.jgarro123.lasnotas.almacen.imagen
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ObjetosLienzoTest {
    @get:Rule val carpeta = TemporaryFolder()

    @Test fun cadaImagenSeCargaConLoQueOcupaEnLaPantalla() {
        assertEquals(mapOf("a" to 800, "b" to 300), repartirNitidez(mapOf("a" to (800f to 600f), "b" to (100f to 300f))))
        // Ampliada al máximo no pasa de lo que admite la tarjeta gráfica.
        assertEquals(4096, repartirNitidez(mapOf("a" to (20_000f to 5_000f))).getValue("a"))
        assertEquals(emptyMap<String, Int>(), repartirNitidez(emptyMap()))
    }

    @Test fun muchasImagenesNoPasanDelLimiteDeMemoria() {
        val lados = repartirNitidez((1..50).associate { "$it" to (2000f to 1500f) })
        val pixeles = lados.values.sumOf { it.toLong() * it * 3 / 4 }
        assertTrue("$pixeles", pixeles in 7_000_000..8_100_000)
    }

    @Test fun noSeVuelveALeerPorUnCambioPequeno() {
        assertTrue(sirveNitidez(1000, 1050) && sirveNitidez(1000, 500))
        assertTrue(!sirveNitidez(1000, 1500) && !sirveNitidez(4000, 500))
    }

    @Test fun alRecortarSeLeeLoJustoYSiempreHayAlgo() {
        val foto = MedidaImagen(4000, 3000)
        assertEquals(0.4f, escalaDeLectura(foto, 1600, null), 0.001f)
        assertEquals(0.8f, escalaDeLectura(foto, 1600, Recorte(0f, 0f, 0.5f, 0.5f)), 0.001f)
        assertEquals(1f, escalaDeLectura(foto, 1600, Recorte(0f, 0f, 0.1f, 0.1f)), 0.001f)
        // Una foto enorme no se carga entera a su tamaño, aunque se quiera un detalle.
        assertTrue(escalaDeLectura(MedidaImagen(12_000, 9000), 4096, Recorte(0f, 0f, 0.1f, 0.1f)).let { 12_000f * 9000f * it * it } <= 12_100_000f)
        val p = Recorte(0.5f, 0.25f, 1f, 0.75f).enPixeles(400, 200)
        assertEquals(listOf(200, 50, 200, 100), listOf(p.izquierda, p.arriba, p.ancho, p.alto))
        val minimo = Recorte(0.99f, 0.99f, 1f, 1f).enPixeles(3, 1)
        assertEquals(listOf(2, 0, 1, 1), listOf(minimo.izquierda, minimo.arriba, minimo.ancho, minimo.alto))
    }

    @Test fun seTocaLoDeArribaYLoDiminutoTambien() {
        val abajo = imagen("abajo") // 400 x 300 en (500, 700)
        val arriba = imagen("arriba", orden = 1).let { it.con(it.marco!!.copy(centroX = 800f)) }
        val punto = imagen("punto", orden = 2).con(Recuadro(100f, 100f, 2f, 2f))
        val todos = listOf(arriba, punto, abajo)
        assertEquals("arriba", todos.en(650f, 700f, 1f)?.id)
        assertEquals("abajo", todos.en(400f, 700f, 1f)?.id)
        assertEquals("punto", todos.en(110f, 100f, 1f)?.id)
        assertEquals(null, todos.en(500f, 1000f, 1f))
        // De una recortada solo se toca lo que se ve.
        val corta = abajo.con(Recorte(0.5f, 0f, 1f, 1f).parteDe(abajo.marco!!), Imagen(abajo.imagen!!, Recorte(0.5f, 0f, 1f, 1f)))
        assertEquals(null, listOf(corta).en(400f, 700f, 1f))
        assertEquals("abajo", listOf(corta).en(600f, 700f, 1f)?.id)
    }

    @Test fun separaLosContornosDeLasLetras() {
        // Un triángulo, otro dentro, y un punto repetido por el redondeo.
        val puntos = floatArrayOf(
            0f, 0f, 0f, 0.2f, 10f, 0f, 0.2f, 10.001f, 0f, 0.4f, 0f, 10f,
            0.4f, 2f, 2f, 0.7f, 4f, 2f, 1f, 2f, 4f,
        )
        val formas = separarContornos(puntos)
        assertEquals(2, formas.size)
        assertArrayEquals(floatArrayOf(0f, 0f, 10f, 0f, 0f, 10f), formas[0], 0f)
        assertArrayEquals(floatArrayOf(2f, 2f, 4f, 2f, 2f, 4f), formas[1], 0f)
        assertEquals(0, separarContornos(FloatArray(0)).size)
    }

    @Test fun unaImagenNuncaSeDeformaNiSePierdeFueraDeLaHoja() {
        val almacen = almacenDePrueba(carpeta.root)
        val p = almacen.crearPagina(almacen.crearCuaderno("C").id).id
        val hoja = Hoja<Trazo>(p, emptyList(), SesionPagina(almacen, p, Runnable::run), 0)
        val foto = imagen("i") // 400 x 300 en (500, 700)
        val lejos = arrastrado(foto, Control.DENTRO, 500f, 700f, 9000f, -9000f, hoja).marco!!
        assertEquals(listOf(1000f, 0f), listOf(lejos.centroX, lejos.centroY))
        val grande = arrastrado(foto, Control.ABAJO_DERECHA, 700f, 850f, 900f, 1000f, hoja).marco!!
        assertEquals(4f / 3, grande.ancho / grande.alto, 0.001f)
        assertEquals(800f, grande.ancho + 0f, 210f)
        assertEquals(foto.contenido, arrastrado(foto, Control.GIRO, 500f, 500f, 700f, 700f, hoja).contenido)
        assertEquals(300f to 400f, encajar(3000f, 4000f, 600f, 400f))
        assertEquals(600f to 1f, encajar(100_000f, 10f, 600f, 600f))
    }
}
