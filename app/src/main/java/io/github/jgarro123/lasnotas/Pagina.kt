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
import io.github.jgarro123.lasnotas.almacen.Objeto
import io.github.jgarro123.lasnotas.almacen.Papel
import io.github.jgarro123.lasnotas.almacen.PincelGuardado
import io.github.jgarro123.lasnotas.almacen.Texto
import io.github.jgarro123.lasnotas.almacen.TrazoGuardado
import java.time.Instant
import java.util.UUID
import kotlin.math.sin

/** Una hoja en blanco: 1000 unidades de ancho y la proporción de un A4. La abierta puede medir otra cosa ([Hoja.ancho]). */
const val ANCHO_PAGINA = 1000f
const val ALTO_PAGINA = 1414f

enum class Herramienta { LAPIZ, BORRADOR, LAZO, OBJETOS }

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

    private var adaptada: Stroke? = null

    /** La tinta con el color que se ve en esa hoja: ver [colorSobre]. Conserva la forma ya calculada. */
    fun tintaSobre(colorHoja: Int): Stroke {
        val color = pincel.sobre(colorHoja).colorTinta
        if (tinta.brush.colorIntArgb == color) return tinta
        adaptada?.let { if (it.brush.colorIntArgb == color) return it }
        return tinta.copy(tinta.brush.copyWithColorIntArgb(color)).also { adaptada = it }
    }

    val contorno: RectF? = tinta.shape.computeBoundingBox()?.let { RectF(it.xMin, it.yMin, it.xMax, it.yMax) }
}

/** Un trazo que reemplaza a otro se crea antes de saber su orden: lo pone la hoja al guardarlo. */
private fun TrazoGuardado.con(orden: Long) = if (orden == this.orden) this
else TrazoGuardado(id, orden, creadoEn, pincel, puntos, entrada, semilla, cmPorUnidad)

/** Lo que hay sobre la mesa: la hoja abierta y las herramientas. Vive más que la pantalla: resiste los giros. */
class Pagina : ViewModel() {
    /** Null cuando se están viendo los cuadernos. */
    var hoja by mutableStateOf<Hoja<Trazo>?>(null)
        private set
    val medidor = MedidorLapiz()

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
            if (nueva == elegida) return
            seleccion.quitar()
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

    /** El lienzo se suscribe aquí para redibujarse. */
    var alCambiar: (() -> Unit)? = null

    /** El lienzo se suscribe aquí para recoger la herramienta anterior. */
    var alCambiarHerramienta: (() -> Unit)? = null

    /** La pantalla se suscribe aquí para guardar los ajustes y colocar las barras. */
    var alCambiarAjustes: (() -> Unit)? = null

    /** La pantalla se suscribe aquí para pasar de los cuadernos a la hoja y al revés. */
    var alCambiarHoja: (() -> Unit)? = null

    fun mostrar(nueva: Hoja<Trazo>?) {
        seleccion.quitar() // no pasa de una hoja a otra
        hoja?.consolidar() // por si se escribió algo mientras se abría la otra
        hoja = nueva
        abierto = null
        revisarHistorial()
        revision++
        alCambiarHerramienta?.invoke()
        alCambiarHoja?.invoke()
        alCambiar?.invoke()
    }

    /** [en]: la hoja donde se escribió, que puede no ser ya la abierta. */
    fun agregar(nuevos: List<Trazo>, en: Hoja<Trazo>?) = cambiar(en) { agregar(nuevos) }
    fun borrar(quitar: Set<Trazo>) = cambiar { borrar(quitar) }
    fun vaciar() = borrar(trazos.toSet())

    /** Cambia cada trazo por los de su lista, en su lugar y en un solo paso de deshacer. */
    fun reemplazar(cambios: Map<Trazo, List<Trazo>>) = cambiar { reemplazar(cambios) }
    fun deshacer() = cambiar { deshacer() }
    fun rehacer() = cambiar { rehacer() }

    // --- Imágenes y textos ---

    val objetos: List<Objeto> get() = hoja?.objetos.orEmpty()

    /** El id del que se está colocando. Es un id porque el objeto cambia con cada movimiento. */
    var objetoElegido by mutableStateOf<String?>(null)
    val elegido: Objeto? get() = objetoElegido?.let { id -> objetos.find { it.id == id } }
    var editandoTexto by mutableStateOf(false)
    var nuevoTexto by mutableStateOf(false)

    /** Hay un texto a medio teclear: cambiar de hoja ahora lo perdería. */
    val tecleando get() = hoja != null && (nuevoTexto || editandoTexto && elegido?.contenido is Texto)

    /** Qué parte de la hoja se ve, para poner ahí lo nuevo. Lo mantiene al día el lienzo. */
    var zonaVisible: Limites? = null

    fun agregarObjeto(nuevo: Objeto) = cambiar { agregarObjeto(nuevo) }
    fun cambiarObjeto(viejo: Objeto, nuevo: Objeto) = cambiar { cambiarObjeto(viejo, nuevo) }
    fun traerAlFrente(objeto: Objeto) = cambiar { traerAlFrente(objeto) }
    fun borrarObjeto(objeto: Objeto) = cambiar { borrarObjeto(objeto) }

    /** Solo cambia lo que se ve: guardarlo es cosa de [Libreta.cambiarPapel]. */
    fun mostrarPapel(papel: Papel) {
        hoja?.papel = papel
        alCambiar?.invoke()
    }

    private fun cambiar(en: Hoja<Trazo>? = hoja, accion: Hoja<Trazo>.() -> Unit) {
        seleccion.terminar()
        en?.accion()
        seleccion.revisar()
        revisarHistorial()
        revision++
        alCambiar?.invoke()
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
