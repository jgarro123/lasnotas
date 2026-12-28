package io.github.jgarro123.lasnotas

import android.annotation.SuppressLint
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import io.github.jgarro123.lasnotas.almacen.PeticionInvalida

class MainActivity : ComponentActivity() {
    private val pagina: Pagina by viewModels()
    private val libreta: Libreta by viewModels()
    private val exportacion: Exportacion by viewModels()
    private val actualizador: Actualizador by viewModels()
    private val entregaPdf = EntregaPdf(this) { exportacion }
    private lateinit var lienzo: LienzoView
    private lateinit var barra: View
    private lateinit var zona: View
    private lateinit var avisos: View
    private lateinit var panel: VistaPanel
    private lateinit var nube: VistaFavoritos
    private lateinit var opciones: VistaOpciones
    private lateinit var mando: Mando
    private var bordes = Insets.NONE
    private val preferencias by lazy { getSharedPreferences("pinceles", MODE_PRIVATE) }
    private val comodidad by lazy { getSharedPreferences("comodidad", MODE_PRIVATE) }
    private var teclado = 0
    private var viendoToques by mutableStateOf(false)

    @SuppressLint("RtlHardcoded") // lo que flota se coloca en píxeles desde la izquierda, en cualquier idioma
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        pedirPantallaRapida()
        Drive.iniciar(this)
        // Solo desde su icono: si la abre MI lector, se va directo a la hoja.
        Arranque.alCrear(savedInstanceState == null && intent?.action == Intent.ACTION_MAIN)
        pagina.cargarEstuche({ preferencias.getString(CLAVE_PALETAS, null) }) { preferencias.getString(CLAVE_ESTUCHE, null) }
        pagina.ajustes = Ajustes.deTexto(comodidad.getString(CLAVE_AJUSTES, null)) // se guardan con cada cambio
        pagina.borrador = AjusteBorrador.leer(this)

        lienzo = LienzoView(this, pagina)
        lienzo.alVer = libreta::acercar
        mando = Mando(pagina, libreta, exportacion, lienzo::ajustar)
        barra = compose(R.id.zona_barra) {
            Barra(mando)
            if (mando.configurando) DialogoConfiguracion(pagina.ajustes, { mando.configurando = false }, { viendoToques = true }) { pagina.ajustes = it }
            if (viendoToques) DialogoToques(pagina.registro) { viendoToques = false }
            DialogoExportar(exportacion) // también para los cuadernos: esta vista siempre está activa
        }
        entregaPdf.observar()
        val medidor = compose { if (mando.verMedidor) PanelMedidor(pagina) }
        val salir = compose { SalirPantallaCompleta(pagina) }
        avisos = compose(R.id.zona_avisos) { AvisosHoja(mando) }
        nube = VistaFavoritos(this, pagina, lienzo, listOf(avisos, salir), compose(R.id.zona_nube) { Nube(mando) })
        opciones = VistaOpciones(this, lienzo, compose(R.id.zona_opciones) { Opciones(mando) })
        panel = VistaPanel(this, pagina, lienzo, nube, compose(R.id.zona_panel) { PanelBarra(mando) })

        // Al escribir, el panel se esconde sin recomponer nada; se cierra de verdad al levantar el lápiz.
        lienzo.alTocar = { evento ->
            if (pagina.abierto != null) panel.visibility = View.INVISIBLE
            if (opciones.height > 0 && !lienzo.siguenALaVista(evento)) opciones.tocando = true
        }
        lienzo.alSoltar = {
            if (pagina.abierto != null && panel.visibility == View.INVISIBLE) pagina.cerrarPanel()
            if (opciones.tocando) opciones.tocando = false
        }
        lienzo.alMoverMarco = {
            opciones.cerca = pagina.herramienta == Herramienta.ENLACE && pagina.objetoElegido == null
            opciones.seguir(it)
        }
        lienzo.alSeguirEnlace = { libreta.seguirEnlace(it, pagina) }
        lienzo.alSeguirZona = { libreta.seguirZona(it, pagina) }

