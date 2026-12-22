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
import android.widget.RelativeLayout
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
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
    private lateinit var panel: View
    private lateinit var favoritos: VistaFavoritos
    private var bordes = Insets.NONE
    private val preferencias by lazy { getSharedPreferences("pinceles", MODE_PRIVATE) }
    private val comodidad by lazy { getSharedPreferences("comodidad", MODE_PRIVATE) }
    private var verMedidor by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        pedirPantallaRapida()
        Drive.iniciar(this)
        pagina.cargarEstuche { preferencias.getString(CLAVE_ESTUCHE, null) }
        pagina.ajustes = Ajustes.deTexto(comodidad.getString(CLAVE_AJUSTES, null)) // se guardan con cada cambio
        pagina.borrador = AjusteBorrador.leer(this)

        lienzo = LienzoView(this, pagina)
        lienzo.hayPagina = { paso -> vecina(paso) != null }
        lienzo.irAPagina = { paso -> vecina(paso)?.let { libreta.irA(it, pagina) } }
        barra = compose {
            Barra(pagina, libreta, exportacion, verMedidor, { verMedidor = !verMedidor }, lienzo::ajustar)
            DialogoExportar(exportacion) // también para los cuadernos: esta vista siempre está activa
        }
        entregaPdf.observar()
        val medidor = compose { if (verMedidor) PanelMedidor(pagina) }
        val salir = compose { SalirPantallaCompleta(pagina) }
        panel = compose { PanelHerramienta(pagina, libreta) }
        favoritos = VistaFavoritos(this, pagina, lienzo, listOf(panel, salir), compose { BarraFavoritos(pagina) })

        // Vistas de Android, no Compose: así el lápiz llega al lienzo sin intermediarios.
        zona = FrameLayout(this).apply {
            addView(lienzo, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(medidor, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM or Gravity.END))
            addView(favoritos, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.LEFT))
            addView(panel, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
            addView(salir, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.END))
        }
        panel.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> apartarHoja() }
        ViewCompat.setOnApplyWindowInsetsListener(zona) { _, nuevos ->
            bordes = nuevos.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            apartarHoja()
            nuevos
        }
        // La barra cambia de lado moviendo reglas, sin sacar el lienzo de la pantalla.
        val editor = RelativeLayout(this).apply {
            barra.id = View.generateViewId()
            addView(barra)
            addView(zona)
        }
        // Los cuadernos tapan el editor en vez de reemplazarlo: así el lápiz ya está listo al abrir una hoja.
        val cuadernos = compose { PantallaCuadernos(libreta, pagina, exportacion, actualizador) }.apply { isClickable = true }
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

    /** La página de al lado: siguiente (1) o anterior (-1). */
    private fun vecina(paso: Int): String? {
        val biblioteca = libreta.biblioteca ?: return null
        val actual = biblioteca.paginas[pagina.hoja?.paginaId] ?: return null
        val paginas = biblioteca.paginasDe(actual.cuadernoId)
        return paginas.getOrNull(paginas.indexOfFirst { it.id == actual.id } + paso)?.id
    }

    /** Pone la barra en el lado elegido y muestra u oculta las del sistema. */
    @SuppressLint("RtlHardcoded") // izquierda y derecha son las de la mano, no las del idioma
    private fun colocarBarras() {
        val arriba = pagina.ajustes.lado == LadoBarra.ARRIBA
        val izquierda = pagina.ajustes.lado == LadoBarra.IZQUIERDA
        barra.layoutParams =
            if (arriba) RelativeLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
            else RelativeLayout.LayoutParams(WRAP_CONTENT, MATCH_PARENT).apply {
                addRule(if (izquierda) RelativeLayout.ALIGN_PARENT_LEFT else RelativeLayout.ALIGN_PARENT_RIGHT)
            }
        zona.layoutParams = RelativeLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT).apply {
            addRule(if (arriba) RelativeLayout.BELOW else if (izquierda) RelativeLayout.RIGHT_OF else RelativeLayout.LEFT_OF, barra.id)
        }

        val escribiendo = pagina.hoja != null
        val completa = escribiendo && pagina.pantallaCompleta
        val oscuro = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (completa) hide(WindowInsetsCompat.Type.systemBars()) else show(WindowInsetsCompat.Type.systemBars())
            // Con la barra a un lado, la hora y la batería quedan sobre la hoja, que siempre es clara.
            isAppearanceLightStatusBars = !oscuro || escribiendo && !arriba
        }
        apartarHoja()
    }

    /** Deja que la hoja baje lo que tapan el panel de opciones y las barras del sistema. */
    private fun apartarHoja() {
        val arriba = if (pagina.ajustes.lado == LadoBarra.ARRIBA && !pagina.pantallaCompleta) 0 else bordes.top
        lienzo.margenes(maxOf(arriba, panel.height), bordes.bottom)
        // El lado donde está la barra ya no toca el borde de la pantalla.
        val lado = pagina.ajustes.lado.takeUnless { pagina.pantallaCompleta }
        favoritos.apartar(
            Insets.of(
                if (lado == LadoBarra.IZQUIERDA) 0 else bordes.left, arriba,
                if (lado == LadoBarra.DERECHA) 0 else bordes.right, bordes.bottom,
            ),
        )
    }

    override fun onStop() {
        pagina.seleccion.terminar() // lo último movido o pegado también se guarda
        pagina.hoja?.consolidar()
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
        preferencias.edit().putString(CLAVE_ESTUCHE, pagina.estuche.aTexto()).apply()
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
        const val CLAVE_AJUSTES = "ajustes"
    }

    private fun compose(contenido: @Composable () -> Unit) = ComposeView(this).apply {
        setContent {
            MaterialTheme(if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme(), content = contenido)
        }
    }
}
