package io.github.jgarro123.lasnotas

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.Process
import android.util.Log
import io.github.jgarro123.lasnotas.almacen.LectorPdf
import io.github.jgarro123.lasnotas.almacen.MAXIMO_PAGINAS
import io.github.jgarro123.lasnotas.almacen.MedidaPdf
import io.github.jgarro123.lasnotas.almacen.PdfRechazado
import io.github.jgarro123.lasnotas.almacen.PdfRechazado.Motivo
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.sqrt

/*
 * Se usa el PdfRenderer de Android: viene con el sistema (Android lo actualiza), no agrega peso a la
 * app y respeta el giro y el recorte de cada página. A cambio, solo dibuja en mapas de bits y con un
 * hilo a la vez por documento.
 */

internal fun abrirPdf(archivo: File): PdfRenderer {
    val descriptor = try {
        ParcelFileDescriptor.open(archivo, ParcelFileDescriptor.MODE_READ_ONLY)
    } catch (e: IOException) {
        throw PdfRechazado(Motivo.NO_SE_LEE, e)
    }
    // PdfRenderer cierra el descriptor, pero solo si llega a abrirse.
    return try {
        PdfRenderer(descriptor)
    } catch (e: Exception) {
        descriptor.close()
        // Android usa SecurityException para decir que falta la contraseña.
        throw PdfRechazado(if (e is SecurityException) Motivo.CON_CLAVE else Motivo.DANADO, e)
    }
}

object LectorPdfAndroid : LectorPdf {
    override fun cuantas(archivo: File): Int = abrirPdf(archivo).use(::contar)

    private fun contar(pdf: PdfRenderer): Int = pdf.pageCount.also {
        if (it == 0) throw PdfRechazado(Motivo.DANADO)
        if (it > MAXIMO_PAGINAS) throw PdfRechazado(Motivo.MUCHAS_PAGINAS)
    }

    override fun medidas(archivo: File, cuales: List<Int>?, alMedir: (hechas: Int, total: Int) -> Unit): List<MedidaPdf> =
        abrirPdf(archivo).use { pdf ->
            val numeros = cuales ?: List(contar(pdf)) { it }
            numeros.mapIndexed { i, numero ->
                alMedir(i, numeros.size)
                val medida = try {
                    pdf.openPage(numero).use { MedidaPdf(it.width, it.height) }
                } catch (e: RuntimeException) {
                    throw PdfRechazado(Motivo.DANADO, e)
                }
                if (medida.ancho <= 0 || medida.alto <= 0) throw PdfRechazado(Motivo.DANADO)
                medida
            }
        }
}

/**
 * Dibuja páginas de un PDF. No admite varios hilos: cada hilo necesita el suyo, y hay que cerrarlo al
 * terminar. Recuerda el último documento, así que pedir varias páginas seguidas es rápido.
 */
class DibujantePdf : Closeable {
    private var archivo: File? = null
    private var pdf: PdfRenderer? = null
    private var pagina: PdfRenderer.Page? = null

