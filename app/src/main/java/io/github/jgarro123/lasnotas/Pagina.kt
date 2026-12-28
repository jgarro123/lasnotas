package io.github.jgarro123.lasnotas

import android.graphics.RectF
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.ink.brush.Brush
import androidx.ink.brush.InputToolType
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import androidx.lifecycle.ViewModel
import io.github.jgarro123.lasnotas.almacen.Lado
import io.github.jgarro123.lasnotas.almacen.Margen
import io.github.jgarro123.lasnotas.almacen.Objeto
import io.github.jgarro123.lasnotas.almacen.PincelGuardado
import io.github.jgarro123.lasnotas.almacen.Texto
import io.github.jgarro123.lasnotas.almacen.TrazoGuardado
import java.time.Instant
import java.util.UUID
import kotlin.math.sin

/** Una hoja en blanco: 1000 unidades de ancho y la proporción de un A4. La abierta puede medir otra cosa ([Hoja.ancho]). */
const val ANCHO_PAGINA = 1000f
const val ALTO_PAGINA = 1414f

enum class Herramienta { LAPIZ, BORRADOR, LAZO, OBJETOS, ENLACE }

/** Un trazo terminado y el pincel con que se hizo. El contorno ya calculado hace que borrar sea rápido. */
class Trazo(
    val tinta: Stroke,
    val pincel: AjustePincel,
    /** Tal como estaba en el disco. Se vuelve a guardar igual: [pincel] puede ser una aproximación. */
    private val original: TrazoGuardado? = null,
    override val seGuarda: Boolean = true,
) : Guardable {
    override val id: String = original?.id ?: UUID.randomUUID().toString()
    override val ordenGuardado get() = original?.orden
    private val creadoEn = original?.creadoEn ?: Instant.now().toString()

    override fun aGuardado(orden: Long) = original?.con(orden) ?: TrazoGuardado(
        id = id,
        orden = orden,
        creadoEn = creadoEn,
        pincel = PincelGuardado(pincel),
        puntos = tinta.aPuntos(),
        entrada = tinta.entrada(),
        semilla = tinta.semilla(),
        cmPorUnidad = tinta.inputs.getStrokeUnitLengthCm().takeIf { tinta.inputs.hasStrokeUnitLength() },
    )

    val contorno: RectF? = tinta.shape.computeBoundingBox()?.let { RectF(it.xMin, it.yMin, it.xMax, it.yMax) }
}

/** Un trazo que reemplaza a otro se crea antes de saber su orden: lo pone la hoja al guardarlo. */
private fun TrazoGuardado.con(orden: Long) = if (orden == this.orden) this
else TrazoGuardado(id, orden, creadoEn, pincel, puntos, entrada, semilla, cmPorUnidad)

/** Lo que hay sobre la mesa: la hoja abierta y las herramientas. Vive más que la pantalla: resiste los giros. */
class Pagina : ViewModel() {
    /** La activa: donde se escribe y sobre la que actúan las herramientas. Null cuando se ven los cuadernos. */
    val hoja: Hoja<Trazo>?
        get() {
            hojaAvisada // para que la interfaz se entere, cuando toque
            return activa
        }
    private var activa: Hoja<Trazo>? = null

    /** La última que conoce la interfaz. Va por detrás si se apoya el lápiz en otra: rehacer la barra espera a que se levante. */
    private var hojaAvisada by mutableStateOf<Hoja<Trazo>?>(null)

    /** Las hojas del cuaderno, seguidas. */
    var tira = Tira("", emptyList())
        private set

    /** Las listas para verse y escribir en ellas, por su id: la activa, las que se ven y sus vecinas. */
    var cargadas by mutableStateOf<Map<String, Hoja<Trazo>>>(emptyMap())
        private set

    /** La hoja en blanco que sigue a la última. No existe en el disco hasta que se escribe en ella. */
    var estreno: Hoja<Trazo>? = null
        private set
    private val sinLeer = HashSet<String>()
    val ilegibles: Set<String> get() = sinLeer

    /** Las importadas que no vinieron con la copia de Android: no están dañadas, y el paquete las repone. */
    private val sinContenido = HashSet<String>()

    /** Sube al abrir o cerrar: lo que se empezó a leer antes ya no sirve. */
    var turno = 0
        private set

    /** Alguna no se pudo guardar. */
    val conError get() = cargadas.values.find { it.error.value != null }

    /** El lápiz, o el dedo que escribe, está apoyado. Lo pone el lienzo. */
    var tocando = false
        private set
    private val esperas = ArrayList<() -> Unit>()

