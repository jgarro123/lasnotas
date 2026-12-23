package io.github.jgarro123.lasnotas

import io.github.jgarro123.lasnotas.almacen.ContenidoPagina
import io.github.jgarro123.lasnotas.almacen.Contornos
import io.github.jgarro123.lasnotas.almacen.Imagen
import io.github.jgarro123.lasnotas.almacen.Letras
import io.github.jgarro123.lasnotas.almacen.LetrasSimples
import io.github.jgarro123.lasnotas.almacen.Pieza
import io.github.jgarro123.lasnotas.almacen.hueco
import io.github.jgarro123.lasnotas.almacen.piezasDe
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.FilterOutputStream
import java.io.OutputStream
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** 1000 unidades de página son los 210 mm de ancho de un A4. En un PDF, una pulgada son 72 puntos. */
private const val PUNTOS_POR_UNIDAD = 210 / 25.4 * 72 / 1000
private const val A4_CORTO = 210 / 25.4 * 72
private const val A4_LARGO = 297 / 25.4 * 72

/**
 * Lo que va debajo de todo en una página: una imagen JPEG en RGB, como la que da
 * `Bitmap.compress`, estirada hasta cubrir la página entera. [ancho] y [alto] van en píxeles.
 */
class FondoPdf(val jpeg: ByteArray, val ancho: Int, val alto: Int)

/** Una imagen de la página, en JPEG como el fondo. El tamaño con que se ve lo da su marco. */
typealias FotoPdf = FondoPdf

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
 * @param letras la forma de los textos.
 * @param foto una imagen ya recortada, o null si falta: en su lugar se ve su marco vacío. Un
 *   JPEG no tiene transparencia: lo transparente debe llevar el color de la hoja.
 * @param comprobar se llama antes de cada página y de cada trazo. Para cancelar, lanza una excepción.
 */
