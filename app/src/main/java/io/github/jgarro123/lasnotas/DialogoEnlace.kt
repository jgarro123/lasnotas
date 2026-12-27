package io.github.jgarro123.lasnotas

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.graphics.withScale
import io.github.jgarro123.lasnotas.almacen.Cuaderno
import io.github.jgarro123.lasnotas.almacen.Biblioteca
import io.github.jgarro123.lasnotas.almacen.PaginaGuardada
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

@Composable
internal fun DialogoEnlace(mando: Mando, edicion: EdicionEnlace) {
    val pagina = mando.pagina
    val red = pagina.conexiones
    val b = red.biblioteca
    val actual = pagina.tira.cuadernoId
    val previo = edicion.anterior?.referencia?.enlace
    val opciones = remember(b, actual, edicion) { b.opcionesDeEnlace(actual, edicion.origen) }
    val sugerencias = remember(red, actual, edicion) {
        red.sugerencias(actual).filter { s -> opciones.any { it.first.id == s.cuaderno.id } }
    }
    fun cerrar() { pagina.edicionEnlace = null }
    val elegido = b.cuadernos[edicion.cuaderno]
    if (elegido == null) {
        ElegirCuaderno(b, edicion, opciones, sugerencias, actual, ::cerrar) { cuaderno ->
            val hojas = b.paginasDe(cuaderno.id)
            val ultima = sugerencias.find { it.cuaderno.id == cuaderno.id }?.ultima?.enlace?.destino
            val primera = listOfNotNull(previo?.destino, ultima).firstNotNullOfOrNull { id ->
                hojas.find { it.id == id && id != edicion.origen }
            } ?: hojas.first { it.id != edicion.origen }
            edicion.elegir(primera)
        }
        return
    }

    val hojas = b.paginasDe(elegido.id)
    val destino = remember(hojas, edicion.destino) { hojas.find { it.id == edicion.destino } }
    if (destino == null) {
        LaunchedEffect(Unit) { edicion.cuaderno = null }
        return
    }
    val zona = destino.margen.zona(destino.ancho, destino.alto)
    val otras = remember(red, destino) {
        red.vueltas(destino.id).filter { it.hasta != Extremo(edicion.origen, edicion.anterior?.id) }
    }
    val vuelta = edicion.vuelta
    val sugerida = remember(destino, otras, vuelta) {
        proponerVuelta(zona, otras.map { it.marco }, if (vuelta.icono) vuelta.lado else 36f)
    }
    val marca = edicion.marca ?: sugerida
    fun volver() { edicion.cuaderno = null }
    fun guardar(abrir: Boolean) {
        val enlace = edicion.enlace(destino.id, marca)
        val salto = pagina.guardarEnlace(edicion, enlace)
        cerrar()
        if (salto == null) mando.libreta.aviso = "La hoja cambió. Vuelve a elegir la zona."
        else if (abrir) mando.libreta.seguirZona(salto, pagina)
    }

    Dialog(onDismissRequest = ::volver, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.widthIn(max = 820.dp).fillMaxWidth(0.95f).fillMaxHeight(0.94f), shape = MaterialTheme.shapes.extraLarge) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BotonIcono(Iconos.Atras, "Elegir otro cuaderno") { volver() }
                    Text(elegido.nombre, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                    TextButton(::cerrar) { Text("Cancelar") }
                }
                ElegirHoja(hojas, destino, edicion)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Enlace de vuelta", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                    ModosEnlace(vuelta.icono) { icono ->
                        if (vuelta.icono != icono) {
                            edicion.vuelta = vuelta.copy(icono = icono)
                            edicion.marca = edicion.marca?.let {
                                val lado = if (icono) vuelta.lado else 36f
                                zona.meter(it.copy(ancho = lado, alto = lado))
                            }
                        }
                    }
                }
                AyudaMarca(vuelta.icono)
                Box(Modifier.weight(1f).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                    key(destino.id) { VistaDestino(destino, zona, otras, marca, vuelta) { edicion.marca = it } }
                }
                if (vuelta.icono) TamanoIcono(vuelta.lado, { lado ->
                    edicion.vuelta = vuelta.copy(lado = lado)
                    edicion.marca = edicion.marca?.let { zona.meter(it.copy(ancho = lado, alto = lado)) }
                })
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), Arrangement.End, Alignment.CenterVertically) {
                    if (edicion.marca != null) BotonIcono(Iconos.Deshacer, "Volver a la marca propuesta") { edicion.marca = null }
                    TextButton({ guardar(true) }, enabled = !mando.libreta.ocupada) { Text(if (previo == null) "Enlazar e ir" else "Guardar e ir") }
                    Button({ guardar(false) }) { Text(if (previo == null) "Enlazar" else "Guardar") }
                }
            }
        }
    }
}