    /** Lo hace ya o, si se está escribiendo, al levantar el lápiz. */
    fun alLevantar(accion: () -> Unit) {
        if (tocando) esperas += accion else accion()
    }

    fun apoyado() {
        tocando = true
    }

    fun levantado() {
        tocando = false
        avisarHoja()
        while (!tocando) (esperas.removeFirstOrNull() ?: return)()
    }

    val medidor = MedidorLapiz()
    val registro = RegistroLapiz()
    internal val atrasDelLapiz = AtrasDelLapiz()

    /**
     * Cambia con cada modificación. Quien la lee se redibuja con cada trazo: solo sirve para paneles que
     * no están a la vista mientras se escribe, nunca para la barra.
     */
    var revision by mutableIntStateOf(0)
        private set
    private var elegida by mutableStateOf(Herramienta.LAPIZ)
    var herramienta: Herramienta
        get() = elegida
        set(nueva) {
            cancelarCuadrito()
            imagenes.cancelar()
            if (nueva == elegida) return
            seleccion.quitar()
            seleccion.noEsperar()
            if (elegida == Herramienta.ENLACE) propuestaEnlace = null
            elegida = nueva
            alCambiarHerramienta?.invoke()
        }
    var estuche by mutableStateOf(Estuche())
    val paletas = mutableStateOf(Paletas())

    /** Lo que está desplegado bajo la barra, o null. */
    var abierto by mutableStateOf<Panel?>(null)
        private set

    /** Bajo qué punto se despliega: el centro del botón, en píxeles desde la izquierda. */
    var ancla = 0
        private set

    fun abrir(panel: Panel, bajo: Int) {
        ancla = bajo
        abierto = panel
    }

    fun cerrarPanel() {
        abierto = null
    }

    /** Imagen y texto se colocan con la misma herramienta: con cuál de los dos botones se eligió. */
    var utilObjetos by mutableStateOf(Util.IMAGEN)

    var conDedo by mutableStateOf(false)
    val pincelesUsados = PincelesUsados()

    private var ajustesActuales by mutableStateOf(Ajustes())
    var ajustes: Ajustes
        get() = ajustesActuales
        set(nuevos) {
            if (nuevos == ajustesActuales) return
            ajustesActuales = nuevos
            alCambiarAjustes?.invoke()
        }

    private var sinBarras by mutableStateOf(false)
    var pantallaCompleta: Boolean
        get() = sinBarras
        set(nueva) {
            if (nueva == sinBarras) return
            sinBarras = nueva
            abierto = null
            alCambiarAjustes?.invoke()
        }
    val seleccion = Seleccion(this)
    internal val imagenes = ImagenesHoja(this)
    internal var organizando by mutableStateOf<OrdenPaginas?>(null)
    var borrador by mutableStateOf(AjusteBorrador())

    private var estucheCargado = false

    /**
     * Lee los pinceles guardados una sola vez por cada Pagina. Al girar la tableta ya están; si Android
     * cerró la app en segundo plano, se leen de nuevo y no se pisan con los de fábrica.
     */
    fun cargarEstuche(leerPaletas: () -> String? = { null }, leer: () -> String?) {
        if (estucheCargado) return
        estuche = Estuche.deTexto(leer())
        paletas.value = Paletas.deTexto(leerPaletas())
        estucheCargado = true
    }

    val trazos: List<Trazo> get() = hoja?.trazos.orEmpty()

    // Son estado: los botones solo se redibujan cuando cambian, no con cada trazo.
    var puedeDeshacer by mutableStateOf(false)
        private set
    var puedeRehacer by mutableStateOf(false)
        private set

    private fun revisarHistorial() {
        puedeDeshacer = hoja?.puedeDeshacer == true
        puedeRehacer = hoja?.puedeRehacer == true
    }

    /** El lienzo se suscribe aquí para redibujar esa hoja o, si es null, todas. */
    var alCambiar: ((Hoja<Trazo>?) -> Unit)? = null

    /** El lienzo se suscribe aquí para recoger la herramienta anterior. */
    var alCambiarHerramienta: (() -> Unit)? = null

    /** La pantalla se suscribe aquí para guardar los ajustes y colocar las barras. */
    var alCambiarAjustes: (() -> Unit)? = null

    /** La pantalla se suscribe aquí para pasar de los cuadernos a la hoja y al revés, o para ir a otra hoja. */
    var alCambiarHoja: (() -> Unit)? = null

