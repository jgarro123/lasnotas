package io.github.jgarro123.lasnotas

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import kotlin.math.roundToInt

/** Lo que mide cada botón de la barra: el mínimo cómodo para el dedo. */
val BOTON = 48.dp

private const val MAXIMO_FAVORITOS = 4

/** Qué cabe en la barra además de las herramientas. Las medidas están en dp. */
data class Reparto(
    /** Si se ven los botones de página. Si no, están en el menú. */
    val paginas: Boolean,
    val favoritos: Int,
    /** Lo que queda para el nombre del cuaderno; 0 si no cabe. */
    val titulo: Int,
)

/**
 * [largo]: lo que mide la barra en su dirección. [letra]: cuánto agrandó la letra el usuario. Primero
 * van las páginas, luego los pinceles favoritos y, si sobra, el nombre.
 */
fun repartir(largo: Int, favoritos: Int, letra: Float): Reparto {
    val libre = largo - 8 * 48 // volver, cuatro herramientas, deshacer, rehacer y el menú
    val conPaginas = 3 * 48 + (64 * letra).roundToInt()
    val paginas = libre >= conPaginas
    val resto = if (paginas) libre - conPaginas else libre
    val caben = minOf(favoritos, MAXIMO_FAVORITOS, resto.coerceAtLeast(0) / 48)
    val titulo = (resto - caben * 48).coerceAtMost(280)
    return Reparto(paginas, caben, if (titulo >= 100) titulo else 0)
}

val insetsBarra @Composable get() = WindowInsets.systemBars.union(WindowInsets.displayCutout)

/** Una sola fila, o columna si está a un lado. Lo del centro se desplaza si no cabe. */
@Composable
fun Tira(vertical: Boolean, inicio: @Composable () -> Unit, centro: @Composable () -> Unit, fin: @Composable () -> Unit) {
    val desplazamiento = rememberScrollState()
    if (vertical) {
        Column(Modifier.fillMaxHeight().padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            inicio()
            Column(Modifier.weight(1f).verticalScroll(desplazamiento), horizontalAlignment = Alignment.CenterHorizontally) { centro() }
            fin()
        }
    } else {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            inicio()
            Row(Modifier.weight(1f).horizontalScroll(desplazamiento), verticalAlignment = Alignment.CenterVertically) { centro() }
            fin()
        }
    }
}

/** Un botón con icono. Su nombre se lee en voz alta y aparece al mantenerlo pulsado. */
@Composable
fun BotonIcono(
    icono: ImageVector,
    nombre: String,
    activo: Boolean = true,
    /** Null si no es una herramienta que se elige. */
    elegido: Boolean? = null,
    estado: String? = null,
    /** El color de la tinta, debajo del icono. */
    tinta: Int? = null,
    alTocar: () -> Unit,
) = Rotulo(nombre) {
    val colores = MaterialTheme.colorScheme
    val toque = if (elegido == null) Modifier.clickable(activo, role = Role.Button, onClick = alTocar)
    else Modifier.selectable(elegido, activo, Role.RadioButton, onClick = alTocar)
    Box(
        Modifier
            .size(BOTON)
            .clip(MaterialTheme.shapes.medium)
            .background(if (elegido == true) colores.secondaryContainer else Color.Transparent)
            .then(toque)
            .semantics {
                contentDescription = nombre
                if (estado != null) stateDescription = estado
            },
        contentAlignment = Alignment.Center,
    ) {
        val color = if (elegido == true) colores.onSecondaryContainer else colores.onSurface
        Icon(icono, null, tint = if (activo) color else color.copy(alpha = 0.38f))
        if (tinta != null) {
            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp).size(22.dp, 4.dp).background(Color(tinta), CircleShape))
        }
    }
}

/** Un pincel favorito, a un toque. */
@Composable
fun BotonFavorito(favorito: AjustePincel, estuche: Estuche, elegido: Boolean, alTocar: () -> Unit) =
    BotonFigurita(favorito, "${estuche.nombreDe(favorito)}, favorito", elegido, alTocar)

