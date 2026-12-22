package io.github.jgarro123.lasnotas

import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.roundToInt
import org.json.JSONObject

/** Crea o modifica un pincel propio. Nada cambia fuera de aquí hasta tocar Guardar. */
@Composable
fun EditorPincel(
    inicial: PincelPropio,
    existe: Boolean,
    cerrar: () -> Unit,
    guardar: (PincelPropio) -> Unit,
    duplicar: (PincelPropio) -> Unit,
    borrar: () -> Unit,
) {
    var nombre by rememberSaveable { mutableStateOf(inicial.nombre) }
    var ajuste by rememberSaveable(stateSaver = guardaAjuste) { mutableStateOf(inicial.ajuste) }
    var recuadro by remember { mutableStateOf<RecuadroPrueba?>(null) }
    var confirmando by remember { mutableStateOf(false) }
    val resultado = inicial.copy(nombre = nombre, ajuste = ajuste)

    // Un toque fuera no lo cierra: es fácil rozar el borde con la mano y perder los cambios.
    Dialog(cerrar, DialogProperties(dismissOnClickOutside = false, usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth(0.94f).fillMaxHeight(0.92f), shape = MaterialTheme.shapes.large, tonalElevation = 3.dp) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (existe) "Editar pincel" else "Crear pincel", style = MaterialTheme.typography.titleLarge)
                BoxWithConstraints(Modifier.weight(1f)) {
                    val prueba = @Composable { modifier: Modifier ->
                        Column(modifier) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Pruébalo aquí", Modifier.weight(1f))
                                TextButton({ recuadro?.limpiar() }) { Text("Limpiar") }
                            }
                            AndroidView(
                                factory = { RecuadroPrueba(it, ajuste).also { vista -> recuadro = vista } },
                                modifier = Modifier.fillMaxSize().clipToBounds()
                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                    .semantics { contentDescription = "Recuadro para probar el pincel" },
                                update = { it.ajuste = ajuste },
                            )
                        }
                    }
                    val controles = @Composable { modifier: Modifier ->
                        Controles(nombre, { nombre = it.take(PincelPropio.LARGO_NOMBRE) }, ajuste, { ajuste = it }, modifier)
                    }
                    if (maxWidth > 720.dp) {
                        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                            prueba(Modifier.weight(1f))
                            controles(Modifier.weight(1f))
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            prueba(Modifier.weight(0.4f))
                            controles(Modifier.weight(0.6f))
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (existe) {
                        TextButton({ confirmando = true }) { Text("Borrar") }
                        TextButton({
                            duplicar(resultado)
                            cerrar()
                        }) { Text("Guardar y duplicar") }
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(cerrar) { Text("Cancelar") }
                    Button({
                        guardar(resultado)
                        cerrar()
                    }) { Text("Guardar") }
                }
            }
        }
    }

    if (confirmando) {
        AlertDialog(
            onDismissRequest = { confirmando = false },
            title = { Text("¿Borrar «${inicial.nombre}»?") },
            text = { Text("Lo que ya escribiste con él no cambia.") },
            confirmButton = {
                TextButton({
                    borrar()
                    cerrar()
                }) { Text("Borrar") }
            },
            dismissButton = { TextButton({ confirmando = false }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun Controles(
    nombre: String,
    alNombrar: (String) -> Unit,
    ajuste: AjustePincel,
    alCambiar: (AjustePincel) -> Unit,
    modifier: Modifier,
) {
    val tipo = ajuste.tipo
    val rasgos = ajuste.rasgos
    var eligiendoColor by remember { mutableStateOf(false) }
    fun cambiar(nuevos: Rasgos) = alCambiar(ajuste.copy(rasgos = nuevos))

    Column(modifier.verticalScroll(rememberScrollState())) {
        OutlinedTextField(
            nombre, alNombrar, Modifier.fillMaxWidth(),
            label = { Text("Nombre") }, placeholder = { Text(tipo.nombre) }, singleLine = true,
        )
        Text("Basado en", Modifier.padding(top = 12.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TipoPincel.entries.forEach { otro ->
                FilterChip(otro == tipo, {
                    if (otro != tipo) alCambiar(AjustePincel(otro, ajuste.color, ajuste.grosor.coerceIn(otro.grosores)))
                }, { Text(otro.nombre) })
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            coloresPincel.forEach { (nombreColor, color) ->
                Muestra(nombreColor, color, elegida = color == ajuste.color) { alCambiar(ajuste.copy(color = color)) }
            }
            if (coloresPincel.none { it.second == ajuste.color }) {
                Muestra("Color propio", ajuste.color, elegida = true) { eligiendoColor = true }
            }
            TextButton({ eligiendoColor = true }) { Text("Otro color") }
        }

        Ajuste("Grosor", "%.1f".format(ajuste.grosor), ajuste.grosor, tipo.grosores) { alCambiar(ajuste.copy(grosor = it)) }
        Porcentaje("Sensibilidad a la presión", rasgos.presion, Rasgos.UNIDAD) { cambiar(rasgos.copy(presion = it)) }
        if (tipo.admiteForma) {
            Porcentaje("Punta plana", rasgos.aplanado, Rasgos.APLANADO) { cambiar(rasgos.copy(aplanado = it)) }
            Porcentaje("Esquinas redondas", rasgos.redondez, Rasgos.UNIDAD) { cambiar(rasgos.copy(redondez = it)) }
            Ajuste("Ángulo de la punta", "${rasgos.angulo.roundToInt()}°", rasgos.angulo, Rasgos.ANGULO) {
                cambiar(rasgos.copy(angulo = it.roundToInt().toFloat()))
            }
        }
        Porcentaje("Opacidad", rasgos.opacidad, Rasgos.OPACIDAD) { cambiar(rasgos.copy(opacidad = it)) }
        Porcentaje("Suavizado", rasgos.suavizado, Rasgos.UNIDAD) { cambiar(rasgos.copy(suavizado = it)) }
        if (tipo.admiteTextura) {
            Porcentaje("Textura", rasgos.textura, Rasgos.UNIDAD) { cambiar(rasgos.copy(textura = it)) }
        }
        TextButton({ cambiar(tipo.rasgos) }, enabled = rasgos != tipo.rasgos) { Text("Volver a los valores de ${tipo.nombre}") }
    }

    if (eligiendoColor) {
        SelectorColor(ajuste.color, { eligiendoColor = false }) {
            eligiendoColor = false
            alCambiar(ajuste.copy(color = it))
        }
    }
}

@Composable
private fun Porcentaje(nombre: String, valor: Float, rango: ClosedFloatingPointRange<Float>, alCambiar: (Float) -> Unit) =
    Ajuste(nombre, "${(valor * 100).roundToInt()} %", valor, rango) { alCambiar((it * 100).roundToInt() / 100f) }

@Composable
private fun Ajuste(
    nombre: String,
    lectura: String,
    valor: Float,
    rango: ClosedFloatingPointRange<Float>,
    alCambiar: (Float) -> Unit,
) {
    Row(Modifier.padding(top = 8.dp)) {
        Text(nombre, Modifier.weight(1f))
        Text(lectura)
    }
    Slider(
        valor, alCambiar,
        Modifier.height(36.dp).semantics {
            contentDescription = nombre
            stateDescription = lectura
        },
        valueRange = rango,
    )
}

/** Para no perder lo que se está editando si la tableta gira. */
internal val guardaPropio = Saver<PincelPropio?, String>(
    save = { it?.aJson()?.toString() },
    restore = { PincelPropio.deJson(JSONObject(it)) },
)

private val guardaAjuste = Saver<AjustePincel, String>(
    save = { it.aJson().toString() },
    restore = { AjustePincel.deJson(JSONObject(it)) },
)
