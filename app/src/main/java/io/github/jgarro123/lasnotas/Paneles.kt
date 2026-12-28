package io.github.jgarro123.lasnotas

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.ink.brush.InputToolType
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import io.github.jgarro123.lasnotas.almacen.Papel
import io.github.jgarro123.lasnotas.almacen.TipoPapel
import kotlin.math.sin

private val BORDE = 16.dp

/** Lo que se abrió desde la barra. [VistaPanel] lo coloca bajo su botón; escribir en la hoja lo cierra. */
@Composable
fun PanelBarra(mando: Mando) {
    val pagina = mando.pagina
    val panel = pagina.abierto
    if (panel == null || pagina.hoja == null) return
    BackHandler { pagina.cerrarPanel() }
    Surface(shape = RoundedCornerShape(22.dp), shadowElevation = 8.dp, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        key(panel) {
            Column(Modifier.width(ANCHO_COLORES + BORDE * 2).verticalScroll(rememberScrollState()).padding(BORDE)) {
                when (panel) {
                    Panel.PINCEL -> PanelPincel(mando)
                    Panel.BORRADOR -> PanelBorrador(pagina)
                    Panel.ENLACE -> PanelEnlace(pagina)
                    Panel.COLOR -> PanelColor(mando)
                    Panel.GROSOR -> {
                        Titulo("Grosor")
                        Ejemplo(pagina.estuche.actual)
                        ElegirGrosor(pagina.estuche.actual, conNombre = false) { pagina.estuche = pagina.estuche.retocar(grosor = it) }
                    }
                    Panel.FONDO -> PanelFondo(mando)
                    Panel.AMPLIAR -> PanelAmpliar(mando)
                    Panel.PAGINAS -> PanelPaginas(mando)
                    Panel.NUBE -> PanelNube(mando)
                    Panel.MENU -> PanelMenu(mando)
                }
            }
        }
    }
}

@Composable
internal fun Titulo(texto: String, fin: @Composable () -> Unit = {}) = Row(Modifier.fillMaxWidth().heightIn(min = BOTON), verticalAlignment = Alignment.CenterVertically) {
    Text(texto, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
    fin()
}

@Composable
private fun EstrellaNube(mando: Mando, favorito: Favorito) {
    val puesto = favorito in mando.pagina.estuche.favoritos
    BotonIcono(
        if (puesto) Iconos.EstrellaPuesta else Iconos.Estrella,
        if (puesto) "Quitar de mi nube" else "Poner en mi nube",
        tinta = if (puesto) ESMERALDA else Color.Unspecified,
    ) { mando.marcar(favorito) }
}

/** Una fila que hace algo. */
@Composable
internal fun Fila(texto: String, activa: Boolean = true, alTocar: () -> Unit) = Box(
    Modifier.fillMaxWidth().heightIn(min = BOTON).clip(MaterialTheme.shapes.small).clickable(activa, role = Role.Button, onClick = alTocar),
    contentAlignment = Alignment.CenterStart,
) {
    Text(texto, Modifier.padding(vertical = 8.dp), color = if (activa) Color.Unspecified else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f))
}

// --- Pincel ---