    /** El lienzo se suscribe aquí: va a cambiar la hoja activa y las herramientas deben soltar lo que tengan. */
    var alDejarHoja: (() -> Unit)? = null

    /** El lienzo se suscribe aquí: cambió la hoja activa, sin mover nada de sitio. */
    var alActivar: (() -> Unit)? = null

    /** El lienzo se suscribe aquí: hay otras hojas cargadas, o en otro orden. */
    var alCambiarTira: (() -> Unit)? = null

    /** El lienzo se suscribe aquí: la hoja activa creció por ese lado y conviene que se vea. */
    var alAmpliar: ((Lado) -> Unit)? = null

    /** La libreta se suscribe aquí para recordar por dónde se iba. */
    var alVerHoja: ((id: String) -> Unit)? = null

    /** Abre [nueva] y deja solo esa. Lo demás de la [tira] se carga después. */
    fun mostrar(nueva: Hoja<Trazo>?, tira: Tira? = null, estreno: Hoja<Trazo>? = null) {
        atrasDelLapiz.olvidar()
        organizando = null
        colocandoCuadrito = null
        vistaCuadrito = null
        seleccion.quitar() // no pasa de una hoja a otra
        cargadas.values.forEach { it.consolidar() } // por si se escribió algo mientras se abría la otra
        turno++
        sinLeer.clear()
        sinContenido.clear()
        activa = nueva
        senal = null
        this.estreno = estreno
        this.tira = tira ?: nueva?.let(Tira::de) ?: Tira("", emptyList())
        cargadas = listOfNotNull(nueva, estreno).associateBy { it.paginaId }
        cargadas.values.forEach(::vigilarEnlaces)
        edicionEnlace = null
        propuestaEnlace = null
        listaEnlaces = null
        abierto = null
        avisarHoja()
        alCambiarHerramienta?.invoke()
        alCambiarHoja?.invoke()
        alCambiar?.invoke(null)
    }

    /** Pasa a trabajar en otra hoja cargada. No lee el disco ni espera a nadie: se llama al apoyar el lápiz. */
    fun activar(otra: Hoja<Trazo>) {
        if (otra === activa || cargadas[otra.paginaId] !== otra) return
        seleccion.quitar()
        alDejarHoja?.invoke()
        activa = otra
        zonaVisible = null
        alActivar?.invoke()
        if (!tocando) avisarHoja()
    }

    /** Va a una hoja que ya está cargada. */
    fun saltar(otra: Hoja<Trazo>) {
        activar(otra)
        alCambiarHoja?.invoke()
    }

    /** Va a una hoja recién leída que ya está en la [tira]. Las demás siguen cargadas, con su «Deshacer». */
    fun llegar(nueva: Hoja<Trazo>) {
        val hoja = cargadas[nueva.paginaId] ?: nueva
        vigilarEnlaces(hoja)
        cargadas = cargadas + (hoja.paginaId to hoja)
        saltar(hoja)
    }

    private fun avisarHoja() {
        if (hojaAvisada === activa) return
        hojaAvisada = activa
        revisarHistorial()
        revision++
        activa?.let { alVerHoja?.invoke(it.paginaId) }
    }

    fun cargar(hoja: Hoja<Trazo>) {
        vigilarEnlaces(hoja)
        cargadas = cargadas + (hoja.paginaId to hoja)
        alCambiarTira?.invoke()
    }

    fun descargar(hoja: Hoja<Trazo>) {
        if (hoja === activa) return
        cargadas = cargadas - hoja.paginaId
        alCambiarTira?.invoke()
    }

    fun noSeLee(id: String) {
        sinLeer += id
        alCambiarTira?.invoke()
    }

    fun faltaSuContenido(id: String) {
        sinContenido += id
    }

    fun porQueNoSeLee(id: String) =
        if (id in sinContenido) "Falta esta hoja importada. Importa otra vez el paquete." else "Esta hoja no se pudo abrir. Lo escrito sigue guardado."

    /** Se importó algo: las que faltaban pueden haber llegado. */
    fun volverAMirar() {
        if (sinContenido.isEmpty()) return
        sinLeer -= sinContenido
        sinContenido.clear()
        alCambiarTira?.invoke()
    }

    /** El cuaderno tiene otras hojas o en otro orden. La activa debe seguir en él. */
    fun ponerTira(nueva: Tira, estreno: Hoja<Trazo>) {
        tira = nueva
        this.estreno = estreno
        vigilarEnlaces(estreno)
        if (estreno.paginaId !in cargadas) cargadas = cargadas + (estreno.paginaId to estreno)
        alCambiarTira?.invoke()
    }

