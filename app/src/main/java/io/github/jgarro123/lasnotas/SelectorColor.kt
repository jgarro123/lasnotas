package io.github.jgarro123.lasnotas

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

/** Los recientes y las paletas del usuario, a mano de cualquier selector sin pasarlos de función en función. */
val LocalPaletas = staticCompositionLocalOf<MutableState<Paletas>> { mutableStateOf(Paletas()) }

private data class Hsv(val tono: Float, val intensidad: Float, val brillo: Float) {
    val color get() = android.graphics.Color.HSVToColor(floatArrayOf(tono, intensidad, brillo))

    companion object {
        fun de(color: Int) = FloatArray(3).also { android.graphics.Color.colorToHSV(color, it) }.let { Hsv(it[0], it[1], it[2]) }
    }
}

/** Un color, a un toque. */
@Composable
internal fun Muestra(nombre: String, color: Int, elegida: Boolean, alTocar: () -> Unit) = Box(
    Modifier
        .size(BOTON)
        .clip(CircleShape)
        .selectable(elegida, role = Role.RadioButton, onClick = alTocar)
        .semantics { contentDescription = nombre },
    contentAlignment = Alignment.Center,
) {
    if (elegida) Box(Modifier.size(36.dp).border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape))
    Gota(color)
}

@Composable
internal fun Gota(color: Int, modifier: Modifier = Modifier) =
    Box(modifier.size(26.dp).background(Color(opaco(color)), CircleShape).border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape))

@Composable
internal fun FilasDeColores(colores: List<Int>, elegido: Int?, elegir: (Int) -> Unit) = colores.chunked(6).forEach { fila ->
    Row(Modifier.fillMaxWidth()) {
        fila.forEach { color -> Muestra(nombreDeColor(color), color, elegido == color) { elegir(color) } }
    }
}

/**
 * Todo para elegir un color: paletas, recientes, mezclador y código. Se aplica al tocarlo; al mezclar, al
 * levantar el dedo, para que cada elección sea un solo paso de deshacer.
 *
 * @param junto lo que va al lado del código, por ejemplo la estrella.
 */
