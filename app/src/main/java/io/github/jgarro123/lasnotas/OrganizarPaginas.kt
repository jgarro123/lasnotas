package io.github.jgarro123.lasnotas

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch

/** El cuaderno sigue abierto detrás. Solo Guardar cambia el orden o manda páginas a la papelera. */
@Composable
internal fun OrganizarPaginas(orden: OrdenPaginas, pagina: Pagina, libreta: Libreta) {
    val rejilla = rememberLazyGridState(initialFirstVisibleItemIndex = orden.indice.coerceAtLeast(0))
    val ambito = rememberCoroutineScope()
    val disponible = !libreta.ocupada
    var posicion by remember { mutableStateOf(false) }
    var confirmar by remember { mutableStateOf(false) }
    var descartar by remember { mutableStateOf(false) }
    fun cerrar() {
        if (disponible) {
            if (orden.cambios) descartar = true else pagina.organizando = null
        }
    }
    fun mostrarElegida() {
        val i = orden.indice
        if (i < 0) return
        ambito.launch {
            withFrameNanos { }
            val vista = rejilla.layoutInfo
            val celda = vista.visibleItemsInfo.firstOrNull { it.index == i }
            if (celda == null || celda.offset.y < 0 || celda.offset.y + celda.size.height > vista.viewportEndOffset) {
                rejilla.scrollToItem(i)
            }
        }
    }
    fun mover(i: Int) {
        orden.mover(i)
        mostrarElegida()
    }
    fun guardar() {
        if (!orden.cambios) pagina.organizando = null
        else if (orden.eliminadas > 0) confirmar = true
        else libreta.guardarOrden(pagina, orden)
    }

    Dialog(onDismissRequest = ::cerrar, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    BotonIcono(Iconos.Quitar, "Cancelar", disponible) { cerrar() }
                    Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                        Text("Organizar páginas", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(orden.nombre, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    BotonIcono(Iconos.Deshacer, "Deshacer último cambio", disponible && orden.puedeDeshacer) {
                        orden.deshacer()
                        mostrarElegida()
                    }
                    Button(::guardar, enabled = disponible) { Text(if (orden.cambios) "Guardar" else "Listo") }
                }
                if (!disponible) LinearProgressIndicator(Modifier.fillMaxWidth()) else HorizontalDivider()
                val quitadas = orden.eliminadas
                Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(if (orden.ids.isEmpty()) "Sin páginas" else "Toca para elegir o mantén pulsado y arrastra.",
                            style = MaterialTheme.typography.bodyMedium)
                        if (quitadas > 0) Text(if (quitadas == 1) "1 página para eliminar" else "$quitadas páginas para eliminar",
                            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelLarge)
                    }
                    if (orden.indice >= 0) TextButton({
                        orden.eliminar()
                        mostrarElegida()
                    }, enabled = disponible, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                        Icon(Iconos.Borrar, contentDescription = null)
                        Text("Eliminar", Modifier.padding(start = 4.dp))
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                    if (orden.ids.isEmpty()) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(if (quitadas == 0) "Todavía no hay páginas guardadas." else "Todas las páginas irán a la papelera.")
                            if (quitadas > 0) TextButton({ orden.deshacer() }, enabled = disponible) { Text("Deshacer") }
                        }
                    } else RejillaPaginas(orden, rejilla, disponible, ::mover)
                }
                HorizontalDivider()
                if (orden.indice >= 0) {
                    val i = orden.indice
                    val fin = orden.ids.lastIndex
                    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Página ${i + 1} de ${fin + 1}", style = MaterialTheme.typography.labelLarge)
                        Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                            TextButton({ mover(0) }, enabled = disponible && i > 0) { Text("Al inicio") }
                            BotonIcono(Iconos.Atras, "Mover un lugar antes", disponible && i > 0) { mover(i - 1) }
                            OutlinedButton({ posicion = true }, enabled = disponible && fin > 0) { Text("Mover a…") }
                            BotonIcono(Iconos.Siguiente, "Mover un lugar después", disponible && i < fin) { mover(i + 1) }
                            TextButton({ mover(fin) }, enabled = disponible && i < fin) { Text("Al final") }
                        }
                    }
                }
            }
        }
    }
    if (posicion) ElegirPosicion(orden, { posicion = false }) { posicion = false; mover(it) }
    if (confirmar) {
        val n = orden.eliminadas
        AlertDialog(onDismissRequest = { confirmar = false },
            title = { Text(if (n == 1) "¿Enviar 1 página a la papelera?" else "¿Enviar $n páginas a la papelera?") },
            text = { Text("Se guardará el nuevo orden. Puedes recuperar las páginas desde la papelera.") },
            confirmButton = { TextButton({ confirmar = false; libreta.guardarOrden(pagina, orden) }, enabled = disponible) {
                Text("Enviar a la papelera", color = MaterialTheme.colorScheme.error)
            } },
            dismissButton = { TextButton({ confirmar = false }) { Text("Seguir editando") } })
    }
    if (descartar) AlertDialog(onDismissRequest = { descartar = false },
        title = { Text("¿Descartar los cambios?") }, text = { Text("El cuaderno conservará todas sus páginas y el orden anterior.") },
        confirmButton = { TextButton({ pagina.organizando = null }) { Text("Descartar") } },
        dismissButton = { TextButton({ descartar = false }) { Text("Seguir editando") } })
}

