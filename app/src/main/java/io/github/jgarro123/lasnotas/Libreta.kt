package io.github.jgarro123.lasnotas

import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import io.github.jgarro123.lasnotas.almacen.AlmacenNotas
import io.github.jgarro123.lasnotas.almacen.Biblioteca
import io.github.jgarro123.lasnotas.almacen.Papel
import io.github.jgarro123.lasnotas.almacen.SesionPagina

/** Los cuadernos y carpetas, y qué se está viendo de ellos. */
class Libreta(app: Application) : AndroidViewModel(app) {
    private val principal = Handler(Looper.getMainLooper())

    /** Null mientras se abre, o si no se pudo abrir. */
    var biblioteca by mutableStateOf<Biblioteca?>(null)
        private set
    var aviso by mutableStateOf<String?>(null)
    var ocupada by mutableStateOf(false)
        private set
    var carpeta by mutableStateOf<String?>(null)
    var enPapelera by mutableStateOf(false)

    /** Lo que el usuario quería hacer cuando se descubrió que lo último no se pudo guardar. */
    var salidaPendiente by mutableStateOf<(() -> Unit)?>(null)

    val importacion = ImportacionPdf(app)
    val insercion = InsercionImagen(app)

    /** Por dónde iba cada cuaderno. Si se pierde, no pasa nada. */
    private val vistas = app.getSharedPreferences("vistas", Context.MODE_PRIVATE)

    init {
        abrirBiblioteca()
    }

    fun abrirBiblioteca() = enDisco({ it.avisos }) { if (it.isNotEmpty()) aviso = it.joinToString("\n") }

    /** Hace un cambio en la biblioteca y después actualiza la pantalla. */
    fun cambiar(accion: (AlmacenNotas) -> Unit) = enDisco(accion) {}

    fun crearCuaderno(nombre: String, papel: Papel, pagina: Pagina) {
        val en = carpeta
        abrir(pagina) { it.crearPagina(it.crearCuaderno(nombre, en, papel).id).id }
    }

    /** El tipo de hoja de una página o, con [todas], el de su cuaderno entero. */
    fun cambiarPapel(paginaId: String, papel: Papel, todas: Boolean, pagina: Pagina) = enDisco({
        if (todas) it.cambiarPapelDelCuaderno(it.biblioteca.paginas.getValue(paginaId).cuadernoId, papel)
        else it.cambiarPapel(paginaId, papel)
    }) { if (pagina.hoja?.paginaId == paginaId) pagina.mostrarPapel(papel) }

    /** Abre el cuaderno por su última página o, si es de un PDF, por donde se dejó. */
    fun abrirCuaderno(id: String, pagina: Pagina) = abrir(pagina) {
        val paginas = it.biblioteca.paginasDe(id)
        val vista = if (paginas.none { p -> p.fondo != null }) paginas.lastOrNull()
        else vistas.getString(id, null).let { ultima -> paginas.find { p -> p.id == ultima } } ?: paginas.first()
        (vista ?: it.crearPagina(id)).id
    }

    /** Crea un cuaderno en la carpeta actual con las páginas del PDF y lo abre. */
    fun importarPdf(uri: Uri, pagina: Pagina) {
        if (ocupada) {
            aviso = "Espera un momento y vuelve a elegir el PDF."
            return
        }
        ocupada = true
        importacion.empezar(uri, carpeta) { resultado ->
            ocupada = false
            when (resultado) {
                is ImportacionPdf.Resultado.Lista -> abrirCuaderno(resultado.cuadernoId, pagina)
                is ImportacionPdf.Resultado.Fallida -> aviso = resultado.mensaje
                ImportacionPdf.Resultado.Cancelada -> Unit
            }
        }
    }

    /** Copia la imagen y la pone en la página abierta. Mientras tanto no se puede cambiar de página. */
    fun insertarImagen(uri: Uri, pagina: Pagina) {
        if (ocupada || pagina.hoja == null) {
            aviso = "Espera un momento y vuelve a elegir la imagen."
            return
        }
        val hoja = pagina.hoja
        ocupada = true
        insercion.empezar(uri) { imagen, error ->
            ocupada = false
            if (error != null) aviso = error
            if (imagen != null) if (pagina.hoja === hoja) pagina.ponerImagen(imagen) else insercion.descartar(imagen)
        }
    }

