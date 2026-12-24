package io.github.jgarro123.lasnotas

import android.content.Context
import android.os.SystemClock
import android.util.Log
import io.github.jgarro123.lasnotas.almacen.AlmacenNotas
import io.github.jgarro123.lasnotas.almacen.hiloDeGuardado
import io.github.jgarro123.lasnotas.almacen.leerOCrearDispositivoId
import java.io.File

/**
 * Uno solo para toda la app, aunque Android cierre y vuelva a crear la pantalla: dos almacenes
 * abiertos a la vez sobre los mismos archivos se pisarían.
 */
object Disco {
    val hilo = hiloDeGuardado()
    private var almacen: AlmacenNotas? = null

    /** Siempre desde un hilo de fondo. Si falla, se reintenta la próxima vez. */
    @Synchronized
    fun abrir(contexto: Context): AlmacenNotas = almacen ?: run {
        LetrasCita.preparar(contexto.assets)
        val desde = SystemClock.elapsedRealtime()
        AlmacenNotas(
            File(contexto.filesDir, "notas"),
            leerOCrearDispositivoId(File(contexto.noBackupFilesDir, "dispositivo")),
            lectorPdf = LectorPdfAndroid,
            lectorImagen = LectorImagenAndroid,
        ).also {
            almacen = it
            Log.i("Disco", "Notas abiertas en ${SystemClock.elapsedRealtime() - desde} ms; ${it.biblioteca.paginas.size} hojas")
        }
    }
}
