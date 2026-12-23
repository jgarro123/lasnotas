package io.github.jgarro123.lasnotas

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.provider.DocumentsContract
import android.util.Log
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import io.github.jgarro123.lasnotas.almacen.AlmacenNotas
import io.github.jgarro123.lasnotas.almacen.Biblioteca
import io.github.jgarro123.lasnotas.almacen.ContenidoPagina
import io.github.jgarro123.lasnotas.almacen.PaginaGuardada
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

sealed interface EstadoExportar {
    /** Falta elegir qué páginas. [actual] es la posición de la página abierta, desde 1. */
    class Elegir(
        val cuaderno: String,
        val paginas: List<PaginaGuardada>,
        val actual: Int?,
        /** Las que pueden tener algo sin guardar. */
        val hojas: List<Hoja<*>>,
    ) : EstadoExportar

    /** [total] es null al copiar el archivo a su destino, que no se cuenta por páginas. */
    class Trabajando(val total: Int?) : EstadoExportar
    class Aviso(val texto: String) : EstadoExportar
}

class PdfListo(val archivo: File, val compartir: Boolean)

/**
 * Exportar a PDF, de principio a fin. El PDF se crea completo en la caché y solo entonces se
 * comparte o se copia a donde elija el usuario: un fallo a mitad no deja nada que parezca bueno.
 */
class Exportacion(app: Application, private val guardado: SavedStateHandle) : AndroidViewModel(app) {
    private val archivos = ArchivosExportados(File(app.cacheDir, "exportar"))
    private val principal = Handler(Looper.getMainLooper())
    private var tarea: Job? = null

    /** Null si no se está exportando nada. Solo se cambia en el hilo de la interfaz. */
    var estado by mutableStateOf<EstadoExportar?>(null)
        private set
    var hechas by mutableIntStateOf(0)
        private set

    /** Espera a que la app esté a la vista: Android no deja abrir otra pantalla desde el fondo. */
    var listo by mutableStateOf<PdfListo?>(null)
        private set

    init {
        viewModelScope.launch(Dispatchers.IO) { archivos.limpiar() }
    }

    /** [hoja]: la página abierta, si la hay. [cargadas]: las que pueden tener algo sin guardar. */
    fun elegir(biblioteca: Biblioteca?, cuadernoId: String?, hoja: Hoja<*>? = null, cargadas: Collection<Hoja<*>> = listOfNotNull(hoja)) {
        val cuaderno = biblioteca?.cuadernos?.get(cuadernoId) ?: return
        val paginas = biblioteca.paginasDe(cuaderno.id)
        val actual = paginas.indexOfFirst { it.id == hoja?.paginaId } + 1
        estado = if (paginas.isEmpty()) EstadoExportar.Aviso("Este cuaderno no tiene páginas.")
        else EstadoExportar.Elegir(cuaderno.nombre, paginas, actual.takeIf { it > 0 }, cargadas.toList())
    }

    fun exportar(paginas: IntRange, compartir: Boolean) {
        val pedido = estado as? EstadoExportar.Elegir ?: return
        trabajar(paginas.count()) {
            guardar(pedido.hojas)
            val archivo = enSegundoPlano { comprobar -> crear(pedido, paginas, comprobar) }
            listo = PdfListo(archivo, compartir)
        }
    }

    fun cancelar() {
        tarea?.cancel()
        estado = null
    }

    /** Lo recoge la pantalla para compartirlo o preguntar dónde guardarlo. */
    fun entregar(): PdfListo? = listo.also {
        listo = null
        // Se anota porque Android puede cerrar la app mientras se elige el destino.
        if (it != null && !it.compartir) guardado[PENDIENTE] = it.archivo.path
    }

    /** Llega del selector de archivos: null si el usuario no eligió destino. */
    fun guardarEn(destino: Uri?) {
        val origen = guardado.remove<String>(PENDIENTE)?.let(::File)
        if (destino == null) {
            origen?.let(archivos::borrar)
            return
        }
        trabajar(null) {
            enSegundoPlano { comprobar -> copiarA(destino, origen, comprobar) }
            Toast.makeText(getApplication(), "PDF guardado", Toast.LENGTH_LONG).show()
        }
    }

    fun avisar(texto: String) {
        guardado.remove<String>(PENDIENTE)?.let { archivos.borrar(File(it)) }
        estado = EstadoExportar.Aviso(texto)
    }

    private fun trabajar(total: Int?, accion: suspend () -> Unit) {
        hechas = 0
        estado = EstadoExportar.Trabajando(total)
        tarea = viewModelScope.launch {
            estado = try {
                accion()
                null
            } catch (e: CancellationException) {
                throw e // quien canceló ya cambió el estado
            } catch (e: Exception) {
                Log.e("Exportacion", "No se pudo exportar", e)
                EstadoExportar.Aviso(mensajeDeFallo(e))
            }
        }
    }

    /** Lo último escrito tiene que salir en el PDF. */
    private suspend fun guardar(hojas: List<Hoja<*>>) {
        hojas.forEach { it.consolidar() }
        // El error llega por [principal]: pasando por el mismo sitio, al seguir ya se conoce.
        suspendCancellableCoroutine { espera ->
            Disco.hilo.execute { principal.post { espera.resume(Unit) } }
        }
        if (hojas.any { it.error.value != null }) {
            throw FalloAlExportar(
                "Lo último que escribiste aún no se ha podido guardar, y faltaría en el PDF. " +
                    "Toca Reintentar en la barra de la página y vuelve a exportar.",
            )
        }
    }

