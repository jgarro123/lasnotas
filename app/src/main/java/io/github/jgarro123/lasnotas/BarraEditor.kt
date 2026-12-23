package io.github.jgarro123.lasnotas

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** Lo que mide cada botón de la barra: el mínimo cómodo para el dedo. */
val BOTON = 48.dp

val insetsBarra @Composable get() = WindowInsets.systemBars.union(WindowInsets.displayCutout)

/**
 * Un botón de la barra o de la nube. Su nombre se lee en voz alta y aparece al mantenerlo pulsado. [alTocar]
 * recibe dónde está su centro, en píxeles desde la izquierda, para desplegar algo debajo.
 */
@Composable
private fun Boton(
    nombre: String,
    activo: Boolean,
    /** Null si es una acción y no algo que se elige. */
    elegido: Boolean?,
    estado: String?,
    alterna: Boolean,
    medida: DpSize,
    /** El aro que señala lo elegido. No hace falta donde ya se nota de otra forma. */
    aro: Boolean,
    alTocar: (Int) -> Unit,
    contenido: @Composable BoxScope.() -> Unit,
) = Rotulo(nombre) {
    val sitio = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val tocar = {
        val c = sitio[0]?.takeIf { it.isAttached }
        alTocar(if (c == null) 0 else (c.positionInWindow().x + c.size.width / 2f).roundToInt())
    }
    val toque = when {
        elegido == null -> Modifier.clickable(activo, role = Role.Button, onClick = tocar)
        alterna -> Modifier.toggleable(elegido, activo, Role.Switch) { tocar() }
        else -> Modifier.selectable(elegido, activo, Role.RadioButton, onClick = tocar)
    }
    Box(
        Modifier.size(medida).onGloballyPositioned { sitio[0] = it }.clipToBounds().then(toque).semantics {
            contentDescription = nombre
            if (estado != null) stateDescription = estado
        },
        contentAlignment = Alignment.Center,
    ) {
        // Sin color, para que no parezca una tinta. Es el mismo del color elegido en la paleta.
        if (aro && elegido == true) Box(Modifier.size(38.dp).border(2.dp, LocalContentColor.current, CircleShape))
        contenido()
    }
}

@Composable
fun BotonIcono(
    icono: ImageVector,
    nombre: String,
    activo: Boolean = true,
    tinta: Color = Color.Unspecified,
    alTocar: (Int) -> Unit,
) = Boton(nombre, activo, null, null, false, DpSize(BOTON, BOTON), aro = false, alTocar) {
    val color = tinta.takeOrElse { LocalContentColor.current }
    Icon(icono, null, tint = if (activo) color else color.copy(alpha = 0.38f))
}

/**
 * Un pincel con su color o, sin [tipo], el borrador. Asoma la punta y, elegido, sale bastante más. [giro]: 0 de
 * pie, 90 con la punta a la derecha y -90 a la izquierda. [grueso]: lo que mide la barra que lo contiene.
 * [medida]: el número que lleva abajo, si lleva.
 */
@Composable
fun BotonInstrumento(
    tipo: TipoPincel?,
    color: Int,
    nombre: String,
    elegido: Boolean?,
    giro: Float = 0f,
    grueso: Dp = BOTON,
    estado: String? = null,
    medida: String? = null,
    alTocar: (Int) -> Unit,
) {
    val espacio = if (giro == 0f) DpSize(BOTON, grueso) else DpSize(grueso, BOTON)
    Boton(nombre, true, elegido, estado, false, espacio, aro = false, alTocar) {
        // Cuánto baja su centro respecto al del botón para que la punta quede a esa distancia del borde.
        val baja = (if (elegido == true) 2.dp else 10.dp) + MEDIDA_INSTRUMENTO.height / 2 - grueso / 2
        val sitio = if (giro == 0f) Modifier.offset(y = baja) else Modifier.offset(x = if (giro > 0) -baja else baja)
        Instrumento(tipo, color, sitio.rotate(giro).requiredSize(MEDIDA_INSTRUMENTO))
        if (medida != null) Medida(medida, color, Modifier.align(Alignment.BottomCenter))
    }
}

/**
 * Un grosor en pequeño, sobre el [color] de su tinta, que con la nube acostada queda debajo. En blanco o en
 * negro, lo que se lea mejor. No crece con la letra de Android, porque la nube tampoco: el lector de pantalla
 * ya lo dice.
 */