@Composable
private fun PanelPincel(mando: Mando) {
    val pagina = mando.pagina
    val estuche = pagina.estuche
    val actual = estuche.actual
    val propio = estuche.propioElegido
    var editando by rememberSaveable(stateSaver = guardaPropio) { mutableStateOf<PincelPropio?>(null) }

    Titulo(propio?.nombre ?: actual.tipo.nombre) { EstrellaNube(mando, actual) }
    Ejemplo(actual)
    ElegirGrosor(actual) { pagina.estuche = pagina.estuche.retocar(grosor = it) }
    Row(Modifier.fillMaxWidth()) {
        // Los de siempre, en su sitio. Si se usa otro, ocupa el último.
        val base = coloresPincel.map { it.second }.take(5)
        val cinco = if (opaco(actual.color) in base) base else base.take(4) + opaco(actual.color)
        cinco.forEach { color -> Muestra(nombreDeColor(color), color, opaco(actual.color) == color) { pagina.estuche = estuche.retocar(color = color) } }
        BotonRueda { pagina.abrir(Panel.COLOR, pagina.ancla) }
    }
    HorizontalDivider(Modifier.padding(vertical = 8.dp))
    Fila("Presión, forma y textura") { editando = propio?.copy(ajuste = actual) ?: nuevoPincel(actual) }
    if (propio != null) Fila("Guardar como pincel nuevo") { editando = nuevoPincel(actual) }

    editando?.let { cual ->
        EditorPincel(
            inicial = cual,
            existe = estuche.propios.any { it.id == cual.id },
            cerrar = { editando = null },
            guardar = { pagina.estuche = pagina.estuche.guardarPropio(it) },
            duplicar = { pagina.estuche = pagina.estuche.guardarPropio(it).duplicarPropio(it.id) },
            borrar = { pagina.estuche = pagina.estuche.borrarPropio(cual.id) },
        )
    }
}

private fun nuevoPincel(ajuste: AjustePincel) = PincelPropio(PincelPropio.nuevoId(), "", ajuste)

@Composable
private fun BotonRueda(alTocar: () -> Unit) = Box(
    Modifier.size(BOTON).clip(CircleShape).clickable(role = Role.Button, onClick = alTocar).semantics { contentDescription = "Más colores" },
    contentAlignment = Alignment.Center,
) {
    Box(Modifier.size(26.dp).background(ruedaDeColores, CircleShape))
}

/** El grosor, con décimas a un toque y un deslizador con más recorrido en lo fino. También en el editor de pinceles. */
@Composable
internal fun ElegirGrosor(ajuste: AjustePincel, conNombre: Boolean = true, elegir: (Float) -> Unit) = Column {
    val tipo = ajuste.tipo
    val grosor = ajuste.grosor
    val lectura = medidaDe(grosor)
    fun cambiar(nuevo: Float) {
        if (nuevo != grosor) elegir(nuevo)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(if (conNombre) "Grosor" else "", Modifier.weight(1f))
        BotonIcono(Iconos.Menos, "Más fino", grosor > tipo.grosores.start) { cambiar(tipo.grosorVecino(grosor, mas = false)) }
        Text(lectura, Modifier.width(48.dp), textAlign = TextAlign.Center)
        BotonIcono(Iconos.Agregar, "Más grueso", grosor < tipo.grosores.endInclusive) { cambiar(tipo.grosorVecino(grosor, mas = true)) }
    }
    Slider(
        tipo.parteDe(grosor), { cambiar(tipo.grosorEn(it)) },
        Modifier.semantics {
            contentDescription = "Grosor"
            stateDescription = lectura
        },
    )
}

/** Un trazo de verdad, hecho con el pincel, sobre papel blanco: así se ve igual que en la hoja. */
@Composable
private fun Ejemplo(pincel: AjustePincel) {
    val trazo = remember(pincel) { Stroke(pincel.aBrush(), ondas) }
    val pintor = remember { CanvasStrokeRenderer.create(Texturas) }
    Canvas(Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(12.dp)).background(Color.White).clipToBounds()) {
        drawIntoCanvas {
            val escala = size.width / ANCHO_EJEMPLO
            val matriz = android.graphics.Matrix().apply {
                setScale(escala, escala)
                postTranslate(0f, size.height / 2)
            }
            it.nativeCanvas.save()
            it.nativeCanvas.concat(matriz)
            pintor.draw(it.nativeCanvas, trazo, matriz)
            it.nativeCanvas.restore()
        }
    }
}

/** Unidades de página que caben en el ejemplo: el tamaño que tiene en una tablet con la hoja a lo ancho. */
private const val ANCHO_EJEMPLO = 340f

