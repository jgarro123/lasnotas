package io.github.jgarro123.lasnotas

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.jgarro123.lasnotas.almacen.Biblioteca
import io.github.jgarro123.lasnotas.almacen.Carpeta
import io.github.jgarro123.lasnotas.almacen.esEnlazado
import kotlinx.coroutines.delay
import kotlin.math.min
import kotlin.math.roundToInt

/*
 * Mover cuadernos, carpetas y hojas: arrastrar, elegir varios y «Deshacer». Las decisiones, en docs/mover-notas.md.
 * Lo que se mueve lo guarda AlmacenNotas de una sola vez.
 */

/** Lo último que se movió, para poder deshacerlo. [cuadernos]: si fue una hoja, de dónde y adónde. */
class Movida(val texto: String, val cuadernos: List<String> = emptyList(), val deshacer: (Pagina) -> Unit)

// --- Qué puede ir adónde ---

private fun Biblioteca.nombreDe(id: String) = carpetas[id]?.nombre ?: cuadernos[id]?.nombre ?: "?"
private fun Biblioteca.nombreDeCarpeta(id: String?) = carpetas[id]?.nombre ?: "Inicio"

/** ¿Pueden ir todos a esa carpeta (null: el inicio), y cambiaría algo? Una carpeta no cabe en sí misma ni en lo que contiene. */
internal fun Biblioteca.puedenIr(ids: Set<String>, a: String?): Boolean =
    (a == null || a in carpetas) && carpetaVisible(a) && ruta(a).none { it.id in ids } &&
        ids.any { id -> (if (id in carpetas) carpetas[id]?.carpetaId else cuadernos[id]?.carpetaId) != a }

/** Los sitios a los que pueden ir, con el camino completo en el nombre. */
internal fun Biblioteca.carpetasPara(ids: Set<String>): List<Pair<String?, String>> {
    val dentro = carpetas.keys.map { it to camino(it) }.sortedBy { it.second.lowercase() }
    return (listOf<Pair<String?, String>>(null to "Inicio") + dentro).filter { puedenIr(ids, it.first) }
}

/** Los cuadernos que pueden recibir una hoja de [cuadernoId]. Los de MI lector no: lo que hay en ellos se ve desde el libro. */
internal fun Biblioteca.cuadernosPara(cuadernoId: String): List<Pair<String, String>> = cuadernos.values
    .filter { it.id != cuadernoId && !esEnlazado(it.id) && visible(it) }
    .map { it.id to if (it.carpetaId == null) it.nombre else "${camino(it.carpetaId)} › ${it.nombre}" }
    .sortedBy { it.second.lowercase() }

internal fun Biblioteca.camino(carpetaId: String?) = ruta(carpetaId).reversed().joinToString(" › ", transform = Carpeta::nombre)

internal fun Biblioteca.loQueSeLleva(ids: Set<String>) = if (ids.size == 1) "«${nombreDe(ids.first())}»" else "${ids.size} elementos"

internal fun Biblioteca.textoDeMovida(ids: Set<String>, a: String?) =
    "${loQueSeLleva(ids)} ${if (ids.size == 1) "pasó" else "pasaron"} a «${nombreDeCarpeta(a)}»."

internal fun cuantosElegidos(n: Int) = if (n == 0) "Toca lo que quieras mover" else if (n == 1) "1 elegido" else "$n elegidos"

/** Hacia dónde y con qué fuerza se desplaza la lista con el dedo en [y]: de -1 (arriba) a 1 (abajo). */
internal fun empujeAlBorde(y: Float, alto: Float, borde: Float): Float = when {
    alto < borde * 2 -> 0f
    y < borde -> -((borde - y) / borde).coerceAtMost(1f)
    y > alto - borde -> ((y - (alto - borde)) / borde).coerceAtMost(1f)
    else -> 0f
}

// --- Lo elegido y lo que lleva el dedo ---

/** Una carpeta donde soltar. Null en [id]: el inicio. */
internal data class Destino(val id: String?)

