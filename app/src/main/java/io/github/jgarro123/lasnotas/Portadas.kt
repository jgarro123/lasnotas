package io.github.jgarro123.lasnotas

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Process
import android.util.Log
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import io.github.jgarro123.lasnotas.almacen.DIBUJO
import io.github.jgarro123.lasnotas.almacen.huella
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors

/**
 * La primera página de cada cuaderno, en pequeño. Se dibujan de una en una, sin prisa, y se guardan: solo se
 * repiten si la página cambia. Al abrir una hoja se deja lo que estuviera a medias.
 */
private object Portadas {
    private const val ANCHO = 480
    private const val MAXIMO = 24L * 1024 * 1024
    private val hilo = Executors.newSingleThreadExecutor { tarea ->
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            tarea.run()
        }, "portadas")
    }.asCoroutineDispatcher()

    /** Por página, con el nombre de su archivo: la anterior se ve hasta que está la nueva. */
    val hechas = LruCache<String, Pair<String, ImageBitmap>>(40)

    suspend fun obtener(contexto: Context, paginaId: String): ImageBitmap? = withContext(hilo) {
        try {
            // En el hilo de guardado: ya está en el disco todo lo escrito.
            val almacen = Disco.abrir(contexto)
            val nombre = Disco.hilo.submit<String?> {
                val p = almacen.biblioteca.paginas[paginaId] ?: return@submit null
                val fondo = p.fondo?.let { almacen.documento(it.documentoId) != null }
                val partes = listOf(DIBUJO, p.id, almacen.huellaPagina(p.id), almacen.biblioteca.papelDe(p), p.ancho, p.alto, p.fondo, fondo, p.imagenes.map { almacen.imagen(it) != null }) +
                    listOfNotNull(p.margen.takeUnless { it.esNada })
                huella(partes.joinToString("\n").toByteArray()).take(32) + ".webp"
            }.get() ?: return@withContext null
            hechas[paginaId]?.takeIf { it.first == nombre }?.let { return@withContext it.second }
            val archivo = CopiasImagen(File(contexto.cacheDir, "portadas"), MAXIMO).obtener(nombre) { destino ->
                val contenido = Disco.hilo.submit<_> { almacen.leerPagina(paginaId) }.get()
                val mapa = dibujarPagina(almacen, contenido, ANCHO) { ensureActive() }
                try {
                    @Suppress("DEPRECATION") // el formato nuevo necesita Android 11
                    val formato = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
                    destino.outputStream().use { if (!mapa.compress(formato, 85, it)) throw IOException("No se pudo comprimir la portada.") }
                } finally {
                    mapa.recycle()
                }
            }
            ensureActive()
            BitmapFactory.decodeFile(archivo.path)?.asImageBitmap()?.also { hechas.put(paginaId, nombre to it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ExecutionException) {
            Log.w("Portadas", "No se pudo leer la página", e)
            null
        } catch (e: Exception) {
            Log.w("Portadas", "No se pudo dibujar la portada", e)
            null
        } catch (e: OutOfMemoryError) {
            Log.w("Portadas", "Sin memoria para la portada", e)
            null
        }
    }
}

/** Null mientras se prepara, o si no se puede dibujar. [cambio]: lo que obliga a mirarla otra vez. */
@Composable
fun portadaDe(paginaId: String?, cambio: Any?): ImageBitmap? {
    if (paginaId == null) return null
    val contexto = LocalContext.current.applicationContext
    var portada by remember(paginaId) { mutableStateOf(Portadas.hechas[paginaId]?.second) }
    LaunchedEffect(paginaId, cambio) { Portadas.obtener(contexto, paginaId)?.let { portada = it } }
    return portada
}