    /** [en]: la hoja donde se escribió, que puede no ser ya la abierta. */
    fun agregar(nuevos: List<Trazo>, en: Hoja<Trazo>?) = cambiar(en) { agregar(nuevos) }
    fun borrar(quitar: Set<Trazo>) = cambiar { borrar(quitar) }
    fun vaciar() = borrar(trazos.toSet())

    /** Cambia cada trazo por los de su lista, en su lugar y en un solo paso de deshacer. */
    fun reemplazar(cambios: Map<Trazo, List<Trazo>>) = cambiar { reemplazar(cambios) }
    fun anotarMargen(en: Hoja<Trazo>, antes: Margen, despues: Margen) = cambiar(en) { anotarMargen(antes, despues) }
    fun olvidarMargen(en: Hoja<Trazo>, antes: Margen, despues: Margen) = cambiar(en) { olvidarMargen(antes, despues) }
    /** Pasan de una hoja a otra en un solo paso de deshacer. La de destino está cargada. */
    fun trasladar(t: Traslado<Trazo>) {
        val origen = cargadas[t.origen] ?: t.desdeFuera ?: return
        val destino = cargadas[t.destino] ?: return
        cambiar(origen) { pasar(t, origen, destino) }
        alCambiar?.invoke(destino)
        cerrarSiEsDeFuera(origen)
    }

    /** La hoja de destino queda activa y con el objeto elegido. Al colocar una cita ya puede estar activa. */
    fun trasladarObjeto(viejo: Objeto, nuevo: Objeto, destino: Hoja<Trazo>, desde: Hoja<Trazo>? = hoja) {
        val origen = desde ?: return
        if (viejo.bloqueado || viejo !in origen.objetos || origen === destino || cargadas[destino.paginaId] !== destino) return
        val cargada = cargadas[origen.paginaId]
        if (cargada != null && cargada !== origen) return
        val puesto = destino.encimaDeTodos(nuevo)
        trasladar(Traslado(origen.paginaId, emptyList(), destino.paginaId, emptyList(),
            desdeFuera = if (cargada == null) origen else null, objeto = viejo to puesto))
        activar(destino)
        objetoElegido = puesto.id
    }

    /** Nadie la va a cerrar después: su archivo tiene que quedar al día para la copia en Drive. */
    private fun cerrarSiEsDeFuera(hoja: Hoja<Trazo>) {
        if (cargadas[hoja.paginaId] !== hoja) hoja.consolidar()
    }

    /** Las que no se pueden soltar: en ellas está la otra mitad de algo que aún se puede deshacer. */
    val sujetas: Set<String> get() = cargadas.values.flatMapTo(HashSet()) { it.parejas } +
        listOfNotNull(seleccion.hojaDelCorte, imagenes.hojaDelCorte, colocandoCuadrito?.origen?.paginaId)

    private fun volverPaso(atras: Boolean) {
        var otra: Hoja<Trazo>? = null
        cambiar { otra = volver(atras) { cargadas[it] } }
        otra?.let {
            alCambiar?.invoke(it)
            cerrarSiEsDeFuera(it)
        }
    }

    fun deshacer() {
        if (imagenes.esperando) return imagenes.cancelar()
        if (colocandoCuadrito != null) return cancelarCuadrito()
        // Cortar aún no ha cambiado nada: deshacerlo es arrepentirse, no volver un paso más atrás.
        if (seleccion.hojaDelCorte != null) return seleccion.noEsperar()
        volverPaso(atras = true)
        seleccion.noEsperar()
    }

    fun rehacer() {
        if (imagenes.esperando) return imagenes.cancelar()
        if (colocandoCuadrito != null) return cancelarCuadrito()
        volverPaso(atras = false)
        seleccion.noEsperar()
    }

    // --- Imágenes y textos ---

    val objetos: List<Objeto> get() = hoja?.objetos.orEmpty()

    /** El id del que se está colocando. Es un id porque el objeto cambia con cada movimiento. */
    var objetoElegido by mutableStateOf<String?>(null)
    internal var colocandoCuadrito by mutableStateOf<ColocacionCuadrito?>(null)
    internal var vistaCuadrito by mutableStateOf<Pair<Objeto, Recuadro>?>(null)
    val elegido: Objeto? get() = objetoElegido?.let { id -> objetos.find { it.id == id } }
    var editandoTexto by mutableStateOf(false)
    var nuevoTexto by mutableStateOf(false)

