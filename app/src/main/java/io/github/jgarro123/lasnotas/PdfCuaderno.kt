package io.github.jgarro123.lasnotas

import io.github.jgarro123.lasnotas.almacen.ContenidoPagina
import io.github.jgarro123.lasnotas.almacen.Contornos
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.FilterOutputStream
import java.io.OutputStream
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import kotlin.math.abs
import kotlin.math.roundToInt

/** 1000 unidades de página son los 210 mm de ancho de un A4. En un PDF, una pulgada son 72 puntos. */
private const val PUNTOS_POR_UNIDAD = 210 / 25.4 * 72 / 1000
private const val A4_CORTO = 210 / 25.4 * 72
private const val A4_LARGO = 297 / 25.4 * 72

/**
 * Lo que va debajo de todo en una página: una imagen JPEG en RGB, como la que da
 * `Bitmap.compress`, estirada hasta cubrir la página entera. [ancho] y [alto] van en píxeles.
 */
class FondoPdf(val jpeg: ByteArray, val ancho: Int, val alto: Int)

/**
 * Píxeles por unidad al convertir un fondo en imagen: 2 son unos 240 puntos por pulgada en un A4. Una
 * página muy larga baja de ahí para no pasar de unos 32 MB de memoria.
 */
internal fun escalaDeFondo(ancho: Float, alto: Float): Float = minOf(2f, kotlin.math.sqrt(8_000_000f / (ancho * alto)))

/** El PDF completo en memoria. Para cuadernos grandes conviene escribirlo directamente a un archivo. */
fun crearPdf(paginas: Sequence<ContenidoPagina>, contornos: Contornos): ByteArray =
    ByteArrayOutputStream().also { crearPdf(paginas, contornos, it) }.toByteArray()

/**
 * Escribe el cuaderno como PDF, con los trazos como formas: se ve nítido al ampliar.
 *
 * No usa el `PdfDocument` de Android por dos razones: guarda todas las páginas en memoria hasta el
 * final, y al escribir se calla los errores, así que un disco lleno dejaría un PDF cortado sin
 * avisar. Aquí solo hay una página en memoria, y todo error de [salida] llega a quien llama.
 *
 * [salida] no se cierra. Si algo falla, lo escrito no sirve y hay que borrarlo.
 *
 * @param fondo punto de extensión para las páginas importadas de un PDF. Se pide una vez por
 *   página, justo antes de dibujarla, y se suelta enseguida: basta con generar aquí la imagen.
 * @param comprobar se llama antes de cada página y de cada trazo. Para cancelar, lanza una excepción.
 */
fun crearPdf(
    paginas: Sequence<ContenidoPagina>,
    contornos: Contornos,
    salida: OutputStream,
    titulo: String? = null,
    fondo: (ContenidoPagina) -> FondoPdf? = { null },
    comprobar: () -> Unit = {},
) {
    val pdf = EscritorPdf(salida)
    val catalogo = pdf.reservar()
    val indice = pdf.reservar()
    val hojas = ArrayList<Int>()
    for (pagina in paginas) {
        comprobar()
        hojas += pdf.pagina(pagina, indice, contornos, fondo(pagina), comprobar)
    }
    pdf.objeto(indice, "<< /Type /Pages /Count ${hojas.size} /Kids [${hojas.joinToString(" ") { "$it 0 R" }}] >>")
    pdf.objeto(catalogo, "<< /Type /Catalog /Pages $indice 0 R >>")
    val info = pdf.reservar()
    pdf.objeto(info, "<< /Producer (Las notas)${titulo?.let { " /Title ${textoPdf(it)}" }.orEmpty()} >>")
    pdf.terminar(catalogo, info)
}

private fun EscritorPdf.pagina(
    pagina: ContenidoPagina,
    indice: Int,
    contornos: Contornos,
    fondo: FondoPdf?,
    comprobar: () -> Unit,
): Int {
    val imagen = fondo?.let {
        val datos = "/Type /XObject /Subtype /Image /Width ${it.ancho} /Height ${it.alto} " +
            "/ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode"
        flujo(datos) { salida -> salida.write(it.jpeg) }
    }
    val (ancho, alto) = medidas(pagina)
    val opacidades = sortedSetOf<Int>()
    val dibujo = flujo("/Filter /FlateDecode") { salida ->
        val compresor = Deflater()
        try {
            val comprimida = DeflaterOutputStream(salida, compresor)
            // En un PDF la altura crece hacia arriba: se voltea para usar las coordenadas de la página.
            val escala = decimal(PUNTOS_POR_UNIDAD)
            comprimida.texto("$escala 0 0 -$escala 0 ${decimal(alto)} cm\n1 1 1 rg 0 0 ${pagina.ancho} ${pagina.alto} re f\n")
            if (imagen != null) comprimida.texto("q ${pagina.ancho} 0 0 -${pagina.alto} 0 ${pagina.alto} cm /Fondo Do Q\n")
            // El resaltador va debajo de lo escrito, como en el lienzo.
            val (debajo, encima) = pagina.trazos.partition { it.pincel.ajuste.tipo == TipoPincel.RESALTADOR }
            for (trazo in debajo + encima) {
                comprobar()
                val argb = trazo.pincel.ajuste.colorVisible
                opacidades += argb ushr 24
                comprimida.texto(forma(contornos.de(trazo), argb))
            }
            comprimida.finish()
        } finally {
            compresor.end()
        }
    }
    val transparencias = opacidades.joinToString(" ") { "/A$it << /ca ${decimal(it / 255.0)} >>" }
    val recursos = "/ExtGState << $transparencias >>" + imagen?.let { " /XObject << /Fondo $it 0 R >>" }.orEmpty()
    return reservar().also {
        objeto(
            it,
            "<< /Type /Page /Parent $indice 0 R /MediaBox [0 0 ${decimal(ancho)} ${decimal(alto)}] " +
                "/Group << /S /Transparency /CS /DeviceRGB >> /Resources << $recursos >> /Contents $dibujo 0 R >>",
        )
    }
}

