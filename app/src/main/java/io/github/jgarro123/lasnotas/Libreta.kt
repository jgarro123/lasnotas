package io.github.jgarro123.lasnotas

import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import io.github.jgarro123.lasnotas.almacen.AlmacenNotas
import io.github.jgarro123.lasnotas.almacen.Biblioteca
import io.github.jgarro123.lasnotas.almacen.Enlace
import io.github.jgarro123.lasnotas.almacen.MAXIMO_PAGINAS
import io.github.jgarro123.lasnotas.almacen.Lado
import io.github.jgarro123.lasnotas.almacen.NotaPedida
import io.github.jgarro123.lasnotas.almacen.Papel
import io.github.jgarro123.lasnotas.almacen.PeticionNota
import io.github.jgarro123.lasnotas.almacen.SesionPagina
import io.github.jgarro123.lasnotas.almacen.SinContenido
import io.github.jgarro123.lasnotas.almacen.abrirConEnlace
import io.github.jgarro123.lasnotas.sincronizacion.Copias
import java.util.UUID
import java.util.concurrent.Executors

/** Los cuadernos y carpetas, y qué se está viendo de ellos. */
class Libreta(app: Application) : AndroidViewModel(app) {
    private val principal = Handler(Looper.getMainLooper())

    /** Null mientras se abre, o si no se pudo abrir. */
    var biblioteca by mutableStateOf<Biblioteca?>(null)
        private set

    /** Donde se ven las hojas del cuaderno abierto. Lo pone [abrir]. */
    @Volatile
    private var abierta: Pagina? = null
    private var carga: CargaHojas? = null
    var aviso by mutableStateOf<String?>(null)
    var ocupada by mutableStateOf(false)
        private set
    var carpeta by mutableStateOf<String?>(null)
    var enPapelera by mutableStateOf(false)

    /** Lo que el usuario quería hacer cuando se descubrió que lo último no se pudo guardar. */
    var salidaPendiente by mutableStateOf<(() -> Unit)?>(null)

    val importacion = ImportacionPdf(app)

    /** No ocupa la libreta: se puede escribir mientras tanto. */
    val paquete = ImportacionNotas.de(app)
    private val casaPaquete = object : ImportacionNotas.Casa {
        override fun recibir(biblioteca: Biblioteca) {
            this@Libreta.recibir(biblioteca)
            abierta?.let {
                it.alLevantar(::rehacerTira)
                it.alLevantar {
                    it.volverAMirar()
                    carga?.seguir()
                }
            }
        }

        override fun abierto() = abierta?.let(::cuadernoAbierto)
    }
    val insercion = InsercionImagen(app)
    val eleccion = EleccionImagen(app)

    /** Para el cuaderno abierto. Aparte de [importacion]: cada una muestra su avance en su pantalla. */
    val insercionPdf = ImportacionPdf(app)
    var eleccionPdf by mutableStateOf<EleccionPdf?>(null)
        private set

    // --- Notas de MI lector ---

    enum class Motivo { DESAPARECIDA, EN_PAPELERA, CARPETA_EN_PAPELERA, HOJA_EN_PAPELERA }
    class Pregunta(val peticion: PeticionNota, val motivo: Motivo, internal val pagina: Pagina, internal val crear: Boolean)
    private class Pedido(val peticion: PeticionNota, val pagina: Pagina, val crear: Boolean = false, val restaurar: Boolean = false)

    var pregunta by mutableStateOf<Pregunta?>(null)

    /** El cuaderno que abrió MI lector: desde él, «atrás» vuelve al libro. */
    private var desdeLector by mutableStateOf<String?>(null)
    private val rutaEnlaces = RutaEnlaces()
    val puedeVolverAlEnlace get() = rutaEnlaces.ultimo != null

    fun volverDesde(paginaId: String): String? = rutaEnlaces.ultimo?.takeIf { it.hasta.paginaId == paginaId }
        ?.let { biblioteca?.nombrePagina(it.desde.paginaId) }
    private var pedido: Pedido? = null

    /** Cambia con cada petición: lo que se sabe del origen puede ser nuevo. */
    var atendidas by mutableIntStateOf(0)
        private set
    private val origenes = Origenes(app)

    /** Por dónde iba cada cuaderno. Si se pierde, no pasa nada. */
    private val vistas = app.getSharedPreferences("vistas", Context.MODE_PRIVATE)

