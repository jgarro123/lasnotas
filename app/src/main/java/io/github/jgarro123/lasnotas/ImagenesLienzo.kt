package io.github.jgarro123.lasnotas

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Log
import io.github.jgarro123.lasnotas.almacen.COLOR_HUECO
import io.github.jgarro123.lasnotas.almacen.Cuadrito
import io.github.jgarro123.lasnotas.almacen.DE_ABAJO_ARRIBA
import io.github.jgarro123.lasnotas.almacen.Enlace
import io.github.jgarro123.lasnotas.almacen.EnlaceInterno
import io.github.jgarro123.lasnotas.almacen.Etiqueta
import io.github.jgarro123.lasnotas.almacen.Imagen
import io.github.jgarro123.lasnotas.almacen.ImagenRechazada
import io.github.jgarro123.lasnotas.almacen.LectorImagen
import io.github.jgarro123.lasnotas.almacen.MedidaImagen
import io.github.jgarro123.lasnotas.almacen.Objeto
import io.github.jgarro123.lasnotas.almacen.Recorte
import io.github.jgarro123.lasnotas.almacen.Reducida
import io.github.jgarro123.lasnotas.almacen.Texto
import io.github.jgarro123.lasnotas.almacen.alturaDeRaya
import io.github.jgarro123.lasnotas.almacen.deEtiqueta
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Lee una imagen con su lado mayor de [lado] píxeles como mucho, sin cargarla antes entera. Android ya
 * la entrega girada según la orientación de la foto. Una imagen incompleta se rechaza.
 *
 * @param paraPantalla directamente en la memoria gráfica: mostrarla no cuesta nada, pero no se puede leer.
 * @param recorte deja solo esa parte, y entonces [lado] es el de la parte. No sirve con [paraPantalla].
 * @throws IOException si no se puede.
 */
internal fun leerImagen(
    archivo: File,
    lado: Int,
    paraPantalla: Boolean,
    recorte: Recorte? = null,
    alMedir: (MedidaImagen) -> Unit = {},
): Bitmap = leerImagen(ImageDecoder.createSource(archivo), lado, paraPantalla, recorte, alMedir)

internal fun leerImagen(
    fuente: ImageDecoder.Source,
    lado: Int,
    paraPantalla: Boolean,
    recorte: Recorte? = null,
    alMedir: (MedidaImagen) -> Unit = {},
): Bitmap = try {
    val entera = ImageDecoder.decodeBitmap(fuente) { lector, datos, _ ->
        val medida = MedidaImagen(datos.size.width, datos.size.height)
        alMedir(medida)
        val factor = escalaDeLectura(medida, lado, recorte)
        lector.setTargetSize((medida.ancho * factor).roundToInt().coerceAtLeast(1), (medida.alto * factor).roundToInt().coerceAtLeast(1))
        lector.allocator = if (paraPantalla) ImageDecoder.ALLOCATOR_HARDWARE else ImageDecoder.ALLOCATOR_SOFTWARE
    }
    if (recorte == null) entera else recorte.enPixeles(entera.width, entera.height).let { p ->
        try {
            Bitmap.createBitmap(entera, p.izquierda, p.arriba, p.ancho, p.alto)
        } finally {
            entera.recycle()
        }
    }
} catch (e: RuntimeException) {
    throw IOException("La imagen no se puede leer.", e)
} catch (e: OutOfMemoryError) {
    throw IOException("No hay memoria suficiente para la imagen.", e)
}

/** Al recortar hay que leer antes la imagen entera: con esto ocupa como mucho 48 MB. */
private const val MAXIMO_RECORTANDO = 12_000_000f

/** Cuánto se reduce el original para que lo que se ve mida [lado] píxeles. Nunca se amplía. */
internal fun escalaDeLectura(medida: MedidaImagen, lado: Int, recorte: Recorte?): Float {
    val ancho = medida.ancho * (recorte?.ancho ?: 1f)
    val alto = medida.alto * (recorte?.alto ?: 1f)
    val cabe = if (recorte == null) 1f else sqrt(MAXIMO_RECORTANDO / (medida.ancho.toFloat() * medida.alto))
    return minOf(1f, lado / max(ancho, alto), cabe)
}

