package io.github.jgarro123.lasnotas

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import io.github.jgarro123.lasnotas.almacen.AvancePaquete
import io.github.jgarro123.lasnotas.almacen.Biblioteca
import io.github.jgarro123.lasnotas.almacen.ImportadorPaquete
import io.github.jgarro123.lasnotas.almacen.PaqueteRechazado
import io.github.jgarro123.lasnotas.almacen.ResumenPaquete

/**
 * Importa un paquete de cuadernos en un hilo propio, sin ocupar la libreta: mientras tanto se puede escribir. Con
 * el lápiz en marcha, espera. Se recuerda qué archivo era hasta terminar, para seguir otro día.
 *
 * Una sola para toda la app: Android puede cerrar la pantalla y volver a crearla con el hilo aún en marcha, y dos a la
 * vez se borrarían lo que cada una tiene preparado. La pantalla nueva se engancha a la que hay con [casa].
 */
class ImportacionNotas private constructor(private val contexto: Context) {
    /** La pantalla que está viendo los cuadernos. */
    interface Casa {
        fun recibir(biblioteca: Biblioteca)

        /** Se llama desde el hilo que importa. */
        fun abierto(): String?
    }

    @Volatile
    var casa: Casa? = null
    class Marcha(val texto: String, val parte: Float?)

    /** Null si no hay ninguna en marcha. */
    var marcha by mutableStateOf<Marcha?>(null)
        private set
    var resumen by mutableStateOf<ResumenPaquete?>(null)
    var error by mutableStateOf<String?>(null)

    /** Se cortó antes de terminar. */
    var sinTerminar by mutableStateOf(false)
        private set

    private val preferencias = contexto.getSharedPreferences("paquete", Context.MODE_PRIVATE)
    private val principal = Handler(Looper.getMainLooper())

    @Volatile
    private var senal: CancellationSignal? = null

    init {
        sinTerminar = preferencias.contains(ARCHIVO)
    }