    init {
        paquete.casa = casaPaquete
        abrirBiblioteca()
    }

    fun abrirBiblioteca() = enDisco({ it.avisos }) { if (it.isNotEmpty()) aviso = it.joinToString("\n") }

    /** Hace un cambio en la biblioteca y después actualiza la pantalla. */
    fun cambiar(accion: (AlmacenNotas) -> Unit) = enDisco(accion) {}

    /** Lo último que se movió, mientras se ofrece deshacerlo. */
    var movida by mutableStateOf<Movida?>(null)

    /** Lleva cuadernos y carpetas a [carpetaId], o al inicio con null: todos o ninguno. */
    fun mover(ids: Set<String>, carpetaId: String?) {
        val texto = biblioteca?.textoDeMovida(ids, carpetaId) ?: return
        if (ocupada) {
            aviso = "Espera un momento y vuelve a moverlo."
            return
        }
        movida = null
        enDisco({ it.mover(ids.associateWith { carpetaId }) }) { antes ->
            if (antes.isNotEmpty()) movida = Movida(texto) {
                if (!ocupada) {
                    movida = null
                    enDisco({ it.mover(antes) }) {}
                }
            }
        }
    }

    /**
     * Pasa una hoja del cuaderno abierto a otro. Se queda a la vista la [vecina] o, si era la única, se vuelve a los
     * cuadernos: el suyo queda vacío, no se borra.
     */
    fun pasarPagina(id: String, cuadernoId: String, vecina: String?, pagina: Pagina) = dejar(pagina) {
        val texto = "La página pasó a «${biblioteca?.cuadernos?.get(cuadernoId)?.nombre ?: "otro cuaderno"}», al final."
        movida = null
        var lugar: AlmacenNotas.LugarDePagina? = null
        fun avisar() {
            val desde = lugar ?: return
            movida = Movida(texto, listOf(desde.cuadernoId, cuadernoId)) { devolverPagina(desde, it) }
        }
        if (vecina == null) {
            enDisco({ lugar = it.pasarPagina(id, cuadernoId) }) {
                avisar()
                cerrar(pagina)
            }
        } else {
            abrir(pagina, {
                avisar()
                pagina.abrir(Panel.PAGINAS, pagina.ancla) // ahí está «Deshacer», y se pueden pasar varias seguidas
            }) {
                it.leerPagina(vecina) // si no se puede abrir, tampoco se mueve la otra
                lugar = it.pasarPagina(id, cuadernoId)
                vecina
            }
        }
    }

    private fun devolverPagina(lugar: AlmacenNotas.LugarDePagina, pagina: Pagina) {
        if (ocupada) return
        movida = null
        if (pagina.hoja == null) return enDisco({ it.devolverPagina(lugar) }) {}
        dejar(pagina) {
            abrir(pagina, { pagina.abrir(Panel.PAGINAS, pagina.ancla) }) {
                it.devolverPagina(lugar)
                lugar.paginaId
            }
        }
    }

    fun crearCuaderno(nombre: String, papel: Papel, pagina: Pagina) {
        val en = carpeta
        abrir(pagina) { it.crearPagina(it.crearCuaderno(nombre, en, papel).id).id }
    }

    /** El tipo de hoja de una página o, con [todas], el de su cuaderno entero. */
    fun cambiarPapel(paginaId: String, papel: Papel, todas: Boolean) = enDisco({
        if (todas) it.cambiarPapelDelCuaderno(it.biblioteca.paginas.getValue(paginaId).cuadernoId, papel)
        else it.cambiarPapel(paginaId, papel)
    }) {}

    fun cambiarPapelDelCuaderno(cuadernoId: String, papel: Papel) = cambiar { it.cambiarPapelDelCuaderno(cuadernoId, papel) }

    /** Abre el cuaderno por su última página o, si es de un PDF, por donde se dejó. */
    fun abrirCuaderno(id: String, pagina: Pagina) = abrir(pagina) {
        dondeSeDejo(it.biblioteca, id) ?: it.biblioteca.paginasDe(id).lastOrNull()?.id ?: it.crearPagina(id).id
    }

    /** Solo si tiene páginas de PDF; null en los demás, que se abren por el final. */
    private fun dondeSeDejo(biblioteca: Biblioteca, cuadernoId: String): String? {
        val paginas = biblioteca.paginasDe(cuadernoId)
        if (paginas.none { it.fondo != null }) return null
        val ultima = vistas.getString(cuadernoId, null)
        return (paginas.find { it.id == ultima } ?: paginas.first()).id
    }

