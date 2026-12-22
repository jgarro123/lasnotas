package io.github.jgarro123.lasnotas

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import android.view.InputDevice
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Qué dijo el lápiz en cada toque y qué se hizo: para entender por qué se borró. Lo más reciente, primero. */
@Composable
fun DialogoToques(registro: RegistroLapiz, cerrar: () -> Unit) {
    val contexto = LocalContext.current
    val toques = remember { registro.ultimos() }
    var soloBorrar by remember { mutableStateOf(true) }
    val vistos = if (soloBorrar) toques.filter { it.quisoBorrar } else toques

    AlertDialog(
        onDismissRequest = cerrar,
        title = { Text("Últimos toques del lápiz") },
        text = {
            Column {
                Text(
                    "Los últimos ${toques.size}. Se olvidan al cerrar la app y no guardan nada de lo que escribes.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Interruptor("Ver solo los de borrar", soloBorrar) { soloBorrar = it }
                if (vistos.isEmpty()) Text(if (toques.isEmpty()) "Escribe algo y vuelve aquí." else "Ninguno borró ni lo intentó.")
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(vistos) { toque ->
                        Column(Modifier.padding(vertical = 8.dp)) {
                            Text("${hora(toque)} · ${toque.titulo()}", style = MaterialTheme.typography.titleSmall)
                            Text(toque.detalle(), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(cerrar) { Text("Listo") } },
        dismissButton = {
            TextButton({
                val equipo = "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}, v${BuildConfig.VERSION_NAME}"
                val lapices = toques.filter { !it.conDedo }.map { it.dispositivo }.distinct().mapNotNull { InputDevice.getDevice(it)?.name }
                val texto = listOf(equipo, "Lápiz: ${lapices.joinToString().ifEmpty { "—" }}") +
                    toques.map { "${hora(it)} ${it.titulo()}\n${it.detalle()}" }
                contexto.getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("Toques del lápiz", texto.joinToString("\n\n")))
            }, enabled = toques.isNotEmpty()) { Text("Copiar todos") }
        },
    )
}

private fun hora(toque: RegistroLapiz.Toque) = SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(Date(toque.hora))