internal class Pixeles(val izquierda: Int, val arriba: Int, val ancho: Int, val alto: Int)

/** Siempre dentro de la imagen y de al menos un píxel. */
internal fun Recorte.enPixeles(anchoImagen: Int, altoImagen: Int): Pixeles {
    val x = (izquierda * anchoImagen).roundToInt().coerceIn(0, anchoImagen - 1)
    val y = (arriba * altoImagen).roundToInt().coerceIn(0, altoImagen - 1)
    return Pixeles(
        x, y,
        (derecha * anchoImagen).roundToInt().coerceIn(x + 1, anchoImagen) - x,
        (abajo * altoImagen).roundToInt().coerceIn(y + 1, altoImagen) - y,
    )
}

object LectorImagenAndroid : LectorImagen {
    /** La lee completa aunque en pequeño: así se descubre ahora si está dañada, y no al mostrarla. */
    override fun medida(archivo: File): MedidaImagen {
        var medida: MedidaImagen? = null
        try {
            leerImagen(archivo, 256, paraPantalla = false) { medida = it }.recycle()
        } catch (e: IOException) {
            throw ImagenRechazada(ImagenRechazada.Motivo.NO_ES_IMAGEN, e)
        }
        return medida ?: throw ImagenRechazada(ImagenRechazada.Motivo.NO_ES_IMAGEN)
    }
}

/**
 * Una copia ligera para el SVG o un PDF. Null si no se puede leer.
 *
 * @param sobre siempre JPEG, con este color en lo transparente: es lo más simple de poner en un PDF.
 */
fun reducirImagen(archivo: File, lado: Int = 1600, sobre: Int? = null, recorte: Recorte? = null): Reducida? = try {
    var mapa = leerImagen(archivo, lado, paraPantalla = false, recorte)
    try {
        if (sobre != null && mapa.hasAlpha()) {
            val opaco = Bitmap.createBitmap(mapa.width, mapa.height, Bitmap.Config.ARGB_8888)
            opaco.setHasAlpha(false)
            Canvas(opaco).run {
                drawColor(sobre)
                drawBitmap(mapa, 0f, 0f, null)
            }
            mapa.recycle()
            mapa = opaco
        }
        val salida = ByteArrayOutputStream()
        // JPEG no guarda transparencia: una firma recortada saldría con fondo negro.
        val conTransparencia = mapa.hasAlpha()
        mapa.compress(if (conTransparencia) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 85, salida)
        Reducida(if (conTransparencia) "image/png" else "image/jpeg", salida.toByteArray(), mapa.width, mapa.height)
    } finally {
        mapa.recycle()
    }
} catch (e: IOException) {
    Log.w("Imagenes", "No se pudo reducir", e)
    null
}

/** Memoria para las imágenes de una hoja: 8 millones de píxeles son 32 MB, y puede haber varias hojas a la vista. */
private const val MAXIMO_PIXELES = 8_000_000f

/** Lo mayor que aceptan todas las tarjetas gráficas. */
private const val MAXIMO_LADO = 4096f

/**
 * Con cuántos píxeles por el lado mayor conviene cargar cada imagen, según lo que ocupa en la pantalla.
 * Si entre todas pasan del [maximo], todas pierden nitidez por igual en vez de agotar la memoria.
 */
internal fun repartirNitidez(enPantalla: Map<String, Pair<Float, Float>>, maximo: Float = MAXIMO_PIXELES): Map<String, Int> {
    val limitadas = enPantalla.mapValues { (_, medida) ->
        val factor = minOf(1f, MAXIMO_LADO / max(medida.first, medida.second))
        medida.first * factor to medida.second * factor
    }
    val total = limitadas.values.sumOf { (ancho, alto) -> (ancho * alto).toDouble() }.toFloat()
    val factor = if (total > maximo) sqrt(maximo / total) else 1f
    return limitadas.mapValues { (_, medida) -> ceil(max(medida.first, medida.second) * factor).toInt().coerceIn(1, MAXIMO_LADO.toInt()) }
}