@Composable
internal fun ColumnScope.PaletaColores(color: Int, elegir: (Int) -> Unit, junto: @Composable () -> Unit = {}) {
    var paletas by LocalPaletas.current
    val actual = opaco(color)
    val antes = rememberSaveable { actual }
    var hsv by remember { mutableStateOf(Hsv.de(actual)) }
    var mezclando by remember { mutableStateOf(false) }
    // Un gris no recuerda su tono: solo se vuelve a calcular si el color cambió en otra parte.
    LaunchedEffect(actual) { if (!mezclando && hsv.color != actual) hsv = Hsv.de(actual) }

    fun usar(nuevo: Int) {
        paletas = paletas.usado(nuevo)
        elegir(opaco(nuevo))
    }

    Pestanas(actual, ::usar)
    if (paletas.recientes.isNotEmpty()) {
        Text("Recientes", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelLarge)
        FilasDeColores(paletas.recientes, null, ::usar)
    }

    val soltar = {
        mezclando = false
        usar(hsv.color)
    }
    Tirador(
        Modifier.padding(top = 4.dp).fillMaxWidth().height(130.dp).clip(RoundedCornerShape(12.dp)).semantics {
            contentDescription = "Intensidad y brillo"
            stateDescription = "Intensidad ${(hsv.intensidad * 100).toInt()} %, brillo ${(hsv.brillo * 100).toInt()} %"
            fun paso(nombre: String, intensidad: Float, brillo: Float) = CustomAccessibilityAction(nombre) {
                usar(hsv.copy(intensidad = (hsv.intensidad + intensidad).coerceIn(0f, 1f), brillo = (hsv.brillo + brillo).coerceIn(0f, 1f)).color)
                true
            }
            customActions = listOf(paso("Más intenso", 0.1f, 0f), paso("Menos intenso", -0.1f, 0f), paso("Más claro", 0f, 0.1f), paso("Más oscuro", 0f, -0.1f))
        },
        x = hsv.intensidad, y = 1 - hsv.brillo,
        fondo = {
            drawRect(Color.hsv(hsv.tono.coerceIn(0f, 360f), 1f, 1f))
            drawRect(Brush.horizontalGradient(listOf(Color.White, Color.White.copy(alpha = 0f))))
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
        },
        mover = { x, y ->
            mezclando = true
            hsv = hsv.copy(intensidad = x, brillo = 1 - y)
        },
        soltar = soltar,
    )
    Tirador(
        Modifier.fillMaxWidth().height(BOTON).semantics {
            contentDescription = "Tono"
            progressBarRangeInfo = ProgressBarRangeInfo(hsv.tono, 0f..360f)
            setProgress { tono ->
                hsv = hsv.copy(tono = tono.coerceIn(0f, 360f))
                usar(hsv.color)
                true
            }
        },
        x = hsv.tono / 360, y = 0.5f,
        fondo = {
            val alto = 16.dp.toPx()
            drawRoundRect(Brush.horizontalGradient(tonos), Offset(0f, (size.height - alto) / 2), Size(size.width, alto), CornerRadius(alto / 2))
        },
        mover = { x, _ ->
            mezclando = true
            hsv = hsv.copy(tono = x * 360)
        },
        soltar = soltar,
    )

    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        val visible = if (mezclando) hsv.color else actual
        var codigo by remember(visible) { mutableStateOf(codigoDe(visible)) }
        OutlinedTextField(
            codigo,
            { nuevo ->
                codigo = nuevo.uppercase().filter { it == '#' || it.digitToIntOrNull(16) != null }.take(7)
                colorDeCodigo(codigo)?.takeIf { it != actual }?.let(::usar)
            },
            Modifier.width(132.dp),
            label = { Text("Código") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.Characters, autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Done),
        )
        Row(Modifier.weight(1f).height(36.dp).clip(RoundedCornerShape(8.dp)).border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))) {
            Box(
                Modifier.weight(1f).fillMaxSize().background(Color(antes))
                    .clickable(onClickLabel = "Volver a este color", role = Role.Button) { usar(antes) }
                    .semantics { contentDescription = "Antes: ${nombreDeColor(antes)}" },
            )
            Box(Modifier.weight(1f).fillMaxSize().background(Color(visible)).semantics { contentDescription = "Ahora: ${nombreDeColor(visible)}" })
        }
        junto()
    }
}

private val tonos = List(7) { Color.hsv(it * 60f % 360, 1f, 1f) }
internal val ruedaDeColores = Brush.sweepGradient(tonos)

/** Las paletas de fábrica y las propias, una a la vez. */
@Composable
private fun ColumnScope.Pestanas(color: Int, elegir: (Int) -> Unit) {
    var paletas by LocalPaletas.current
    val todas = paletasDeFabrica + paletas.propias
    var elegida by rememberSaveable { mutableIntStateOf(0) }
    val paleta = todas.getOrElse(elegida) { todas.first() }
    val propia = paleta in paletas.propias
    var creando by rememberSaveable { mutableStateOf(false) }
    var borrando by remember { mutableStateOf(false) }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
            todas.forEachIndexed { i, una ->
                val esta = una == paleta
                val tinta = MaterialTheme.colorScheme.onSurface
                Box(
                    Modifier.heightIn(min = BOTON).selectable(esta, role = Role.Tab) { elegida = i }
                        .drawBehind { if (esta) drawRect(tinta, Offset(0f, size.height - 2.dp.toPx()), Size(size.width, 2.dp.toPx())) }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(una.nombre, color = if (esta) tinta else MaterialTheme.colorScheme.onSurfaceVariant, softWrap = false)
                }
            }
        }
        BotonIcono(Iconos.Agregar, "Nueva paleta") { creando = true }
    }
    FilasDeColores(paleta.colores, color, elegir)
    if (propia) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            TextButton({ paletas = paletas.alternar(paleta.nombre, color) }) {
                Text(if (color in paleta.colores) "Quitar este color" else "Guardar aquí este color")
            }
            TextButton({ borrando = true }) { Text("Borrar paleta") }
        }
    }

    if (creando) DialogoPaleta(color, { creando = false }) {
        elegida = todas.size
        paletas = paletas.crear(it, color)
    }
    if (borrando) AlertDialog(
        onDismissRequest = { borrando = false },
        title = { Text("¿Borrar la paleta «${paleta.nombre}»?") },
        text = { Text("Lo que ya escribiste con sus colores no cambia.") },
        confirmButton = {
            TextButton({
                borrando = false
                elegida = 0
                paletas = paletas.borrar(paleta.nombre)
            }) { Text("Borrar") }
        },
        dismissButton = { TextButton({ borrando = false }) { Text("Cancelar") } },
    )
}

