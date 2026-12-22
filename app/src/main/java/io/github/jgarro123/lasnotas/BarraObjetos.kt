package io.github.jgarro123.lasnotas

import android.content.Context
import android.net.Uri
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.jgarro123.lasnotas.almacen.AvanceImportacion
import io.github.jgarro123.lasnotas.almacen.ImagenRechazada
import io.github.jgarro123.lasnotas.almacen.ImagenRecibida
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

private val colores = listOf(
    "Azul oscuro" to 0xFF1B2440.toInt(),
    "Negro" to 0xFF000000.toInt(),
    "Gris" to 0xFF757575.toInt(),
    "Azul" to 0xFF1E66D0.toInt(),
    "Verde" to 0xFF2E8B57.toInt(),
    "Rojo" to 0xFFD32F2F.toInt(),
    "Morado" to 0xFF7E57C2.toInt(),
)
private const val TAMANO_INICIAL = 28f

/** Añadir imágenes y textos, y qué hacer con el elegido. */
@Composable
fun BarraObjetos(pagina: Pagina, libreta: Libreta) {
    // El selector de fotos de Android entrega solo la elegida: no hace falta ningún permiso.
    val selector = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        if (uri != null) libreta.insertarImagen(uri, pagina)
    }
    var nuevoTexto by rememberSaveable { mutableStateOf(false) }

    key(pagina.revision) { // los objetos no son estado de Compose: se releen con cada cambio
        val elegido = pagina.elegido
        val texto = elegido?.contenido as? Texto
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton({
                try {
                    selector.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
                } catch (_: android.content.ActivityNotFoundException) {
                    libreta.aviso = "Esta tablet no tiene un selector de fotos."
                }
            }) { Text("Añadir imagen") }
            OutlinedButton({ nuevoTexto = true }) { Text("Añadir texto") }
            if (elegido == null) {
                if (pagina.objetos.isNotEmpty()) Text("Toca una imagen o un texto para cambiarlo.", style = MaterialTheme.typography.bodySmall)
            } else {
                if (texto != null) {
                    TextButton({ pagina.editandoTexto = true }) { Text("Editar") }
                    TextButton({ pagina.cambiarTexto(elegido, texto.conTamano(1 / 1.15f)) }) { Text("Letra menor") }
                    TextButton({ pagina.cambiarTexto(elegido, texto.conTamano(1.15f)) }) { Text("Letra mayor") }
                    colores.forEach { (nombre, color) ->
                        MuestraColor(nombre, color, texto.color == color) { pagina.cambiarTexto(elegido, texto.copy(color = color)) }
                    }
                }
                if (pagina.objetos.size > 1) TextButton({ pagina.traerAlFrente(elegido) }) { Text("Traer al frente") }
                TextButton({ pagina.borrarObjeto(elegido) }) { Text("Borrar") }
            }
        }
        if (nuevoTexto) {
            DialogoTexto("", { nuevoTexto = false }) { escrito ->
                if (escrito.isNotBlank()) pagina.ponerTexto(Texto(escrito, TAMANO_INICIAL, colores.first().second))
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

private fun Texto.conTamano(factor: Float) = copy(tamano = (tamano * factor).coerceIn(Texto.TAMANOS))

@Composable
private fun MuestraColor(nombre: String, color: Int, elegido: Boolean, alTocar: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).selectable(elegido, role = Role.RadioButton, onClick = alTocar)
            .semantics { contentDescription = nombre },
        contentAlignment = Alignment.Center,
    ) {
        if (elegido) Box(Modifier.size(34.dp).border(3.dp, MaterialTheme.colorScheme.primary, CircleShape))
        Box(Modifier.size(24.dp).background(Color(color), CircleShape))
    }
}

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