/**
 * Qué está elegido y qué se está arrastrando en una carpeta abierta. Mantener pulsado levanta una pieza: si después se
 * mueve el dedo, se arrastra; si se suelta en el sitio, queda elegida y se pueden tocar más.
 */
@Stable
internal class Mudanza(inicial: Set<String>? = null) {
    /** Null: no se está eligiendo. */
    var elegidos by mutableStateOf(inicial)
        private set
    val eligiendo get() = elegidos != null

    var llevados by mutableStateOf(emptySet<String>())
        private set
    var moviendo by mutableStateOf(false)
        private set
    var dedo by mutableStateOf(Offset.Zero)
        private set
    var destino by mutableStateOf<Destino?>(null)
        private set

    /** Lo ponen la pantalla y sus piezas; no son estado: solo se consultan con el dedo puesto. */
    var sirve: (ids: Set<String>, carpetaId: String?) -> Boolean = { _, _ -> false }
    var alSoltar: (ids: Set<String>, carpetaId: String?) -> Unit = { _, _ -> }
    var zona: LayoutCoordinates? = null
    val salidas = HashMap<Destino, LayoutCoordinates>()
    val piezas = HashMap<String, Sitio>()

    /** Dónde está una pieza. [forma]: la de su imagen, que va arriba y ocupa todo el ancho. */
    class Sitio(val lugar: LayoutCoordinates, val forma: Float, val esCarpeta: Boolean)

    fun elegir() {
        if (elegidos == null) elegidos = emptySet()
    }

    fun alternar(id: String) {
        val antes = elegidos.orEmpty()
        elegidos = if (id in antes) antes - id else antes + id
    }

    fun terminar() {
        elegidos = null
    }

    /** Lo que ya no está aquí deja de estar elegido: pudo moverse o borrarse desde otro sitio. */
    fun conservar(presentes: Set<String>) {
        val antes = elegidos ?: return
        if (!presentes.containsAll(antes)) elegidos = antes.intersect(presentes)
    }

    fun levantar(id: String, donde: Offset) {
        llevados = elegidos.orEmpty() + id
        dedo = donde
    }

    fun llevar(donde: Offset) {
        moviendo = true
        dedo = donde
        mirar()
    }

    /** Qué carpeta queda bajo el dedo. También al desplazarse la lista con el dedo quieto. */
    fun mirar() {
        val salida = salidas.entries.firstOrNull { (_, lugar) -> caja(lugar)?.contains(dedo) == true }?.key
        val bajo = salida ?: piezas.entries.firstOrNull { (_, s) -> s.esCarpeta && caja(s.lugar)?.contains(dedo) == true }?.let { Destino(it.key) }
        destino = bajo?.takeIf { sirve(llevados, it.id) }
    }

    val sobreUnaSalida get() = salidas.values.any { caja(it)?.contains(dedo) == true }

    fun soltar(id: String) {
        val (ids, adonde) = llevados to destino
        val seMovio = moviendo
        dejar()
        if (!seMovio) {
            if (id !in elegidos.orEmpty()) alternar(id)
        } else if (adonde != null) {
            terminar()
            alSoltar(ids, adonde.id)
        }
    }

    fun dejar() {
        llevados = emptySet()
        moviendo = false
        destino = null
    }

    private fun caja(lugar: LayoutCoordinates): Rect? {
        val desde = zona ?: return null
        return if (lugar.isAttached && desde.isAttached) desde.localBoundingBoxOf(lugar, clipBounds = false) else null
    }

    /** La pieza que hay ahí, sin contar su botón de opciones: mantenerlo pulsado muestra su nombre. */
    fun piezaEn(donde: Offset, boton: Float): String? = piezas.entries.firstOrNull { (_, s) ->
        val hueco = caja(s.lugar) ?: return@firstOrNull false
        val enElBoton = donde.y > hueco.top + hueco.width / s.forma && donde.x > hueco.right - boton
        hueco.contains(donde) && !enElBoton
    }?.key

    companion object {
        /** Girar la tablet no pierde lo elegido. */
        val Guardador = Saver<Mudanza, ArrayList<String>>({ m -> m.elegidos?.let { ArrayList(it) } }, { Mudanza(it.toSet()) })
    }
}

