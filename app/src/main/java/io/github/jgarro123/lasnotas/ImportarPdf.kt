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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.jgarro123.lasnotas.almacen.AlmacenNotas
import io.github.jgarro123.lasnotas.almacen.AvanceImportacion
import io.github.jgarro123.lasnotas.almacen.MAXIMO_BYTES
import io.github.jgarro123.lasnotas.almacen.PdfRechazado
import io.github.jgarro123.lasnotas.almacen.PdfRechazado.Motivo
import java.io.InputStream
import java.util.concurrent.atomic.AtomicReference

/**
 * Un trabajo con un PDF a la vez, en su propio hilo: un archivo que está en la nube puede tardar minutos en
 * llegar, y el hilo de guardado no puede quedarse esperando.
 */
class ImportacionPdf(private val contexto: Context) {
    sealed interface Resultado<out T> {
        class Listo<T>(val valor: T) : Resultado<T>
        class Fallido(val mensaje: String) : Resultado<Nothing>
        data object Cancelado : Resultado<Nothing>
    }

    /** Qué está haciendo, o null si no hay ninguna en marcha. */
    var paso by mutableStateOf<String?>(null)
        private set
    private var actual: Intento<*>? = null
    private val principal = Handler(Looper.getMainLooper())

    private enum class Estado { EN_MARCHA, CANCELADO, GUARDANDO }

    private inner class Intento<T>(val alTerminar: (Resultado<T>) -> Unit) : AvanceImportacion() {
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

    /**
     * [trabajo] se hace en otro hilo y debe llamar a `confirmar` antes de dejar algo hecho: hasta entonces se
     * puede cancelar. [alTerminar] llega en el hilo de la interfaz.
     */
    fun <T> empezar(alTerminar: (Resultado<T>) -> Unit, trabajo: (AlmacenNotas, AvanceImportacion, CancellationSignal) -> T) {
        val intento = Intento(alTerminar)
        actual = intento
        paso = "Un momento…"
        Thread({
            val resultado = try {
                Resultado.Listo(trabajo(Disco.abrir(contexto), intento, intento.senal))
            } catch (e: PdfRechazado) {
                Log.w("Importar", "PDF rechazado: ${e.motivo}", e)
                Resultado.Fallido(e.motivo.mensaje)
            } catch (e: Exception) {
                Log.e("Importar", "Importación fallida", e)
                Resultado.Fallido("No se pudo importar el PDF. ${e.message.orEmpty()}".trim())
            }
            principal.post { terminar(intento, resultado) }
        }, "importar-pdf").apply { priority = Thread.MIN_PRIORITY }.start()
    }

    /** Libera la pantalla enseguida; la copia a medias la borra el otro hilo en cuanto se entera. */
    fun cancelar() {
        val intento = actual ?: return
        if (!intento.estado.compareAndSet(Estado.EN_MARCHA, Estado.CANCELADO)) return // ya se está guardando
        intento.senal.cancel()
        abandonar(intento)
    }

    private fun <T> abandonar(intento: Intento<T>) = terminar(intento, Resultado.Cancelado)

    private fun <T> terminar(intento: Intento<T>, resultado: Resultado<T>) {
        if (actual !== intento) return
        actual = null
        paso = null
        intento.alTerminar(resultado)
    }

    /** Abre el archivo elegido y se lo da a [usar] con su nombre, sin «.pdf». */
    fun <R> leer(uri: Uri, senal: CancellationSignal, usar: (nombre: String, entrada: InputStream) -> R): R {
        val fuente = contexto.contentResolver
        // La app que entrega el archivo puede fallar de cualquier manera.
        val abierto = try {
            fuente.openAssetFileDescriptor(uri, "r", senal)
        } catch (e: Exception) {
            throw PdfRechazado(Motivo.NO_SE_LEE, e)
        } ?: throw PdfRechazado(Motivo.NO_SE_LEE)
        return abierto.use {
            if (it.length > MAXIMO_BYTES) throw PdfRechazado(Motivo.ENORME)
            it.createInputStream().use { entrada -> usar(nombre(fuente, uri), entrada) }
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

/** Crear un cuaderno con un PDF, desde el inicio. Devuelve lo que abre el selector. */
@Composable
fun importadorPdf(libreta: Libreta, pagina: Pagina): () -> Unit {
    AvancePdf("Importando PDF", libreta.importacion)
    return selectorPdf(libreta) { libreta.importarPdf(it, pagina) }
}

@Composable
internal fun AvancePdf(titulo: String, importacion: ImportacionPdf) {
    importacion.paso?.let { paso ->
        AlertDialog(
            onDismissRequest = {}, // solo se cancela a propósito
            title = { Text(titulo) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(paso)
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            },
            confirmButton = { TextButton(importacion::cancelar) { Text("Cancelar") } },
        )
    }
}

/** El selector de archivos de Android: no hace falta permiso de almacenamiento. */
@Composable
internal fun selectorPdf(libreta: Libreta, alElegir: (Uri) -> Unit): () -> Unit {
    val selector = rememberLauncherForActivityResult(OpenDocument()) { uri -> if (uri != null) alElegir(uri) }
    return {
        try {
            selector.launch(arrayOf("application/pdf"))
        } catch (_: android.content.ActivityNotFoundException) {
            libreta.aviso = "Esta tablet no tiene un selector de archivos."
        }
    }
}
