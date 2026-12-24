package io.github.jgarro123.lasnotas

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.github.jgarro123.lasnotas.almacen.Biblioteca
import io.github.jgarro123.lasnotas.almacen.Carpeta
import io.github.jgarro123.lasnotas.almacen.Cuaderno
import io.github.jgarro123.lasnotas.almacen.Ficha
import io.github.jgarro123.lasnotas.almacen.PaginaGuardada
import io.github.jgarro123.lasnotas.sincronizacion.AvisoCopia

private sealed interface Dialogo {
    data object NuevoCuaderno : Dialogo
    data object NuevaCarpeta : Dialogo
    class Renombrar(val ficha: Ficha) : Dialogo
    class Mover(val ids: Set<String>) : Dialogo
}

/** La pantalla de inicio: carpetas, cuadernos y papelera. */
@Composable
fun PantallaCuadernos(libreta: Libreta, pagina: Pagina, exportacion: Exportacion, actualizador: Actualizador, configurar: () -> Unit) {
    val escribiendo = pagina.hoja != null
    LaunchedEffect(escribiendo) {
        if (escribiendo) {
            actualizador.alEscribir()
            Arranque.terminar()
            libreta.eleccion.cancelar()
            if (libreta.movida?.cuadernos?.isEmpty() == true) libreta.movida = null
        }
    }
    if (escribiendo) return
    val biblioteca = libreta.biblioteca
    val copia = avisoActual(biblioteca)
    val franja = franjaDelInicio(
        enInicio = !libreta.enPapelera && biblioteca?.carpetas?.get(libreta.carpeta) == null,
        hayAviso = copia != null || Drive.copia.alerta != null || biblioteca == null && !libreta.ocupada || actualizador.nueva != null || Drive.pideRecuperar ||
            libreta.aviso != null || libreta.pregunta != null,
    )
    BackHandler(enabled = libreta.enPapelera || libreta.carpeta != null) {
        if (libreta.enPapelera) libreta.enPapelera = false
        else libreta.carpeta = biblioteca?.carpetas?.get(libreta.carpeta)?.carpetaId
    }
    Surface(Modifier.fillMaxSize(), color = if (isSystemInDarkTheme()) Color.Black else Color.White, contentColor = MaterialTheme.colorScheme.onSurface) {
        when {
            biblioteca != null && libreta.enPapelera -> Papelera(biblioteca, libreta)
            biblioteca != null -> Contenido(biblioteca, libreta, pagina, exportacion, actualizador, franja, copia, configurar)
            else -> Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(24.dp)) {
                if (libreta.ocupada) Text("Abriendo tus notas…")
                else {
                    Text("No se pudieron abrir tus notas. No se ha borrado nada.")
                    Button(libreta::abrirBiblioteca) { Text("Reintentar") }
                }
                // Una versión nueva puede ser justo lo que lo arregle.
                AvisoActualizacion(actualizador)
                BuscarActualizaciones(actualizador)
            }
        }
        if (franja?.entrando == true) EntradaInicio(franja, if (isSystemInDarkTheme()) Color.Black else Color.White)
    }
    DialogoEncuadre(libreta)
    Avisos(libreta)
    ProcesoActualizacion(actualizador, libreta, pagina)
    ResultadoImportacion(libreta.paquete, biblioteca)
}

/** Cuántas columnas de doce ocupa cada cosa, y los márgenes, según el ancho. */
internal class Medidas(ancho: Dp) {
    val margen = if (ancho < 700.dp) 24.dp else 40.dp
    val carpeta = if (ancho < 1000.dp) 6 else 4
    val cuaderno = if (ancho < 700.dp) 6 else if (ancho < 1000.dp) 4 else 3
    val estrecha = ancho < 700.dp
    val titulo = TextStyle(
        fontSize = if (estrecha) 38.sp else 60.sp, lineHeight = 1.1.em, fontWeight = FontWeight.Light, letterSpacing = (-0.03).em,
    )
}

private val nombre = TextStyle(fontSize = 22.sp, lineHeight = 1.25.em, fontWeight = FontWeight.Light, letterSpacing = (-0.01).em)