/** ¿Vale la que ya hay? Ni muy borrosa ni ocupando mucha más memoria de la que hace falta. */
internal fun sirveNitidez(cargada: Int, pedida: Int) = cargada >= pedida * 0.9f && cargada <= pedida * 3f

/**
 * Las imágenes y los textos de una hoja, entre la hoja y la tinta. Leer imágenes ocurre en un
 * hilo de prioridad baja: el de la interfaz solo muestra las que ya están listas.
 */
class ImagenesLienzo(private val pagina: Pagina, private val alCambiar: () -> Unit) {
    /** [mapa] es null si no se pudo leer. [completa]: tiene todos los píxeles del original. */
    private class Cargada(val mapa: Bitmap?, val lado: Int, val completa: Boolean)

    private class Vista(val escala: Float, val origenX: Float, val origenY: Float, val ancho: Int, val alto: Int)

    private var hoja: Hoja<Trazo>? = null
    private var vista: Vista? = null
    private var revisada = -1
    private val cargadas = HashMap<String, Cargada>()
    private var pendientes: Map<String, Int> = emptyMap()

    /** Sube con cada encargo: los anteriores que no hayan empezado ya no hacen falta. */
    @Volatile
    private var turno = 0

    private val principal = Handler(Looper.getMainLooper())
    private val suave = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val relleno = Paint().apply { color = 0xFFF0F1F3.toInt() }
    private val borde = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = COLOR_HUECO
    }
    private val letra = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF757575.toInt()
        textSize = 24f
        textAlign = Paint.Align.CENTER
    }
    private val fondoEnlace = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Enlace.FONDO }
    private val tintaEnlace = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Enlace.TINTA }
    private val bordeEnlace = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Enlace.RAYA }
    private val rayaEnlace = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = Etiqueta.GROSOR_RAYA
        color = Enlace.RAYA
    }
    private val flecha by lazy {
        Path().apply {
            for (forma in Etiqueta.FORMA_FLECHA) {
                moveTo(forma[0], forma[1])
                for (i in 2 until forma.size step 2) lineTo(forma[i], forma[i + 1])
                close()
            }
        }
    }
    private val zona = RectF()
    private val parte = Rect()

    /** Prepara lo que se ve ahora. Llamar al cambiar de hoja y al terminar de mover o ampliar. */
    fun encargar(nueva: Hoja<Trazo>, escala: Float, origenX: Float, origenY: Float, ancho: Int, alto: Int) {
        if (nueva !== hoja) {
            turno++
            olvidar()
            hoja = nueva
        }
        if (ancho == 0 || alto == 0 || escala <= 0f) return
        vista = Vista(escala, origenX, origenY, ancho, alto)
        cargadas.values.removeAll { it.mapa == null } // quizá ahora sí
        revisar()
    }

    fun soltar() {
        turno++
        olvidar()
        hoja = null
        vista = null
    }

    private fun olvidar() {
        cargadas.values.forEach { it.mapa?.recycle() }
        cargadas.clear()
        pendientes = emptyMap()
    }

    /** Pide las imágenes que falten o que se vean borrosas. Sin imágenes no cuesta nada. */
    private fun revisar() {
        val actual = hoja ?: return
        val v = vista ?: return
        revisada = pagina.revision
        val zona = actual.zona
        val visible = Limites(
            max(zona.izquierda, -v.origenX / v.escala), max(zona.arriba, -v.origenY / v.escala),
            minOf(zona.derecha, (v.ancho - v.origenX) / v.escala), minOf(zona.abajo, (v.alto - v.origenY) / v.escala),
        )
        val enPantalla = HashMap<String, Pair<Float, Float>>()
        for (objeto in actual.objetos) {
            val archivo = objeto.imagen ?: continue
            val marco = objeto.marco ?: continue
            // Se carga siempre entera: recortar no obliga a leer otra vez, y las copias comparten el mapa.
            val entera = objeto.marcoEntero ?: continue
            // Lo que queda fuera de la vista se guarda como si se viera la hoja entera.
            val l = marco.limites()
            val seVe = l.derecha > visible.izquierda && l.izquierda < visible.derecha && l.abajo > visible.arriba && l.arriba < visible.abajo
            val escala = if (seVe) v.escala else minOf(v.escala, v.ancho / zona.ancho)
            val otra = enPantalla[archivo] ?: (0f to 0f)
            enPantalla[archivo] = max(otra.first, entera.ancho * escala) to max(otra.second, entera.alto * escala)
        }
        cargadas.entries.removeAll { (archivo, cargada) ->
            (archivo !in enPantalla).also { if (it) cargada.mapa?.recycle() }
        }
        val pedidas = repartirNitidez(enPantalla).filter { (archivo, lado) ->
            val cargada = cargadas[archivo] ?: return@filter true
            cargada.mapa != null && !sirveNitidez(cargada.lado, lado) && !(cargada.completa && cargada.lado <= lado)
        }
        if (pedidas == pendientes) return
        pendientes = pedidas
        val mio = ++turno
        for ((archivo, lado) in pedidas) hilo.execute {
            if (mio == turno) leer(actual, archivo, lado)
        }
    }

    /** En [hilo]. */
    private fun leer(para: Hoja<Trazo>, archivo: String, lado: Int) {
        var entera = 0
        val mapa = try {
            para.original(archivo)?.let { original -> leerImagen(original, lado, paraPantalla = true) { entera = max(it.ancho, it.alto) } }
        } catch (e: IOException) {
            Log.w("Imagenes", "No se pudo mostrar", e)
            null
        }
        principal.post {
            val enUso = hoja === para && para.objetos.any { it.imagen == archivo }
            if (!enUso) return@post mapa?.recycle() ?: Unit
            if (pendientes[archivo] == lado) pendientes = pendientes - archivo
            val anterior = cargadas[archivo]
            // Si falla al afinarla, se sigue viendo la que había.
            if (mapa == null && anterior?.mapa != null) return@post
            cargadas[archivo] = Cargada(mapa, lado = mapa?.let { max(it.width, it.height) } ?: 0, completa = lado >= entera)
            anterior?.mapa?.recycle()
            alCambiar()
        }
    }

    /**
     * Dibuja los objetos. [lienzo] ya está en unidades de página.
     *
     * @param cambiados los que una herramienta está moviendo, por su id: se ven así y no como están guardados.
     */
    fun dibujar(lienzo: Canvas, cambiados: Map<String, Objeto>) {
        if (pagina.revision != revisada) revisar()
        val objetos = hoja?.objetos.orEmpty()
        if (objetos.isNotEmpty()) for (objeto in objetos.sortedWith(DE_ABAJO_ARRIBA)) {
            if (objeto === pagina.colocandoCuadrito?.cita || pagina.imagenes.ocultar(hoja, objeto)) continue
            dibujar(lienzo, cambiados[objeto.id] ?: objeto)
        }
        val id = hoja?.paginaId ?: return
        for (vuelta in pagina.conexiones.vueltas(id)) {
            if (vuelta.hasta != pagina.ocultarVuelta) marca.dibujar(lienzo, vuelta.marco, vuelta.icono, vuelta.enlace)
        }
    }

    private fun parteDe(recorte: Recorte, mapa: Bitmap): Rect {
        val p = recorte.enPixeles(mapa.width, mapa.height)
        parte.set(p.izquierda, p.arriba, p.izquierda + p.ancho, p.arriba + p.alto)
        return parte
    }

    private val marca by lazy { MarcaEnlace() }

    fun dibujar(lienzo: Canvas, objeto: Objeto) {
        val marco = pagina.marcoVisible(objeto) ?: return
        (objeto.contenido as? EnlaceInterno)?.let { return marca.dibujar(lienzo, marco, it.icono, it) }
        val enlace = objeto.contenido as? Enlace
        if (enlace != null) hoja?.zona?.let { h ->
            alturaDeRaya(enlace, marco, h)?.let { y -> lienzo.drawLine(h.izquierda, y, h.derecha, y, rayaEnlace) }
        }
        lienzo.save()
        lienzo.translate(marco.centroX, marco.centroY)
        lienzo.rotate((marco.giro * 180 / PI).toFloat())
        zona.set(-marco.ancho / 2, -marco.alto / 2, marco.ancho / 2, marco.alto / 2)
        val texto = objeto.contenido as? Texto
        val cargada = cargadas[objeto.imagen]
        when {
            texto != null -> {
                lienzo.translate(zona.left, zona.top)
                maquetar(texto, marco.ancho).draw(lienzo)
            }
            enlace != null -> dibujar(lienzo, enlace)
            cargada?.mapa != null -> lienzo.drawBitmap(cargada.mapa, (objeto.contenido as? Imagen)?.recorte?.let { parteDe(it, cargada.mapa) }, zona, suave)
            else -> {
                lienzo.drawRect(zona, relleno)
                lienzo.drawRect(zona, borde)
                // Mientras se lee no se dice nada: suele durar un instante.
                if (cargada != null) lienzo.drawText("Falta esta imagen", 0f, 8f, letra)
                if (objeto.contenido == null) lienzo.drawText("Hecho con otra versión de la app", 0f, 8f, letra)
            }
        }
        lienzo.restore()
    }

    /** Igual que en las copias: ver `piezasDe`. [zona] ya es la de la etiqueta. */
    private fun dibujar(lienzo: Canvas, enlace: Enlace) {
        if (enlace.esCuadro) {
            val lado = zona.width()
            val aire = (1 - Cuadrito.FLECHA) / 2 * lado
            fondoDe(lienzo, Cuadrito.ESQUINA * lado, Cuadrito.BORDE * lado)
            return flechaEn(lienzo, zona.left + aire, zona.top + aire, Cuadrito.FLECHA * lado)
        }
        val s = enlace.tamano
        val arriba = zona.top + Etiqueta.ARRIBA * s
        val ancho = (zona.width() - Etiqueta.SOBRA * s).coerceAtLeast(1f)
        val texto = LetrasAndroid.deEtiqueta(enlace, ancho, zona.height())
        fondoDe(lienzo, Etiqueta.ESQUINA * s, Etiqueta.BORDE)
        flechaEn(lienzo, zona.left + Etiqueta.LADO * s, arriba + 0.25f * s, Etiqueta.FLECHA * s)
        lienzo.translate(zona.left + Etiqueta.TEXTO * s, arriba)
        maquetar(texto, ancho).draw(lienzo)
    }

    private fun fondoDe(lienzo: Canvas, esquina: Float, borde: Float) {
        lienzo.drawRoundRect(zona, esquina, esquina, bordeEnlace)
        val dentro = (esquina - borde).coerceAtLeast(0f)
        lienzo.drawRoundRect(zona.left + borde, zona.top + borde, zona.right - borde, zona.bottom - borde, dentro, dentro, fondoEnlace)
    }

    private fun flechaEn(lienzo: Canvas, x: Float, y: Float, lado: Float) {
        lienzo.save()
        lienzo.translate(x, y)
        lienzo.scale(lado, lado)
        lienzo.drawPath(flecha, tintaEnlace)
        lienzo.restore()
    }

    private companion object {
        /** Uno para toda la app: al girar la tableta no quedan dos leyendo a la vez. */
        val hilo = Executors.newSingleThreadExecutor { tarea ->
            Thread({
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                tarea.run()
            }, "imagenes")
        }
    }
}