// --- El gesto ---

/**
 * Levanta una pieza al mantenerla pulsada. Va en lo que contiene la lista y mira antes que ella: así sigue llevando la
 * pieza aunque al desplazarse salga de la pantalla. Hasta que se cumple el tiempo no toca nada, de modo que abrir con
 * un toque y desplazar con el dedo siguen igual.
 */
@Composable
internal fun Modifier.llevaPiezas(m: Mudanza): Modifier {
    val vibracion = LocalHapticFeedback.current
    return onGloballyPositioned { m.zona = it }
        .pointerInput(m) { llevarPiezas(m) { vibracion.performHapticFeedback(HapticFeedbackType.LongPress) } }
}

private suspend fun PointerInputScope.llevarPiezas(m: Mudanza, alLevantar: () -> Unit) = awaitEachGesture {
    val inicio = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
    val id = m.piezaEn(inicio.position, BOTON.toPx()) ?: return@awaitEachGesture
    if (!seSostiene(inicio)) return@awaitEachGesture
    m.levantar(id, inicio.position)
    alLevantar()
    try {
        while (true) {
            val evento = awaitPointerEvent(PointerEventPass.Initial)
            val dedo = evento.changes.firstOrNull { it.id == inicio.id } ?: break
            // Desde aquí es nuestro: ni la lista se desplaza ni la pieza se abre al soltar.
            evento.changes.forEach { it.consume() }
            if (!dedo.pressed) {
                m.soltar(id)
                break
            }
            if (m.moviendo || lejos(dedo, inicio)) m.llevar(dedo.position)
        }
    } finally {
        m.dejar()
    }
}

private fun AwaitPointerEventScope.lejos(ahora: PointerInputChange, antes: PointerInputChange) =
    (ahora.position - antes.position).getDistance() > viewConfiguration.touchSlop

/** False si antes de tiempo se suelta, se mueve o se apoya otro dedo. */
private suspend fun AwaitPointerEventScope.seSostiene(inicio: PointerInputChange): Boolean =
    withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
        var quieto = true
        while (quieto) {
            val evento = awaitPointerEvent(PointerEventPass.Initial)
            val dedo = evento.changes.firstOrNull { it.id == inicio.id }
            quieto = dedo != null && dedo.pressed && evento.changes.size == 1 && !lejos(dedo, inicio)
        }
        true
    } == null

/** Con lo que se lleva cerca de un borde, la lista avanza sola. */
@Composable
internal fun DesplazarAlLlevar(m: Mudanza, lista: LazyGridState) {
    if (!m.moviendo) return
    val densidad = LocalDensity.current
    LaunchedEffect(m, lista) {
        val (borde, rapidez) = with(densidad) { 88.dp.toPx() to 900.dp.toPx() }
        var antes = withFrameNanos { it }
        while (true) {
            val ahora = withFrameNanos { it }
            val alto = m.zona?.takeIf { it.isAttached }?.size?.height ?: 0
            val empuje = if (m.sobreUnaSalida) 0f else empujeAlBorde(m.dedo.y, alto.toFloat(), borde)
            if (empuje != 0f) {
                lista.scrollBy(empuje * rapidez * (ahora - antes) / 1e9f)
                m.mirar()
            }
            antes = ahora
        }
    }
}

/** Una pieza que se puede llevar. Se atenúa mientras se lleva, y si es la carpeta que la recibirá, se marca. */
@Composable
internal fun Modifier.pieza(m: Mudanza, id: String, forma: Float, esCarpeta: Boolean): Modifier {
    DisposableEffect(m, id) { onDispose { m.piezas.remove(id) } } // la lista reutiliza el hueco para otra
    val marca = MaterialTheme.colorScheme.onSurface
    return onGloballyPositioned { m.piezas[id] = Mudanza.Sitio(it, forma, esCarpeta) }
        .graphicsLayer { alpha = if (m.moviendo && id in m.llevados) 0.35f else 1f }
        .drawWithContent {
            drawContent()
            if (esCarpeta && m.destino == Destino(id)) drawRect(marca, style = Stroke(6.dp.toPx()))
        }
}