    /** Fuera del hilo de guardado y con menos prioridad que el lápiz. */
    private suspend fun <R> enSegundoPlano(accion: (comprobar: () -> Unit) -> R): R = withContext(Dispatchers.IO) {
        val hilo = Process.myTid()
        val antes = Process.getThreadPriority(hilo)
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
        try {
            accion { ensureActive() }
        } finally {
            Process.setThreadPriority(hilo, antes) // el hilo es compartido
        }
    }

    private fun crear(pedido: EstadoExportar.Elegir, paginas: IntRange, comprobar: () -> Unit): File {
        archivos.limpiar()
        val almacen = Disco.abrir(getApplication())
        var numero = 0
        val contenidos = paginas.asSequence().map { n ->
            numero = n
            hechas = n - paginas.first
            leerPagina(almacen, pedido.paginas[n - 1], n)
        }
        return DibujantePdf().use { dibujante ->
            archivos.crear(nombreDePdf(pedido.cuaderno, paginas, pedido.paginas.size)) { salida ->
                crearPdf(
                    contenidos, ContornoTinta, salida, pedido.cuaderno,
                    fondo = { dibujarFondo(almacen, dibujante, it, numero) },
                    letras = LetrasAndroid,
                    foto = { imagen, colorHoja ->
                        almacen.imagen(imagen.archivo)?.let { reducirImagen(it, sobre = colorHoja, recorte = imagen.recorte) }?.let { FotoPdf(it.datos, it.ancho, it.alto) }
                    },
                    comprobar = comprobar,
                )
            }
        }
    }

    /** El almacén solo queda ocupado mientras se lee una página, no durante todo el PDF. */
    private fun leerPagina(almacen: AlmacenNotas, ficha: PaginaGuardada, numero: Int): ContenidoPagina = try {
        almacen.consolidar(ficha.id)
        almacen.leerPagina(ficha.id) // también las de un PDF en las que no se ha escrito
    } catch (e: Exception) {
        if (e is IOException) throw e // problema del disco, no de esta página
        throw FalloAlExportar(
            "No se pudo leer la página $numero: ${e.message} No se creó el PDF; puedes exportar las demás por intervalos.",
            e,
        )
    }

    /** La página del PDF importado. Sin ella no se exporta: las notas sueltas no se entenderían. */
    private fun dibujarFondo(almacen: AlmacenNotas, dibujante: DibujantePdf, pagina: ContenidoPagina, numero: Int): FondoPdf? {
        val fondo = pagina.fondo ?: return null
        val original = almacen.documento(fondo.documentoId) ?: throw FalloAlExportar(
            "Falta el PDF original de la página $numero. Vuelve a importar el mismo PDF y exporta de nuevo. Lo que escribiste está a salvo.",
        )
        val mapa = try {
            dibujante.dibujar(original, fondo.pagina, pagina.ancho, pagina.alto, escalaDeFondo(pagina.ancho, pagina.alto))
        } catch (e: IOException) {
            throw FalloAlExportar("No se pudo dibujar el PDF original de la página $numero. No se creó el PDF; puedes exportar las demás por intervalos.", e)
        }
        try {
            val jpeg = ByteArrayOutputStream()
            if (!mapa.compress(Bitmap.CompressFormat.JPEG, 92, jpeg)) throw IOException("no se pudo preparar la página $numero")
            return FondoPdf(jpeg.toByteArray(), mapa.width, mapa.height)
        } finally {
            mapa.recycle()
        }
    }

    private fun copiarA(destino: Uri, origen: File?, comprobar: () -> Unit) {
        val resolver = getApplication<Application>().contentResolver
        var abierto = false
        var completo = false
        try {
            if (origen?.exists() != true) throw FalloAlExportar("El PDF ya no estaba disponible. Vuelve a exportarlo.")
            origen.inputStream().use { entrada ->
                // «wt» vacía antes el archivo: si se elige uno que ya existe, no quedan restos.
                val salida = resolver.openOutputStream(destino, "wt") ?: throw IOException("no se pudo abrir el destino")
                abierto = true
                salida.use { copiar(entrada, it, comprobar) }
            }
            completo = true
        } finally {
            if (!completo) descartar(destino, abierto)
            origen?.let(archivos::borrar)
        }
    }

    /** Quita el archivo a medias. Uno que ya existía y no se llegó a abrir se deja como estaba. */
    private fun descartar(destino: Uri, abierto: Boolean) {
        val resolver = getApplication<Application>().contentResolver
        try {
            val vacio = abierto || resolver.openFileDescriptor(destino, "r")?.use { it.statSize == 0L } == true
            if (vacio && !DocumentsContract.deleteDocument(resolver, destino)) throw IOException("el destino no permite borrar")
        } catch (e: Exception) {
            Log.w("Exportacion", "No se pudo borrar el archivo a medias", e)
            // Al menos que no parezca un PDF bueno.
            if (abierto) runCatching { resolver.openOutputStream(destino, "wt")?.close() }
        }
    }

    private companion object {
        const val PENDIENTE = "pdfPendiente"
    }
}
