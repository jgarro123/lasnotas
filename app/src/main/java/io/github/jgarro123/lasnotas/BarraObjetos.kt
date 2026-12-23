package io.github.jgarro123.lasnotas

import android.content.Context
import android.net.Uri
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import io.github.jgarro123.lasnotas.almacen.AvanceImportacion
import io.github.jgarro123.lasnotas.almacen.ImagenRechazada
import io.github.jgarro123.lasnotas.almacen.ImagenRecibida
import io.github.jgarro123.lasnotas.almacen.Papel
import io.github.jgarro123.lasnotas.almacen.PdfRechazado
import io.github.jgarro123.lasnotas.almacen.Texto

/**
 * Copia una imagen en su propio hilo: si está en la nube puede tardar, y el hilo de guardado no puede
 * quedarse esperando. Una a la vez.
 */
class InsercionImagen(private val contexto: Context) {
    private class Intento {
        val senal = CancellationSignal()
    }

    private var actual by mutableStateOf<Intento?>(null)
    private var alTerminar: (ImagenRecibida?, String?) -> Unit = { _, _ -> }
    private val principal = Handler(Looper.getMainLooper())
    val enMarcha get() = actual != null

    /** [alTerminar] llega en el hilo de la interfaz con la imagen, con un error, o sin nada si se canceló. */
    fun empezar(uri: Uri, alTerminar: (imagen: ImagenRecibida?, error: String?) -> Unit) {
        val intento = Intento()
        actual = intento
        this.alTerminar = alTerminar
        Thread({
            var imagen: ImagenRecibida? = null
            var error: String? = null
            try {
                imagen = copiar(uri, intento)
            } catch (e: ImagenRechazada) {
                Log.w("Imagenes", "Imagen rechazada: ${e.motivo}", e)
                error = e.motivo.mensaje
            } catch (e: Exception) {
                Log.e("Imagenes", "Inserción fallida", e)
                error = "No se pudo insertar la imagen. ${e.message.orEmpty()}".trim()
            }
            principal.post {
                if (actual === intento) terminar(imagen, error)
                else if (actual == null) imagen?.let(::descartar) // se canceló cuando ya estaba copiada
            }
        }, "insertar-imagen").apply { priority = Thread.MIN_PRIORITY }.start()
    }

    /** Libera la pantalla enseguida; la copia a medias la borra el otro hilo en cuanto se entera. */
    fun cancelar() {
        val intento = actual ?: return
        intento.senal.cancel()
        terminar(null, null)
    }

    fun descartar(imagen: ImagenRecibida) = Disco.hilo.execute { Disco.abrir(contexto).descartarImagen(imagen.archivo) }

    private fun terminar(imagen: ImagenRecibida?, error: String?) {
        actual = null
        alTerminar(imagen, error)
    }

    private fun copiar(uri: Uri, intento: Intento): ImagenRecibida {
        val almacen = Disco.abrir(contexto)
        // La app que entrega la imagen puede fallar de cualquier manera.
        val abierta = try {
            contexto.contentResolver.openAssetFileDescriptor(uri, "r", intento.senal)
        } catch (e: Exception) {
            throw ImagenRechazada(ImagenRechazada.Motivo.NO_SE_LEE, e)
        } ?: throw ImagenRechazada(ImagenRechazada.Motivo.NO_SE_LEE)
        val avance = object : AvanceImportacion() {
            override fun alCopiar(bytes: Long) = confirmar()
            override fun confirmar() {
                if (intento.senal.isCanceled) throw PdfRechazado(PdfRechazado.Motivo.CANCELADA)
            }
        }
        return abierta.use { archivo -> archivo.createInputStream().use { almacen.recibirImagen(it, avance) } }
    }
}

private const val TAMANO_INICIAL = 28f

/** El diálogo para escribir un texto y el aviso de que se está copiando una imagen. */
@Composable
fun DialogosObjetos(pagina: Pagina, libreta: Libreta) {
    // Los objetos no son estado de Compose: se releen con cada cambio, pero solo con un texto abierto. Al
    // escribir a mano esto no se entera de nada.
    if (pagina.nuevoTexto || pagina.editandoTexto) key(pagina.revision) {
        val elegido = pagina.elegido
        val texto = elegido?.contenido as? Texto
        if (pagina.nuevoTexto) {
            DialogoTexto("", { pagina.nuevoTexto = false }) { escrito ->
                // En una hoja oscura empieza en blanco: con el de siempre no se vería.
                val color = if (esOscura(pagina.hoja?.colorHoja ?: Papel.BLANCO)) Papel.BLANCO else coloresPincel.first().second
                if (escrito.isNotBlank()) pagina.ponerTexto(Texto(escrito, TAMANO_INICIAL, color))
            }
        }
        if (pagina.editandoTexto && elegido != null && texto != null) {
            DialogoTexto(texto.texto, { pagina.editandoTexto = false }) { pagina.cambiarTexto(elegido, texto.copy(texto = it)) }
        }
    }
    if (libreta.insercion.enMarcha) {
        AlertDialog(
            onDismissRequest = {}, // solo se cancela a propósito
            title = { Text("Añadiendo imagen") },
            text = { LinearProgressIndicator(Modifier.fillMaxWidth()) },
            confirmButton = { TextButton(libreta.insercion::cancelar) { Text("Cancelar") } },
        )
    }
}

internal fun Texto.conTamano(factor: Float) = copy(tamano = (tamano * factor).coerceIn(Texto.TAMANOS))

/** Escribir o corregir un texto con el teclado. Lo escrito resiste un giro de la tableta. */
@Composable
private fun DialogoTexto(inicial: String, cerrar: () -> Unit, aceptar: (String) -> Unit) {
    var texto by rememberSaveable { mutableStateOf(inicial) }
    val foco = remember { FocusRequester() }
    LaunchedEffect(Unit) { foco.requestFocus() }
    AlertDialog(
        onDismissRequest = {}, // tocar fuera por descuido no debe perder lo escrito
        title = { Text("Texto") },
        text = {
            OutlinedTextField(
                texto, { texto = it.take(MAXIMO_TEXTO) },
                Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 320.dp).focusRequester(foco),
            )
        },
        confirmButton = {
            TextButton({
                cerrar()
                aceptar(texto.trimEnd())
            }) { Text("Aceptar") }
        },
        dismissButton = { TextButton(cerrar) { Text("Cancelar") } },
    )
}

/** Más de una hoja llena de letra pequeña. */
private const val MAXIMO_TEXTO = 5000