private val ondas by lazy {
    MutableStrokeInputBatch().apply {
        repeat(80) { i ->
            val parte = i / 79f
            add(
                type = InputToolType.STYLUS,
                x = 30f + parte * (ANCHO_EJEMPLO - 60f),
                y = 14f * sin(parte * 12.5f),
                elapsedTimeMillis = i * 8L,
                pressure = 0.25f + 0.6f * sin(parte * 3.14f),
            )
        }
    }
}

// --- Borrador ---

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PanelBorrador(pagina: Pagina) {
    val contexto = LocalContext.current
    val ajuste = pagina.borrador
    var vaciando by remember { mutableStateOf(false) }

    fun usar(nuevo: AjusteBorrador) {
        pagina.borrador = nuevo
        nuevo.guardar(contexto)
    }

    Titulo("Borrador")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(!ajuste.rodear, { usar(ajuste.copy(rodear = false)) }, { Text("Pasar por encima") })
        FilterChip(ajuste.rodear, { usar(ajuste.copy(rodear = true)) }, { Text("Rodear") })
    }
    if (ajuste.rodear) {
        Text(
            "Rodea una zona y levanta el lápiz: se borra lo escrito dentro.",
            Modifier.padding(vertical = 8.dp),
            style = MaterialTheme.typography.bodyMedium,
        )
    } else {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TamanoBorrador.entries.forEach { tamano ->
                FilterChip(
                    selected = ajuste.tamano == tamano,
                    onClick = { usar(ajuste.copy(tamano = tamano)) },
                    label = { Text(tamano.nombre) },
                    leadingIcon = { Box(Modifier.size((6 + 5 * tamano.ordinal).dp).background(MaterialTheme.colorScheme.outline, CircleShape)) },
                )
            }
        }
        Interruptor("Borrar solo lo que toco", ajuste.parcial) { usar(ajuste.copy(parcial = it)) }
    }
    Interruptor("Borrar solo el resaltador", ajuste.soloResaltador) { usar(ajuste.copy(soloResaltador = it)) }
    Interruptor("Volver al pincel al levantar", ajuste.volver) { usar(ajuste.copy(volver = it)) }
    HorizontalDivider(Modifier.padding(vertical = 8.dp))
    val hayTrazos = key(pagina.revision) { pagina.trazos.isNotEmpty() } // no son estado de Compose
    Fila("Vaciar la página", hayTrazos) { vaciando = true }

    if (vaciando) {
        AlertDialog(
            onDismissRequest = { vaciando = false },
            title = { Text("¿Vaciar la página?") },
            text = { Text("Se borra todo lo escrito, también el resaltador. Las imágenes y los textos se quedan. Puedes recuperarlos con Deshacer mientras sigas en esta página.") },
            confirmButton = {
                TextButton({
                    vaciando = false
                    pagina.vaciar()
                }) { Text("Vaciar") }
            },
            dismissButton = { TextButton({ vaciando = false }) { Text("Cancelar") } },
        )
    }
}

// --- Color, páginas, nube y lo demás ---

@Composable
private fun PanelColor(mando: Mando) = Column {
    val color = mando.pagina.estuche.actual.color
    PaletaColores(color, mando::pintarCon) { EstrellaNube(mando, Tinta(opaco(color))) }
}

/** Blanca, líneas, cuadrícula o puntos, de un toque. El color y las medidas que ya tenía se conservan. */
@Composable
private fun PanelFondo(mando: Mando) {
    val (pagina, libreta) = mando.pagina to mando.libreta
    val biblioteca = libreta.biblioteca ?: return
    val hoja = pagina.hoja ?: return
    val esPdf = hoja.fondo != null
    var todas by rememberSaveable(hoja.paginaId) { mutableStateOf(esPdf) }
    val delCuaderno = biblioteca.cuadernos[pagina.tira.cuadernoId]?.papel ?: Papel.BLANCA
    val dePagina = biblioteca.paginas[hoja.paginaId]?.let(biblioteca::papelDe) ?: hoja.papel
    val papel = if (todas) delCuaderno else dePagina
    val ampliada = biblioteca.paginas[hoja.paginaId]?.margen?.esNada == false

    Titulo("Fondo de la página")
    if (esPdf) {
        Text(
            if (ampliada) "Esta página es de un PDF y se queda como está. El fondo se ve en el espacio que añadiste."
            else "Esta página es de un PDF y se queda como está. Lo que elijas se verá en las hojas en blanco de este cuaderno.",
            Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.bodyMedium,
        )
    }
    MuestrasFondo(papel, hoja.paginaId, todas, enPdf = esPdf && ampliada) { mando.ponerFondo(it, todas) }
    if (!esPdf || ampliada) Alcance(todas) { todas = it }
    HorizontalDivider(Modifier.padding(vertical = 8.dp))
    Fila("Color, separación y más…") {
        pagina.cerrarPanel()
        mando.configurarHoja()
    }
}

