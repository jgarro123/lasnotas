package io.github.jgarro123.lasnotas

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.Process
import android.util.Log
import io.github.jgarro123.lasnotas.almacen.AlmacenNotas
import io.github.jgarro123.lasnotas.almacen.CONTRATO
import io.github.jgarro123.lasnotas.almacen.ContenidoPagina
import io.github.jgarro123.lasnotas.almacen.EscaparateLector
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.locks.ReentrantLock

/**
 * Lo que MI lector puede leer: sus cuadernos, sus páginas y una imagen de cada una. Nada más, y nadie más:
 * se comprueba quién llama en cada consulta y en cada imagen. No permite cambiar nada.
 *
 * ```
 * /notas                        cuadernoId, estado, marca        extras: contrato, instalacionId, funciones
 * /notas/{cuadernoId}           paginaId, marca, escrita, estado
 * /notas/{cuadernoId}/enlaces   enlaceId, paginaId, izquierda, arriba, ancho, alto, estado, forma
 * /paginas/{paginaId}?ancho=…   la imagen, o FileNotFoundException("ocupada")
 * ```
 *
 * Mientras se escribe, las consultas lanzan IllegalStateException("ocupada"): una lista vacía parecería
 * que las notas se borraron.
 */
class ProveedorLector : ContentProvider() {
    private val dibujando = ReentrantLock()
    private val copias by lazy { CopiasImagen(File(context!!.cacheDir, "milector")) }

    override fun onCreate() = true

    override fun query(uri: Uri, columnas: Array<String>?, filtro: String?, valores: Array<String>?, orden: String?): Cursor {
        exigirMiLector()
        if (!Escritura.quieta) throw IllegalStateException(OCUPADA)
        val partes = uri.pathSegments
        return when {
            partes == listOf("notas") -> enOrden { almacen ->
                MatrixCursor(arrayOf("cuadernoId", "estado", "marca")).apply {
                    EscaparateLector(almacen).notas().forEach { addRow(arrayOf<Any>(it.cuadernoId, estado(it.enPapelera), it.marca)) }
                    extras = Bundle().apply {
                        putInt("contrato", CONTRATO)
                        putString("instalacionId", almacen.dispositivoId)
                        putString("funciones", FUNCIONES)
                    }
                }
            }
            partes.size == 2 && partes[0] == "notas" -> enOrden { almacen ->
                MatrixCursor(arrayOf("paginaId", "marca", "escrita", "estado")).apply {
                    EscaparateLector(almacen).hojas(partes[1]).forEach {
                        addRow(arrayOf<Any>(it.paginaId, it.marca, if (it.escrita) 1 else 0, estado(it.enPapelera)))
                    }
                }
            }
            partes.size == 3 && partes[0] == "notas" && partes[2] == "enlaces" -> enOrden { almacen ->
                MatrixCursor(arrayOf("enlaceId", "paginaId", "izquierda", "arriba", "ancho", "alto", "estado", "forma")).apply {
                    EscaparateLector(almacen).enlaces(partes[1]).forEach {
                        addRow(arrayOf<Any>(it.enlaceId, it.paginaId, it.izquierda, it.arriba, it.ancho, it.alto, estado(it.enPapelera), if (it.cuadro) "cuadro" else "cita"))
                    }
                }
            }
            else -> throw IllegalArgumentException("Consulta desconocida")
        }
    }

    override fun openFile(uri: Uri, modo: String): ParcelFileDescriptor {
        exigirMiLector()
        val partes = uri.pathSegments
        if (modo != "r" || partes.size != 2 || partes[0] != "paginas") throw FileNotFoundException("no disponible")
        val ancho = (uri.getQueryParameter("ancho")?.toIntOrNull() ?: ANCHO_INICIAL).coerceIn(ANCHOS)
        exigirCalma()
        // Una imagen a la vez: dos páginas llenas no deben competir por la memoria.
        if (!dibujando.tryLock(ESPERA_IMAGEN, TimeUnit.SECONDS)) throw ocupada()
        try {
            val (almacen, vista) = enOrden { it to EscaparateLector(it).pagina(partes[1]) }
            val (pagina, marca) = vista ?: throw FileNotFoundException("no disponible")
            val archivo = copias.obtener("$marca-$ancho.webp") { crear(almacen, pagina, ancho, it) }
            return ParcelFileDescriptor.open(archivo, ParcelFileDescriptor.MODE_READ_ONLY)
        } catch (e: FileNotFoundException) {
            throw e
        } catch (e: Exception) {
            Log.e("ProveedorLector", "No se pudo preparar la imagen", e)
            throw FileNotFoundException(if (e.message == OCUPADA) OCUPADA else "no disponible") // el único error que Android deja pasar entre apps
        } catch (e: OutOfMemoryError) {
            Log.e("ProveedorLector", "Sin memoria para la imagen", e)
            throw FileNotFoundException("no disponible")
        } finally {
            dibujando.unlock()
        }
    }