    /** Abre la hoja que pide MI lector o la crea. Si la libreta está ocupada, espera su turno. */
    fun pedir(peticion: PeticionNota, pagina: Pagina) {
        PortadasLector.recibir(getApplication(), peticion) // ya: el permiso para leerla es temporal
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
        val enlace = p.peticion.enlace
        origenes.recordar(p.peticion)
        atendidas++
        // Si ya está abierta se queda como está, en la misma página y con su «Deshacer».
        if (cuadernoAbierto(p.pagina) == id && enlace == null) {
            rutaEnlaces.cerrar()
            desdeLector = id
            return
        }
        dejar(p.pagina) {
            enDisco({ it.abrirConEnlace(p.peticion, p.crear, p.restaurar) }) { resultado ->
                when (resultado) {
                    is NotaPedida.Lista -> {
                        rutaEnlaces.cerrar()
                        desdeLector = id
                        if (enlace == null) abrir(p.pagina) { dondeSeDejo(it.biblioteca, id) ?: resultado.paginaId }
                        else llevarAlEnlace(p, resultado.paginaId, enlace)
                    }
                    is NotaPedida.EnPapelera ->
                        pregunta = Pregunta(p.peticion, if (resultado.nueva) Motivo.CARPETA_EN_PAPELERA else Motivo.EN_PAPELERA, p.pagina, p.crear)
                    NotaPedida.HojaEnPapelera -> pregunta = Pregunta(p.peticion, Motivo.HOJA_EN_PAPELERA, p.pagina, p.crear)
                    NotaPedida.Desaparecida -> pregunta = Pregunta(p.peticion, Motivo.DESAPARECIDA, p.pagina, p.crear)
                }
            }
        }
    }

    /** Abre la hoja del enlace o donde convendría ponerlo. Si el cuaderno ya estaba abierto, conserva sus hojas y su «Deshacer». */
    private fun llevarAlEnlace(p: Pedido, paginaId: String, enlace: Enlace) {
        val pagina = p.pagina
        val cuadernoId = p.peticion.cuadernoId
        fun terminar() {
            if (!pagina.atenderEnlace(enlace)) aviso = "No se encontró sitio para el enlace. El cuaderno está abierto: vuelve a pedirlo desde el libro."
        }
        if (cuadernoAbierto(pagina) != cuadernoId) return abrir(pagina, ::terminar) { paginaId }
        // Mientras se guardaba se pudo volver a escribir: nada se mueve hasta levantar el lápiz.
        pagina.alLevantar {
            val cargada = pagina.cargadas[paginaId]
            if (cuadernoAbierto(pagina) != cuadernoId) return@alLevantar
            if (cargada != null) {
                if (cargada !== pagina.hoja) pagina.saltar(cargada)
                terminar()
            } else if (ocupada) {
                pedido = pedido ?: p // empezó otra cosa mientras se escribía: la petición no se pierde
            } else {
                enDisco({ leerHoja(it, paginaId) }) { (hoja, _) ->
                    pagina.alLevantar {
                        if (cuadernoAbierto(pagina) == cuadernoId && pagina.tira.indiceDe(paginaId) >= 0) {
                            pagina.llegar(hoja)
                            terminar()
                        }
                    }
                }
            }
        }
    }

    /** Guarda y va al pasaje de ese enlace. La hoja se queda abierta: al volver, todo sigue donde estaba. */
    fun seguirEnlace(enlace: Enlace, pagina: Pagina) {
        val id = cuadernoAbierto(pagina) ?: return
        dejar(pagina) {
            Escritura.terminar() // MI lector va a pedir la imagen enseguida
            val cuaderno = cuadernoDelEnlace(id, origenDe(id).libroId, enlace)
            if (!abrirEnMiLector(getApplication(), cuaderno, Origen(enlace.libroId, null, enlace.enlaceId))) {
                aviso = "No se pudo abrir MI lector. Comprueba que esté instalado y actualizado."
            }
        }
    }

    private fun cuadernoAbierto(pagina: Pagina) = pagina.tira.cuadernoId.takeIf { pagina.hoja != null }

    fun origenDe(cuadernoId: String): Origen = origenes.de(cuadernoId)