/** Para esta página o para todas. */
@Composable
internal fun Alcance(todas: Boolean, elegir: (Boolean) -> Unit) = Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(8.dp)) {
    FilterChip(!todas, { elegir(false) }, { Text("Esta página") })
    FilterChip(todas, { elegir(true) }, { Text("Todo el cuaderno") })
}

/**
 * Las cuatro hojas, de un toque. [paginaId] y [todas] dicen de quién es el [papel]. Con [enPdf] se ven como quedan junto
 * a un PDF, siempre claras, pero se elige el papel con su color: no debe blanquear un cuaderno negro.
 */
@Composable
internal fun MuestrasFondo(papel: Papel, paginaId: String, todas: Boolean, enPdf: Boolean = false, elegir: (Papel) -> Unit) {
    // Una hoja blanca no guarda cómo eran sus guías: se recuerdan aquí, por si solo se estaba probando.
    var guias by remember(paginaId, todas) { mutableStateOf(papel) }
    if (papel.tipo != TipoPapel.BLANCA && guias != papel) guias = papel
    fun con(tipo: TipoPapel) = guias.copy(clave = tipo.clave, colorHoja = papel.colorHoja)

    Row(Modifier.fillMaxWidth().selectableGroup(), Arrangement.spacedBy(8.dp)) {
        TipoPapel.entries.forEach { tipo ->
            val elegido = papel.tipo == tipo
            Column(
                Modifier.weight(1f).clip(MaterialTheme.shapes.small)
                    .selectable(elegido, role = Role.RadioButton) { elegir(con(tipo)) }.padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val borde = if (elegido) BorderStroke(3.dp, ESMERALDA) else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                MiniaturaPapel(con(tipo).let { if (enPdf) it.juntoAPdf else it }, Modifier.fillMaxWidth().height(72.dp).clip(MaterialTheme.shapes.small).border(borde, MaterialTheme.shapes.small))
                Text(tipo.nombre, Modifier.padding(top = 4.dp), fontSize = 12.sp, fontWeight = if (elegido) FontWeight.Bold else null, maxLines = 1)
            }
        }
    }
}

@Composable
private fun PanelPaginas(mando: Mando) {
    val lugar = mando.lugar() ?: return
    val (pagina, libreta) = mando.pagina to mando.libreta
    Titulo(lugar.cuaderno.nombre)
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        // El panel sigue abierto: se pueden pasar varias seguidas.
        BotonIcono(Iconos.Atras, "Página anterior", lugar.anterior != null) { lugar.anterior?.let { libreta.irA(it, pagina) } }
        Text(lugar.texto)
        BotonIcono(Iconos.Siguiente, "Página siguiente", lugar.siguiente != null) { lugar.siguiente?.let { libreta.irA(it, pagina) } }
    }
    HorizontalDivider(Modifier.padding(vertical = 8.dp))
    Fila("Organizar páginas") {
        pagina.cerrarPanel()
        libreta.organizarPaginas(pagina)
    }
    PasarPagina(mando, lugar)
    Fila("Mandar página a la papelera", activa = !lugar.esNueva) {
        pagina.cerrarPanel()
        libreta.borrarPagina(lugar.paginas[lugar.i].id, lugar.siguiente ?: lugar.anterior, pagina)
    }
}

