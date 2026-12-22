package io.github.jgarro123.lasnotas

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                Surface(Modifier.fillMaxSize()) { PantallaInicio() }
            }
        }
    }
}

private sealed interface Estado {
    data object Comprobando : Estado
    data object AlDia : Estado
    data object SinRespuesta : Estado
    data class HayNueva(val actualizacion: Actualizacion) : Estado
}

@Composable
private fun PantallaInicio() {
    var estado by remember { mutableStateOf<Estado>(Estado.Comprobando) }
    var intento by remember { mutableIntStateOf(0) }
    val navegador = LocalUriHandler.current

    // Se ejecuta al abrir la app y cada vez que se toca «Comprobar de nuevo».
    LaunchedEffect(intento) {
        estado = Estado.Comprobando
        estado = withContext(Dispatchers.IO) { comprobar() }
    }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Las notas", style = MaterialTheme.typography.displaySmall)
        Text("Versión ${BuildConfig.VERSION_NAME}")
        when (val actual = estado) {
            Estado.Comprobando -> Text("Buscando actualizaciones…")
            Estado.AlDia -> Text("Tienes la última versión.")
            Estado.SinRespuesta -> Text("No se pudo comprobar si hay actualizaciones.")
            is Estado.HayNueva -> {
                Text("Hay una versión nueva: ${actual.actualizacion.version}")
                Button({ navegador.openUri(actual.actualizacion.url) }) { Text("Descargar") }
            }
        }
        if (estado != Estado.Comprobando) {
            OutlinedButton({ intento++ }) { Text("Comprobar de nuevo") }
        }
    }
}

private fun comprobar(): Estado = try {
    buscarActualizacion(BuildConfig.VERSION_NAME)?.let(Estado::HayNueva) ?: Estado.AlDia
} catch (error: IOException) {
    Log.w("Actualizaciones", "Sin respuesta de GitHub", error)
    Estado.SinRespuesta
} catch (error: JSONException) {
    Log.w("Actualizaciones", "Respuesta de GitHub inesperada", error)
    Estado.SinRespuesta
}
