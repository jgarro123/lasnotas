package io.github.jgarro123.lasnotas

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.jgarro123.lasnotas.almacen.Cuaderno
import io.github.jgarro123.lasnotas.almacen.PaginaGuardada
import io.github.jgarro123.lasnotas.almacen.Papel

/** Lo que se despliega bajo la barra. Solo hay uno abierto a la vez. */
enum class Panel { PINCEL, BORRADOR, ENLACE, COLOR, GROSOR, FONDO, AMPLIAR, PAGINAS, NUBE, MENU }

/** Dónde estamos: el cuaderno y la página [i] de [paginas], o la hoja en blanco que va después de la última. */
class Lugar(val cuaderno: Cuaderno, val paginas: List<PaginaGuardada>, val i: Int) {
    val esNueva get() = i == paginas.size
    val corto get() = if (esNueva) "Nueva" else "${i + 1} de ${paginas.size}"
    val texto get() = if (esNueva) "Hoja nueva" else "Página $corto"
    val anterior get() = paginas.getOrNull(i - 1)?.id
    val siguiente get() = paginas.getOrNull(i + 1)?.id
}

/** Lo que hace cada botón, esté en la barra o en la nube: así los dos sitios se comportan igual. */
class Mando(val pagina: Pagina, val libreta: Libreta, private val exportacion: Exportacion, val ajustarZoom: () -> Unit) {
    var verMedidor by mutableStateOf(false)

    /** Se está viendo la configuración: se abre con la tuerca, desde el inicio o al escribir. */
    var configurando by mutableStateOf(false)

    /** La página cuya hoja se está configurando, o null. */
    var configurandoHoja by mutableStateOf<String?>(null)

    /** Abre el selector de fotos de Android. Lo pone la barra, que siempre está activa. */
    var pedirImagen: () -> Unit = {}

    /** Lo mismo, con el selector de archivos, para meter un PDF en el cuaderno. */
    var pedirPdf: () -> Unit = {}

    fun lugar(): Lugar? {
        val biblioteca = libreta.biblioteca ?: return null
        val hoja = pagina.hoja ?: return null
        val cuaderno = biblioteca.cuadernos[pagina.tira.cuadernoId] ?: return null
        val paginas = biblioteca.paginasDe(cuaderno.id)
        return Lugar(cuaderno, paginas, paginas.indexOfFirst { it.id == hoja.paginaId }.let { if (it < 0) paginas.size else it })
    }

    /** Abre [panel] bajo [ancla], o lo cierra si ya era el abierto. */
    fun alternar(panel: Panel, ancla: Int) = if (pagina.abierto == panel) pagina.cerrarPanel() else pagina.abrir(panel, ancla)

    // --- Desde la barra: el primer toque elige y el segundo abre los ajustes ---

    fun tocar(tipo: TipoPincel, ancla: Int) =
        tocarPincel(pagina.estuche.esDeFabrica(tipo), ancla) { pagina.estuche = pagina.estuche.elegir(tipo) }

    fun tocar(propio: PincelPropio, ancla: Int) =
        tocarPincel(pagina.estuche.propioElegido?.id == propio.id, ancla) { pagina.estuche = pagina.estuche.usarPropio(propio) }

    private fun tocarPincel(yaElegido: Boolean, ancla: Int, elegir: () -> Unit) {
        if (yaElegido && pagina.herramienta == Herramienta.LAPIZ) return alternar(Panel.PINCEL, ancla)
        elegir()
        pagina.herramienta = Herramienta.LAPIZ
        pagina.cerrarPanel()
    }

    fun tocar(util: Util, ancla: Int) {
        when {
            util == Util.BORRADOR && pagina.herramienta == Herramienta.BORRADOR -> alternar(Panel.BORRADOR, ancla)
            util == Util.ENLACE && pagina.herramienta == Herramienta.ENLACE -> alternar(Panel.ENLACE, ancla)
            else -> usar(util, ancla, "la barra")
        }
    }

    // --- Desde la nube: solo se usa, nunca se configura ---

    fun usar(pincel: AjustePincel) {
        pagina.estuche = pagina.estuche.usarFavorito(pincel)
        pagina.herramienta = Herramienta.LAPIZ
        pagina.cerrarPanel()
    }