    internal var edicionEnlace by mutableStateOf<EdicionEnlace?>(null)
    /** Solo en el segundo lienzo. El origen sigue abierto e intacto detrás de él. */
    internal var origenExcluido: String? = null
    internal var ocultarVuelta: Extremo? = null
    private var propuesta by mutableStateOf<PropuestaEnlace?>(null)
    internal var propuestaEnlace: PropuestaEnlace?
        get() = propuesta
        set(nueva) {
            propuesta = nueva
            alCambiar?.invoke(hoja)
        }

    internal fun confirmarOrigen() {
        val pendiente = propuestaEnlace ?: return
        if (origenExcluido != null || hoja?.paginaId != pendiente.paginaId || herramienta != Herramienta.ENLACE) return
        edicionEnlace = EdicionEnlace(pendiente.paginaId, pendiente.marco, ajuste = pendiente.ajuste)
    }
    internal var listaEnlaces by mutableStateOf<List<Salto>?>(null)
    internal var conexiones by mutableStateOf(Conexiones())

    private fun vigilarEnlaces(hoja: Hoja<Trazo>) {
        hoja.alCambiarEnlaces = { origen ->
            if (cargadas[origen.paginaId] === origen) {
                conexiones = conexiones.cambiar(origen.paginaId, origen.objetos.mapNotNull { it.referencia })
                alCambiar?.invoke(null) // también las vueltas que se ven en otra hoja
            }
        }
    }

    /** Hay un texto a medio teclear: cambiar de hoja ahora lo perdería. */
    val tecleando get() = hoja != null && (nuevoTexto || edicionEnlace != null || editandoTexto && elegido?.contenido is Texto)

    /** Qué parte de la hoja se ve, para poner ahí lo nuevo. Lo mantiene al día el lienzo. */
    var zonaVisible: Limites? = null

    /** Algo que hay que encontrar de un vistazo, y en qué hoja. Se apaga solo. */
    class Senal(val paginaId: String, val donde: Limites, val centrarX: Boolean = false)

    var senal: Senal? = null
        private set

    /** El lienzo se suscribe aquí para llevar la hoja hasta la [senal]. */
    var alSenalar: (() -> Unit)? = null

    fun senalar(donde: Limites, centrarX: Boolean = false) {
        senal = Senal(hoja?.paginaId ?: return, donde, centrarX)
        alSenalar?.invoke()
    }

    fun apagarSenal() {
        senal = null
    }

    fun agregarObjeto(nuevo: Objeto) = cambiar { agregarObjeto(nuevo) }
    fun cambiarObjeto(viejo: Objeto, nuevo: Objeto) = cambiar { cambiarObjeto(viejo, nuevo) }
    internal fun moverVuelta(en: Hoja<Trazo>, salto: Salto, nuevo: Recuadro): Boolean {
        val original = salto.origenEn(en.objetos) ?: return false
        cambiar(en) { cambiarObjeto(original, original.con(contenido = salto.enlace.copy(vuelta = nuevo))) }
        return true
    }
    fun traerAlFrente(objeto: Objeto) = cambiar { traerAlFrente(objeto) }
    fun enviarAtras(objeto: Objeto) = cambiar { enviarAtras(objeto) }
    fun borrarObjeto(objeto: Objeto) = cambiar { borrarObjeto(objeto) }

    private fun cambiar(en: Hoja<Trazo>? = hoja, accion: Hoja<Trazo>.() -> Unit) {
        seleccion.terminar()
        en?.accion()
        seleccion.revisar()
        if (objetoElegido != null && elegido == null) objetoElegido = null // se borró o se deshizo
        revisarHistorial()
        revision++
        alCambiar?.invoke(en)
    }
}

/** Mil garabatos del tamaño de una palabra, para probar el lápiz con la página cargada. */
fun trazosDePrueba(): List<Trazo> {
    val pincel = AjustePincel(TipoPincel.PLUMA)
    val brush = pincel.aBrush()
    return List(1000) { n -> garabato(n, pincel, brush) }
}

private fun garabato(n: Int, pincel: AjustePincel, brush: Brush): Trazo {
    val x0 = 40f + (n % 20) * 46f
    val y0 = 40f + (n / 20) * 27f
    val puntos = MutableStrokeInputBatch()
    repeat(30) { i ->
        puntos.add(
            type = InputToolType.STYLUS,
            x = x0 + i * 1.3f,
            y = y0 + 7f * sin(i * 0.9f + n),
            elapsedTimeMillis = i * 5L,
            pressure = 0.5f,
        )
    }
    return Trazo(Stroke(brush, puntos), pincel, seGuarda = false)
}
