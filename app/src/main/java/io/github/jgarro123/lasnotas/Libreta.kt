package io.github.jgarro123.lasnotas

import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import io.github.jgarro123.lasnotas.almacen.AlmacenNotas
import io.github.jgarro123.lasnotas.almacen.Biblioteca
import io.github.jgarro123.lasnotas.almacen.NotaPedida
import io.github.jgarro123.lasnotas.almacen.Papel
import io.github.jgarro123.lasnotas.almacen.PeticionNota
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

    // --- Notas de MI lector ---

    enum class Motivo { DESAPARECIDA, EN_PAPELERA, CARPETA_EN_PAPELERA }
    class Pregunta(val peticion: PeticionNota, val motivo: Motivo, internal val pagina: Pagina, internal val crear: Boolean)
    private class Pedido(val peticion: PeticionNota, val pagina: Pagina, val crear: Boolean = false, val restaurar: Boolean = false)

    var pregunta by mutableStateOf<Pregunta?>(null)

    /** El cuaderno que abrió MI lector: desde él, «atrás» vuelve al libro. */
    private var desdeLector by mutableStateOf<String?>(null)
    private var pedido: Pedido? = null

    /** Cambia con cada petición: lo que se sabe del origen puede ser nuevo. */
    var atendidas by mutableIntStateOf(0)
        private set
    private val origenes = Origenes(app)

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

    /** Abre la hoja que pide MI lector o la crea. Si la libreta está ocupada, espera su turno. */
    fun pedir(peticion: PeticionNota, pagina: Pagina) {
        pregunta = null
        pedido = Pedido(peticion, pagina)
        atender()
    }

    fun aceptar(p: Pregunta) {
        pregunta = null
        pedido = Pedido(p.peticion, p.pagina, crear = p.crear || p.motivo == Motivo.DESAPARECIDA, restaurar = p.motivo != Motivo.DESAPARECIDA)
        atender()
    }

    /** Atiende lo que pidió MI lector, si ya se puede. Un texto a medio teclear se termina antes. */
    fun atender() {
        val p = pedido ?: return
        if (ocupada || p.pagina.tecleando) return
        pedido = null
        pregunta = null
        val id = p.peticion.cuadernoId
        origenes.recordar(p.peticion)
        atendidas++
        // Si ya está abierta se queda como está, en la misma página y con su «Deshacer».
        if (cuadernoAbierto(p.pagina) == id) {
            desdeLector = id
            return
        }
        dejar(p.pagina) {
            enDisco({ it.abrirNota(p.peticion, p.crear, p.restaurar) }) { resultado ->
                when (resultado) {
                    is NotaPedida.Lista -> {
                        desdeLector = id
                        abrir(p.pagina) { resultado.paginaId }
                    }
                    is NotaPedida.EnPapelera ->
                        pregunta = Pregunta(p.peticion, if (resultado.nueva) Motivo.CARPETA_EN_PAPELERA else Motivo.EN_PAPELERA, p.pagina, p.crear)
                    NotaPedida.Desaparecida -> pregunta = Pregunta(p.peticion, Motivo.DESAPARECIDA, p.pagina, p.crear)
                }
            }
        }
    }

    private fun cuadernoAbierto(pagina: Pagina) = biblioteca?.paginas?.get(pagina.hoja?.paginaId)?.cuadernoId

    fun origenDe(cuadernoId: String): Origen = origenes.de(cuadernoId)

    /** El gesto de atrás: al libro si la hoja se abrió desde allí; si no, a los cuadernos. */
    fun salir(pagina: Pagina) {
        val abierto = cuadernoAbierto(pagina)
        if (abierto != null && abierto == desdeLector) volverAlLibro(pagina) else cerrarCuaderno(pagina)
    }

    /** Guarda, cierra la hoja y lleva a su sitio del libro. */
    fun volverAlLibro(pagina: Pagina) {
        val id = cuadernoAbierto(pagina) ?: return
        dejar(pagina) {
            Escritura.terminar() // MI lector va a pedir la imagen enseguida
            if (abrirEnMiLector(getApplication(), id, origenDe(id))) cerrar(pagina)
            else {
                desdeLector = null // que «atrás» no se quede sin salida
                aviso = "No se pudo abrir MI lector. Comprueba que esté instalado y actualizado."
            }
        }
    }

    /** Crea un cuaderno en la carpeta actual con las páginas del PDF y lo abre. */
    fun importarPdf(uri: Uri, pagina: Pagina) {
        if (ocupada) {
            aviso = "Espera un momento y vuelve a elegir el PDF."
            return
        }
        ocupada = true
        importacion.empezar(uri, carpeta) { resultado ->
            liberar()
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
            liberar()
            if (error != null) aviso = error
            if (imagen != null) if (pagina.hoja === hoja) pagina.ponerImagen(imagen) else insercion.descartar(imagen)
        }
    }

    fun nuevaPagina(cuadernoId: String, posicion: Int, pagina: Pagina) =
        dejar(pagina) { abrir(pagina) { it.crearPagina(cuadernoId, posicion).id } }

    fun irA(paginaId: String, pagina: Pagina) = dejar(pagina) { abrir(pagina) { paginaId } }

    fun cerrarCuaderno(pagina: Pagina) = dejar(pagina) { cerrar(pagina) }

    private fun cerrar(pagina: Pagina) {
        desdeLector = null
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
            enDisco({ it.borrarPagina(id) }) { cerrar(pagina) }
        }
    }

    /** Instalar una versión nueva cierra la app: antes se guarda la hoja y se espera al disco. No hace nada si está [ocupada]. */
    fun guardarAntesDeInstalar(pagina: Pagina, luego: () -> Unit) =
        dejar(pagina) { Disco.hilo.execute { principal.post(luego) } }

    /** Sigue solo si lo escrito ya está en el disco; si no, pregunta. */
    private fun dejar(pagina: Pagina, luego: () -> Unit) {
        if (ocupada) return
        val hoja = pagina.hoja ?: return luego()
        pagina.seleccion.terminar() // lo último movido o pegado también se guarda
        ocupada = true
        hoja.consolidar()
        Disco.hilo.execute {
            principal.post {
                liberar()
                if (hoja.error.value == null) luego() else salidaPendiente = luego
            }
        }
    }

    /** Lo que MI lector pidió mientras tanto se atiende después de lo que ya iba a seguir. */
    private fun liberar() {
        ocupada = false
        if (pedido != null) principal.post(::atender)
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
                liberar()
                nueva?.let { biblioteca = it }
                terminar()
            }
        }
    }
}
