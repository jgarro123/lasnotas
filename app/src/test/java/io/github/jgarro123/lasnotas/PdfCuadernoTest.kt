package io.github.jgarro123.lasnotas

import io.github.jgarro123.lasnotas.almacen.ContenidoPagina
import io.github.jgarro123.lasnotas.almacen.ContornoSimple
import io.github.jgarro123.lasnotas.almacen.FECHA
import io.github.jgarro123.lasnotas.almacen.Fondo
import io.github.jgarro123.lasnotas.almacen.Imagen
import io.github.jgarro123.lasnotas.almacen.Margen
import io.github.jgarro123.lasnotas.almacen.Objeto
import io.github.jgarro123.lasnotas.almacen.Papel
import io.github.jgarro123.lasnotas.almacen.Recorte
import io.github.jgarro123.lasnotas.almacen.PincelGuardado
import io.github.jgarro123.lasnotas.almacen.Puntos
import io.github.jgarro123.lasnotas.almacen.Texto
import io.github.jgarro123.lasnotas.almacen.TipoPapel
import io.github.jgarro123.lasnotas.almacen.TrazoGuardado
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.zip.InflaterInputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfCuadernoTest {
    private fun trazo(tipo: TipoPincel, color: Int = tipo.color, x: Float = 100f) = TrazoGuardado(
        "t", 0, FECHA, PincelGuardado(AjustePincel(tipo, color)),
        Puntos(floatArrayOf(x, x + 200f), floatArrayOf(50f, 60f), intArrayOf(0, 9)),
    )

    private fun pagina(vararg trazos: TrazoGuardado, ancho: Float = 1000f, alto: Float = 1414f) =
        ContenidoPagina("p", "c", 1, FECHA, trazos.toList(), ancho, alto)

    /** ISO 8859-1 da un carácter por byte: las posiciones del texto son las del archivo. */
    private fun texto(pdf: ByteArray) = String(pdf, Charsets.ISO_8859_1)

    private fun dibujos(pdf: ByteArray): List<String> =
        Regex("/FlateDecode /Length (\\d+) 0 R >>\nstream\n").findAll(texto(pdf)).map {
            val desde = it.range.last + 1
            String(InflaterInputStream(pdf.inputStream(desde, pdf.size - desde)).readBytes(), Charsets.ISO_8859_1)
        }.toList()

    private fun medidas(pdf: ByteArray) = Regex("/MediaBox \\[0 0 (\\S+) (\\S+)]").findAll(texto(pdf))
        .map { it.groupValues[1] to it.groupValues[2] }.toList()

    @Test
    fun `cada pagina tiene su tamano real`() {
        val pdf = crearPdf(sequenceOf(pagina(), pagina(ancho = 1414f, alto = 1000f), pagina(ancho = 500f, alto = 500f)), ContornoSimple)
        assertEquals(listOf("595.2756" to "841.8898", "841.8898" to "595.2756", "297.6378" to "297.6378"), medidas(pdf))
    }

    @Test
    fun `las paginas van en orden y las vacias tambien salen`() {
        val pdf = crearPdf(sequenceOf(pagina(trazo(TipoPincel.PLUMA, x = 111f)), pagina(), pagina(trazo(TipoPincel.PLUMA, x = 333f))), ContornoSimple)
        val (a, b, c) = dibujos(pdf)
        assertTrue("111 " in a)
        assertFalse(" m\n" in b)
        assertTrue("333 " in c)
        val hojas = Regex("/Kids \\[(.*)]").find(texto(pdf))!!.groupValues[1].split(" 0 R").filter { it.isNotBlank() }.map { it.trim().toInt() }
        assertEquals(3, hojas.size)
        assertEquals(hojas.sorted(), hojas)
    }

    @Test
    fun `el resaltador es translucido y va debajo de la tinta`() {
        val pdf = crearPdf(sequenceOf(pagina(trazo(TipoPincel.PLUMA), trazo(TipoPincel.RESALTADOR))), ContornoSimple)
        val dibujo = dibujos(pdf).single()
        assertTrue(dibujo.indexOf("/A115 gs") in 0 until dibujo.indexOf("/A255 gs"))
        assertTrue("/A115 << /ca 0.451 >>" in texto(pdf))
    }

    @Test
    fun `el fondo va debajo de todo y se pide pagina a pagina`() {
        val jpeg = byteArrayOf(-1, -40, 1, 2, 3)
        val paginas = listOf(pagina(trazo(TipoPincel.RESALTADOR)), pagina())
        val pedidas = ArrayList<ContenidoPagina>()
        val pdf = ByteArrayOutputStream().also { salida ->
            crearPdf(paginas.asSequence(), ContornoSimple, salida, fondo = { p ->
                pedidas += p
                FondoPdf(jpeg, 30, 40).takeIf { p === paginas[0] }
            })
        }.toByteArray()
        assertEquals(paginas, pedidas)
        val (con, sin) = dibujos(pdf)
        assertTrue(con.indexOf("/Fondo Do") in 0 until con.indexOf("/A115 gs"))
        assertFalse("/Fondo" in sin)
        assertTrue("/Width 30 /Height 40" in texto(pdf))
        assertTrue(String(jpeg, Charsets.ISO_8859_1) in texto(pdf))
    }

    @Test
    fun `la tabla final apunta a cada objeto`() {
        val pdf = texto(crearPdf(sequenceOf(pagina(trazo(TipoPincel.MARCADOR)), pagina()), ContornoSimple))
        val tabla = pdf.substringAfterLast("startxref\n").substringBefore("\n").toInt()
        assertTrue(pdf.startsWith("xref\n", tabla))
        val posiciones = Regex("(\\d{10}) 00000 n \n").findAll(pdf).map { it.groupValues[1].toInt() }.toList()
        assertTrue(posiciones.size >= 6)
        posiciones.forEachIndexed { i, posicion -> assertTrue(pdf.startsWith("${i + 1} 0 obj\n", posicion)) }
    }

    @Test
    fun `el titulo admite cualquier texto`() {
        val salida = ByteArrayOutputStream()
        crearPdf(sequenceOf(pagina()), ContornoSimple, salida, "ñ)")
        assertTrue("/Title <FEFF00f10029>" in texto(salida.toByteArray()))
    }

    @Test
    fun `un disco lleno se nota siempre`() {
        val paginas = List(20) { pagina(*Array(50) { trazo(TipoPincel.PLUMA, x = it * 7f) }) }
        val total = crearPdf(paginas.asSequence(), ContornoSimple).size
        for (caben in listOf(0, total / 2, total - 1)) {
            var escritos = 0
            val disco = object : OutputStream() {
                override fun write(b: Int) {
                    if (++escritos > caben) throw IOException("ENOSPC")
                }
            }
            assertThrows(IOException::class.java) { crearPdf(paginas.asSequence(), ContornoSimple, disco) }
        }
    }

    @Test
    fun `se cancela dentro de una pagina y no se leen las siguientes`() {
        var leidas = 0
        var turnos = 0
        val paginas = generateSequence { pagina(*Array(10) { trazo(TipoPincel.PLUMA) }) }.onEach { leidas++ }
        assertThrows(InterruptedException::class.java) {
            crearPdf(paginas, ContornoSimple, ByteArrayOutputStream(), comprobar = { if (++turnos == 15) throw InterruptedException() })
        }
        assertEquals(2, leidas)
    }

    @Test
    fun `en memoria o en un flujo sale lo mismo`() {
        val salida = ByteArrayOutputStream()
        crearPdf(sequenceOf(pagina(trazo(TipoPincel.PLUMA))), ContornoSimple, salida)
        assertArrayEquals(salida.toByteArray(), crearPdf(sequenceOf(pagina(trazo(TipoPincel.PLUMA))), ContornoSimple))
    }

    @Test fun elFondoEsNitidoSinPasarseDeMemoria() {
        assertEquals(2f, escalaDeFondo(1000f, 1414f), 0f)
        for ((ancho, alto) in listOf(1000f to 1414f, 1000f to 30_000f, 5000f to 1000f)) {
            val escala = escalaDeFondo(ancho, alto)
            assertTrue(ancho * escala * alto * escala <= 8_100_000f)
        }
    }

    @Test fun `la hoja, las fotos y los textos van debajo de la tinta`() {
        val archivo = "a".repeat(64) + ".jpg"
        val girada = Recuadro(500f, 400f, 300f, 200f, (Math.PI / 2).toFloat())
        val conTodo = ContenidoPagina(
            "p", "c", 1, FECHA, listOf(trazo(TipoPincel.PLUMA)),
            papel = Papel("cuadricula", 100f, 0xFF90A4AE.toInt(), colorHoja = 0xFFFF9900.toInt()),
            objetos = listOf(
                Objeto("foto", FECHA, girada, Imagen(archivo), 0),
                Objeto("repetida", FECHA, girada.copy(centroY = 900f), Imagen(archivo), 1),
                Objeto("texto", FECHA, Recuadro(500f, 1200f, 400f, 60f), Texto("Hola", 40f, 0xFF112233.toInt()), 2),
            ),
        )
        var pedidas = 0
        fun crear(foto: FotoPdf?) = ByteArrayOutputStream().also { salida ->
            crearPdf(sequenceOf(conTodo), ContornoSimple, salida, foto = { _, sobre ->
                assertEquals(0xFFFF9900.toInt(), sobre)
                pedidas++
                foto
            })
        }.toByteArray()
        val pdf = crear(FotoPdf(byteArrayOf(-1, -40, 1), 30, 20))
        assertEquals(1, pedidas) // la misma foto se escribe una vez
        val dibujo = dibujos(pdf).single()
        val lineas = dibujo.indexOf(" l S\n")
        assertTrue(dibujo.indexOf("\n1 0.6 0 rg 0 0 1000") in 0 until lineas)
        // Girada un cuarto de vuelta, el ancho baja por la página y el alto va hacia la derecha.
        val foto = Regex("q (\\S+) 300 200 (\\S+) 400 250 cm /F(\\d+) Do Q").find(dibujo)!!
        val texto = dibujo.indexOf("0.0667 0.1333 0.2 rg")
        assertTrue(lineas in 0 until foto.range.first)
        assertTrue(foto.range.last < texto && texto < dibujo.lastIndexOf("/A255 gs"))
        assertTrue("/F${foto.groupValues[3]} ${foto.groupValues[3]} 0 R" in texto(pdf))
        assertFalse(" Do Q" in dibujos(crear(null)).single()) // sin la foto se ve su marco vacío
    }

    @Test fun `la misma foto con otro recorte es otra imagen del PDF`() {
        val archivo = "a".repeat(64) + ".jpg"
        val corta = Imagen(archivo, Recorte(0f, 0f, 0.5f, 1f))
        val objetos = listOf(Imagen(archivo), corta, corta).mapIndexed { i, imagen ->
            Objeto("o$i", FECHA, Recuadro(500f, 400f, 300f, 200f), imagen, i.toLong())
        }
        val pedidas = ArrayList<Imagen>()
        val pdf = ByteArrayOutputStream().also { salida ->
            crearPdf(sequenceOf(ContenidoPagina("p", "c", 1, FECHA, emptyList(), objetos = objetos)), ContornoSimple, salida, foto = { imagen, _ ->
                pedidas += imagen
                FotoPdf(byteArrayOf(-1, -40, 1), 30, 20)
            })
        }.toByteArray()
        assertEquals(listOf(Imagen(archivo), corta), pedidas)
        assertEquals(3, Regex("/F\\d+ Do Q").findAll(dibujos(pdf).single()).count())
    }

    @Test
    fun `una hoja ampliada sale entera y el original no se deforma`() {
        val jpeg = byteArrayOf(-1, -40, 1, 2, 3)
        val hoja = ContenidoPagina(
            "p", "c", 1, FECHA, listOf(trazo(TipoPincel.PLUMA, x = -400f)), 1000f, 1414f, Fondo("a".repeat(64), 0),
            Papel(TipoPapel.LINEAS), margen = Margen(izquierda = 500f, derecha = 500f, abajo = 1414f),
        )
        val pdf = ByteArrayOutputStream().also { crearPdf(sequenceOf(hoja), ContornoSimple, it, fondo = { FondoPdf(jpeg, 10, 14) }) }.toByteArray()
        assertEquals(listOf("1190.5512" to "1683.4394"), medidas(pdf))
        val dibujo = dibujos(pdf).single()
        val pasos = listOf("1 0 0 1 500.0 0.0 cm", "-500 0 2000.0 2828.0 re f", "q 1000.0 0 0 -1414.0 0 1414.0 cm /Fondo Do Q", " l S", "-400 ")
        pasos.map(dibujo::indexOf).also { assertTrue("$it", it.all { i -> i >= 0 } && it == it.sorted()) }
        assertFalse("sin ampliar no se añade nada", "1 0 0 1 " in dibujos(crearPdf(sequenceOf(pagina()), ContornoSimple)).single())
    }

    @Test
    fun `una hoja larguisima cabe en lo que admiten los lectores, sin deformarse`() {
        val pdf = crearPdf(sequenceOf(pagina(alto = 100_000f), pagina(alto = 24_000f)), ContornoSimple)
        val (larga, justa) = medidas(pdf)
        assertEquals("144" to "14400", larga)
        assertEquals("esta no se toca", "595.2756", justa.first)
        assertTrue("0.144 0 0 -0.144 0 14400 cm" in dibujos(pdf)[0])
    }
}