/** El tamaño en puntos. La página de 1000 x 1414 es un A4 al que le falta una décima de milímetro: se completa. */
private fun medidas(pagina: ContenidoPagina): Pair<Double, Double> {
    val ancho = pagina.ancho * PUNTOS_POR_UNIDAD
    val alto = pagina.alto * PUNTOS_POR_UNIDAD
    fun es(a: Double, b: Double) = abs(ancho - a) < 0.5 && abs(alto - b) < 0.5
    return when {
        es(A4_CORTO, A4_LARGO) -> A4_CORTO to A4_LARGO
        es(A4_LARGO, A4_CORTO) -> A4_LARGO to A4_CORTO
        else -> ancho to alto
    }
}

/** Todo el trazo es un solo relleno: así uno translúcido no se oscurece donde se cruza consigo mismo. */
private fun forma(contornos: List<FloatArray>, argb: Int): String = buildString {
    append("/A").append(argb ushr 24).append(" gs ")
    for (canal in listOf(16, 8, 0)) append(decimal((argb ushr canal and 0xFF) / 255.0)).append(' ')
    append("rg\n")
    for (contorno in contornos) {
        if (contorno.size < 6) continue
        for (i in 0 until contorno.size - 1 step 2) {
            coordenada(contorno[i])
            append(' ')
            coordenada(contorno[i + 1])
            append(if (i == 0) " m\n" else " l\n")
        }
        append("h\n")
    }
    append("f\n")
}

/** Dos decimales: dos milésimas de milímetro. Se llama cientos de miles de veces, por eso no usa format. */
private fun StringBuilder.coordenada(valor: Float) {
    var centesimas = if (valor.isFinite()) (valor.coerceIn(-1e6f, 1e6f) * 100).roundToInt() else 0
    if (centesimas < 0) {
        append('-')
        centesimas = -centesimas
    }
    append(centesimas / 100)
    val resto = centesimas % 100
    if (resto != 0) append('.').append('0' + resto / 10).append('0' + resto % 10)
}

/** Un PDF siempre usa punto decimal y nunca notación científica. */
private fun decimal(valor: Double): String = java.math.BigDecimal(valor).setScale(4, java.math.RoundingMode.HALF_UP)
    .stripTrailingZeros().toPlainString()

/** En hexadecimal y UTF-16: sirve para tildes y emojis, y no hay nada que escapar. */
private fun textoPdf(texto: String) =
    texto.toByteArray(Charsets.UTF_16BE).joinToString("", "<FEFF", ">") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

private fun OutputStream.texto(texto: String) = write(texto.toByteArray(Charsets.ISO_8859_1))

/** La estructura de un PDF: objetos numerados y, al final, una tabla con la posición de cada uno. */
private class EscritorPdf(destino: OutputStream) {
    private val salida = Contador(BufferedOutputStream(destino, 1 shl 16))
    private val posiciones = ArrayList<Long>()

    init {
        // Los bytes altos avisan a otros programas de que no es un archivo de texto.
        salida.texto("%PDF-1.4\n%\u00E2\u00E3\u00CF\u00D3\n")
    }

    fun reservar(): Int {
        posiciones += 0L
        return posiciones.size
    }

    fun objeto(id: Int, cuerpo: String) {
        posiciones[id - 1] = salida.escritos
        salida.texto("$id 0 obj\n$cuerpo\nendobj\n")
    }

    /** Escribe datos sin tenerlos antes completos. Por eso su tamaño va aparte, en el objeto siguiente. */
    fun flujo(datos: String, escribir: (OutputStream) -> Unit): Int {
        val id = reservar()
        val tamano = reservar()
        posiciones[id - 1] = salida.escritos
        salida.texto("$id 0 obj\n<< $datos /Length $tamano 0 R >>\nstream\n")
        val desde = salida.escritos
        escribir(salida)
        val total = salida.escritos - desde
        salida.texto("\nendstream\nendobj\n")
        objeto(tamano, total.toString())
        return id
    }

    fun terminar(catalogo: Int, info: Int) {
        val tabla = salida.escritos
        val cantidad = posiciones.size + 1
        salida.texto("xref\n0 $cantidad\n0000000000 65535 f \n")
        for (posicion in posiciones) salida.texto("${posicion.toString().padStart(10, '0')} 00000 n \n")
        salida.texto("trailer\n<< /Size $cantidad /Root $catalogo 0 R /Info $info 0 R >>\nstartxref\n$tabla\n%%EOF\n")
        salida.flush()
    }
}

private class Contador(destino: OutputStream) : FilterOutputStream(destino) {
    var escritos = 0L
        private set

    override fun write(b: Int) {
        out.write(b)
        escritos++
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        out.write(b, off, len)
        escritos += len
    }
}