    /** Primero se desanda lo recorrido dentro de Las notas. */
    fun salir(pagina: Pagina) {
        if (puedeVolverAlEnlace) return volverAlEnlace(pagina)
        val abierto = cuadernoAbierto(pagina)
        if (abierto != null && abierto == desdeLector) volverAlLibro(pagina) else cerrarCuaderno(pagina)
    }

    internal fun seguirZona(salto: Salto, pagina: Pagina) {
        irAlExtremo(salto.hasta, pagina) { rutaEnlaces.llegar(salto) }
    }

    internal fun moverVuelta(salto: Salto, pagina: Pagina, nuevo: Recuadro) {
        val error = "El enlace cambió o está bloqueado. No se pudo mover."
        val id = salto.hasta.paginaId
        val origen = pagina.cargadas[id]
        if (origen != null) {
            if (!pagina.moverVuelta(origen, salto, nuevo)) aviso = error
            return
        }
        enDisco({ it.moverVuelta(salto, nuevo) }) { referencias ->
            if (referencias == null) aviso = error
            else if (pagina.hoja?.paginaId == salto.desde.paginaId) {
                pagina.conexiones = pagina.conexiones.cambiar(id, referencias)
                pagina.alCambiar?.invoke(null)
            }
        }
    }

    fun volverAlEnlace(pagina: Pagina) {
        val anterior = rutaEnlaces.ultimo ?: return
        if (biblioteca?.disponible(anterior.desde.paginaId) == null) {
            rutaEnlaces.volver()
            aviso = "La página de origen ya no está disponible."
            return
        }
        irAlExtremo(anterior.desde, pagina) { rutaEnlaces.volver() }
    }

    /** Antes de cambiar de cuaderno se guarda igual que al cerrarlo. Dentro del mismo se conserva el historial. */
    private fun irAlExtremo(fin: Extremo, pagina: Pagina, alLlegar: () -> Unit) {
        val id = fin.paginaId
        val destino = biblioteca?.disponible(id)
        if (destino == null) {
            aviso = if (biblioteca?.paginas?.containsKey(id) == true) "El destino está en la papelera. Restáuralo para abrir el enlace."
                else "Esta página ya no está disponible. Mantén pulsado el enlace para cambiar el destino."
            return
        }
        fun terminar() {
            val hoja = pagina.hoja ?: return
            if (hoja.paginaId != id) return
            pagina.cerrarPanel()
            pagina.objetoElegido = null
            pagina.herramienta = Herramienta.LAPIZ
            alLlegar()
            fin.marcoEn(hoja)?.let { pagina.senalar(it.limites(), centrarX = true) }
        }
        dejar(pagina) {
            if (cuadernoAbierto(pagina) != destino.cuadernoId) {
                abrir(pagina, ::terminar) { id }
            } else {
                fun mostrar(hoja: Hoja<Trazo>) = pagina.alLevantar {
                    if (pagina.tira.indiceDe(id) >= 0) {
                        pagina.llegar(hoja)
                        terminar()
                    }
                }
                val lista = pagina.cargadas[id]
                if (lista != null) mostrar(lista) else enDisco({ leerHoja(it, id) }) { (hoja, omitidos) ->
                    mostrar(hoja)
                    if (omitidos > 0) avisarSinDibujar(id, omitidos)
                }
            }
        }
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
        val en = carpeta
        importacion.empezar({ resultado ->
            liberar()
            when (resultado) {
                is ImportacionPdf.Resultado.Listo -> abrirCuaderno(resultado.valor, pagina)
                is ImportacionPdf.Resultado.Fallido -> aviso = resultado.mensaje
                ImportacionPdf.Resultado.Cancelado -> Unit
            }
        }) { almacen, avance, senal ->
            importacion.leer(uri, senal) { nombre, entrada -> almacen.importarPdf(nombre, en, entrada, avance).id }
        }
    }

