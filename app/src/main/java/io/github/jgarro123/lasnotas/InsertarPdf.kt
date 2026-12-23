package io.github.jgarro123.lasnotas

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.Process
import android.util.Log
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.jgarro123.lasnotas.almacen.PdfPreparado
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors

/** Un PDF ya copiado, mientras se eligen sus páginas. Aquí y no en la pantalla, para que no se pierda al girar. */
class EleccionPdf(
    val nombre: String, val pdf: PdfPreparado, val cuadernoId: String, val tras: String,
    /** Cuántas páginas más admite el cuaderno. */
    val caben: Int,
) {
    /** Lo que se lee en el campo. Tocar una miniatura también lo cambia: hay una sola lista. */
    var texto by mutableStateOf("")

    /** Null si no se entiende lo escrito. */
    val elegidas by derivedStateOf { leerPaginas(texto, pdf.paginas) }

    fun alternar(numero: Int) {
        val ahora = elegidas.orEmpty().toSet()
        texto = escribirPaginas(if (numero in ahora) ahora - numero else ahora + numero)
    }
}

/** «5, 8-12» como números de página desde 1, en el orden escrito y sin repetir. Null si algo no se entiende. */
internal fun leerPaginas(texto: String, total: Int): List<Int>? {
    val salida = LinkedHashSet<Int>()
    for (parte in texto.split(',', ';').map { it.trim() }) {
        if (parte.isEmpty()) continue // se está escribiendo la siguiente
        val extremos = parte.split('-', '–').map { it.trim().toIntOrNull() ?: return null }
        if (extremos.size > 2 || extremos.any { it !in 1..total } || extremos.first() > extremos.last()) return null
        salida += extremos.first()..extremos.last()
    }
    return salida.toList()
}

/** Al revés: junta las seguidas. */
internal fun escribirPaginas(paginas: Set<Int>): String {
    val tramos = ArrayList<IntRange>()
    for (n in paginas.sorted()) {
        val ultimo = tramos.lastOrNull()
        if (ultimo != null && ultimo.last == n - 1) tramos[tramos.lastIndex] = ultimo.first..n else tramos += n..n
    }
    return tramos.joinToString(", ") { if (it.first == it.last) "${it.first}" else "${it.first}-${it.last}" }
}

/**
 * Las páginas de un PDF en pequeño. Las dibuja un solo hilo de prioridad baja, de una en una. Si una deja de
 * verse antes de su turno, no se dibuja. Hay que cerrarlo al terminar: suelta el hilo, el PDF y la memoria.
 */
class MiniaturasPdf(private val archivo: File) : Closeable {
    private val ejecutor = Executors.newSingleThreadExecutor { tarea ->
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            tarea.run()
        }, "miniaturas-pdf")
    }
    private val hilo = ejecutor.asCoroutineDispatcher()
    private var pdf: PdfRenderer? = null // solo lo toca [hilo]

    private val hechas = object : LruCache<Int, ImageBitmap>(MAXIMO) {
        override fun sizeOf(numero: Int, imagen: ImageBitmap) = imagen.width * imagen.height * 4
    }

    fun lista(numero: Int): ImageBitmap? = hechas[numero]

    /** [numero] desde 0. Null si no se puede dibujar. */
    suspend fun obtener(numero: Int): ImageBitmap? = hechas[numero] ?: withContext(hilo) {
        try {
            val abierto = pdf ?: abrirPdf(archivo).also { pdf = it }
            abierto.openPage(numero).use { pagina ->
                val escala = minOf(ANCHO.toFloat() / pagina.width, ALTO.toFloat() / pagina.height)
                val mapa = Bitmap.createBitmap(
                    (pagina.width * escala).toInt().coerceAtLeast(1), (pagina.height * escala).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888,
                )
                mapa.eraseColor(Color.WHITE)
                pagina.render(mapa, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                mapa.asImageBitmap().also { hechas.put(numero, it) }
            }
        } catch (e: IOException) {
            Log.w("Miniaturas", "No se pudo abrir el PDF", e)
            null
        } catch (e: RuntimeException) {
            Log.w("Miniaturas", "No se pudo dibujar la página", e)
            null
        } catch (e: OutOfMemoryError) {
            Log.w("Miniaturas", "Sin memoria para la miniatura", e)
            null
        }
    }

    override fun close() {
        ejecutor.execute {
            pdf?.close()
            hechas.evictAll()
        }
        ejecutor.shutdown() // termina la que esté a medias y ninguna más de las que se cancelaron
    }

    private companion object {
        const val ANCHO = 240
        const val ALTO = 340
        const val MAXIMO = 16 * 1024 * 1024
    }
}

/** El selector de archivos, el avance y la elección de páginas. Devuelve lo que abre el selector. */
@Composable
fun insertadorPdf(libreta: Libreta, pagina: Pagina): () -> Unit {
    val abrir = selectorPdf(libreta) { libreta.insertarPdf(it, pagina) }
    AvancePdf("Insertando PDF", libreta.insercionPdf)
    libreta.eleccionPdf?.let { eleccion ->
        ElegirPaginasPdf(eleccion, libreta::dejarEleccionPdf) { cuales -> libreta.insertarElegidas(eleccion, cuales, pagina) }
    }
    return abrir
}