    private fun crear(almacen: AlmacenNotas, pagina: ContenidoPagina, ancho: Int, archivo: File) {
        val hilo = Process.myTid()
        val antes = Process.getThreadPriority(hilo)
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
        try {
            val mapa = dibujarPagina(almacen, pagina, ancho, ::exigirCalma)
            try {
                @Suppress("DEPRECATION") // el formato nuevo necesita Android 11
                val formato = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
                archivo.outputStream().use { if (!mapa.compress(formato, CALIDAD, it)) throw IOException("No se pudo comprimir la imagen.") }
            } finally {
                mapa.recycle()
            }
        } finally {
            Process.setThreadPriority(hilo, antes) // el hilo es compartido
        }
    }

    /** En el hilo de guardado: así ya está en el disco todo lo escrito hasta ahora. */
    private fun <R> enOrden(accion: (AlmacenNotas) -> R): R {
        val tarea = Disco.hilo.submit<R> { accion(Disco.abrir(context!!.applicationContext)) }
        try {
            return tarea.get(ESPERA_DISCO, TimeUnit.SECONDS)
        } catch (e: TimeoutException) {
            tarea.cancel(false)
            throw IllegalStateException(OCUPADA)
        } catch (e: ExecutionException) {
            Log.e("ProveedorLector", "Consulta fallida", e.cause)
            throw IllegalStateException("no disponible")
        }
    }

    private fun exigirMiLector() {
        if (!esMiLector(context!!, callingPackage)) throw SecurityException("Solo para MI lector")
    }

    /** El lápiz va primero: mientras se escribe, MI lector muestra la imagen anterior. */
    private fun exigirCalma() {
        if (!Escritura.quieta) throw ocupada()
    }

    private fun ocupada() = FileNotFoundException(OCUPADA)
    private fun estado(enPapelera: Boolean) = if (enPapelera) "papelera" else "activa"

    override fun getType(uri: Uri): String? = if (uri.pathSegments.firstOrNull() == "paginas") "image/webp" else null
    override fun insert(uri: Uri, valores: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun update(uri: Uri, valores: ContentValues?, filtro: String?, args: Array<String>?): Int = throw UnsupportedOperationException()
    override fun delete(uri: Uri, filtro: String?, args: Array<String>?): Int = throw UnsupportedOperationException()

    private companion object {
        const val OCUPADA = "ocupada"

        /** Lo añadido sin cambiar de contrato, separado por comas. */
        const val FUNCIONES = "enlaces,cita-completa,letra-cita,enlace-cuadro"
        const val ANCHO_INICIAL = 1600
        val ANCHOS = 200..2400
        const val CALIDAD = 85
        const val ESPERA_DISCO = 15L
        const val ESPERA_IMAGEN = 15L
    }
}

/** Las imágenes ya hechas. Se pueden borrar en cualquier momento: se vuelven a dibujar. */
class CopiasImagen(private val carpeta: File, private val maximo: Long = 40L * 1024 * 1024) {
    /** [crear] escribe en un archivo aparte: si se corta, no queda una imagen a medias. */
    fun obtener(nombre: String, crear: (File) -> Unit): File {
        val archivo = File(carpeta, nombre)
        if (archivo.exists()) {
            archivo.setLastModified(System.currentTimeMillis())
            return archivo
        }
        carpeta.mkdirs()
        val aMedias = File(carpeta, "nueva.tmp")
        try {
            crear(aMedias)
            if (!aMedias.renameTo(archivo)) throw IOException("No se pudo guardar la imagen.")
        } finally {
            aMedias.delete()
        }
        // Sobran las que hace más que no se piden. La recién hecha se queda siempre.
        var total = 0L
        carpeta.listFiles().orEmpty().sortedByDescending { if (it == archivo) Long.MAX_VALUE else it.lastModified() }.forEach {
            total += it.length()
            if (total > maximo && it != archivo) it.delete()
        }
        return archivo
    }
}