    /**
     * Copia el PDF y deja elegir qué páginas van al cuaderno abierto. Antes guarda lo escrito. Desde aquí hasta
     * que se insertan o se cancela, la libreta sigue [ocupada]: nada más puede cambiar el cuaderno.
     */
    fun insertarPdf(uri: Uri, pagina: Pagina) {
        if (ocupada || pagina.hoja == null) {
            aviso = "Espera un momento y vuelve a elegir el PDF."
            return
        }
        dejar(pagina) {
            val tras = pagina.hoja?.paginaId ?: return@dejar
            val cuadernoId = pagina.tira.cuadernoId
            ocupada = true
            insercionPdf.empezar({ resultado ->
                when (resultado) {
                    is ImportacionPdf.Resultado.Listo ->
                        if (resultado.valor.pdf.paginas == 1) insertarElegidas(resultado.valor, listOf(0), pagina) else eleccionPdf = resultado.valor
                    is ImportacionPdf.Resultado.Fallido -> {
                        liberar()
                        aviso = resultado.mensaje
                    }
                    ImportacionPdf.Resultado.Cancelado -> liberar()
                }
            }) { almacen, avance, senal ->
                insercionPdf.leer(uri, senal) { nombre, entrada -> 
                    val caben = MAXIMO_PAGINAS - almacen.biblioteca.paginasDe(cuadernoId).size
                    EleccionPdf(nombre, almacen.prepararPdf(entrada, avance), cuadernoId, tras, caben)
                }
            }
        }
    }

    /** [cuales] se cuentan desde 0. Al terminar abre la primera. */
    fun insertarElegidas(eleccion: EleccionPdf, cuales: List<Int>, pagina: Pagina) {
        eleccionPdf = null
        insercionPdf.empezar({ resultado ->
            liberar()
            when (resultado) {
                // Sin volver a abrir el cuaderno: las hojas cargadas siguen, con su «Deshacer».
                is ImportacionPdf.Resultado.Listo -> enDisco({ leerHoja(it, resultado.valor) }) { (hoja, _) ->
                    pagina.alLevantar { if (pagina.tira.indiceDe(hoja.paginaId) >= 0) pagina.llegar(hoja) }
                }
                is ImportacionPdf.Resultado.Fallido -> aviso = resultado.mensaje
                ImportacionPdf.Resultado.Cancelado -> Unit
            }
        }) { almacen, avance, _ -> eleccion.pdf.use { almacen.insertarPdf(it, eleccion.cuadernoId, eleccion.tras, cuales, avance) } }
    }

    fun dejarEleccionPdf() {
        eleccionPdf?.pdf?.close() ?: return
        eleccionPdf = null
        liberar()
    }

    override fun onCleared() {
        if (paquete.casa === casaPaquete) paquete.casa = null // la pantalla nueva puede haberse enganchado ya
        eleccionPdf?.pdf?.close()
        super.onCleared()
    }

    /** Copia la imagen y la pone en la página abierta. Mientras tanto no se puede cerrar el cuaderno. */
    fun insertarImagen(uri: Uri, pagina: Pagina) {
        if (ocupada || pagina.hoja == null) {
            aviso = "Espera un momento y vuelve a elegir la imagen."
            return
        }
        ocupada = true
        insercion.empezar(uri) { imagen, error ->
            liberar()
            if (error != null) aviso = error
            // Mientras se copiaba se pudo pasar a otra hoja: va donde se está mirando.
            if (imagen != null) pagina.alLevantar { if (pagina.hoja != null) pagina.ponerImagen(imagen) else insercion.descartar(imagen) }
        }
    }

    fun nuevaPagina(cuadernoId: String, posicion: Int, pagina: Pagina) =
        dejar(pagina) { abrir(pagina) { it.crearPagina(cuadernoId, posicion).id } }

    fun irA(paginaId: String, pagina: Pagina) {
        val cargada = pagina.cargadas[paginaId]
        if (cargada != null) pagina.saltar(cargada) else dejar(pagina) { abrir(pagina) { paginaId } }
    }

    /** Lo llama el lienzo con las hojas que se ven y sus vecinas, de la más cercana a la más lejana. */
    fun acercar(ids: List<String>) {
        carga?.ver(ids)
    }

    /** Si la activa es la hoja en blanco del final, la crea: hay que cambiarle algo que se guarda en su ficha. */
    fun estrenar(pagina: Pagina, luego: () -> Unit) {
        val hoja = pagina.hoja ?: return
        if (biblioteca?.paginas?.containsKey(hoja.paginaId) == true) return luego()
        val cuadernoId = pagina.tira.cuadernoId
        enDisco({ it.estrenarPagina(hoja.paginaId, cuadernoId, hoja.papel) }) { luego() }
    }

    fun cerrarCuaderno(pagina: Pagina) = dejar(pagina) { cerrar(pagina) }