@Composable
private fun DialogoPaleta(color: Int, cerrar: () -> Unit, crear: (String) -> Unit) {
    val paletas by LocalPaletas.current
    var nombre by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = cerrar,
        title = { Text("Nueva paleta") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    nombre, { nombre = it.take(Paletas.LARGO_NOMBRE) }, Modifier.fillMaxWidth(),
                    label = { Text("Nombre") }, singleLine = true,
                    isError = nombre.isNotBlank() && paletas.nombreValido(nombre) == null,
                    supportingText = { if (nombre.isNotBlank() && paletas.nombreValido(nombre) == null) Text("Ya hay una con ese nombre") },
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Gota(color)
                    Text("Empieza con este color. Después puedes guardar más.", Modifier.padding(start = 12.dp))
                }
            }
        },
        confirmButton = {
            TextButton({
                cerrar()
                crear(nombre)
            }, enabled = paletas.nombreValido(nombre) != null) { Text("Crear") }
        },
        dismissButton = { TextButton(cerrar) { Text("Cancelar") } },
    )
}

/** Una zona donde se arrastra un punto. [x] e [y] van de 0 a 1. */
@Composable
private fun Tirador(modifier: Modifier, x: Float, y: Float, fondo: DrawScope.() -> Unit, mover: (Float, Float) -> Unit, soltar: () -> Unit) {
    val alMover by rememberUpdatedState(mover)
    val alSoltar by rememberUpdatedState(soltar)
    Box(
        modifier.pointerInput(Unit) {
            fun llevar(p: Offset) = alMover((p.x / size.width).coerceIn(0f, 1f), (p.y / size.height).coerceIn(0f, 1f))
            awaitEachGesture {
                val toque = awaitFirstDown()
                toque.consume() // que el panel no se desplace a la vez
                llevar(toque.position)
                drag(toque.id) {
                    llevar(it.position)
                    it.consume()
                }
                alSoltar()
            }
        }.drawBehind {
            fondo()
            val radio = 11.dp.toPx()
            // Entero a la vista también en los bordes.
            val centro = Offset((x * size.width).coerceIn(radio, size.width - radio), (y * size.height).coerceIn(radio, size.height - radio))
            drawCircle(Color.Black, radio, centro, style = Stroke(4.dp.toPx()))
            drawCircle(Color.White, radio, centro, style = Stroke(2.5.dp.toPx()))
        },
    )
}

/** El mismo selector en un diálogo, para lo que no se configura desde la barra. Cada elección se aplica enseguida. */
@Composable
internal fun SelectorColor(inicial: Int, cerrar: () -> Unit, elegir: (Int) -> Unit) {
    // Quien lo usa puede tardar en aplicar el cambio: aquí se ve al momento.
    var color by rememberSaveable { mutableIntStateOf(opaco(inicial)) }
    AlertDialog(
        onDismissRequest = cerrar,
        text = {
            Column(Modifier.width(ANCHO_COLORES).verticalScroll(rememberScrollState())) {
                PaletaColores(color, {
                    color = it
                    elegir(it)
                })
            }
        },
        confirmButton = { TextButton(cerrar) { Text("Listo") } },
    )
}

/** Seis colores por fila. */
internal val ANCHO_COLORES = BOTON * 6