@Composable
private fun ElegirCuaderno(
    b: Biblioteca, edicion: EdicionEnlace,
    opciones: List<Pair<Cuaderno, String>>, sugerencias: List<Sugerencia>, actual: String, cerrar: () -> Unit, elegir: (Cuaderno) -> Unit,
) {
    val inicio = b.cuadernos[actual]?.carpetaId
    val historial = edicion.mostrarHistorial(sugerencias)
    val carpeta = edicion.carpetaActual(b, actual)
    val busca = edicion.busqueda
    val carpetas = remember(b, carpeta, busca) { if (busca.isBlank()) b.carpetasEn(carpeta) else emptyList() }
    val vistos = remember(opciones, busca, carpeta) {
        opciones.filter { (c, ruta) -> if (busca.isBlank()) c.carpetaId == carpeta else ruta.contains(busca.trim(), ignoreCase = true) }
    }
    fun atras() {
        when {
            busca.isNotEmpty() -> edicion.busqueda = ""
            !historial && sugerencias.isNotEmpty() -> edicion.explorando = false
            else -> cerrar()
        }
    }
    AlertDialog(
        onDismissRequest = ::atras,
        title = { Text(if (historial) "Historial de enlaces" else "Elegir cuaderno") },
        text = {
            Column {
                if (opciones.isEmpty()) Text("Añade otra página en este cuaderno o crea otro para enlazarlo.")
                else if (historial) {
                    Text("Desde ${b.cuadernos[actual]?.nombre.orEmpty()}", style = MaterialTheme.typography.labelLarge)
                    LazyColumn(Modifier.heightIn(max = 400.dp)) {
                        items(sugerencias) { s ->
                            val ruta = opciones.first { it.first.id == s.cuaderno.id }.second
                            OpcionCuaderno(s.cuaderno, ruta, if (s.veces == 1) "1 enlace" else "${s.veces} enlaces", elegir)
                        }
                    }
                } else {
                    OutlinedTextField(busca, { edicion.busqueda = it }, Modifier.fillMaxWidth(),
                        label = { Text("Buscar en todas las notas") }, singleLine = true,
                        trailingIcon = { if (busca.isNotEmpty()) BotonIcono(Iconos.Quitar, "Borrar búsqueda") { edicion.busqueda = "" } })
                    if (busca.isBlank()) Row(verticalAlignment = Alignment.CenterVertically) {
                        if (carpeta != null) BotonIcono(Iconos.Subir, "Subir una carpeta") { edicion.explorar(b.carpetas[carpeta]?.carpetaId) }
                        Text(b.camino(carpeta).ifEmpty { "Inicio" }, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                        if (carpeta != null) TextButton({ edicion.explorar(null) }) { Text("Inicio") }
                    }
                    key(carpeta, busca) {
                        LazyColumn(Modifier.heightIn(max = 360.dp)) {
                            items(carpetas) { c ->
                                Row(Modifier.fillMaxWidth().heightIn(min = BOTON).clickable(role = Role.Button) { edicion.explorar(c.id) },
                                    Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                                    Icon(Iconos.Carpeta, "Carpeta")
                                    Text(c.nombre, Modifier.weight(1f))
                                    Icon(Iconos.Siguiente, null)
                                }
                            }
                            items(vistos) { (c, ruta) ->
                                OpcionCuaderno(c, if (busca.isBlank()) c.nombre else ruta, if (c.id == actual) "Este cuaderno" else null, elegir)
                            }
                            if (vistos.isEmpty() && carpetas.isEmpty()) item {
                                Text(if (busca.isBlank()) "Aquí no hay otras páginas. Sube una carpeta o busca por nombre." else "No hay coincidencias.",
                                    Modifier.padding(vertical = 12.dp))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (historial) Button({ edicion.explorar(inicio) }) { Text("Explorar carpetas") }
            else if (sugerencias.isNotEmpty()) TextButton({ edicion.explorando = false; edicion.busqueda = "" }) { Text("Historial") }
        },
        dismissButton = { TextButton(cerrar) { Text("Cancelar") } },
    )
}

@Composable
private fun AyudaMarca(icono: Boolean) {
    Text(if (icono) "Toca o arrastra para mover la flecha." else "Rodea la zona en la página.",
        Modifier.padding(bottom = 6.dp), style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun OpcionCuaderno(c: Cuaderno, ruta: String, detalle: String?, elegir: (Cuaderno) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = BOTON).clickable(role = Role.Button) { elegir(c) }.padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(c.nombre, style = MaterialTheme.typography.titleSmall)
            val sub = listOfNotNull(detalle, ruta.substringBeforeLast(" › ", "").ifEmpty { null })
            if (sub.isNotEmpty()) Text(sub.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Iconos.Siguiente, null)
    }
}

@Composable
private fun ElegirHoja(hojas: List<PaginaGuardada>, destino: PaginaGuardada, edicion: EdicionEnlace) {
    val i = remember(hojas, destino) { hojas.indexOf(destino) }
    val tira = rememberLazyListState(maxOf(0, i - 1))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (hojas.size > 10) {
            var numero by rememberSaveable(destino.id) { mutableStateOf("") }
            val foco = LocalFocusManager.current
            val p = hojas.getOrNull((numero.toIntOrNull() ?: 0) - 1)?.takeUnless { it.id == edicion.origen }
            fun ir() {
                if (p == null) return
                foco.clearFocus()
                edicion.elegir(p)
                numero = ""
            }
            OutlinedTextField(numero, { numero = it.filter(Char::isDigit).take(6) }, Modifier.size(width = 142.dp, height = 64.dp),
                label = { Text("Ir a pág.") }, singleLine = true, isError = numero.isNotBlank() && p == null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { ir() }),
                trailingIcon = {
                    BotonIcono(Iconos.Siguiente, "Ver página", p != null) { ir() }
                })
            LaunchedEffect(i) {
                if (tira.layoutInfo.visibleItemsInfo.none { it.index == i }) tira.scrollToItem(maxOf(0, i - 1))
            }
        } else Text("Página", style = MaterialTheme.typography.labelLarge)
        LazyRow(Modifier.weight(1f), state = tira, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(hojas.size) { n ->
                FilterChip(n == i, { edicion.elegir(hojas[n]) }, { Text("${n + 1}") }, enabled = hojas[n].id != edicion.origen)
            }
        }
        Text("${i + 1} de ${hojas.size}", style = MaterialTheme.typography.bodySmall)
    }
}

/** Solo se lee la página elegida y solo con el diálogo abierto. Incluye el diario de la sesión actual. */
@Composable
private fun VistaDestino(
    destino: PaginaGuardada, zona: Limites, otras: List<Salto>, marca: Recuadro, ajuste: AjusteEnlace, marcar: (Recuadro) -> Unit,
) {
    val contexto = LocalContext.current.applicationContext
    var imagen by remember { mutableStateOf<ImageBitmap?>(null) }
    var error by remember { mutableStateOf(false) }
    LaunchedEffect(destino.id) {
        try {
            val almacen = Disco.abrir(contexto)
            val hoja = withContext(Disco.hilo.asCoroutineDispatcher()) { almacen.leerPagina(destino.id) }
            imagen = withContext(Dispatchers.Default) { dibujarPagina(almacen, hoja, 1000) { ensureActive() }.asImageBitmap() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            error = true
        } catch (_: OutOfMemoryError) {
            error = true
        }
    }
    if (error) return Text("No se pudo mostrar la vista previa. Puedes usar la marca automática o elegir otra página.", Modifier.padding(16.dp))
    val vista = imagen ?: return CircularProgressIndicator()
    val pincel = remember { MarcaEnlace() }
    val anterior = remember { MarcaEnlace(0xFF777777.toInt()) }
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val escala = minOf(maxWidth.value / zona.ancho, maxHeight.value / zona.alto)
        Image(vista, "Página de destino", Modifier.size((zona.ancho * escala).dp, (zona.alto * escala).dp)
            .drawWithContent {
                drawContent()
                val lienzo = drawContext.canvas.nativeCanvas
                lienzo.withScale(size.width / zona.ancho, size.height / zona.alto) {
                    translate(-zona.izquierda, -zona.arriba)
                    for (otra in otras) anterior.dibujar(lienzo, otra.marco, otra.icono, otra.enlace.grosor)
                    pincel.dibujar(lienzo, marca, ajuste.icono, ajuste.grosor)
                }
                if (ajuste.icono && marca.ancho * size.width / zona.ancho < 20.dp.toPx()) {
                    val centro = androidx.compose.ui.geometry.Offset((marca.centroX - zona.izquierda) * size.width / zona.ancho,
                        (marca.centroY - zona.arriba) * size.height / zona.alto)
                    drawCircle(ESMERALDA, 12.dp.toPx(), centro, style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
                }
            }.pointerInput(zona, ajuste) {
                awaitEachGesture {
                    val inicio = awaitFirstDown()
                    val sx = zona.ancho / size.width
                    val sy = zona.alto / size.height
                    val seleccion = ZonaEnlace(zona, zona.izquierda + inicio.position.x * sx, zona.arriba + inicio.position.y * sy, 24f, ajuste)
                    inicio.consume()
                    marcar(seleccion.marco())
                    while (true) {
                        val cambio = awaitPointerEvent().changes.firstOrNull { it.id == inicio.id } ?: break
                        val fin = cambio.changedToUp()
                        seleccion.incluir(zona.izquierda + cambio.position.x * sx, zona.arriba + cambio.position.y * sy)
                        marcar(seleccion.marco())
                        cambio.consume()
                        if (fin || !cambio.pressed) break
                    }
                }
            })
    }
}

/** También sirve para elegir entre dos zonas superpuestas y para navegar con «Escribir con el dedo». */
@Composable
internal fun ListaEnlaces(mando: Mando, saltos: List<Salto>) {
    val pagina = mando.pagina
    val b = pagina.conexiones.biblioteca
    var moviendo by remember(saltos) { mutableStateOf<Salto?>(null) }
    fun cerrar() { pagina.listaEnlaces = null }
    moviendo?.let { salto ->
        val ficha = b.disponible(salto.desde.paginaId)
        if (ficha != null) {
            MoverVuelta(mando, ficha, salto, ::cerrar)
            return
        }
    }
    AlertDialog(
        onDismissRequest = ::cerrar,
        title = { Text("Enlaces de esta página") },
        text = {
            if (saltos.isEmpty()) Text("Elige la cadena y toca la hoja para enlazar otra página.")
            LazyColumn(Modifier.heightIn(max = 400.dp)) {
                items(saltos) { salto ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton({
                            cerrar()
                            mando.libreta.seguirZona(salto, pagina)
                        }, Modifier.weight(1f), enabled = !mando.libreta.ocupada) {
                            Text("Ir a ${b.nombrePagina(salto.hasta.paginaId)}")
                        }
                        TextButton({
                            if (salto.esVuelta) moviendo = salto
                            else {
                                cerrar()
                                pagina.objetoElegido = salto.desde.objetoId
                            }
                        }) { Text(if (salto.esVuelta) "Mover" else "Editar") }
                    }
                }
            }
        },
        confirmButton = { TextButton(::cerrar) { Text("Cerrar") } },
    )
}

@Composable
private fun MoverVuelta(mando: Mando, ficha: PaginaGuardada, salto: Salto, cerrar: () -> Unit) {
    val zona = ficha.margen.zona(ficha.ancho, ficha.alto)
    val otras = mando.pagina.conexiones.vueltas(ficha.id).filter { it != salto }
    var marca by remember(salto) { mutableStateOf(salto.marco) }
    val ajuste = AjusteEnlace(salto.icono, if (salto.icono) marca.ancho else 16f, salto.enlace.grosor)
    Dialog(onDismissRequest = cerrar, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.widthIn(max = 820.dp).fillMaxWidth(0.95f).fillMaxHeight(0.94f), shape = MaterialTheme.shapes.extraLarge) {
            Column(Modifier.padding(16.dp)) {
                Titulo("Mover enlace de vuelta")
                AyudaMarca(salto.icono)
                Box(Modifier.weight(1f).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                    VistaDestino(ficha, zona, otras, marca, ajuste) { marca = it }
                }
                if (salto.icono) TamanoIcono(marca.ancho, { lado -> marca = zona.meter(marca.copy(ancho = lado, alto = lado)) })
                Row(Modifier.fillMaxWidth(), Arrangement.End, Alignment.CenterVertically) {
                    TextButton(cerrar) { Text("Cancelar") }
                    Button({
                        mando.libreta.moverVuelta(salto, mando.pagina, marca)
                        cerrar()
                    }, enabled = marca != salto.marco && !mando.libreta.ocupada) { Text("Guardar") }
                }
            }
        }
    }
}