/** El círculo de cada pieza mientras se eligen varias. */
@Composable
internal fun BoxScope.MarcaElegida(elegida: Boolean) {
    val colores = MaterialTheme.colorScheme
    Box(
        Modifier.align(Alignment.TopStart).padding(12.dp).size(32.dp)
            .background(if (elegida) colores.onSurface else colores.surface, CircleShape).border(2.dp, if (elegida) colores.surface else colores.onSurface, CircleShape),
        Alignment.Center,
    ) { if (elegida) Icon(Iconos.Hecho, null, Modifier.size(20.dp), tint = colores.surface) }
}

// --- Lo que flota sobre la lista ---

/** Mientras se arrastra: adónde sacarlo y qué se lleva. Si no, la barra de lo elegido o el aviso de lo último que se movió. */
@Composable
internal fun BoxScope.CapaDeMover(m: Mudanza, biblioteca: Biblioteca, aqui: Carpeta?, libreta: Libreta, pagina: Pagina, moverA: (Set<String>) -> Unit) {
    val movida = libreta.movida
    val abajo = Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp)
    when {
        m.moviendo -> {
            if (aqui != null) Salidas(m, biblioteca, aqui)
            Llevado(m, biblioteca)
        }
        m.eligiendo -> Flotante(abajo, cuantosElegidos(m.elegidos.orEmpty().size)) {
            TextButton({ moverA(m.elegidos.orEmpty()) }, enabled = !m.elegidos.isNullOrEmpty()) { Text("Mover a…") }
            TextButton(m::terminar) { Text("Cancelar") }
        }
        movida != null -> {
            val espera = LocalAccessibilityManager.current
                ?.calculateRecommendedTimeoutMillis(ESPERA, containsText = true, containsControls = true) ?: ESPERA
            LaunchedEffect(movida) {
                delay(espera)
                if (libreta.movida === movida) libreta.movida = null
            }
            Flotante(abajo.semantics { liveRegion = LiveRegionMode.Polite }, movida.texto) {
                TextButton({ movida.deshacer(pagina) }) { Text("Deshacer") }
            }
        }
    }
}

private const val ESPERA = 10_000L

