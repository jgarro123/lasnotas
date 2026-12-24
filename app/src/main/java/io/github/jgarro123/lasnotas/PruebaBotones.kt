package io.github.jgarro123.lasnotas

import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Window
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider

/** Lo que el lápiz ha dicho de sus botones mientras la prueba está abierta. */
class BotonesVistos {
    var lapiz by mutableStateOf(false)
        private set
    var primero by mutableStateOf(false)
        private set
    var segundo by mutableStateOf(false)
        private set
    var punta by mutableStateOf(false)
        private set

    /** Algo que la app no usa, con el nombre que le da Android. */
    var otra by mutableStateOf<String?>(null)
        private set

    /** Lo que está pulsado en este momento. */
    var ahora by mutableStateOf("nada")
        private set

    /** [esPunta]: dice ser la punta de borrador. [botones]: los que Android da por pulsados. */
    fun mirar(esPunta: Boolean, botones: Int) {
        val uno = botones and PRIMER_BOTON != 0
        val dos = botones and SEGUNDO_BOTON != 0
        val resto = botones and (PRIMER_BOTON or SEGUNDO_BOTON or MotionEvent.BUTTON_PRIMARY).inv()
        lapiz = true
        if (uno) primero = true
        if (dos) segundo = true
        if (esPunta) punta = true
        if (resto != 0) otra = "botones $resto"
        ahora = when {
            uno && dos -> "los dos botones"
            uno -> "el primer botón"
            dos -> "el segundo botón"
            esPunta -> "la punta de borrador"
            resto != 0 -> "otra señal"
            else -> "nada"
        }
    }

    fun tecla(nombre: String) {
        otra = nombre
    }
}

/** «Presiona cada botón», y dice cuál llegó. Solo mira mientras está abierta. [alVerSegundo]: apareció el segundo. */
@Composable
fun DialogoPruebaBotones(cerrar: () -> Unit, alVerSegundo: () -> Unit) {
    val vistos = remember { BotonesVistos() }
    LaunchedEffect(vistos.segundo) { if (vistos.segundo) alVerSegundo() }
    AlertDialog(
        onDismissRequest = cerrar,
        title = { Text("Presiona cada botón") },
        text = {
            Vigilar(vistos)
            Column(Modifier.fillMaxWidth().heightIn(min = 160.dp).verticalScroll(rememberScrollState())) {
                Text("Acerca el lápiz a esta ventana y mantén presionado cada botón un segundo.")
                Text("Ahora: ${vistos.ahora}", Modifier.padding(vertical = 12.dp), style = MaterialTheme.typography.titleMedium)
                Text(if (vistos.primero) "✓ Primer botón: detectado" else "Primer botón: sin detectar")
                Text(if (vistos.segundo) "✓ Segundo botón: detectado. Ya puedes elegir su uso." else "Segundo botón: sin detectar")
                if (vistos.punta) Text("✓ Punta de borrador, o un botón que avisa como si lo fuera: borra")
                vistos.otra?.let { Text("Llegó otra señal que la app aún no usa: $it") }
                Text(
                    when {
                        !vistos.lapiz -> "El lápiz todavía no ha avisado aquí."
                        vistos.segundo -> ""
                        else -> "Si presionas el segundo y aquí no cambia nada, esta tablet no le avisa de él a la app. " +
                            "Puede que lo use la tablet para otra cosa: míralo en los ajustes de Android, en el apartado del lápiz."
                    },
                    Modifier.padding(top = 12.dp),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = { TextButton(cerrar) { Text("Listo") } },
    )
}

/** Mira lo que llega a la ventana del diálogo, sin quedarse con nada, y la deja como estaba al cerrarse. */
@Composable
private fun Vigilar(vistos: BotonesVistos) {
    val vista = LocalView.current
    DisposableEffect(vista) {
        val ventana = (vista.parent as? DialogWindowProvider)?.window
        val original = ventana?.callback
        if (ventana != null && original != null) ventana.callback = Vigia(original, vistos)
        onDispose { if (ventana != null && original != null) ventana.callback = original }
    }
}

private class Vigia(private val original: Window.Callback, private val vistos: BotonesVistos) : Window.Callback by original {
    override fun dispatchTouchEvent(evento: MotionEvent?): Boolean {
        mirar(evento)
        return original.dispatchTouchEvent(evento)
    }

    /** Por aquí llega el lápiz cuando está en el aire. */
    override fun dispatchGenericMotionEvent(evento: MotionEvent?): Boolean {
        mirar(evento)
        return original.dispatchGenericMotionEvent(evento)
    }

    /** Android se queda con las teclas de los botones del lápiz, pero algún fabricante puede dejarlas pasar. */
    override fun dispatchKeyEvent(evento: KeyEvent?): Boolean {
        if (evento != null && evento.action == KeyEvent.ACTION_DOWN && evento.keyCode !in DE_LA_TABLET) {
            vistos.tecla(KeyEvent.keyCodeToString(evento.keyCode))
        }
        return original.dispatchKeyEvent(evento)
    }

    private fun mirar(evento: MotionEvent?) {
        if (evento == null) return
        val tipo = evento.getToolType(0)
        val esPunta = tipo == MotionEvent.TOOL_TYPE_ERASER
        if (esPunta || tipo == MotionEvent.TOOL_TYPE_STYLUS) vistos.mirar(esPunta, evento.buttonState)
    }

    private companion object {
        val DE_LA_TABLET = setOf(
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE, KeyEvent.KEYCODE_POWER,
        )
    }
}