    fun nuevaPagina(cuadernoId: String, posicion: Int, pagina: Pagina) =
        dejar(pagina) { abrir(pagina) { it.crearPagina(cuadernoId, posicion).id } }

    fun irA(paginaId: String, pagina: Pagina) = dejar(pagina) { abrir(pagina) { paginaId } }

    fun cerrarCuaderno(pagina: Pagina) = dejar(pagina) {
        pagina.mostrar(null)
        Drive.programar(getApplication())
    }

    /** Junta las notas de Drive con las de aquí. Ocupa la libreta entera: nadie puede escribir mientras tanto. */
    fun recuperar(contexto: Context) = enDisco({ Drive.recuperar(contexto.applicationContext, it) }) {
        aviso = Drive.mensaje(it)
        Drive.programar(getApplication())
    }

    /** La manda a la papelera y muestra la vecina o, si era la única, vuelve a los cuadernos. */
    fun borrarPagina(id: String, vecina: String?, pagina: Pagina) = dejar(pagina) {
        if (vecina != null) {
            abrir(pagina) {
                it.borrarPagina(id)
                vecina
            }
        } else {
            enDisco({ it.borrarPagina(id) }) { pagina.mostrar(null) }
        }
    }

    /** Sigue solo si lo escrito ya está en el disco; si no, pregunta. */
    private fun dejar(pagina: Pagina, luego: () -> Unit) {
        if (ocupada) return
        val hoja = pagina.hoja ?: return luego()
        ocupada = true
        hoja.consolidar()
        Disco.hilo.execute {
            principal.post {
                ocupada = false
                if (hoja.error.value == null) luego() else salidaPendiente = luego
            }
        }
    }

    private fun abrir(pagina: Pagina, elegir: (AlmacenNotas) -> String) = enDisco({ almacen ->
        val id = elegir(almacen)
        val contenido = almacen.leerPagina(id)
        val guardados = contenido.trazos
        vistas.edit().putString(contenido.cuadernoId, id).apply()
        // Preparar los trazos aquí evita que la pantalla se congele con una página llena.
        val trazos = guardados.mapNotNull { it.aTrazo() }
        val error = mutableStateOf<String?>(null)
        val sesion = SesionPagina(almacen, id, Disco.hilo) { e ->
            if (e != null) Log.e("Libreta", "No se pudo guardar", e)
            principal.post { error.value = e?.let { it.message ?: "Error desconocido" } }
        }
        val fondo = contenido.fondo?.let { FondoHoja(almacen.documento(it.documentoId), it.pagina) }
        Hoja(
            id, trazos, sesion, (guardados.maxOfOrNull { it.orden } ?: -1) + 1, error, contenido.ancho, contenido.alto, fondo,
            contenido.papel, contenido.objetos, almacen::imagen,
        ) to guardados.size - trazos.size
    }) { (hoja, sinDibujar) ->
        pagina.mostrar(hoja)
        if (sinDibujar > 0) aviso = "$sinDibujar trazos no se pueden mostrar en esta versión. Siguen guardados."
    }

    private fun <R> enDisco(accion: (AlmacenNotas) -> R, luego: (R) -> Unit) {
        if (ocupada) return
        ocupada = true
        Disco.hilo.execute {
            var nueva: Biblioteca? = null
            val terminar: () -> Unit = try {
                val almacen = Disco.abrir(getApplication())
                try {
                    val resultado = accion(almacen);
                    { luego(resultado) }
                } finally {
                    nueva = almacen.biblioteca
                }
            } catch (e: Exception) {
                Log.e("Libreta", "Operación fallida", e);
                { aviso = e.message ?: "No se pudo completar." }
            }
            principal.post {
                ocupada = false
                nueva?.let { biblioteca = it }
                terminar()
            }
        }
    }
}