    private fun cerrar(pagina: Pagina) {
        rutaEnlaces.cerrar()
        pagina.conexiones = Conexiones()
        desdeLector = null
        tamanos.olvidar()
        pagina.mostrar(null)
        Drive.programar(getApplication())
    }

    /** Junta las notas de Drive con las de aquí. Ocupa la libreta entera: nadie puede escribir mientras tanto. */
    fun recuperar(contexto: Context) = enDisco({ Drive.recuperar(contexto.applicationContext, it) }) {
        aviso = Drive.mensaje(it)
        Drive.programar(getApplication())
    }

    /** Trae cuadernos de una copia con fecha a una carpeta nueva y la abre. Lo que hay ahora no cambia. */
    fun traerCopia(vista: Copias.Vista, elegidos: Set<String>) = enDisco({ Drive.traerCopia(getApplication(), it, vista, elegidos) }) {
        aviso = textoDeTraida(it)
        enPapelera = false
        carpeta = it.carpetaId
        Drive.programar(getApplication())
    }

    /** Antes de preparar las miniaturas, incluso la última raya debe estar ya en disco. */
    internal fun organizarPaginas(pagina: Pagina) = dejar(pagina) {
        val b = biblioteca ?: return@dejar
        val cuaderno = b.cuadernos[pagina.tira.cuadernoId] ?: return@dejar
        val activa = pagina.hoja?.paginaId ?: return@dejar
        pagina.organizando = OrdenPaginas(cuaderno.id, cuaderno.nombre, b.paginasDe(cuaderno.id).map { it.id }, activa)
    }

    internal fun guardarOrden(pagina: Pagina, cambio: OrdenPaginas) {
        if (ocupada || pagina.organizando !== cambio || cuadernoAbierto(pagina) != cambio.cuadernoId) return
        val orden = cambio.ids
        val quitar = cambio.aPapelera()
        val destino = cambio.volverA
        val cargada = destino?.let { pagina.cargadas[it] }
        enDisco({ almacen ->
            // Si la vecina no se puede leer, se conserva la hoja que aún se está viendo.
            val vecina = if (destino != null && cargada == null) leerHoja(almacen, destino) else null
            almacen.organizarPaginas(cambio.cuadernoId, cambio.originales, orden, quitar)
            vecina
        }) { vecina ->
            if (pagina.organizando !== cambio) return@enDisco
            pagina.organizando = null
            when {
                destino == null -> cerrar(pagina)
                destino != pagina.hoja?.paginaId -> {
                    if (vecina != null) {
                        pagina.llegar(vecina.first)
                        if (vecina.second > 0) avisarSinDibujar(destino, vecina.second)
                    } else cargada?.let(pagina::llegar)
                    rehacerTira()
                }
            }
            Drive.programar(getApplication())
        }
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
        if (pagina.hoja == null) return luego()
        pagina.seleccion.terminar() // lo último movido o pegado también se guarda
        ocupada = true
        pagina.cargadas.values.forEach { it.consolidar() }
        Disco.hilo.execute {
            principal.post {
                liberar()
                if (pagina.conError == null) luego() else salidaPendiente = luego
            }
        }
    }

    /** Lo que MI lector pidió mientras tanto se atiende después de lo que ya iba a seguir. */
    private fun liberar() {
        ocupada = false
        if (pedido != null) principal.post(::atender)
    }

    /** [luego]: con la hoja ya a la vista. */
    private fun abrir(pagina: Pagina, luego: () -> Unit = {}, elegir: (AlmacenNotas) -> String) = enDisco({ almacen ->
        val id = elegir(almacen)
        leerHoja(almacen, id)
    }) { (hoja, sinDibujar) ->
        val biblioteca = biblioteca ?: return@enDisco
        val cuadernoId = biblioteca.paginas.getValue(hoja.paginaId).cuadernoId
        abierta = pagina
        carga = CargaHojas(pagina, Disco.hilo, { principal.post(it) }, ::leerVecina)
        pagina.alVerHoja = { vista ->
            // La que aún no existe no se puede recordar.
            if (this.biblioteca?.paginas?.containsKey(vista) == true) vistas.edit().putString(pagina.tira.cuadernoId, vista).apply()
        }
        val estreno = hojaDeEstreno(biblioteca, cuadernoId)
        pagina.conexiones = Conexiones(biblioteca)
        pagina.mostrar(hoja, tiraDe(biblioteca, cuadernoId, estreno), estreno)
        if (sinDibujar > 0) avisarSinDibujar(hoja.paginaId, sinDibujar)
        luego()
    }