@Composable
internal fun Medida(texto: String, color: Int, modifier: Modifier = Modifier) {
    val tinta = opaco(color)
    val letra = if (contraste(tinta, 0xFFFFFFFF.toInt()) >= 4.5f) Color.White else Color.Black
    val tamano = with(LocalDensity.current) { 10.dp.toSp() }
    Box(modifier.height(13.dp).background(Color(tinta), CircleShape).padding(horizontal = 4.dp), Alignment.Center) {
        Text(texto, color = letra, fontSize = tamano, lineHeight = tamano, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

/** Como en el panel de grosor. */
internal fun medidaDe(grosor: Float) = "%.1f".format(grosor)

/** El icono de cada herramienta. Null si se dibuja de otra forma: ver [CaraUtil]. */
private val Util.icono: ImageVector?
    get() = when (this) {
        Util.BORRADOR, Util.COLOR, Util.GROSOR -> null
        Util.LAZO -> Iconos.Lazo
        Util.IMAGEN -> Iconos.Imagen
        Util.TEXTO -> Iconos.Texto
        Util.INSERTAR_PDF -> Iconos.InsertarPdf
        Util.HOJA -> Iconos.Hoja
        Util.AMPLIAR -> Iconos.Ampliar
        Util.NUEVA_PAGINA -> Iconos.NuevaPagina
        Util.ZOOM -> Iconos.Candado
        Util.DEDO -> Iconos.Dedo
        Util.PDF -> Iconos.Exportar
        Util.PANTALLA_COMPLETA -> Iconos.PantallaCompleta
    }

/** El dibujo de una herramienta, sin nombre. [color]: el del pincel elegido. */
@Composable
fun CaraUtil(util: Util, color: Int) = when (util) {
    Util.BORRADOR -> Instrumento(null, 0)
    Util.COLOR -> Gota(color)
    Util.GROSOR -> {
        val tinta = LocalContentColor.current
        Canvas(Modifier.size(24.dp)) {
            listOf(5f to 1.2f, 11f to 2.6f, 18.5f to 5f).forEach { (y, grosor) ->
                drawLine(tinta, Offset(4.dp.toPx(), y.dp.toPx()), Offset(20.dp.toPx(), y.dp.toPx()), grosor.dp.toPx(), StrokeCap.Round)
            }
        }
    }
    else -> Icon(util.icono!!, null)
}

@Composable
fun BotonUtil(mando: Mando, util: Util, giro: Float = 0f, grueso: Dp = BOTON, estado: String? = null, alTocar: (Int) -> Unit) {
    val elegido = mando.estado(util)
    val color = mando.pagina.estuche.actual.color
    if (util == Util.BORRADOR) return BotonInstrumento(null, 0, util.nombre, elegido, giro, grueso, estado, alTocar = alTocar)
    val nombre = when (util) {
        Util.COLOR -> "Color: ${nombreDeColor(color)}"
        Util.GROSOR -> "Grosor: ${medidaDe(mando.pagina.estuche.actual.grosor)}"
        else -> util.nombre
    }
    val medida = if (giro == 0f) DpSize(BOTON, grueso) else DpSize(grueso, BOTON)
    Boton(nombre, true, elegido, estado, util == Util.ZOOM || util == Util.DEDO, medida, aro = true, alTocar) { CaraUtil(util, color) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Rotulo(nombre: String, contenido: @Composable () -> Unit) = TooltipBox(
    positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Below),
    tooltip = { PlainTooltip { Text(nombre) } },
    state = rememberTooltipState(),
    content = contenido,
)

/** Con la nube, lo único que queda en pantalla completa. */
@Composable
fun SalirPantallaCompleta(pagina: Pagina) {
    if (!pagina.pantallaCompleta || pagina.hoja == null) return
    Surface(
        Modifier.windowInsetsPadding(insetsBarra.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).padding(8.dp),
        CircleShape,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
    ) {
        BotonIcono(Iconos.SalirPantallaCompleta, "Salir de pantalla completa") { pagina.pantallaCompleta = false }
    }
}

/** Lo que se elige una vez y se olvida: qué hacen el lápiz y los dedos. */
@Composable
fun DialogoAjustes(ajustes: Ajustes, cerrar: () -> Unit, verToques: () -> Unit, cambiar: (Ajustes) -> Unit) = AlertDialog(
    onDismissRequest = cerrar,
    title = { Text("Lápiz y gestos") },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Grupo("Botón del lápiz")
            BotonLapiz.entries.forEach { Eleccion(it.nombre, ajustes.boton == it) { cambiar(ajustes.copy(boton = it)) } }
            Text(
                "Con cualquier pincel elegido, mantenlo pulsado mientras pasas el lápiz.",
                style = MaterialTheme.typography.bodySmall,
            )
            Grupo("Si se borra sin querer")
            Interruptor("Apagar el borrado con el botón", ajustes.botonNoBorra) { cambiar(ajustes.copy(botonNoBorra = it)) }
            Text(
                "Si lo enciendes, hundir el botón ya no borra. Tampoco la punta de borrador. Tendrás que elegir el borrador en la barra.",
                style = MaterialTheme.typography.bodySmall,
            )
            TextButton(verToques) { Text("Ver los últimos toques del lápiz") }
            Grupo("Gestos")
            Interruptor("Bloquear el zoom", ajustes.zoomFijo) { cambiar(ajustes.copy(zoomFijo = it)) }
            Text(
                "Un dedo mueve las hojas: sigue bajando para llegar a la siguiente. Un toque con dos dedos deshace y con tres rehace.",
                style = MaterialTheme.typography.bodySmall,
            )
            Grupo("Pantalla")
            Interruptor("Mantener la pantalla encendida", ajustes.pantallaEncendida) { cambiar(ajustes.copy(pantallaEncendida = it)) }
            Text(
                "Con una hoja abierta, no se apaga sola aunque no la toques. Gasta más batería.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    },
    confirmButton = { TextButton(cerrar) { Text("Listo") } },
)

@Composable
private fun Grupo(nombre: String) = Text(
    nombre,
    Modifier.padding(top = 16.dp, bottom = 4.dp).semantics { heading() },
    style = MaterialTheme.typography.titleSmall,
)

@Composable
private fun Eleccion(nombre: String, elegida: Boolean, alTocar: () -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = BOTON).selectable(elegida, role = Role.RadioButton, onClick = alTocar),
    verticalAlignment = Alignment.CenterVertically,
) {
    RadioButton(elegida, null, Modifier.padding(end = 12.dp))
    Text(nombre)
}

@Composable
internal fun Interruptor(nombre: String, puesto: Boolean, alCambiar: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = BOTON).toggleable(puesto, role = Role.Switch, onValueChange = alCambiar),
    verticalAlignment = Alignment.CenterVertically,
) {
    Text(nombre, Modifier.weight(1f).padding(end = 12.dp))
    Switch(puesto, null)
}