    /**
     * El fondo de una página, sobre blanco. Para exportar: `dibujar(archivo, numero, ancho, alto, 2f)`,
     * con el archivo que da `AlmacenNotas.documento` y las medidas de `ContenidoPagina`. El mapa de
     * bits es de quien llama, que debe reciclarlo.
     *
     * @param numero página del PDF, desde 0.
     * @param ancho y [alto]: la página del cuaderno, en sus unidades.
     * @param escala píxeles por unidad. En un A4, 2 equivale a unos 240 puntos por pulgada.
     * @param desdeX y [desdeY]: píxel de la página donde empieza el recorte. Por defecto, entera.
     * @throws IOException si el PDF no se puede abrir o dibujar.
     */
    fun dibujar(
        archivo: File,
        numero: Int,
        ancho: Float,
        alto: Float,
        escala: Float,
        desdeX: Float = 0f,
        desdeY: Float = 0f,
        anchoPx: Int = ceil(ancho * escala).toInt().coerceAtLeast(1),
        altoPx: Int = ceil(alto * escala).toInt().coerceAtLeast(1),
    ): Bitmap {
        var mapa: Bitmap? = null
        try {
            val abierta = abrir(archivo, numero)
            mapa = Bitmap.createBitmap(anchoPx, altoPx, Bitmap.Config.ARGB_8888)
            mapa.eraseColor(Color.WHITE)
            val matriz = Matrix()
            matriz.setScale(escala * ancho / abierta.width, escala * alto / abierta.height)
            matriz.postTranslate(-desdeX, -desdeY)
            abierta.render(mapa, null, matriz, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            return mapa
        } catch (e: RuntimeException) {
            mapa?.recycle()
            throw PdfRechazado(Motivo.DANADO, e)
        } catch (e: OutOfMemoryError) {
            mapa?.recycle()
            throw IOException("No hay memoria suficiente para dibujar el PDF.", e)
        }
    }

    private fun abrir(archivo: File, numero: Int): PdfRenderer.Page {
        if (archivo != this.archivo) {
            close()
            pdf = abrirPdf(archivo)
            this.archivo = archivo
        }
        pagina?.let {
            if (it.index == numero) return it
            pagina = null // solo puede haber una abierta
            it.close()
        }
        return pdf!!.openPage(numero).also { pagina = it }
    }

    override fun close() {
        archivo = null
        pagina?.close()
        pagina = null
        pdf?.close()
        pdf = null
    }
}

/** Unos 24 MB: la página entera se ve bien y la nitidez la pone el detalle. */
private const val PIXELES_FONDO = 6_000_000f

/** Lo mayor que aceptan todas las tarjetas gráficas. */
private const val MAXIMO_LADO = 4096f

/** Lo que puede ocupar el PDF de cada hoja: 96 MB entre todas. En dos escalones, para no rehacerlos con cada hoja que llega. */
internal fun pixelesDeFondo(hojas: Int) = if (hojas <= 4) PIXELES_FONDO else PIXELES_FONDO / 2

/** Píxeles por unidad de la imagen de la página entera. Las medidas son del original: ampliar la hoja no la cambia. */
internal fun escalaDeFondoEntero(anchoVista: Int, ancho: Float, alto: Float, maximo: Float) =
    minOf(anchoVista / ancho, sqrt(maximo / (ancho * alto)), MAXIMO_LADO / maxOf(ancho, alto))

/** De dónde sale el fondo de la hoja abierta. */
class FondoHoja(
    /** Null si el PDF original no está en la tableta. */
    val archivo: File?,
    val pagina: Int,
)

/**
 * El fondo tal como lo ve el lienzo. Todo el trabajo con el PDF ocurre en un hilo de prioridad baja;
 * el de la interfaz solo encarga y muestra imágenes ya terminadas, así que el lápiz nunca espera.
 *
 * Hay uno por hoja a la vista, y todos comparten el PDF abierto. Guarda como mucho dos imágenes: la página entera y, si está ampliada, la zona visible con la
 * nitidez de la pantalla. Mientras llega la segunda se ve la primera.
 */
class FondoLienzo(private val alCambiar: () -> Unit) {
    private class Imagen(val mapa: Bitmap, val zona: RectF)

    private var fondo: FondoHoja? = null
    private var entera: Imagen? = null
    private var detalle: Imagen? = null
    private var aviso: List<String> = emptyList()

    /** Sube con cada encargo: los anteriores que no hayan empezado ya no hacen falta. */
    @Volatile
    private var turno = 0

    /** Solo la toca [hilo]. */
    private var hecha: Pair<FondoHoja, Float>? = null

    private val principal = Handler(Looper.getMainLooper())
    private val suave = Paint(Paint.FILTER_BITMAP_FLAG)
    private val letra = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.GRAY
        textSize = 28f
        textAlign = Paint.Align.CENTER
    }