/** Todas las herramientas: tocar una la pone en la nube o la quita. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PanelNube(mando: Mando) {
    val pagina = mando.pagina
    val estuche = pagina.estuche
    var ordenando by remember { mutableStateOf(false) }
    Titulo("Mi nube")
    Text("Toca lo que quieras tener a mano. Los pinceles van con el color y el grosor que tienen ahora.", style = MaterialTheme.typography.bodySmall)
    val todas = TipoPincel.entries.map { estuche.elegir(it).actual } + estuche.propios.map { it.ajuste } + Util.entries
    FlowRow(Modifier.padding(vertical = 8.dp)) {
        todas.distinct().forEach { favorito ->
            val puesto = favorito in estuche.favoritos
            val nombre = if (favorito is AjustePincel && estuche.propios.none { it.ajuste == favorito }) favorito.tipo.nombre else estuche.nombreDe(favorito)
            Box(
                Modifier.width(ANCHO_COLORES / 4).heightIn(min = 72.dp).clip(MaterialTheme.shapes.medium)
                    .toggleable(puesto, role = Role.Checkbox) { mando.marcar(favorito) }.padding(4.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CaraFavorito(favorito, estuche.actual.color)
                    Text(nombre, textAlign = TextAlign.Center, fontSize = 11.sp, lineHeight = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                Icon(
                    if (puesto) Iconos.EstrellaPuesta else Iconos.Estrella, null, Modifier.align(Alignment.TopEnd).size(16.dp),
                    tint = if (puesto) ESMERALDA else MaterialTheme.colorScheme.outline,
                )
            }
        }
    }
    Interruptor("Ver la nube", pagina.ajustes.favoritos.visible) { pagina.cambiarFavoritos { copy(visible = it) } }
    Fila("Ordenar o quitar", estuche.favoritos.isNotEmpty()) { ordenando = true }
    if (ordenando) DialogoFavoritos(estuche, { ordenando = false }) { pagina.estuche = pagina.estuche.conFavoritos(it) }
}

/** Lo que se toca de vez en cuando y, si la barra es corta, lo que no cupo. */
@Composable
private fun PanelMenu(mando: Mando) {
    val pagina = mando.pagina
    fun luego(accion: () -> Unit): () -> Unit = {
        pagina.cerrarPanel()
        accion()
    }
    mando.lugar()?.let { Fila(it.texto) { pagina.abrir(Panel.PAGINAS, pagina.ancla) } }
    Fila("Organizar páginas", alTocar = luego { mando.libreta.organizarPaginas(pagina) })
    Fila("Enlazar páginas", alTocar = luego { pagina.herramienta = Herramienta.ENLACE })
    Fila("Enlaces de esta página", alTocar = luego { pagina.hoja?.let { pagina.listaEnlaces = pagina.conexiones.de(it) } })
    if (mando.libreta.puedeVolverAlEnlace) Fila("Volver a los cuadernos", alTocar = luego { mando.libreta.cerrarCuaderno(pagina) })
    // La barra es larga y su botón puede quedar fuera de la vista: aquí se encuentra leyendo.
    Fila("Fondo de la página: líneas, cuadrícula…") { pagina.abrir(Panel.FONDO, pagina.ancla) }
    Fila("Ampliar la página") { pagina.abrir(Panel.AMPLIAR, pagina.ancla) }
    Fila("Mi nube") { pagina.abrir(Panel.NUBE, pagina.ancla) }
    Interruptor("Ver la nube", pagina.ajustes.favoritos.visible) { pagina.cambiarFavoritos { copy(visible = it) } }
    HorizontalDivider(Modifier.padding(vertical = 8.dp))
    Fila("Ajustar zoom", alTocar = luego(mando.ajustarZoom))
    Fila(if (mando.verMedidor) "Ocultar medidor" else "Mostrar medidor", alTocar = luego { mando.verMedidor = !mando.verMedidor })
}
