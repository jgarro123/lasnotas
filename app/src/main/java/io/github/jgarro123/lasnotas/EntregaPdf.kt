package io.github.jgarro123.lasnotas

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.compose.runtime.snapshotFlow
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import java.io.File
import kotlinx.coroutines.launch

/** Da acceso a otras apps, archivo por archivo, a los PDF recién exportados (ver xml/exportados). */
class ProveedorPdf : FileProvider()

/**
 * Abre el menú de compartir o el selector de archivos cuando el PDF está listo. Se crea con la
 * actividad: así Android puede devolverle el destino elegido aunque la haya cerrado entretanto.
 */
class EntregaPdf(private val actividad: ComponentActivity, private val exportacion: () -> Exportacion) {
    private val destino = actividad.registerForActivityResult(CreateDocument("application/pdf")) {
        exportacion().guardarEn(it)
    }

    fun observar() {
        actividad.lifecycleScope.launch {
            actividad.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                snapshotFlow { exportacion().listo }.collect { if (it != null) entregar() }
            }
        }
    }

    private fun entregar() {
        val pdf = exportacion().entregar() ?: return
        try {
            if (pdf.compartir) compartir(pdf.archivo) else destino.launch(pdf.archivo.name)
        } catch (_: ActivityNotFoundException) {
            exportacion().avisar("Esta tablet no tiene una app para elegir dónde guardar el PDF. Prueba con Compartir.")
        }
    }

    private fun compartir(archivo: File) {
        val uri = FileProvider.getUriForFile(actividad, "${BuildConfig.APPLICATION_ID}.exportados", archivo)
        val envio = Intent(Intent.ACTION_SEND)
            .setType("application/pdf")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // El permiso de lectura viaja con esto, y solo para la app que elija el usuario.
        envio.clipData = ClipData.newRawUri(archivo.name, uri)
        actividad.startActivity(Intent.createChooser(envio, null))
    }
}