/** El inicio o una carpeta abierta: primero las carpetas, con su dibujo; después los cuadernos, con su primera página. */
@Composable
private fun Contenido(
    biblioteca: Biblioteca,
    libreta: Libreta,
    pagina: Pagina,
    exportacion: Exportacion,
    actualizador: Actualizador,
    franja: Franja?,
    copia: AvisoCopia?,
    configurar: () -> Unit,
) {
    var verDrive by remember { mutableStateOf(false) }
    var verCopias by remember { mutableStateOf(false) }
    var dialogo by remember { mutableStateOf<Dialogo?>(null) }
    val aqui = biblioteca.carpetas[libreta.carpeta]
    val carpetas = remember(biblioteca, aqui?.id) { biblioteca.carpetasEn(aqui?.id) }
    val cuadernos = remember(biblioteca, aqui?.id) { biblioteca.cuadernosEn(aqui?.id) }
    val paginas = remember(biblioteca) { biblioteca.paginas.values.filter { it.borradoEn == null }.groupBy { it.cuadernoId } }
    val obras = remember(biblioteca) { obrasDe(biblioteca) }
    val detalles = remember(biblioteca) { detalleCarpetas(biblioteca) }
    val importar = importadorPdf(libreta, pagina)
    val importarNotas = selectorDeNotas(libreta)
    val elegirImagen = selectorDeImagen(libreta)
    val nuevoCuaderno = { dialogo = Dialogo.NuevoCuaderno }
    val nuevaCarpeta = { dialogo = Dialogo.NuevaCarpeta }
    val mudanza = rememberSaveable(aqui?.id, saver = Mudanza.Guardador) { Mudanza() }
    val hayPiezas = carpetas.isNotEmpty() || cuadernos.isNotEmpty()
    SideEffect {
        mudanza.sirve = biblioteca::puedenIr
        mudanza.alSoltar = libreta::mover
        mudanza.conservar((carpetas + cuadernos).mapTo(HashSet()) { it.id })
    }
    BackHandler(enabled = mudanza.eligiendo) { mudanza.terminar() }

    BoxWithConstraints {
        val medidas = Medidas(maxWidth)
        key(aqui?.id) { // cada carpeta empieza desde arriba
            val lista = rememberLazyGridState()
            DesplazarAlLlevar(mudanza, lista)
            LazyVerticalGrid(
                GridCells.Fixed(12),
                Modifier.fillMaxSize().llevaPiezas(mudanza),
                lista,
                contentPadding = WindowInsets.safeDrawing.add(WindowInsets(medidas.margen, 8.dp, medidas.margen, if (mudanza.eligiendo) 112.dp else 32.dp)).asPaddingValues(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(28.dp),
            ) {
                fun ancho(clave: String, contenido: @Composable () -> Unit) = item(clave, { GridItemSpan(maxLineSpan) }) { contenido() }
                ancho("cabecera") { Column {
                    // Antes que nada y también dentro de las carpetas: si la copia se detiene, tiene que verse.
                    TarjetaCopia(copia) { verDrive = true }
                    TarjetaAlerta { verCopias = true }
                    TarjetaTrayendo()
                    if (aqui == null) {
                        CabeceraInicio(biblioteca, medidas, actualizador, libreta.paquete, franja, { verDrive = true }, { libreta.enPapelera = true }, configurar) {
                            Pildora("Nueva carpeta", nuevaCarpeta)
                            Pildora("Nuevo cuaderno", nuevoCuaderno)
                            Pildora("Importar PDF", importar)
                            if (libreta.paquete.marcha == null) Pildora("Importar notas", importarNotas)
                            if (hayPiezas) Pildora("Elegir varios") { mudanza.elegir() }
                        }
                    } else {
                        val madre = biblioteca.carpetas[aqui.carpetaId]
                        CabeceraCarpeta(
                            aqui, biblioteca, detalles[aqui.id].orEmpty(), obras.getValue(aqui.id), madre?.nombre ?: "Inicio", medidas,
                            { libreta.carpeta = madre?.id }, opcionesDeImagen(aqui.id, aqui.imagen, libreta, elegirImagen) +
                                (if (hayPiezas) listOf("Elegir varios" to { mudanza.elegir() }) else emptyList()),
                        ) {
                            TextButton(importar) { Text("Importar PDF") }
                            TextButton(nuevaCarpeta) { Text("Nueva carpeta") }
                        }
                    }
                } }
                items(carpetas, { it.id }, { GridItemSpan(medidas.carpeta) }) { carpeta ->
                    val detalle = detalles[carpeta.id].orEmpty()
                    Pieza(
                        mudanza, carpeta.id, true, carpeta.nombre, detalle, "Abrir la carpeta ${carpeta.nombre}. $detalle", FORMA_CARPETA, { libreta.carpeta = carpeta.id },
                        listOf("Cambiar nombre" to { dialogo = Dialogo.Renombrar(carpeta) }) +
                            opcionesDeImagen(carpeta.id, carpeta.imagen, libreta, elegirImagen) + listOf(
                            "Mover" to { dialogo = Dialogo.Mover(setOf(carpeta.id)) },
                            "Mandar a la papelera" to { libreta.cambiar { it.borrarCarpeta(carpeta.id) } },
                        ),
                    ) {
                        ImagenPropia(carpeta.imagen, biblioteca, Modifier.fillMaxSize()) {
                            ImagenCarpeta(carpeta.id, obras.getValue(carpeta.id), Modifier.fillMaxSize())
                        }
                    }
                }
                if (carpetas.isNotEmpty() && cuadernos.isNotEmpty()) ancho("separacion") {
                    Text(
                        if (aqui == null) "Cuadernos sin carpeta" else "Cuadernos",
                        Modifier.padding(top = 20.dp).semantics { heading() },
                        color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 18.sp,
                    )
                }
                items(cuadernos, { it.id }, { GridItemSpan(medidas.cuaderno) }) { cuaderno ->
                    val suyas = paginas[cuaderno.id].orEmpty()
                    val detalle = paginasEnLetras(suyas.size)
                    Pieza(
                        mudanza, cuaderno.id, false, cuaderno.nombre, detalle, "Abrir ${cuaderno.nombre}. $detalle", FORMA_CUADERNO, { libreta.abrirCuaderno(cuaderno.id, pagina) },
                        listOf("Cambiar nombre" to { dialogo = Dialogo.Renombrar(cuaderno) }) +
                            opcionesDeImagen(cuaderno.id, cuaderno.imagen, libreta, elegirImagen) + listOf(
                            "Mover" to { dialogo = Dialogo.Mover(setOf(cuaderno.id)) },
                            "Exportar a PDF" to { exportacion.elegir(biblioteca, cuaderno.id) },
                            "Mandar a la papelera" to { libreta.cambiar { it.borrarCuaderno(cuaderno.id) } },
                        ),
                    ) {
                        ImagenPropia(cuaderno.imagen, biblioteca, Modifier.fillMaxSize()) {
                            Portada(suyas.minWithOrNull(compareBy({ it.orden }, { it.id }))?.id, biblioteca)
                        }
                    }
                }
                // En el inicio basta con el botón de arriba, salvo que no haya nada.
                if (aqui != null || carpetas.isEmpty() && cuadernos.isEmpty()) {
                    item("nuevo", { GridItemSpan(medidas.cuaderno) }) { HuecoCuaderno(nuevoCuaderno) }
                }
                if (aqui == null) ancho("version") {
                    Column {
                        LineaImportados(biblioteca) { verDrive = true }
                        BuscarActualizaciones(actualizador)
                    }
                }
            }
            CapaDeMover(mudanza, biblioteca, aqui, libreta, pagina) { dialogo = Dialogo.Mover(it) }
        }
    }

    if (verDrive) {
        DialogoDrive(libreta, {
            verDrive = false
            verCopias = true
        }) { verDrive = false }
    }
    if (verCopias) DialogoCopias(libreta) { verCopias = false }
    val cerrar = { dialogo = null }
    when (val d = dialogo) {
        null -> Unit
        Dialogo.NuevoCuaderno -> DialogoNuevoCuaderno(pagina, cerrar) { nombre, papel -> libreta.crearCuaderno(nombre, papel, pagina) }
        Dialogo.NuevaCarpeta -> PedirNombre("Nueva carpeta", "", cerrar) { nombre ->
            val en = libreta.carpeta
            libreta.cambiar { it.crearCarpeta(nombre, en) }
        }
        is Dialogo.Renombrar -> PedirNombre("Cambiar nombre", d.ficha.nombre(biblioteca), cerrar) { nombre ->
            libreta.cambiar {
                if (d.ficha is Carpeta) it.renombrarCarpeta(d.ficha.id, nombre) else it.renombrarCuaderno(d.ficha.id, nombre)
            }
        }
        is Dialogo.Mover -> ElegirDestino(
            "Mover ${biblioteca.loQueSeLleva(d.ids)} a…", remember(biblioteca, d.ids) { biblioteca.carpetasPara(d.ids) },
            "No hay otra carpeta. Crea una primero.", cerrar,
        ) { destino ->
            mudanza.terminar()
            libreta.mover(d.ids, destino)
        }
    }
}

@Composable
private fun CabeceraInicio(
    biblioteca: Biblioteca,
    medidas: Medidas,
    actualizador: Actualizador,
    paquete: ImportacionNotas,
    franja: Franja?,
    verDrive: () -> Unit,
    verPapelera: () -> Unit,
    configurar: () -> Unit,
    acciones: @Composable FlowRowScope.() -> Unit,
) = Column {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Las notas", Modifier.weight(1f), fontSize = 18.sp)
        TextButton(verDrive) { Text(if (Drive.pideRecuperar) "Drive: revisar" else "Drive") }
        TextButton(verPapelera) { Text("Papelera") }
        BotonIcono(Iconos.Tuerca, "Configuración") { configurar() }
    }
    AvisoActualizacion(actualizador)
    AvisoImportacion(paquete)
    if (franja != null) {
        FranjaInicio(franja)
        FlowRow(
            Modifier.fillMaxWidth().padding(top = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                resumenInicio(biblioteca), Modifier.padding(end = 24.dp).semantics { heading() },
                color = MaterialTheme.colorScheme.onSurfaceVariant, style = nombre,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), content = acciones)
        }
        return@Column
    }
    val titulo = tituloInicio(biblioteca)
    val letrero = @Composable { modifier: Modifier -> Text(titulo, modifier.widthIn(max = 640.dp).semantics { heading() }, style = medidas.titulo) }
    val botones = @Composable { FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), content = acciones) }
    if (medidas.carpeta == 4) {
        Row(Modifier.fillMaxWidth().padding(top = 28.dp, bottom = 12.dp), Arrangement.spacedBy(32.dp), Alignment.Bottom) {
            Box(Modifier.weight(1f)) { letrero(Modifier) }
            botones()
        }
    } else {
        letrero(Modifier.padding(top = 24.dp, bottom = 24.dp))
        botones()
    }
}