private fun insertarEnLetras(n: Int) = if (n == 1) "Insertar 1 página" else "Insertar $n páginas"

/** [insertar] recibe los números desde 0. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ElegirPaginasPdf(eleccion: EleccionPdf, cancelar: () -> Unit, insertar: (List<Int>) -> Unit) = Dialog(
    onDismissRequest = cancelar,
    // Un toque fuera, con la mano o el lápiz, no debe perder lo elegido.
    properties = DialogProperties(dismissOnClickOutside = false, usePlatformDefaultWidth = false),
) {
    val total = eleccion.pdf.paginas
    val miniaturas = remember(eleccion) { MiniaturasPdf(eleccion.pdf.archivo) }
    DisposableEffect(miniaturas) { onDispose { miniaturas.close() } }
    val elegidas = eleccion.elegidas
    val marcadas = remember(elegidas) { elegidas.orEmpty().toSet() }
    val rejilla = rememberLazyGridState()

    Surface(Modifier.padding(16.dp).widthIn(max = 840.dp).fillMaxWidth().fillMaxHeight(0.92f), MaterialTheme.shapes.extraLarge) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Insertar PDF", style = MaterialTheme.typography.headlineSmall)
            Text(
                "${eleccion.nombre.ifBlank { "Documento" }} · ${paginasEnLetras(total)}",
                style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            OutlinedTextField(
                eleccion.texto, { eleccion.texto = it }, Modifier.fillMaxWidth(), singleLine = true, isError = elegidas == null,
                label = { Text("Páginas") }, placeholder = { Text("5, 8-12") },
                supportingText = {
                    Text(
                        when {
                            elegidas == null -> "Escribe números entre 1 y $total, como 5, 8-12."
                            total > eleccion.caben -> "En este cuaderno caben ${maxOf(0, eleccion.caben)} páginas más."
                            else -> "Toca las que quieras o escribe sus números."
                        },
                    )
                },
                trailingIcon = if (eleccion.texto.isEmpty()) null else { { BotonIcono(Iconos.Quitar, "Quitar la selección") { eleccion.texto = "" } } },
            )
            LazyVerticalGrid(
                GridCells.Adaptive(132.dp), Modifier.weight(1f).fillMaxWidth(), rejilla,
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(total, key = { it }) { i -> Miniatura(i, i + 1 in marcadas, miniaturas) { eleccion.alternar(i + 1) } }
            }
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                TextButton(cancelar) { Text("Cancelar") }
                OutlinedButton({ insertar(List(total) { it }) }, enabled = total <= eleccion.caben) { Text("Insertar todo ($total)") }
                Button({ insertar(marcadas.sorted().map { it - 1 }) }, enabled = marcadas.size in 1..eleccion.caben) {
                    Text(if (marcadas.isEmpty()) "Insertar páginas" else insertarEnLetras(marcadas.size))
                }
            }
        }
    }
    // Lleva a la última escrita: en un PDF largo es la forma rápida de llegar. Si ya se ve, no se mueve.
    LaunchedEffect(eleccion.texto) {
        val ir = (elegidas?.lastOrNull() ?: return@LaunchedEffect) - 1
        val vista = rejilla.layoutInfo.visibleItemsInfo
        if (vista.isNotEmpty() && vista.none { it.index == ir } && !rejilla.isScrollInProgress) rejilla.scrollToItem(ir)
    }
}

@Composable
private fun Miniatura(i: Int, elegida: Boolean, miniaturas: MiniaturasPdf, alternar: () -> Unit) {
    var imagen by remember(miniaturas, i) { mutableStateOf(miniaturas.lista(i)) }
    var fallo by remember(miniaturas, i) { mutableStateOf(false) }
    LaunchedEffect(miniaturas, i) {
        if (imagen == null) {
            imagen = miniaturas.obtener(i)
            fallo = imagen == null
        }
    }
    val forma = MaterialTheme.shapes.small
    val borde = if (elegida) Modifier.border(3.dp, ESMERALDA, forma) else Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, forma)
    Column(
        Modifier.toggleable(elegida, role = Role.Checkbox) { alternar() }.semantics { contentDescription = "Página ${i + 1}" },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.75f).then(borde).padding(6.dp), Alignment.Center) {
            imagen?.let { Image(it, null, Modifier.fillMaxSize()) }
            if (fallo) Text("No se puede ver", style = MaterialTheme.typography.bodySmall)
            if (elegida) {
                Icon(
                    Iconos.Hecho, null, Modifier.align(Alignment.TopEnd).size(24.dp).background(ESMERALDA, CircleShape).padding(3.dp),
                    tint = androidx.compose.ui.graphics.Color.White,
                )
            }
        }
        Text("${i + 1}", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall)
    }
}