    fun usar(tinta: Tinta) {
        pintarCon(tinta.color)
        pagina.cerrarPanel()
    }

    fun usar(util: Util, ancla: Int, desde: String = "la nube") {
        when (util) {
            Util.COLOR -> return alternar(Panel.COLOR, ancla)
            Util.GROSOR -> return alternar(Panel.GROSOR, ancla)
            Util.BORRADOR -> {
                pagina.herramienta = Herramienta.BORRADOR
                pagina.registro.eligioBorrador(desde, System.nanoTime() / 1_000_000) // el mismo reloj de los toques
            }
            Util.LAZO -> pagina.herramienta = Herramienta.LAZO
            Util.IMAGEN, Util.TEXTO -> objetos(util)
            Util.ENLACE -> pagina.herramienta = Herramienta.ENLACE
            Util.INSERTAR_PDF -> pedirPdf()
            Util.HOJA -> return alternar(Panel.FONDO, ancla)
            Util.AMPLIAR -> return alternar(Panel.AMPLIAR, ancla)
            Util.NUEVA_PAGINA -> lugar()?.let { libreta.nuevaPagina(it.cuaderno.id, it.i + 1, pagina) }
            Util.ZOOM -> pagina.ajustes = pagina.ajustes.copy(zoomFijo = !pagina.ajustes.zoomFijo)
            Util.DEDO -> pagina.conDedo = !pagina.conDedo
            Util.PDF -> lugar()?.let { exportacion.elegir(libreta.biblioteca, it.cuaderno.id, pagina.hoja, pagina.cargadas.values) }
            Util.PANTALLA_COMPLETA -> pagina.pantallaCompleta = !pagina.pantallaCompleta
            Util.ORGANIZAR_PAGINAS -> libreta.organizarPaginas(pagina)
        }
        pagina.cerrarPanel()
    }

    /** El primer toque deja elegir y mover lo que ya hay; el segundo añade. */
    private fun objetos(util: Util) {
        val yaElegido = pagina.herramienta == Herramienta.OBJETOS && pagina.utilObjetos == util
        pagina.herramienta = Herramienta.OBJETOS
        pagina.utilObjetos = util
        if (yaElegido) anadir()
    }

    /** Pone ese papel a la página abierta o a todo el cuaderno. Se ve al momento. */
    fun ponerFondo(papel: Papel, todas: Boolean) {
        if (todas) libreta.cambiarPapelDelCuaderno(pagina.tira.cuadernoId, papel)
        else libreta.estrenar(pagina) { pagina.hoja?.let { libreta.cambiarPapel(it.paginaId, papel, todas = false) } }
    }

    fun configurarHoja() = libreta.estrenar(pagina) { configurandoHoja = pagina.hoja?.paginaId }

    fun anadir() {
        if (pagina.utilObjetos == Util.IMAGEN) pedirImagen() else pagina.nuevoTexto = true
    }

    /** Cambia el color del pincel y vuelve a él: quien elige un color va a escribir. */
    fun pintarCon(color: Int) {
        pagina.estuche = pagina.estuche.retocar(color = opaco(color))
        pagina.herramienta = Herramienta.LAPIZ
    }

    /** Pone o quita algo de la nube. Si estaba oculta y se pone algo, aparece. */
    fun marcar(favorito: Favorito) {
        val nuevo = favorito !in pagina.estuche.favoritos
        pagina.estuche = pagina.estuche.alternar(favorito)
        if (nuevo && !pagina.ajustes.favoritos.visible) pagina.cambiarFavoritos { copy(visible = true) }
    }

    /** Si está elegida o puesta. Null si solo es una acción. */
    fun estado(util: Util): Boolean? = when (util) {
        Util.BORRADOR -> pagina.herramienta == Herramienta.BORRADOR
        Util.LAZO -> pagina.herramienta == Herramienta.LAZO
        Util.ENLACE -> pagina.herramienta == Herramienta.ENLACE
        Util.IMAGEN, Util.TEXTO -> pagina.herramienta == Herramienta.OBJETOS && pagina.utilObjetos == util
        Util.ZOOM -> pagina.ajustes.zoomFijo
        Util.DEDO -> pagina.conDedo
        else -> null
    }
}