@Composable
private fun Flotante(modifier: Modifier, texto: String, acciones: @Composable () -> Unit) = Surface(
    modifier.widthIn(max = 640.dp), RoundedCornerShape(28.dp), shadowElevation = 8.dp,
) {
    FlowRow(Modifier.padding(start = 24.dp, end = 12.dp, top = 4.dp, bottom = 4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        Text(texto, Modifier.padding(end = 12.dp, top = 8.dp, bottom = 8.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
        acciones()
    }
}

/** Las carpetas de fuera, de la más alta a la que contiene a esta: no se ven en la lista. */
@Composable
private fun BoxScope.Salidas(m: Mudanza, biblioteca: Biblioteca, aqui: Carpeta) {
    DisposableEffect(m) { onDispose { m.salidas.clear() } }
    val fuera = remember(biblioteca, aqui) { listOf(Destino(null) to "Inicio") + biblioteca.ruta(aqui.carpetaId).reversed().map { Destino(it.id) to it.nombre } }
    val colores = MaterialTheme.colorScheme
    Surface(
        Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(8.dp).widthIn(max = 800.dp),
        RoundedCornerShape(28.dp), shadowElevation = 8.dp,
    ) {
        FlowRow(Modifier.padding(12.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            Text("Sacar a", Modifier.padding(horizontal = 12.dp))
            fuera.forEach { (destino, nombre) ->
                val encima = m.destino == destino
                Box(
                    Modifier.heightIn(min = 64.dp).widthIn(min = 120.dp).onGloballyPositioned { m.salidas[destino] = it }
                        .background(if (encima) colores.onSurface else colores.surface, CircleShape).border(1.dp, colores.onSurface, CircleShape)
                        .padding(horizontal = 24.dp),
                    Alignment.Center,
                ) { Text(nombre, color = if (encima) colores.surface else colores.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
    }
}

/** Lo que va con el dedo, y adónde iría si se soltara. */
@Composable
private fun Llevado(m: Mudanza, biblioteca: Biblioteca) {
    val destino = m.destino
    val separa = with(LocalDensity.current) { 20.dp.toPx() }
    Surface(
        // Se coloca sin rehacer nada más, y no se sale de la pantalla.
        Modifier.layout { medible, limites ->
            val puesto = medible.measure(limites.copy(minWidth = 0, minHeight = 0))
            layout(puesto.width, puesto.height) {
                puesto.place(
                    min((m.dedo.x + separa).roundToInt(), limites.maxWidth - puesto.width),
                    min((m.dedo.y + separa).roundToInt(), limites.maxHeight - puesto.height),
                )
            }
        }.widthIn(max = 280.dp),
        RoundedCornerShape(16.dp), MaterialTheme.colorScheme.inverseSurface, shadowElevation = 8.dp,
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(biblioteca.loQueSeLleva(m.llevados), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (destino == null) "Suéltalo sobre una carpeta" else "Soltar en «${biblioteca.nombreDeCarpeta(destino.id)}»",
                maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

// --- Elegir de una lista ---

/** [destinos]: id y camino completo. Con muchos se puede buscar. [siNoHay]: qué decir si está vacía. */
@Composable
internal fun <T> ElegirDestino(titulo: String, destinos: List<Pair<T, String>>, siNoHay: String, cerrar: () -> Unit, elegir: (T) -> Unit) {
    var busca by remember { mutableStateOf("") }
    val vistos = remember(destinos, busca) { if (busca.isBlank()) destinos else destinos.filter { busca.trim().lowercase() in it.second.lowercase() } }
    AlertDialog(
        onDismissRequest = cerrar,
        title = { Text(titulo) },
        text = {
            Column {
                if (destinos.isEmpty()) Text(siNoHay)
                if (destinos.size > 10) OutlinedTextField(busca, { busca = it }, Modifier.fillMaxWidth(), label = { Text("Buscar") }, singleLine = true)
                LazyColumn(Modifier.heightIn(max = 400.dp)) {
                    items(vistos) { (id, nombre) ->
                        Text(
                            nombre,
                            Modifier.fillMaxWidth().heightIn(min = BOTON).clickable {
                                cerrar()
                                elegir(id)
                            }.padding(12.dp),
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(cerrar) { Text("Cancelar") } },
    )
}

/** En el panel de páginas: pasar la que se ve a otro cuaderno, y deshacerlo. */
@Composable
internal fun PasarPagina(mando: Mando, lugar: Lugar) {
    val (pagina, libreta) = mando.pagina to mando.libreta
    var eligiendo by remember { mutableStateOf(false) }
    val delLector = esEnlazado(lugar.cuaderno.id)
    Fila("Pasar a otro cuaderno…", activa = !lugar.esNueva && !delLector) { eligiendo = true }
    if (delLector) Text("Las hojas de MI lector se quedan aquí: el libro las busca en este cuaderno.", style = MaterialTheme.typography.bodySmall)
    libreta.movida?.takeIf { lugar.cuaderno.id in it.cuadernos }?.let { movida ->
        Row(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically) {
            Text(movida.texto, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
            TextButton({ movida.deshacer(pagina) }) { Text("Deshacer") }
        }
    }
    val biblioteca = libreta.biblioteca ?: return
    val hoja = lugar.paginas.getOrNull(lugar.i) ?: return
    if (eligiendo) {
        val destinos = remember(biblioteca, lugar.cuaderno.id) { biblioteca.cuadernosPara(lugar.cuaderno.id) }
        ElegirDestino("Pasar la página ${lugar.i + 1} a…", destinos, "No hay otro cuaderno. Crea uno en el inicio y vuelve.", { eligiendo = false }) { destino ->
            libreta.pasarPagina(hoja.id, destino, lugar.siguiente ?: lugar.anterior, pagina)
        }
    }
}
