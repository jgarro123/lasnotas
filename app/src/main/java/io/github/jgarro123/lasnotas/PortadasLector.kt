package io.github.jgarro123.lasnotas

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.os.Process
import android.util.Log
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import io.github.jgarro123.lasnotas.almacen.PeticionNota
import io.github.jgarro123.lasnotas.almacen.PortadasLibro
import io.github.jgarro123.lasnotas.almacen.libroDe
import io.github.jgarro123.lasnotas.almacen.medidaDePortada
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.Executors

/**
 * La portada de los libros de MI lector en su carpeta (docs/puente-milector.md). Se copia una vez por
 * petición, en su propio hilo y sin prisa: la hoja se abre sin esperarla. Con una hoja abierta no se lee ninguna.
 */
object PortadasLector {
    private const val LADO = 640
    private val hilo = Executors.newSingleThreadExecutor { tarea ->
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            tarea.run()
        }, "portadas-lector")
    }
    private val enHilo = hilo.asCoroutineDispatcher()

    private val hechas = object : LruCache<String, ImageBitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }

    /** Cambia cuando llega una portada distinta. Solo lo lee la pantalla de los cuadernos. */
    var llegadas by mutableIntStateOf(0)
        private set

    fun lista(libroId: String): ImageBitmap? = hechas[libroId]

    // Fuera de la caché, que Android vacía cuando quiere, y de las copias de seguridad.
    private fun guardadas(contexto: Context) =
        PortadasLibro(File(contexto.noBackupFilesDir, "portadas-lector")) { decodificar(ByteBuffer.wrap(it)) != null }

    /** Si algo falla, la carpeta se queda como estaba. */
    fun recibir(contexto: Context, peticion: PeticionNota) {
        val uri = peticion.portada?.toUri() ?: return
        hilo.execute {
            try {
                // Otra app podría ofrecer esa misma dirección si MI lector no está instalado.
                val duenno = contexto.packageManager.resolveContentProvider(uri.authority!!, 0)?.packageName
                if (!esMiLector(contexto, duenno)) throw IOException("La portada no la ofrece MI lector.")
                val entrada = contexto.contentResolver.openInputStream(uri) ?: throw IOException("No hay portada.")
                if (entrada.use { guardadas(contexto).guardar(peticion.libroId, it) }) {
                    hechas.remove(peticion.libroId)
                    llegadas++
                }
            } catch (e: Exception) { // también si no hay permiso para leerla
                Log.w("PortadasLector", "La carpeta se queda sin la portada nueva", e)
            }
        }
    }

    suspend fun leer(contexto: Context, libroId: String): ImageBitmap? = withContext(enHilo) {
        hechas[libroId] ?: try {
            guardadas(contexto).archivo(libroId).takeIf { it.isFile }
                ?.let { decodificar(ByteBuffer.wrap(it.readBytes())) }?.asImageBitmap()?.also { hechas.put(libroId, it) }
        } catch (e: IOException) {
            Log.w("PortadasLector", "No se pudo leer la portada", e)
            null
        }
    }

    /** Null si está incompleta, dañada o es enorme: las medidas se miran antes de abrirla entera. */
    private fun decodificar(datos: ByteBuffer): Bitmap? = try {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(datos)) { d, info, _ ->
            val (ancho, alto) = info.size.width to info.size.height
            if (!medidaDePortada(ancho, alto)) throw IllegalArgumentException("Mide $ancho × $alto.")
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            d.setTargetSampleSize(maxOf(1, maxOf(ancho, alto) / LADO))
        }
    } catch (e: IOException) {
        Log.w("PortadasLector", "Portada dañada", e)
        null
    } catch (e: RuntimeException) {
        Log.w("PortadasLector", "Portada que no se puede abrir", e)
        null
    } catch (e: OutOfMemoryError) {
        Log.w("PortadasLector", "Sin memoria para la portada", e)
        null
    }
}

/** La portada entera del libro sobre el color de MI lector; en las demás carpetas, o si no hay portada, su dibujo. */
@Composable
internal fun ImagenCarpeta(carpetaId: String, obra: Obra, modifier: Modifier) {
    val libroId = libroDe(carpetaId) ?: return DibujoCarpeta(obra, modifier)
    val contexto = LocalContext.current.applicationContext
    var portada by remember(libroId) { mutableStateOf(PortadasLector.lista(libroId)) }
    var buscando by remember(libroId) { mutableStateOf(portada == null) }
    LaunchedEffect(libroId, PortadasLector.llegadas) {
        PortadasLector.leer(contexto, libroId)?.let { portada = it }
        buscando = false
    }
    val imagen = portada
    when {
        imagen != null -> Box(modifier.background(VINO), Alignment.Center) {
            Image(
                imagen, null,
                Modifier.fillMaxSize(0.86f).wrapContentSize().aspectRatio(imagen.width / imagen.height.toFloat())
                    .border(1.dp, Color.White.copy(alpha = 0.3f)).padding(1.dp), // separa del fondo una portada oscura
            )
        }
        // Un instante: así no aparece el dibujo para cambiar enseguida.
        buscando -> Box(modifier.background(VINO))
        else -> DibujoCarpeta(obra, modifier)
    }
}
