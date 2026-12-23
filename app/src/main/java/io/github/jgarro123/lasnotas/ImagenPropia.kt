package io.github.jgarro123.lasnotas

import android.content.ActivityNotFoundException
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas as Lienzo
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Log
import android.util.LruCache
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.roundToInt

/*
 * La imagen que se elige para una carpeta o un cuaderno. Qué se guarda y por qué, en
 * docs/diseno/imagenes-propias.md.
 */

/** La forma de cada una en el inicio. */
internal const val FORMA_CARPETA = 4 / 3f
internal const val FORMA_CUADERNO = 4 / 5f

private const val LADO_GUARDADA = 960
private const val LADO_VISTA = 720
private const val LADO_ENCUADRE = 2400
private const val ZOOM_MAXIMO = 3f

/** Qué parte de una imagen se ve en un marco de esa [forma] (ancho entre alto). Siempre lo llena, sin deformarse. */
data class Encuadre(val ancho: Int, val alto: Int, val forma: Float, val zoom: Float = 1f, private val x: Float = ancho / 2f, private val y: Float = alto / 2f) {
    class Recorte(val izquierda: Int, val arriba: Int, val ancho: Int, val alto: Int)

    private val w = minOf(ancho.toFloat(), alto * forma) / zoom
    private val h = w / forma

    /** [dx] y [dy]: cuánto se arrastra la foto, en partes del ancho y del alto del marco. */
    fun mover(dx: Float, dy: Float) = limitado(zoom, x - dx * w, y - dy * h)
    fun acercar(nuevo: Float) = limitado(nuevo.coerceIn(1f, ZOOM_MAXIMO), x, y)

    private fun limitado(zoom: Float, x: Float, y: Float): Encuadre {
        val (medio, medioAlto) = copy(zoom = zoom).let { it.w / 2 to it.h / 2 }
        return copy(
            zoom = zoom,
            x = x.coerceIn(medio, max(medio, ancho - medio)),
            y = y.coerceIn(medioAlto, max(medioAlto, alto - medioAlto)),
        )
    }

    val recorte: Recorte
        get() {
            val (rw, rh) = w.roundToInt().coerceIn(1, ancho) to h.roundToInt().coerceIn(1, alto)
            return Recorte((x - w / 2).roundToInt().coerceIn(0, ancho - rw), (y - h / 2).roundToInt().coerceIn(0, alto - rh), rw, rh)
        }
}

/** La foto que se está encuadrando. Vive en [Libreta] para que girar la tablet no la pierda. */
class EleccionImagen(private val contexto: Context) {
    /** [mapa] y [encuadre] son null mientras se lee. */
    class Edicion(val id: String) {
        var mapa by mutableStateOf<Bitmap?>(null)
        var encuadre by mutableStateOf<Encuadre?>(null)
    }

    var edicion by mutableStateOf<Edicion?>(null)
        private set
    private val principal = Handler(Looper.getMainLooper())

    fun empezar(uri: Uri, id: String, forma: Float, alFallar: (String) -> Unit) {
        val nueva = Edicion(id)
        edicion = nueva
        // Hilo propio: una foto de la nube puede tardar, y no debe retener a las demás.
        Thread({
            val mapa = try {
                leerImagen(ImageDecoder.createSource(contexto.contentResolver, uri), LADO_ENCUADRE, paraPantalla = false)
            } catch (e: Exception) { // la app que la entrega puede fallar de cualquier manera
                Log.w("ImagenPropia", "No se pudo leer la foto", e)
                null
            }
            principal.post {
                if (edicion !== nueva) return@post // se canceló
                if (mapa == null) {
                    edicion = null
                    alFallar("No se pudo leer la imagen. Si está en la nube, descárgala primero a la tablet.")
                } else {
                    nueva.encuadre = Encuadre(mapa.width, mapa.height, forma)
                    nueva.mapa = mapa
                }
            }
        }, "elegir-imagen").apply { priority = Thread.MIN_PRIORITY }.start()
    }

    fun cancelar() {
        edicion = null
    }

    fun aceptar(libreta: Libreta) {
        val actual = edicion ?: return
        val (mapa, encuadre) = (actual.mapa ?: return) to (actual.encuadre ?: return)
        if (libreta.ocupada) return
        edicion = null
        libreta.cambiar { almacen ->
            val imagen = almacen.recibirImagen(recortar(mapa, encuadre).inputStream())
            almacen.cambiarImagen(actual.id, imagen.archivo)
        }
    }
}