    /** Prepara lo que se ve ahora. Llamar al cambiar de hoja y al terminar de mover o ampliar. */
    fun encargar(hoja: Hoja<*>?, escala: Float, origenX: Float, origenY: Float, anchoVista: Int, altoVista: Int, maximo: Float = PIXELES_FONDO) {
        val nuevo = hoja?.fondo
        if (nuevo !== fondo) {
            olvidarImagenes()
            fondo = nuevo
        }
        val mio = ++turno
        val archivo = nuevo?.archivo
        if (archivo == null) {
            if (nuevo != null) aviso = listOf("Falta el PDF original.", "Lo que escribiste está a salvo.", "Vuelve a importar el mismo PDF y reaparecerá.")
            hilo.execute { hecha = null }
            return
        }
        if (anchoVista == 0 || altoVista == 0) return

        // Solo el original: ampliar la hoja no gasta más memoria ni quita nitidez.
        val ancho = hoja.ancho
        val alto = hoja.alto
        val escalaEntera = escalaDeFondoEntero(anchoVista, ancho, alto, maximo)
        // En píxeles de la vista, para que cada píxel del detalle caiga justo en uno de la pantalla.
        val x0 = floor(maxOf(0f, origenX))
        val y0 = floor(maxOf(0f, origenY))
        val x1 = ceil(minOf(anchoVista.toFloat(), origenX + ancho * escala))
        val y1 = ceil(minOf(altoVista.toFloat(), origenY + alto * escala))
        val hayDetalle = escala > escalaEntera * 1.05f && x1 > x0 && y1 > y0
        val zona = RectF((x0 - origenX) / escala, (y0 - origenY) / escala, (x1 - origenX) / escala, (y1 - origenY) / escala)

        hilo.execute {
            if (mio != turno) return@execute
            if (hecha != nuevo to escalaEntera) {
                hecha = nuevo to escalaEntera
                try {
                    val mapa = aPantalla(dibujante.dibujar(archivo, nuevo.pagina, ancho, alto, escalaEntera))
                    entregar(nuevo, Imagen(mapa, RectF(0f, 0f, ancho, alto)), esDetalle = false)
                } catch (e: IOException) {
                    Log.w("Fondo", "No se pudo dibujar la página", e)
                    principal.post {
                        if (fondo === nuevo) {
                            aviso = listOf("Esta página del PDF no se puede mostrar.", "Lo que escribas se guarda igual.")
                            alCambiar()
                        }
                    }
                    return@execute
                }
            }
            if (mio != turno) return@execute
            if (!hayDetalle) return@execute entregar(nuevo, null, esDetalle = true)
            try {
                val mapa = dibujante.dibujar(
                    archivo, nuevo.pagina, ancho, alto, escala, x0 - origenX, y0 - origenY, (x1 - x0).toInt(), (y1 - y0).toInt(),
                )
                entregar(nuevo, Imagen(aPantalla(mapa), zona), esDetalle = true)
            } catch (e: IOException) {
                Log.w("Fondo", "No se pudo dibujar el detalle", e) // se sigue viendo la página entera
            }
        }
    }

    /** Deja de usar memoria. */
    fun soltar() = encargar(null, 0f, 0f, 0f, 0, 0)

    /** Dibuja lo que haya listo. [lienzo] ya está en unidades de página. */
    fun dibujar(lienzo: Canvas) {
        val f = fondo ?: return
        entera?.let { lienzo.drawBitmap(it.mapa, null, it.zona, suave) }
        detalle?.let { lienzo.drawBitmap(it.mapa, null, it.zona, suave) }
        if (entera == null && (f.archivo == null || aviso.isNotEmpty())) {
            aviso.forEachIndexed { i, linea -> lienzo.drawText(linea, 500f, 200f + i * 44f, letra) }
        }
    }

    private fun entregar(para: FondoHoja, imagen: Imagen?, esDetalle: Boolean) {
        principal.post {
            // Ya se abrió otra página: esta imagen no sirve.
            if (fondo !== para) return@post imagen?.mapa?.recycle() ?: Unit
            val anterior = if (esDetalle) detalle else entera
            if (esDetalle) detalle = imagen else entera = imagen
            if (anterior !== imagen) {
                anterior?.mapa?.recycle()
                alCambiar()
            }
        }
    }

    private fun olvidarImagenes() {
        entera?.mapa?.recycle()
        detalle?.mapa?.recycle()
        entera = null
        detalle = null
        aviso = emptyList()
    }

    /** La pasa aquí a la memoria gráfica; si no, el primer fotograma que la use pagaría esa copia. */
    private fun aPantalla(mapa: Bitmap): Bitmap {
        val copia = try {
            mapa.copy(Bitmap.Config.HARDWARE, false)
        } catch (_: RuntimeException) {
            null
        } ?: return mapa
        mapa.recycle()
        return copia
    }

    companion object {
        /** Solo lo toca [hilo]. Las hojas de un cuaderno suelen ser del mismo PDF: se abre una vez para todas. */
        private val dibujante = DibujantePdf()

        /** Cierra el PDF: ya no se ve ninguna hoja. */
        fun cerrar() = hilo.execute(dibujante::close)

        /** Uno para toda la app: al girar la tableta no quedan dos dibujando a la vez. */
        private val hilo = Executors.newSingleThreadExecutor { tarea ->
            Thread({
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                tarea.run()
            }, "fondo-pdf")
        }
    }
}
