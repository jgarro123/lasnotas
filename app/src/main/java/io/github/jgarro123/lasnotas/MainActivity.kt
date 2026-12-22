package io.github.jgarro123.lasnotas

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
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView

class MainActivity : ComponentActivity() {
    private val pagina: Pagina by viewModels()
    private val libreta: Libreta by viewModels()
    private val exportacion: Exportacion by viewModels()
    private val entregaPdf = EntregaPdf(this) { exportacion }
    private lateinit var lienzo: LienzoView
    private val preferencias by lazy { getSharedPreferences("pinceles", MODE_PRIVATE) }
    private var verMedidor by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        pedirPantallaRapida()
        Drive.iniciar(this)
        pagina.cargarEstuche { preferencias.getString(CLAVE_ESTUCHE, null) }

        lienzo = LienzoView(this, pagina)
        val barra = compose {
            Barra(pagina, libreta, exportacion, verMedidor, { verMedidor = !verMedidor }, lienzo::ajustar)
            DialogoExportar(exportacion) // también para los cuadernos: esta vista siempre está activa
        }
        entregaPdf.observar()
        val medidor = compose { if (verMedidor) PanelMedidor(pagina) }

        // Vistas de Android, no Compose: así el lápiz llega al lienzo sin intermediarios.
        val zona = FrameLayout(this).apply {
            addView(lienzo, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(medidor, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.END))
        }
        val editor = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(barra, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(zona, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        }
        // Los cuadernos tapan el editor en vez de reemplazarlo: así el lápiz ya está listo al abrir una hoja.
        val cuadernos = compose { PantallaCuadernos(libreta, pagina, exportacion) }.apply { isClickable = true }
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
        }
        acomodar()
        pagina.alCambiarHoja = {
            lienzo.pausar()
            lienzo.ajustar()
            acomodar()
        }
    }

    override fun onStop() {
        pagina.hoja?.consolidar()
        if (!isChangingConfigurations) Drive.programar(applicationContext)
        super.onStop()
    }

    override fun onDestroy() {
        pagina.alCambiarHoja = null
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
    }

    private fun compose(contenido: @Composable () -> Unit) = ComposeView(this).apply {
        setContent {
            MaterialTheme(if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme(), content = contenido)
        }
    }
}
