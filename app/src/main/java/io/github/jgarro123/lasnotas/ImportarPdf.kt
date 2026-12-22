package io.github.jgarro123.lasnotas

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.OpenableColumns
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.jgarro123.lasnotas.almacen.AvanceImportacion
import io.github.jgarro123.lasnotas.almacen.MAXIMO_BYTES
import io.github.jgarro123.lasnotas.almacen.PdfRechazado
import io.github.jgarro123.lasnotas.almacen.PdfRechazado.Motivo
import java.util.concurrent.atomic.AtomicReference

/**
 * Una importación a la vez, en su propio hilo: un archivo que está en la nube puede tardar minutos en
 * llegar, y el hilo de guardado no puede quedarse esperando.
 */
class ImportacionPdf(private val contexto: Context) {
    sealed interface Resultado {
        class Lista(val cuadernoId: String) : Resultado
        class Fallida(val mensaje: String) : Resultado
        data object Cancelada : Resultado
    }

    /** Qué está haciendo, o null si no hay ninguna en marcha. */
    var paso by mutableStateOf<String?>(null)
        private set
    private var actual: Intento? = null
    private val principal = Handler(Looper.getMainLooper())

    private enum class Estado { EN_MARCHA, CANCELADO, GUARDANDO }

    private inner class Intento(val alTerminar: (Resultado) -> Unit) : AvanceImportacion() {
        val estado = AtomicReference(Estado.EN_MARCHA)
        val senal = CancellationSignal()
        private var ultimo = 0L

        override fun alCopiar(bytes: Long) = informar { "Copiando el archivo… ${bytes / 1_000_000} MB" }
        override fun alMedir(hechas: Int, total: Int) = informar { "Preparando la página ${hechas + 1} de $total…" }

        override fun confirmar() {
            if (!estado.compareAndSet(Estado.EN_MARCHA, Estado.GUARDANDO)) throw PdfRechazado(Motivo.CANCELADA)
        }

        private fun informar(texto: () -> String) {
            if (estado.get() == Estado.CANCELADO) throw PdfRechazado(Motivo.CANCELADA)
            val ahora = SystemClock.uptimeMillis()
            if (ahora - ultimo < 100) return
            ultimo = ahora
            val mensaje = texto()
            principal.post { if (actual === this) paso = mensaje }
        }
    }

    /** [alTerminar] llega en el hilo de la interfaz. */
    fun empezar(uri: Uri, en: String?, alTerminar: (Resultado) -> Unit) {
        val intento = Intento(alTerminar)
        actual = intento
        paso = "Abriendo el archivo…"
        Thread({
            val resultado = try {
                Resultado.Lista(importar(uri, en, intento))
            } catch (e: PdfRechazado) {
                Log.w("Importar", "PDF rechazado: ${e.motivo}", e)
                Resultado.Fallida(e.motivo.mensaje)
            } catch (e: Exception) {
                Log.e("Importar", "Importación fallida", e)
                Resultado.Fallida("No se pudo importar el PDF. ${e.message.orEmpty()}".trim())
            }
            principal.post { terminar(intento, resultado) }
        }, "importar-pdf").apply { priority = Thread.MIN_PRIORITY }.start()
    }

    /** Libera la pantalla enseguida; la copia a medias la borra el otro hilo en cuanto se entera. */
    fun cancelar() {
        val intento = actual ?: return
        if (!intento.estado.compareAndSet(Estado.EN_MARCHA, Estado.CANCELADO)) return // ya se está guardando
        intento.senal.cancel()
        terminar(intento, Resultado.Cancelada)
    }

    private fun terminar(intento: Intento, resultado: Resultado) {
        if (actual !== intento) return
        actual = null
        paso = null
        intento.alTerminar(resultado)
    }

    private fun importar(uri: Uri, en: String?, intento: Intento): String {
        val almacen = Disco.abrir(contexto)
        val fuente = contexto.contentResolver
        // La app que entrega el archivo puede fallar de cualquier manera.
        val abierto = try {
            fuente.openAssetFileDescriptor(uri, "r", intento.senal)
        } catch (e: Exception) {
            throw PdfRechazado(Motivo.NO_SE_LEE, e)
        } ?: throw PdfRechazado(Motivo.NO_SE_LEE)
        return abierto.use {
            if (it.length > MAXIMO_BYTES) throw PdfRechazado(Motivo.ENORME)
            it.createInputStream().use { entrada -> almacen.importarPdf(nombre(fuente, uri), en, entrada, intento).id }
        }
    }

    private fun nombre(fuente: ContentResolver, uri: Uri): String = try {
        fuente.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    } catch (e: Exception) {
        Log.w("Importar", "Sin nombre", e)
        null
    }.orEmpty().trim().replace(Regex("\\.pdf$", RegexOption.IGNORE_CASE), "")
}

/** El botón, con el selector de archivos de Android: no hace falta permiso de almacenamiento. */
@Composable
fun BotonImportarPdf(libreta: Libreta, pagina: Pagina) {
    val selector = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) libreta.importarPdf(uri, pagina)
    }
    OutlinedButton({
        try {
            selector.launch(arrayOf("application/pdf"))
        } catch (_: android.content.ActivityNotFoundException) {
            libreta.aviso = "Esta tablet no tiene un selector de archivos."
        }
    }) { Text("Importar PDF") }

    libreta.importacion.paso?.let { paso ->
        AlertDialog(
            onDismissRequest = {}, // solo se cancela a propósito
            title = { Text("Importando PDF") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(paso)
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            },
            confirmButton = { TextButton(libreta.importacion::cancelar) { Text("Cancelar") } },
        )
    }
}