/** En JPEG, con blanco debajo de lo transparente. */
private fun recortar(mapa: Bitmap, encuadre: Encuadre): ByteArray {
    val r = encuadre.recorte
    val factor = minOf(1f, LADO_GUARDADA / max(r.ancho, r.alto).toFloat())
    val ancho = (r.ancho * factor).roundToInt().coerceAtLeast(1)
    val alto = (r.alto * factor).roundToInt().coerceAtLeast(1)
    val copia = Bitmap.createBitmap(ancho, alto, Bitmap.Config.ARGB_8888)
    try {
        Lienzo(copia).run {
            drawColor(android.graphics.Color.WHITE)
            val origen = Rect(r.izquierda, r.arriba, r.izquierda + r.ancho, r.arriba + r.alto)
            drawBitmap(mapa, origen, Rect(0, 0, ancho, alto), Paint(Paint.FILTER_BITMAP_FLAG))
        }
        return ByteArrayOutputStream().also { copia.compress(Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray()
    } finally {
        copia.recycle()
    }
}

/** Las que se ven en el inicio, ya reducidas. Se leen de una en una y sin prisa. */
private object ImagenesPropias {
    private const val MEMORIA = 40 * 1024 * 1024
    private val hilo = Executors.newSingleThreadExecutor { tarea ->
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            tarea.run()
        }, "imagenes-propias")
    }.asCoroutineDispatcher()

    val hechas = object : LruCache<String, ImageBitmap>(MEMORIA) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }

    /** Null si falta o está dañada. */
    suspend fun leer(contexto: Context, nombre: String): ImageBitmap? = hechas[nombre] ?: withContext(hilo) {
        try {
            Disco.abrir(contexto).imagen(nombre)?.let { leerImagen(it, LADO_VISTA, paraPantalla = true) }
                ?.asImageBitmap()?.also { hechas.put(nombre, it) }
        } catch (e: IOException) {
            Log.w("ImagenPropia", "No se pudo mostrar", e)
            null
        }
    }
}

/** La imagen elegida o, si no hay o no se puede mostrar, la [habitual]. [cambio]: lo que obliga a buscarla otra vez. */
@Composable
internal fun ImagenPropia(nombre: String?, cambio: Any?, modifier: Modifier, habitual: @Composable () -> Unit) {
    if (nombre == null) return habitual()
    val contexto = LocalContext.current.applicationContext
    var mapa by remember(nombre) { mutableStateOf(ImagenesPropias.hechas[nombre]) }
    var falla by remember(nombre) { mutableStateOf(false) }
    LaunchedEffect(nombre, cambio) {
        if (mapa == null) {
            mapa = ImagenesPropias.leer(contexto, nombre)
            falla = mapa == null
        }
    }
    val lista = mapa
    when {
        lista != null -> Image(lista, null, modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant), contentScale = ContentScale.Crop)
        falla -> habitual()
        else -> Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant))
    }
}

/** Lo que abre el selector de fotos de Android para la carpeta o el cuaderno con ese id. */
@Composable
internal fun selectorDeImagen(libreta: Libreta): (id: String) -> Unit {
    // Android puede cerrar la app mientras se elige la foto.
    var destino by rememberSaveable { mutableStateOf<String?>(null) }
    val selector = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        val id = destino
        destino = null
        if (uri != null && id != null) {
            val forma = if (libreta.biblioteca?.carpetas?.containsKey(id) == true) FORMA_CARPETA else FORMA_CUADERNO
            libreta.eleccion.empezar(uri, id, forma) { libreta.aviso = it }
        }
    }
    return { id ->
        destino = id
        try {
            selector.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
        } catch (_: ActivityNotFoundException) {
            libreta.aviso = "Esta tablet no tiene un selector de fotos."
        }
    }
}

@Composable
internal fun DialogoEncuadre(libreta: Libreta) {
    val eleccion = libreta.eleccion
    val edicion = eleccion.edicion ?: return
    val mapa = edicion.mapa
    val listo = mapa != null && !libreta.ocupada
    AlertDialog(
        onDismissRequest = eleccion::cancelar,
        title = { Text(if (mapa == null) "Preparando la imagen…" else "Encuadra la imagen") },
        text = {
            if (mapa != null) Column(Modifier, Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
                Marco(mapa, edicion, Modifier.weight(1f, fill = false))
                Text("Arrástrala para moverla. Separa dos dedos o usa la barra para acercarla.")
                Slider(
                    edicion.encuadre?.zoom ?: 1f, { edicion.encuadre = edicion.encuadre?.acercar(it) },
                    Modifier.semantics { contentDescription = "Acercar la imagen" }, valueRange = 1f..ZOOM_MAXIMO,
                )
            }
        },
        confirmButton = { TextButton({ eleccion.aceptar(libreta) }, enabled = listo) { Text("Usar") } },
        dismissButton = { TextButton(eleccion::cancelar) { Text("Cancelar") } },
    )
}

@Composable
private fun Marco(mapa: Bitmap, edicion: EleccionImagen.Edicion, modifier: Modifier) {
    val imagen = remember(mapa) { mapa.asImageBitmap() }
    val forma = edicion.encuadre?.forma ?: return
    Canvas(
        modifier.heightIn(max = 420.dp).aspectRatio(forma).clipToBounds()
            .semantics { contentDescription = "La imagen, como se verá" }
            .pointerInput(edicion) {
                detectTransformGestures { _, mueve, acerca, _ ->
                    edicion.encuadre = edicion.encuadre?.run { mover(mueve.x / size.width, mueve.y / size.height).acercar(zoom * acerca) }
                }
            },
    ) {
        val r = edicion.encuadre?.recorte ?: return@Canvas
        drawImage(
            imagen, IntOffset(r.izquierda, r.arriba), IntSize(r.ancho, r.alto),
            dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()), filterQuality = FilterQuality.Medium,
        )
    }
}