@Composable
private fun ElegirPosicion(orden: OrdenPaginas, cancelar: () -> Unit, mover: (Int) -> Unit) {
    var texto by remember { mutableStateOf("") }
    val foco = remember { FocusRequester() }
    val destino = orden.posicion(texto)
    AlertDialog(onDismissRequest = cancelar, title = { Text("Mover página ${orden.indice + 1}") },
        text = {
            LaunchedEffect(Unit) { foco.requestFocus() }
            OutlinedTextField(texto, { texto = it }, Modifier.focusRequester(foco), singleLine = true, label = { Text("Nueva posición") },
                supportingText = { Text("Escribe un número del 1 al ${orden.ids.size}.") },
                isError = texto.isNotEmpty() && destino == null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { destino?.let(mover) }))
        },
        confirmButton = { Button({ destino?.let(mover) }, enabled = destino != null) { Text("Mover") } },
        dismissButton = { TextButton(cancelar) { Text("Cancelar") } })
}

/** En los huecos entre tarjetas gana la más cercana. Un deslizamiento corto sigue recorriendo la lista. */
private fun LazyGridState.encima(p: Offset): Int? = layoutInfo.visibleItemsInfo.minByOrNull {
    val dx = it.offset.x + it.size.width / 2f - p.x
    val dy = it.offset.y + it.size.height / 2f - p.y
    dx * dx + dy * dy
}?.index