@Composable
private fun CabeceraCarpeta(
    carpeta: Carpeta,
    biblioteca: Biblioteca,
    detalle: String,
    obra: Obra,
    volverA: String,
    medidas: Medidas,
    volver: () -> Unit,
    imagen: List<Pair<String, () -> Unit>>,
    acciones: @Composable () -> Unit,
) = Column {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { Volver(volverA, volver) }
        acciones()
    }
    Row(Modifier.padding(top = 8.dp, bottom = 12.dp), Arrangement.spacedBy(if (medidas.estrecha) 20.dp else 32.dp), Alignment.Bottom) {
        val alto = if (medidas.estrecha) 112.dp else 180.dp
        // La elegida se ve con el mismo encuadre que en la lista.
        ImagenPropia(carpeta.imagen, biblioteca, Modifier.height(alto).aspectRatio(FORMA_CARPETA)) {
            ImagenCarpeta(carpeta.id, obra, Modifier.size(alto))
        }
        Column(Modifier.weight(1f)) {
            Text(carpeta.nombre, Modifier.semantics { heading() }, style = medidas.titulo, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(detalle, color = MaterialTheme.colorScheme.onSurfaceVariant, style = nombre)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                imagen.forEach { (texto, accion) -> TextButton(accion, contentPadding = PaddingValues(0.dp)) { Text(texto) } }
            }
        }
    }
}