    private val avisadas = HashSet<String>()

    /** La navegación de destino tiene su propia carga. No altera la sesión ni la última lectura del cuaderno. */
    internal fun leerParaEnlazar(id: String) = leerHoja(Disco.abrir(getApplication()), id).first

    internal fun cargaParaEnlazar(pagina: Pagina) = CargaHojas(pagina, Disco.hilo, { principal.post(it) }) { id ->
        try {
            leerParaEnlazar(id)
        } catch (e: Exception) {
            Log.e("Libreta", "No se pudo abrir una hoja para enlazar", e)
            null
        }
    }

    /** Una vez por hoja: al ir y venir se vuelve a leer. */
    private fun avisarSinDibujar(id: String, cuantos: Int) {
        if (avisadas.add(id)) aviso = "$cuantos trazos no se pueden mostrar en esta versión. Siguen guardados."
    }

    /** En el hilo del disco. Null si falla: las demás hojas del cuaderno se siguen viendo. */
    private fun leerVecina(id: String): Hoja<Trazo>? = try {
        val (hoja, sinDibujar) = leerHoja(Disco.abrir(getApplication()), id)
        if (sinDibujar > 0) principal.post { avisarSinDibujar(id, sinDibujar) }
        hoja
    } catch (_: SinContenido) {
        principal.post { abierta?.faltaSuContenido(id) } // llega antes que el aviso de que no se leyó
        null
    } catch (e: Exception) {
        Log.e("Libreta", "No se pudo abrir una hoja vecina", e)
        null
    }

    /** Una hoja y cuántos de sus trazos no se pudieron preparar. En el hilo del disco. */
    private fun leerHoja(almacen: AlmacenNotas, id: String): Pair<Hoja<Trazo>, Int> {
        val contenido = almacen.leerPagina(id)
        val guardados = contenido.trazos
        // Preparar los trazos aquí evita que la pantalla se congele con una página llena.
        val trazos = guardados.mapNotNull { it.aTrazo() }
        val error = mutableStateOf<String?>(null)
        val sesion = SesionPagina(almacen, id, Disco.hilo, { anotarError(error, it) })
        val fondo = contenido.fondo?.let { FondoHoja(almacen.documento(it.documentoId), it.pagina) }
        return Hoja(
            id, trazos, sesion, (guardados.maxOfOrNull { it.orden } ?: -1) + 1, error, contenido.ancho, contenido.alto, fondo,
            contenido.papel, contenido.objetos, almacen::imagen, contenido.margen,
            escondido = if (trazos.size == guardados.size) null else trazos.mapTo(HashSet()) { it.id }.let { vistos -> guardados.filter { it.id !in vistos }.ocupado() },
        ).also { hoja -> hoja.alVolverMargen = { abierta?.let { p -> tamanos.volver(p, hoja, it) } } } to guardados.size - trazos.size
    }

    private fun anotarError(error: MutableState<String?>, e: Exception?) {
        if (e != null) Log.e("Libreta", "No se pudo guardar", e)
        principal.post { error.value = e?.let { it.message ?: "Error desconocido" } }
    }

    // --- Ampliar y achicar ---

    val tamanos = Tamanos(
        object : Casa {
            override val biblioteca get() = this@Libreta.biblioteca
            override val ocupada get() = this@Libreta.ocupada
            override fun ocupar() { this@Libreta.ocupada = true }
            override fun liberar() = this@Libreta.liberar()
            override fun abrir() = Disco.abrir(getApplication())
            override fun recibir(nueva: Biblioteca) = this@Libreta.recibir(nueva)
            override fun recolocar() { abierta?.alLevantar(::rehacerTira) }
            override fun avisar(texto: String) { aviso = texto }
            override fun registrar(que: String, e: Exception) { Log.e("Libreta", que, e) }
        },
        Disco.hilo, hiloAparte, { principal.post(it) },
    )

    fun ampliar(pagina: Pagina, lado: Lado, parte: Float) = estrenar(pagina) { tamanos.ampliar(pagina, lado, parte) }

    /** Una copia puede llegar después de otra más nueva: no debe pisarla. */
    private fun recibir(nueva: Biblioteca) {
        if (nueva.revision >= (biblioteca?.revision ?: -1)) biblioteca = nueva
    }

    // --- Las hojas seguidas ---