    fun empezar(uri: Uri) {
        if (marcha != null) return
        olvidar()
        try {
            contexto.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (e: SecurityException) {
            Log.w("Paquete", "Si se corta habrá que volver a elegir el archivo", e)
        }
        preferencias.edit().putString(ARCHIVO, uri.toString()).apply()
        trabajar(uri)
    }

    fun seguir() {
        val uri = preferencias.getString(ARCHIVO, null)?.toUri() ?: return olvidar()
        if (marcha == null) trabajar(uri)
    }

    /** Lo ya importado se queda. */
    fun cancelar() {
        senal?.cancel()
    }

    fun olvidar() {
        val anterior = preferencias.getString(ARCHIVO, null)
        preferencias.edit().remove(ARCHIVO).apply()
        sinTerminar = false
        if (anterior != null) try {
            contexto.contentResolver.releasePersistableUriPermission(anterior.toUri(), Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) {
        }
    }

    private fun trabajar(uri: Uri) {
        val propia = CancellationSignal()
        senal = propia
        marcha = Marcha("Leyendo el paquete…", null)
        Thread({
            val resultado = try {
                Result.success(importar(uri, propia))
            } catch (e: Exception) {
                Log.e("Paquete", "Importación fallida", e)
                Result.failure(e)
            } catch (e: OutOfMemoryError) {
                Result.failure(IllegalStateException("Una hoja es demasiado grande para la memoria de esta tablet.", e))
            }
            principal.post {
                senal = null
                marcha = null
                resultado.onSuccess {
                    if (it.interrumpido == null) olvidar() else sinTerminar = true
                    resumen = it
                }.onFailure {
                    if (it is PaqueteRechazado) olvidar() else sinTerminar = true
                    error = (it.message ?: "No se pudo importar.") + if (it is PaqueteRechazado) "" else " Lo que ya entró sigue ahí."
                }
            }
        }, "importar-notas").apply { priority = Thread.MIN_PRIORITY }.start()
    }

    private fun importar(uri: Uri, senal: CancellationSignal): ResumenPaquete {
        val abierto = try {
            contexto.contentResolver.openAssetFileDescriptor(uri, "r", senal)
        } catch (e: Exception) { // la app que lo entrega puede fallar de cualquier manera
            throw PaqueteRechazado("No se pudo abrir el paquete. Vuelve a elegirlo.", e)
        } ?: throw PaqueteRechazado("No se pudo abrir el paquete. Vuelve a elegirlo.")
        return abierto.use { a -> a.createInputStream().use { ImportadorPaquete(Disco.abrir(contexto), Avance(senal)).importar(it) } }
    }

    private inner class Avance(private val senal: CancellationSignal) : AvancePaquete {
        private var ultimo = 0L

        override fun cancelar(): Boolean {
            while (!senal.isCanceled && !Escritura.quieta) SystemClock.sleep(300)
            return senal.isCanceled
        }

        // Antes de que entre ninguno: así Drive no puede empezar a subirlos por su cuenta.
        override fun alEmpezar(nuevos: Set<String>) = Drive.retener(nuevos)

        override fun alAvanzar(bytes: Long, total: Long, cuadernos: Int) {
            val ahora = SystemClock.uptimeMillis()
            if (ahora - ultimo < 200) return
            ultimo = ahora
            val texto = "$cuadernos cuadernos listos · ${bytes / 1_000_000} de ${total / 1_000_000} MB"
            principal.post { if (marcha != null) marcha = Marcha(texto, if (total > 0) bytes.toFloat() / total else null) }
        }

        override fun alGuardar(biblioteca: Biblioteca, milisegundos: Long) {
            Log.i("Paquete", "Tanda guardada en $milisegundos ms; ${biblioteca.paginas.size} hojas en total")
            principal.post { casa?.recibir(biblioteca) }
        }

        override fun enUso(cuadernoId: String) = casa?.abierto() == cuadernoId
    }

    companion object {
        private const val ARCHIVO = "archivo"

        @SuppressLint("StaticFieldLeak") // guarda el contexto de la app, que dura lo mismo que ella
        private var unica: ImportacionNotas? = null

        @Synchronized
        fun de(contexto: Context) = unica ?: ImportacionNotas(contexto.applicationContext).also { unica = it }
    }
}

/** Devuelve lo que abre el selector de archivos. */
@Composable
fun selectorDeNotas(libreta: Libreta): () -> Unit {
    val selector = rememberLauncherForActivityResult(OpenDocument()) { uri -> if (uri != null) libreta.paquete.empezar(uri) }
    return {
        try {
            // Cada app de archivos llama a un ZIP de una forma. Si no es un paquete, se dice al abrirlo.
            selector.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
        } catch (_: android.content.ActivityNotFoundException) {
            libreta.aviso = "Esta tablet no tiene un selector de archivos."
        }
    }
}

/** En los cuadernos, mientras se importa o si quedó a medias. */
@Composable
fun AvisoImportacion(importacion: ImportacionNotas) {
    val marcha = importacion.marcha
    if (marcha == null && !importacion.sinTerminar) return
    Card(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (marcha != null) {
                val vista = LocalView.current
                DisposableEffect(vista) {
                    vista.keepScreenOn = true
                    onDispose { vista.keepScreenOn = false }
                }
                Text("Importando notas", style = MaterialTheme.typography.titleMedium)
                Text(marcha.texto)
                if (marcha.parte == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                else LinearProgressIndicator({ marcha.parte }, Modifier.fillMaxWidth())
                Text("Puedes seguir usando la app, pero no la cierres. Si se corta, sigue donde iba.", style = MaterialTheme.typography.bodyMedium)
                TextButton(importacion::cancelar) { Text("Dejarlo por ahora") }
            } else {
                Text("Quedó una importación sin terminar", style = MaterialTheme.typography.titleMedium)
                Text("Lo que ya entró está completo. No borres el paquete todavía.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(importacion::seguir) { Text("Seguir") }
                    TextButton(importacion::olvidar) { Text("No seguir") }
                }
            }
        }
    }
}

@Composable
fun ResultadoImportacion(importacion: ImportacionNotas, biblioteca: Biblioteca?) {
    importacion.error?.let {
        AlertDialog(
            onDismissRequest = { importacion.error = null },
            title = { Text("No se pudo importar") },
            text = { Text(it) },
            confirmButton = { TextButton({ importacion.error = null }) { Text("Cerrar") } },
        )
    }
    val resumen = importacion.resumen ?: return
    val cerrar = { importacion.resumen = null }
    AlertDialog(
        onDismissRequest = {}, // es el único sitio donde se dice qué faltó
        title = { Text(if (resumen.completo) "Está todo" else if (resumen.interrumpido != null) "Quedó a medias" else "Faltó algo") },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                enPalabras(resumen).forEach { Text(it) }
                if (Drive.correo != null && biblioteca?.intactos(Drive.retenidos).orEmpty().isNotEmpty()) Text("Todavía no se copian a Drive. Cuando quieras, ábrelo arriba y toca «Subir los importados».")
            }
        },
        confirmButton = { TextButton(cerrar) { Text("Entendido") } },
    )
}

internal fun enPalabras(r: ResumenPaquete): List<String> = buildList {
    r.interrumpido?.let(::add)
    add("Cuadernos: ${r.completos} de ${r.cuadernos}.\nHojas: ${r.hojasPresentes} de ${r.hojas}.\nTrazos: ${r.trazosPresentes} de ${r.trazos}.")
    if (r.nuevos < r.completos) add("Nuevos: ${r.nuevos}. Los demás ya estaban y no se duplicaron.")
    if (r.renovadas > 0) add(if (r.renovadas == 1) "1 hoja se puso al día o se repuso." else "${r.renovadas} hojas se pusieron al día o se repusieron.")
    fun lista(titulo: String, nombres: List<String>) {
        if (nombres.isEmpty()) return
        val mas = nombres.size - EN_LISTA
        add("$titulo\n" + nombres.take(EN_LISTA).joinToString("\n") { "· $it" } + if (mas > 0) "\n· y $mas más" else "")
    }
    lista("No se tocaron las hojas que cambiaste aquí, en:", r.editados)
    lista("Siguen en la papelera:", r.enPapelera)
    lista("No entraron:", r.fallidos)
    lista("Conviene mirar:", r.avisos)
}

private const val EN_LISTA = 20