@Composable
private fun Volver(a: String, alTocar: () -> Unit) = Row(
    Modifier.heightIn(min = BOTON).clickable(onClickLabel = "Volver", role = Role.Button, onClick = alTocar).padding(end = 12.dp),
    Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
) {
    Icon(Iconos.Atras, null)
    Text(a, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun Pildora(texto: String, alTocar: () -> Unit) = OutlinedButton(alTocar, border = BorderStroke(1.dp, LocalContentColor.current)) { Text(texto) }

private fun opcionesDeImagen(id: String, actual: String?, libreta: Libreta, elegir: (String) -> Unit): List<Pair<String, () -> Unit>> = buildList {
    add("Cambiar imagen" to { elegir(id) })
    if (actual != null) add("Volver a la de siempre" to { libreta.cambiar { it.cambiarImagen(id, null) } })
}

/** Una carpeta o un cuaderno: su imagen y, debajo, su nombre y sus opciones. */
@Composable
private fun Pieza(
    mudanza: Mudanza,
    id: String,
    esCarpeta: Boolean,
    titulo: String,
    detalle: String,
    descripcion: String,
    proporcion: Float,
    abrir: () -> Unit,
    opciones: List<Pair<String, () -> Unit>>,
    imagen: @Composable () -> Unit,
) = Column(Modifier.pieza(mudanza, id, proporcion, esCarpeta)) {
    val elegida = mudanza.elegidos?.let { id in it }
    val toque = if (elegida == null) Modifier.clickable(role = Role.Button, onClick = abrir)
    else Modifier.toggleable(elegida, role = Role.Checkbox) { mudanza.alternar(id) }
    Box(
        Modifier.fillMaxWidth().aspectRatio(proporcion).clip(RectangleShape).then(toque)
            .semantics { contentDescription = if (elegida == null) descripcion else "$titulo. $detalle" },
    ) {
        imagen()
        if (elegida != null) MarcaElegida(elegida)
    }
    Row(Modifier.padding(top = 8.dp)) {
        Column(Modifier.weight(1f).padding(top = 4.dp)) {
            Text(titulo, style = nombre, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(detalle, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        var menu by remember { mutableStateOf(false) }
        if (elegida != null) Box(Modifier.size(BOTON)) else Box {
            BotonIcono(Iconos.Mas, "Opciones de $titulo") { menu = true }
            DropdownMenu(menu, { menu = false }) {
                opciones.forEach { (texto, accion) ->
                    DropdownMenuItem({ Text(texto) }, {
                        menu = false
                        accion()
                    })
                }
            }
        }
    }
}

/** La primera página, desde arriba. Mientras se dibuja se ve una hoja en blanco. */
@Composable
private fun Portada(paginaId: String?, biblioteca: Biblioteca) {
    val imagen = portadaDe(paginaId, biblioteca)
    Box(Modifier.fillMaxSize().background(Color.White).border(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        if (imagen != null) Image(imagen, null, Modifier.fillMaxSize().padding(1.dp), Alignment.TopCenter, ContentScale.Crop)
    }
}

@Composable
private fun HuecoCuaderno(alTocar: () -> Unit) {
    val color = MaterialTheme.colorScheme.outline
    Column(
        Modifier.fillMaxWidth().aspectRatio(4 / 5f).clickable(role = Role.Button, onClick = alTocar).drawBehind {
            drawRect(color, style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))))
        },
        Arrangement.spacedBy(12.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
    ) {
        Icon(Iconos.Agregar, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("Nuevo cuaderno", color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

@Composable
private fun Papelera(biblioteca: Biblioteca, libreta: Libreta) = BoxWithConstraints {
    val borrados = remember(biblioteca) { biblioteca.papelera }
    val medidas = Medidas(maxWidth)
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = WindowInsets.safeDrawing.add(WindowInsets(medidas.margen, 8.dp, medidas.margen, 32.dp)).asPaddingValues(),
    ) {
        item {
            Volver("Inicio") { libreta.enPapelera = false }
            Text(
                if (borrados.isEmpty()) "La papelera está vacía." else "Nada se borra solo.",
                Modifier.padding(top = 24.dp, bottom = 32.dp).semantics { heading() }, style = medidas.titulo,
            )
        }
        items(borrados, key = { it.id }) { ficha ->
            HorizontalDivider()
            Row(Modifier.padding(vertical = 12.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                Text(ficha.nombre(biblioteca), Modifier.weight(1f), style = nombre)
                Pildora("Restaurar") {
                    libreta.cambiar {
                        when (ficha) {
                            is Carpeta -> it.restaurarCarpeta(ficha.id)
                            is Cuaderno -> it.restaurarCuaderno(ficha.id)
                            else -> it.restaurarPagina(ficha.id)
                        }
                    }
                }
            }
        }
    }
}

private fun Ficha.nombre(biblioteca: Biblioteca) = when (this) {
    is Carpeta -> nombre
    is Cuaderno -> nombre
    is PaginaGuardada -> "Página de «${biblioteca.cuadernos[cuadernoId]?.nombre ?: "?"}»"
    else -> id
}

@Composable
private fun PedirNombre(titulo: String, inicial: String, cerrar: () -> Unit, aceptar: (String) -> Unit) {
    var nombre by remember { mutableStateOf(inicial) }
    val foco = remember { FocusRequester() }
    LaunchedEffect(Unit) { foco.requestFocus() }
    AlertDialog(
        onDismissRequest = cerrar,
        title = { Text(titulo) },
        text = {
            OutlinedTextField(
                nombre, { nombre = it }, Modifier.fillMaxWidth().focusRequester(foco),
                label = { Text("Nombre") }, singleLine = true,
            )
        },
        confirmButton = {
            TextButton({
                cerrar()
                aceptar(nombre)
            }, enabled = nombre.isNotBlank()) { Text("Aceptar") }
        },
        dismissButton = { TextButton(cerrar) { Text("Cancelar") } },
    )
}