    /** La que sigue a la última. Se ve como ella, y no existe en el disco hasta que se escribe algo. */
    private fun hojaDeEstreno(biblioteca: Biblioteca, cuadernoId: String): Hoja<Trazo> {
        val almacen = Disco.abrir(getApplication()) // con un cuaderno a la vista ya está abierto: no espera
        val id = UUID.randomUUID().toString()
        val error = mutableStateOf<String?>(null)
        lateinit var hoja: Hoja<Trazo>
        val sesion = SesionPagina(almacen, id, Disco.hilo, { anotarError(error, it) }) {
            almacen.estrenarPagina(id, cuadernoId, hoja.papel)
            principal.post {
                abierta?.alLevantar {
                    recibir(almacen.biblioteca)
                    rehacerTira()
                }
            }
        }
        hoja = Hoja(id, emptyList(), sesion, 0, error, papel = papelDeEstreno(biblioteca, cuadernoId), original = almacen::imagen)
        hoja.alVolverMargen = { abierta?.let { p -> tamanos.volver(p, hoja, it) } }
        return hoja
    }

    private fun papelDeEstreno(biblioteca: Biblioteca, cuadernoId: String): Papel {
        val ultima = biblioteca.paginasDe(cuadernoId).lastOrNull { it.fondo == null }
        return ultima?.let(biblioteca::papelDe) ?: biblioteca.cuadernos[cuadernoId]?.papel ?: Papel.BLANCA
    }

    private fun tiraDe(biblioteca: Biblioteca, cuadernoId: String, estreno: Hoja<Trazo>) = Tira(
        cuadernoId,
        biblioteca.paginasDe(cuadernoId).filter { it.id != estreno.paginaId }.map {
            FichaTira(it.id, it.ancho, it.alto, if (it.fondo == null) biblioteca.papelDe(it).colorHoja else Papel.BLANCO, tamanos.margenDe(it))
        } + FichaTira(estreno.paginaId, estreno.ancho, estreno.alto, estreno.colorHoja),
    )

    /** La biblioteca cambió: puede haber otra hoja al final, o hojas con otro papel. */
    private fun rehacerTira() {
        val pagina = abierta ?: return
        val biblioteca = biblioteca ?: return
        val cuadernoId = cuadernoAbierto(pagina) ?: return
        val activa = pagina.hoja ?: return
        var estreno = pagina.estreno ?: return
        pagina.conexiones = pagina.conexiones.actualizar(biblioteca)
        for (hoja in pagina.cargadas.values) biblioteca.paginas[hoja.paginaId]?.let {
            hoja.papel = biblioteca.papelDe(it)
            hoja.margen = tamanos.margenDe(it) // sin volver a leerla: conserva lo no guardado y su «Deshacer»
        }
        if (estreno.paginaId in biblioteca.paginas) estreno = hojaDeEstreno(biblioteca, cuadernoId)
        else if (estreno.cambios == 0) estreno.papel = papelDeEstreno(biblioteca, cuadernoId)
        val tira = tiraDe(biblioteca, cuadernoId, estreno)
        if (tira.indiceDe(activa.paginaId) >= 0) pagina.ponerTira(tira, estreno) // si se borró, enseguida se abre otra
        pagina.alCambiar?.invoke(null)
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
                nueva?.let {
                    recibir(it)
                    abierta?.alLevantar(::rehacerTira)
                }
                terminar()
            }
        }
    }
}

/** Para mirar muchas páginas sin retrasar el guardado, que tiene su propio hilo. */
private val hiloAparte = Executors.newSingleThreadExecutor { tarea -> Thread(tarea, "achicar").apply { priority = Thread.MIN_PRIORITY } }

internal fun textoDeCambio(cambiadas: Int, retenidas: Int, crece: Boolean): String {
    fun paginas(n: Int) = if (n == 1) "1 página" else "$n páginas"
    val hecho = when {
        cambiadas == 0 -> "Ninguna página cambió"
        crece -> "Se ampliaron ${paginas(cambiadas)}".replace("ampliaron 1 ", "amplió 1 ")
        else -> "Se achicaron ${paginas(cambiadas)}".replace("achicaron 1 ", "achicó 1 ")
    }
    if (retenidas == 0) return "$hecho."
    return "$hecho. ${if (retenidas == 1) "1 conserva" else "$retenidas conservan"} espacio porque ahí hay algo escrito."
}