fun crearPdf(
    paginas: Sequence<ContenidoPagina>,
    contornos: Contornos,
    salida: OutputStream,
    titulo: String? = null,
    fondo: (ContenidoPagina) -> FondoPdf? = { null },
    letras: Letras = LetrasSimples,
    foto: (imagen: Imagen, colorHoja: Int) -> FotoPdf? = { _, _ -> null },
    comprobar: () -> Unit = {},
) {
    val pdf = EscritorPdf(salida)
    val catalogo = pdf.reservar()
    val indice = pdf.reservar()
    val hojas = ArrayList<Int>()
    for (pagina in paginas) {
        comprobar()
        hojas += pdf.pagina(pagina, indice, contornos, fondo(pagina), letras, foto, comprobar)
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
    letras: Letras,
    foto: (Imagen, Int) -> FotoPdf?,
    comprobar: () -> Unit,
): Int {
    val imagen = fondo?.let(::jpeg)
    val piezas = piezasDe(pagina, letras)
    // Una foto repetida en la página con el mismo recorte se escribe una vez. Van antes del dibujo: los flujos no se anidan.
    val fotos = HashMap<Imagen, Int>()
    for (imagen in piezas.mapNotNullTo(LinkedHashSet()) { (it as? Pieza.Foto)?.imagen }) {
        comprobar()
        foto(imagen, pagina.colorHoja)?.let { fotos[imagen] = jpeg(it) }
    }
    val zona = pagina.zona
    val (ancho, alto) = medidas(pagina)
    val opacidades = sortedSetOf<Int>()
    val dibujo = flujo("/Filter /FlateDecode") { salida ->
        val compresor = Deflater()
        try {
            val comprimida = DeflaterOutputStream(salida, compresor)
            // En un PDF la altura crece hacia arriba: se voltea para usar las coordenadas de la página.
            val escala = decimal(PUNTOS_POR_UNIDAD * reduccion(zona))
            comprimida.texto("$escala 0 0 -$escala 0 ${decimal(alto)} cm\n")
            // Si la hoja creció por la izquierda o por arriba, su 0,0 no está en la esquina del papel.
            if (zona.izquierda != 0f || zona.arriba != 0f) comprimida.texto("1 0 0 1 ${0f - zona.izquierda} ${0f - zona.arriba} cm\n")
            comprimida.texto("${buildString { color(pagina.colorHoja) }}rg ${decimal(zona.izquierda.toDouble())} ${decimal(zona.arriba.toDouble())} ${zona.ancho} ${zona.alto} re f\n")
            if (imagen != null) comprimida.texto("q ${pagina.ancho} 0 0 -${pagina.alto} 0 ${pagina.alto} cm /Fondo Do Q\n")
            for (pieza in piezas) {
                comprobar()
                if (pieza is Pieza.Formas) opacidades += pieza.color ushr 24
                comprimida.texto(dibujo(pieza, fotos))
            }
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
    val imagenes = listOfNotNull(imagen?.let { "/Fondo $it 0 R" }) + fotos.values.map { "/F$it $it 0 R" }
    val recursos = "/ExtGState << $transparencias >>" + if (imagenes.isEmpty()) "" else " /XObject << ${imagenes.joinToString(" ")} >>"
    return reservar().also {
        objeto(
            it,
            "<< /Type /Page /Parent $indice 0 R /MediaBox [0 0 ${decimal(ancho)} ${decimal(alto)}] " +
                "/Group << /S /Transparency /CS /DeviceRGB >> /Resources << $recursos >> /Contents $dibujo 0 R >>",
        )
    }
}

private fun EscritorPdf.jpeg(f: FondoPdf): Int = flujo(
    "/Type /XObject /Subtype /Image /Width ${f.ancho} /Height ${f.alto} /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode",
) { it.write(f.jpeg) }

private fun dibujo(pieza: Pieza, fotos: Map<Imagen, Int>): String = when (pieza) {
    is Pieza.Lineas -> buildString {
        trazar(pieza.color, pieza.grosor)
        for (i in 0 until pieza.extremos.size - 3 step 4) segmento(pieza.extremos, i, i + 2)
        append("Q\n")
    }
    // Una línea sin largo y de punta redonda es un círculo.
    is Pieza.Puntos -> buildString {
        trazar(pieza.color, pieza.radio * 2)
        append("1 J\n")
        for (i in 0 until pieza.centros.size - 1 step 2) segmento(pieza.centros, i, i)
        append("Q\n")
    }
    is Pieza.Formas -> forma(pieza.contornos, pieza.color)
    is Pieza.Foto -> fotos[pieza.imagen]?.let { id ->
        // Una imagen de PDF ocupa el cuadrado unidad, con su base abajo.
        val m = pieza.marco
        val c = cos(m.giro)
        val s = sin(m.giro)
        val matriz = floatArrayOf(
            m.ancho * c, m.ancho * s, m.alto * s, -m.alto * c,
            m.centroX - (m.ancho * c + m.alto * s) / 2, m.centroY - (m.ancho * s - m.alto * c) / 2,
        )
        "q ${matriz.joinToString(" ") { decimal(it.toDouble()) }} cm /F$id Do Q\n"
    } ?: dibujo(hueco(pieza.marco), fotos)
}

private fun StringBuilder.trazar(argb: Int, grosor: Float) {
    append("q ").color(argb).append("RG ").append(decimal(grosor.toDouble())).append(" w\n")
}

private fun StringBuilder.segmento(puntos: FloatArray, desde: Int, hasta: Int) {
    coordenada(puntos[desde])
    append(' ')
    coordenada(puntos[desde + 1])
    append(" m ")
    coordenada(puntos[hasta])
    append(' ')
    coordenada(puntos[hasta + 1])
    append(" l S\n")
}

private fun StringBuilder.color(argb: Int) = apply {
    for (canal in listOf(16, 8, 0)) append(decimal((argb ushr canal and 0xFF) / 255.0)).append(' ')
}

/** Muchos lectores no abren páginas de más de 14.400 puntos, unos cinco metros: una más larga sale entera, pero más pequeña. */
private fun reduccion(zona: Limites) = minOf(1.0, 14_400 / (maxOf(zona.ancho, zona.alto) * PUNTOS_POR_UNIDAD))

/** El tamaño en puntos. La página de 1000 x 1414 es un A4 al que le falta una décima de milímetro: se completa. */
private fun medidas(pagina: ContenidoPagina): Pair<Double, Double> {
    val ancho = pagina.zona.ancho * PUNTOS_POR_UNIDAD * reduccion(pagina.zona)
    val alto = pagina.zona.alto * PUNTOS_POR_UNIDAD * reduccion(pagina.zona)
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
    color(argb).append("rg\n")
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