        // Vistas de Android, no Compose: así el lápiz llega al lienzo sin intermediarios.
        zona = FrameLayout(this).apply {
            addView(lienzo, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(medidor, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM or Gravity.END))
            addView(avisos, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
            for (flotante in listOf(opciones, nube, panel)) {
                addView(flotante, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.LEFT))
            }
            addView(salir, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.END))
        }
        avisos.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> apartarHoja() }
        ViewCompat.setOnApplyWindowInsetsListener(zona) { _, nuevos ->
            bordes = nuevos.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            teclado = nuevos.getInsets(WindowInsetsCompat.Type.ime()).bottom
            apartarHoja()
            nuevos
        }
        val editor = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(barra, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(zona, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        }
        // Los cuadernos tapan el editor en vez de reemplazarlo: así el lápiz ya está listo al abrir una hoja.
        val cuadernos = compose(R.id.zona_cuadernos) {
            PantallaCuadernos(libreta, pagina, exportacion, actualizador) { mando.configurando = true }
        }.apply { isClickable = true }
        setContentView(
            FrameLayout(this).apply {
                addView(editor, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
                addView(cuadernos, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            },
        )

        fun acomodar() {
            val escribiendo = pagina.hoja != null
            cuadernos.visibility = if (escribiendo) View.GONE else View.VISIBLE
            editor.importantForAccessibility =
                if (escribiendo) View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                else View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            mantenerPantalla()
            colocarBarras()
        }
        acomodar()
        pagina.alCambiarHoja = {
            lienzo.pausar()
            lienzo.encuadrar()
            acomodar()
        }
        pagina.alCambiarAjustes = {
            comodidad.edit().putString(CLAVE_AJUSTES, pagina.ajustes.aTexto()).apply()
            mantenerPantalla()
            colocarBarras()
        }
        // Al girar la pantalla vuelve a llegar la misma petición, que ya se atendió.
        if (savedInstanceState == null) atender(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        atender(intent)
    }

    private fun atender(intent: Intent?) {
        try {
            peticionDe(intent)?.let { libreta.pedir(it, pagina) }
        } catch (e: PeticionInvalida) {
            libreta.aviso = e.message
        }
    }

    /**
     * Android la suelta solo cuando la app deja de verse, y el botón de apagar funciona igual. Ponerla como
     * ya estaba no hace nada. Al escribir no se llama.
     */
    private fun mantenerPantalla() {
        zona.keepScreenOn = pagina.hoja != null && pagina.ajustes.pantallaEncendida
    }

    /** Muestra u oculta las barras del sistema. */
    private fun colocarBarras() {
        val escribiendo = pagina.hoja != null
        val completa = escribiendo && pagina.pantallaCompleta
        val oscuro = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (completa) hide(WindowInsetsCompat.Type.systemBars()) else show(WindowInsetsCompat.Type.systemBars())
            isAppearanceLightStatusBars = !oscuro
        }
        apartarHoja()
    }

    /** Deja que la hoja baje lo que tapan los avisos y las barras del sistema, y aparta de ellos lo que flota. */
    private fun apartarHoja() {
        // La barra ya aparta la de estado.
        val arriba = if (pagina.pantallaCompleta) bordes.top else 0
        lienzo.margenes(maxOf(arriba, avisos.height), bordes.bottom)
        nube.apartar(Insets.of(bordes.left, arriba, bordes.right, bordes.bottom))
        val bajoAvisos = Insets.of(bordes.left, maxOf(arriba, avisos.height), bordes.right, bordes.bottom)
        opciones.apartar(bajoAvisos)
        panel.apartar(Insets.of(bordes.left, bajoAvisos.top, bordes.right, maxOf(bordes.bottom, teclado)))
    }

    override fun onStop() {
        pagina.seleccion.terminar() // lo último movido o pegado también se guarda
        pagina.cargadas.values.forEach { it.consolidar() }
        Escritura.terminar()
        if (!isChangingConfigurations) Drive.programar(applicationContext)
        super.onStop()
    }

    override fun onDestroy() {
        pagina.alCambiarHoja = null
        pagina.alCambiarAjustes = null
        super.onDestroy()
    }

    override fun onPause() {
        lienzo.pausar()
        preferencias.edit()
            .putString(CLAVE_ESTUCHE, pagina.estuche.aTexto())
            .putString(CLAVE_PALETAS, pagina.paletas.value.aTexto())
            .apply()
        super.onPause()
    }

    /** Pide la mayor frecuencia que ofrezca la pantalla sin cambiar la resolución. */
    @Suppress("DEPRECATION") // Activity.display exige Android 11; esto sirve desde Android 10.
    private fun pedirPantallaRapida() {
        val pantalla = windowManager.defaultDisplay
        val actual = pantalla.mode
        val mejor = pantalla.supportedModes
            .filter { it.physicalWidth == actual.physicalWidth && it.physicalHeight == actual.physicalHeight }
            .maxByOrNull { it.refreshRate } ?: return
        window.attributes = window.attributes.apply { preferredDisplayModeId = mejor.modeId }
    }

    private companion object {
        const val CLAVE_ESTUCHE = "estuche"
        const val CLAVE_PALETAS = "paletas"
        const val CLAVE_AJUSTES = "ajustes"
    }

    /** [clave]: un id fijo si guarda algo a medio editar, para que no se pierda si Android recrea la pantalla. */
    private fun compose(clave: Int = View.NO_ID, contenido: @Composable () -> Unit) = ComposeView(this).apply {
        id = clave
        setContent {
            CompositionLocalProvider(LocalPaletas provides pagina.paletas) {
                TemaNotas(contenido)
            }
        }
    }
}