@Composable
private fun BoxScope.RejillaPaginas(orden: OrdenPaginas, rejilla: LazyGridState, disponible: Boolean, mover: (Int) -> Unit) {
    var punta by remember { mutableStateOf<Offset?>(null) }
    var destino by remember { mutableStateOf<Int?>(null) }
    val vibracion = LocalHapticFeedback.current
    val borde = with(LocalDensity.current) { 56.dp.toPx() }
    val soltar by rememberUpdatedState(mover)
    // El dedo puede quedarse quieto en el borde mientras van pasando las filas.
    LaunchedEffect(punta != null, disponible) {
        var anterior = withFrameNanos { it }
        while (disponible && punta != null) {
            val ahora = withFrameNanos { it }
            val p = punta ?: break
            val alto = rejilla.layoutInfo.viewportEndOffset
            val fuerza = empuje(p.y, 0f, alto.toFloat(), borde)
            if (fuerza != 0f) {
                val segundos = (ahora - anterior).coerceAtMost(50_000_000L) / 1_000_000_000f
                rejilla.dispatchRawDelta(fuerza * borde * 14f * segundos)
                destino = rejilla.encima(p)
            }
            anterior = ahora
        }
    }
    fun terminar(guardar: Boolean) {
        val i = destino
        punta = null
        destino = null
        if (guardar && i != null) soltar(i)
    }
    LazyVerticalGrid(GridCells.Adaptive(140.dp), Modifier.fillMaxSize().pointerInput(orden, disponible) {
        if (!disponible) return@pointerInput
        detectDragGesturesAfterLongPress(
            onDragStart = { p ->
                val celda = rejilla.layoutInfo.visibleItemsInfo.firstOrNull {
                    p.x >= it.offset.x && p.x < it.offset.x + it.size.width &&
                        p.y >= it.offset.y && p.y < it.offset.y + it.size.height
                }
                if (celda != null) {
                    orden.elegir(celda.key as String)
                    punta = p
                    destino = celda.index
                    vibracion.performHapticFeedback(HapticFeedbackType.LongPress)
                }
            },
            onDrag = { cambio, _ ->
                if (punta != null) {
                    cambio.consume()
                    punta = cambio.position
                    destino = rejilla.encima(cambio.position)
                }
            },
            onDragEnd = { terminar(true) }, onDragCancel = { terminar(false) },
        )
    }, state = rejilla, horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        itemsIndexed(orden.ids, key = { _, id -> id }) { i, id ->
            val elegida = orden.elegida == id
            val aqui = destino == i
            val tono = MaterialTheme.colorScheme
            val forma = MaterialTheme.shapes.medium
            Column(Modifier.animateItem().padding(vertical = 6.dp).clip(forma)
                .background(if (aqui) ESMERALDA.copy(alpha = 0.14f) else tono.surface)
                .border(if (elegida || aqui) 3.dp else 1.dp, if (elegida || aqui) ESMERALDA else tono.outlineVariant, forma)
                .selectable(elegida, enabled = disponible, role = Role.RadioButton) { orden.elegir(id) }
                .padding(8.dp)) {
                val miniatura = portadaDe(id, orden)
                Box(Modifier.fillMaxWidth().aspectRatio(0.78f).background(Color.White), contentAlignment = Alignment.Center) {
                    if (miniatura != null) Image(miniatura, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    else Icon(Iconos.Hoja, null, tint = Color.Gray)
                    if (aqui) Surface(shape = forma, color = ESMERALDA, contentColor = Color.White) {
                        Text("Soltar en ${i + 1}", Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            style = MaterialTheme.typography.labelLarge)
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Pág. ${i + 1}", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (elegida) FontWeight.Bold else FontWeight.Normal)
                    if (orden.activa == id) Text("Actual", style = MaterialTheme.typography.labelSmall)
                    if (elegida) Icon(Iconos.Hecho, "Seleccionada", Modifier.size(22.dp), tint = ESMERALDA)
                }
            }
        }
    }
    // La tarjeta sigue la punta. Solo se mueve la página al soltar, incluso al cruzar muchas filas.
    if (punta != null) {
        val imagen = portadaDe(orden.elegida, orden)
        Surface(Modifier.align(Alignment.TopStart).offset {
            val p = punta ?: Offset.Zero
            val vista = rejilla.layoutInfo.viewportSize
            val x = p.x.toInt() - 34.dp.roundToPx()
            val y = p.y.toInt() - 110.dp.roundToPx()
            IntOffset(x.coerceIn(0, (vista.width - 68.dp.roundToPx()).coerceAtLeast(0)),
                y.coerceIn(0, (vista.height - 94.dp.roundToPx()).coerceAtLeast(0)))
        }.size(68.dp, 94.dp), shape = MaterialTheme.shapes.small, shadowElevation = 8.dp,
            color = Color.White, border = androidx.compose.foundation.BorderStroke(2.dp, ESMERALDA)) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.weight(1f).padding(4.dp)) {
                    if (imagen != null) Image(imagen, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                }
                Text("Pág. ${orden.indice + 1}", Modifier.padding(bottom = 4.dp), color = Color.Black,
                    style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