/** Un botón con la figura de un instrumento. [elegido] es null si no es algo que se elige. */
@Composable
fun BotonFigurita(pincel: AjustePincel, nombre: String, elegido: Boolean?, alTocar: () -> Unit) = Rotulo(nombre) {
    val toque = if (elegido == null) Modifier.clickable(role = Role.Button, onClick = alTocar)
    else Modifier.selectable(elegido, role = Role.RadioButton, onClick = alTocar)
    Box(
        Modifier
            .size(BOTON)
            .clip(MaterialTheme.shapes.medium)
            .background(if (elegido == true) MaterialTheme.colorScheme.primary else Color.Transparent)
            .then(toque)
            .semantics { contentDescription = nombre },
        contentAlignment = Alignment.Center,
    ) {
        // Elegido, el fondo se ve como un marco alrededor.
        Figurita(pincel, 40.dp, sobrePapel = elegido == true)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Rotulo(nombre: String, contenido: @Composable () -> Unit) = TooltipBox(
    positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Below),
    tooltip = { PlainTooltip { Text(nombre) } },
    state = rememberTooltipState(),
    content = contenido,
)

/**
 * Flota sobre la hoja con las opciones de la herramienta. Admite contenidos de cualquier tamaño: a lo
 * ancho se desplazan ellos y a lo alto se desplaza el panel, así que no deben traer su propio
 * desplazamiento vertical. Si no hay nada que mostrar, no ocupa sitio.
 */
@Composable
fun PanelFlotante(contenido: @Composable () -> Unit) {
    BoxWithConstraints {
        val alto = maxHeight / 2
        Surface(Modifier.conMargen(8.dp, 8.dp), MaterialTheme.shapes.large, tonalElevation = 3.dp, shadowElevation = 4.dp) {
            Column(Modifier.conMargen(8.dp, 4.dp).heightIn(max = alto).verticalScroll(rememberScrollState())) { contenido() }
        }
    }
}

/** Como `padding`, pero desaparece si el contenido está vacío. */
private fun Modifier.conMargen(horizontal: Dp, vertical: Dp) = layout { contenido, limites ->
    val h = horizontal.roundToPx()
    val v = vertical.roundToPx()
    val puesto = contenido.measure(limites.offset(-2 * h, -2 * v))
    if (puesto.width == 0 || puesto.height == 0) layout(0, 0) {}
    else layout(puesto.width + 2 * h, puesto.height + 2 * v) { puesto.place(h, v) }
}

/** La única barra que queda en pantalla completa. */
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

/** Lo que se elige una vez y se olvida: dónde va la barra y qué hace el lápiz. */
@Composable
fun DialogoAjustes(ajustes: Ajustes, cerrar: () -> Unit, cambiar: (Ajustes) -> Unit) = AlertDialog(
    onDismissRequest = cerrar,
    title = { Text("Barra, lápiz y gestos") },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Grupo("Barra de herramientas")
            LadoBarra.entries.forEach { Eleccion(it.nombre, ajustes.lado == it) { cambiar(ajustes.copy(lado = it)) } }
            Grupo("Botón del lápiz")
            BotonLapiz.entries.forEach { Eleccion(it.nombre, ajustes.boton == it) { cambiar(ajustes.copy(boton = it)) } }
            Text(
                "Funciona mientras lo mantienes pulsado. La punta de borrador siempre borra.",
                style = MaterialTheme.typography.bodySmall,
            )
            Grupo("Gestos")
            Interruptor("Bloquear el zoom", ajustes.zoomFijo) { cambiar(ajustes.copy(zoomFijo = it)) }
            Interruptor("Pasar de página al deslizar", ajustes.pasarDeslizando) { cambiar(ajustes.copy(pasarDeslizando = it)) }
            Text(
                "Un dedo mueve la hoja. Un toque con dos dedos deshace y con tres rehace.",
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
private fun Interruptor(nombre: String, puesto: Boolean, alCambiar: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = BOTON).toggleable(puesto, role = Role.Switch, onValueChange = alCambiar),
    verticalAlignment = Alignment.CenterVertically,
) {
    Text(nombre, Modifier.weight(1f).padding(end = 12.dp))
    Switch(puesto, null)
}
