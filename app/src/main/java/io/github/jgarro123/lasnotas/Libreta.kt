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
import io.github.jgarro123.lasnotas.almacen.MAXIMO_PAGINAS
import io.github.jgarro123.lasnotas.almacen.Lado
import io.github.jgarro123.lasnotas.almacen.Margen
import io.github.jgarro123.lasnotas.almacen.NotaPedida
import io.github.jgarro123.lasnotas.almacen.Papel
import io.github.jgarro123.lasnotas.almacen.PeticionNota
import io.github.jgarro123.lasnotas.almacen.SesionPagina
import java.util.UUID
import java.util.concurrent.Executors

/** Los cuadernos y carpetas, y qué se está viendo de ellos. */
class Libreta(app: Application) : AndroidViewModel(app) {
    private val principal = Handler(Looper.getMainLooper())

    /** Null mientras se abre, o si no se pudo abrir. */
    var biblioteca by mutableStateOf<Biblioteca?>(null)
        private set

    /** Donde se ven las hojas del cuaderno abierto. Lo pone [abrir]. */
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
    val insercion = InsercionImagen(app)
    val eleccion = EleccionImagen(app)

    /** Para el cuaderno abierto. Aparte de [importacion]: cada una muestra su avance en su pantalla. */
    val insercionPdf = ImportacionPdf(app)
    var eleccionPdf by mutableStateOf<EleccionPdf?>(null)
        private set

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
                        abrir(p.pagina) { dondeSeDejo(it.biblioteca, id) ?: resultado.paginaId }
                    }
                    is NotaPedida.EnPapelera ->
                        pregunta = Pregunta(p.peticion, if (resultado.nueva) Motivo.CARPETA_EN_PAPELERA else Motivo.EN_PAPELERA, p.pagina, p.crear)
                    NotaPedida.Desaparecida -> pregunta = Pregunta(p.peticion, Motivo.DESAPARECIDA, p.pagina, p.crear)
                }
            }
        }
    }

    private fun cuadernoAbierto(pagina: Pagina) = pagina.tira.cuadernoId.takeIf { pagina.hoja != null }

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
        desdeLector = null
        cambioCuaderno = null
        avisoTamano = null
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

    private fun abrir(pagina: Pagina, elegir: (AlmacenNotas) -> String) = enDisco({ almacen ->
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
        pagina.mostrar(hoja, tiraDe(biblioteca, cuadernoId, estreno), estreno)
        if (sinDibujar > 0) avisarSinDibujar(hoja.paginaId, sinDibujar)
    }

    private val avisadas = HashSet<String>()

    /** Una vez por hoja: al ir y venir se vuelve a leer. */
    private fun avisarSinDibujar(id: String, cuantos: Int) {
        if (avisadas.add(id)) aviso = "$cuantos trazos no se pueden mostrar en esta versión. Siguen guardados."
    }

    /** En el hilo del disco. Null si falla: las demás hojas del cuaderno se siguen viendo. */
    private fun leerVecina(id: String): Hoja<Trazo>? = try {
        val (hoja, sinDibujar) = leerHoja(Disco.abrir(getApplication()), id)
        if (sinDibujar > 0) principal.post { avisarSinDibujar(id, sinDibujar) }
        hoja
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
        ).also { hoja -> hoja.alVolverMargen = { volverMargen(hoja, it) } } to guardados.size - trazos.size
    }

    private fun anotarError(error: MutableState<String?>, e: Exception?) {
        if (e != null) Log.e("Libreta", "No se pudo guardar", e)
        principal.post { error.value = e?.let { it.message ?: "Error desconocido" } }
    }

    // --- Ampliar y achicar ---

    /** Se están abriendo las páginas escritas para no dejar nada fuera al achicarlas. */
    class Revision(val total: Int) {
        var hechas by mutableIntStateOf(0)
        @Volatile var cancelada = false
    }

    var revision by mutableStateOf<Revision?>(null)
        private set

    /** Lo último que se hizo en todo el cuaderno: qué decir y cómo volver atrás. */
    class CambioCuaderno(val cuadernoId: String, val texto: String, internal val antes: Map<String, Margen>, internal val despues: Map<String, Margen>) {
        val sePuedeDeshacer get() = antes.isNotEmpty()
    }

    var cambioCuaderno by mutableStateOf<CambioCuaderno?>(null)
        private set

    /** Por qué la página abierta no se quedó como se pidió, o null. */
    var avisoTamano by mutableStateOf<String?>(null)
        private set

    /** Pone un lado de la página abierta a [parte] del original. Si hay algo escrito ahí, se queda donde haga falta. */
    fun ampliar(pagina: Pagina, lado: Lado, parte: Float) = estrenar(pagina) {
        val hoja = pagina.hoja ?: return@estrenar
        pagina.seleccion.terminar()
        val antes = hoja.margen
        val pedido = antes.conParte(lado, parte, hoja.ancho, hoja.alto)
        val seguro = antes.achicadoA(pedido, hoja.ocupado(), hoja.ancho, hoja.alto)
        avisoTamano = if (seguro == pedido) null else "Ahí hay algo escrito: se quedó justo hasta donde llega."
        if (seguro == antes) return@estrenar
        pagina.anotarMargen(hoja, antes, seguro)
        escribirMargenes(pagina, mapOf(hoja.paginaId to seguro)) { if (seguro[lado] > antes[lado]) pagina.alAmpliar?.invoke(lado) }
    }

    /** «Deshacer» o «Rehacer» en la hoja. También aquí manda lo escrito. */
    private fun volverMargen(hoja: Hoja<Trazo>, margen: Margen) {
        val pagina = abierta ?: return
        escribirMargenes(pagina, mapOf(hoja.paginaId to hoja.margen.achicadoA(margen, hoja.ocupado(), hoja.ancho, hoja.alto))) {}
    }

    /** Lo mismo en todas las páginas: la misma parte de cada original. */
    fun ampliarTodas(pagina: Pagina, lado: Lado, parte: Float) {
        val paginas = biblioteca?.paginasDe(pagina.tira.cuadernoId) ?: return
        cambiarTodas(pagina, paginas.associate { it.id to it.margen.conParte(lado, parte, it.ancho, it.alto) }, lado, deshaciendo = false)
    }

    /** Las que cambiaron de tamaño después, una a una, se quedan como están. */
    fun deshacerTodas(pagina: Pagina) {
        val cambio = cambioCuaderno?.takeIf { it.cuadernoId == pagina.tira.cuadernoId } ?: return
        val paginas = biblioteca?.paginas ?: return
        cambiarTodas(pagina, cambio.antes.filter { (id, _) -> paginas[id]?.margen == cambio.despues[id] }, null, deshaciendo = true)
    }

    private fun cambiarTodas(pagina: Pagina, pedidos: Map<String, Margen>, lado: Lado?, deshaciendo: Boolean) {
        val fichas = biblioteca?.paginas ?: return
        if (ocupada) return
        pagina.seleccion.terminar()
        val cambian = pedidos.filter { (id, m) -> fichas[id]?.margen != m }
        if (cambian.isEmpty()) return
        val porMirar = cambian.filter { (id, m) -> id !in pagina.cargadas && fichas.getValue(id).margen.achicaAlgo(m) }.keys

        /** [leidas]: lo que ocupa cada página que se abrió. [ilegibles]: no se tocan. */
        fun aplicar(leidas: Map<String, Limites?>, ilegibles: Set<String>) {
            val resueltos = resolverMargenes(fichas, cambian, ilegibles) { id ->
                val hoja = pagina.cargadas[id] // manda lo que hay en la pantalla, aunque aún no esté en el disco
                if (hoja != null) hoja.ocupado() else leidas[id]
            }
            val nuevos = resueltos.nuevos
            val texto = textoDeCambio(nuevos.size, resueltos.retenidas, crece = nuevos.any { (id, m) -> m.achicaAlgo(fichas.getValue(id).margen) })
            val anotar = {
                cambioCuaderno = CambioCuaderno(
                    pagina.tira.cuadernoId, texto, if (deshaciendo) emptyMap() else nuevos.mapValues { fichas.getValue(it.key).margen }, nuevos,
                )
            }
            if (nuevos.isEmpty()) return anotar()
            escribirMargenes(pagina, nuevos) {
                anotar()
                if (lado != null) pagina.alAmpliar?.invoke(lado)
            }
        }

        if (porMirar.isEmpty()) return aplicar(emptyMap(), emptySet())
        val avance = Revision(porMirar.size)
        revision = avance
        ocupada = true
        hiloAparte.execute {
            val leidas = HashMap<String, Limites?>()
            val ilegibles = HashSet<String>()
            for (id in porMirar) {
                if (avance.cancelada) break
                try {
                    val almacen = Disco.abrir(getApplication())
                    leidas[id] = if (almacen.puedeTenerAlgo(id)) almacen.leerPagina(id).ocupado() else null
                } catch (e: Exception) {
                    Log.e("Libreta", "No se pudo mirar una página: se queda con su tamaño", e)
                    ilegibles += id
                }
                principal.post { avance.hechas++ }
            }
            principal.post {
                revision = null
                liberar()
                if (!avance.cancelada) aplicar(leidas, ilegibles)
            }
        }
    }

    /**
     * Una sola escritura para todas. No espera a que la libreta esté libre: va en la misma cola que lo escrito, y
     * así «Deshacer» nunca se queda a medias.
     */
    private fun escribirMargenes(pagina: Pagina, margenes: Map<String, Margen>, luego: () -> Unit) {
        val antes = margenes.keys.associateWith { biblioteca?.paginas?.get(it)?.margen ?: Margen.NADA }
        Disco.hilo.execute {
            val hecho = try {
                Disco.abrir(getApplication()).run {
                    cambiarMargenes(margenes)
                    biblioteca
                }
            } catch (e: Exception) {
                Log.e("Libreta", "No se pudo cambiar el tamaño", e)
                principal.post { aviso = "No se pudo cambiar el tamaño: ${e.message ?: "error desconocido"}. Todo sigue como estaba." }
                return@execute
            }
            principal.post {
                pagina.alLevantar {
                    biblioteca = hecho
                    rehacerTira()
                    luego()
                    // Mientras se guardaba se pudo escribir justo en lo que se quitaba.
                    val cortas = pagina.cargadas.filterKeys { it in margenes }.mapNotNull { (id, hoja) ->
                        val seguro = antes.getValue(id).achicadoA(margenes.getValue(id), hoja.ocupado(), hoja.ancho, hoja.alto)
                        (id to seguro).takeIf { seguro != margenes[id] }
                    }.toMap()
                    if (cortas.isNotEmpty()) escribirMargenes(pagina, cortas) {}
                }
            }
        }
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
                    this.biblioteca = almacen.biblioteca
                    rehacerTira()
                }
            }
        }
        hoja = Hoja(id, emptyList(), sesion, 0, error, papel = papelDeEstreno(biblioteca, cuadernoId), original = almacen::imagen)
        hoja.alVolverMargen = { volverMargen(hoja, it) }
        return hoja
    }

    private fun papelDeEstreno(biblioteca: Biblioteca, cuadernoId: String): Papel {
        val ultima = biblioteca.paginasDe(cuadernoId).lastOrNull { it.fondo == null }
        return ultima?.let(biblioteca::papelDe) ?: biblioteca.cuadernos[cuadernoId]?.papel ?: Papel.BLANCA
    }

    private fun tiraDe(biblioteca: Biblioteca, cuadernoId: String, estreno: Hoja<Trazo>) = Tira(
        cuadernoId,
        biblioteca.paginasDe(cuadernoId).filter { it.id != estreno.paginaId }.map {
            FichaTira(it.id, it.ancho, it.alto, if (it.fondo == null) biblioteca.papelDe(it).colorHoja else Papel.BLANCO, it.margen)
        } + FichaTira(estreno.paginaId, estreno.ancho, estreno.alto, estreno.colorHoja),
    )

    /** La biblioteca cambió: puede haber otra hoja al final, o hojas con otro papel. */
    private fun rehacerTira() {
        val pagina = abierta ?: return
        val biblioteca = biblioteca ?: return
        val cuadernoId = cuadernoAbierto(pagina) ?: return
        val activa = pagina.hoja ?: return
        var estreno = pagina.estreno ?: return
        for (hoja in pagina.cargadas.values) biblioteca.paginas[hoja.paginaId]?.let {
            hoja.papel = biblioteca.papelDe(it)
            hoja.margen = it.margen // sin volver a leerla: conserva lo no guardado y su «Deshacer»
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
                    biblioteca = it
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
