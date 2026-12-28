package io.github.jgarro123.lasnotas

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.jgarro123.lasnotas.almacen.esEnlazado
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Con menos ancho, las páginas y la estrella pasan al menú: las herramientas necesitan el sitio. */
internal val BARRA_CORTA = 600.dp

/**
 * La barra de arriba: una línea fija con todas las herramientas. Lo de los lados no se mueve; lo del centro se
 * desliza si no cabe. Para añadir una herramienta, ver [Util].
 */
@Composable
fun Barra(mando: Mando) {
    val (pagina, libreta) = mando.pagina to mando.libreta
    BackHandler(enabled = pagina.hoja != null) { libreta.salir(pagina) }
    BackHandler(enabled = pagina.hoja != null && pagina.pantallaCompleta) { pagina.pantallaCompleta = false }
    BackHandler(enabled = pagina.propuestaEnlace != null && pagina.edicionEnlace == null) { pagina.propuestaEnlace = null }
    BackHandler(enabled = pagina.colocandoCuadrito != null) { pagina.cancelarCuadrito() }
    BackHandler(enabled = pagina.hoja != null && pagina.imagenes.esperando) { pagina.imagenes.cancelar() }
    LaunchedEffect(pagina.tecleando) { if (!pagina.tecleando) libreta.atender() }
    if (pagina.hoja != null) {
        pagina.organizando?.let { OrganizarPaginas(it, pagina, libreta) }
        Avisos(libreta)
        DialogosObjetos(pagina, libreta)
        pagina.edicionEnlace?.let { DialogoEnlace(mando, it) }
        pagina.listaEnlaces?.let { ListaEnlaces(mando, it) }
    }
    mando.configurandoHoja?.let { DialogoTipoHoja(it, pagina, libreta) { mando.configurandoHoja = null } }
    // El selector de fotos de Android entrega solo la elegida: no hace falta ningún permiso.
    val selector = rememberLauncherForActivityResult(PickVisualMedia()) { uri -> if (uri != null) libreta.insertarImagen(uri, pagina) }
    val pedirPdf = insertadorPdf(libreta, pagina)
    SideEffect {
        mando.pedirPdf = pedirPdf
        mando.pedirImagen = {
            try {
                selector.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
            } catch (_: ActivityNotFoundException) {
                libreta.aviso = "Esta tablet no tiene un selector de fotos."
            }
        }
    }
    if (pagina.pantallaCompleta) return

    Surface {
        Column {
            BoxWithConstraints(Modifier.fillMaxWidth().windowInsetsPadding(insetsBarra.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
                val corta = maxWidth < BARRA_CORTA
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (libreta.puedeVolverAlEnlace) {
                        BotonIcono(Iconos.Atras, "Volver al enlace") { libreta.volverAlEnlace(pagina) }
                    } else BotonIcono(Iconos.Atras, "Volver a los cuadernos") { libreta.cerrarCuaderno(pagina) }
                    BotonIcono(Iconos.Deshacer, "Deshacer", pagina.puedeDeshacer) { pagina.deshacer() }
                    BotonIcono(Iconos.Rehacer, "Rehacer", pagina.puedeRehacer) { pagina.rehacer() }
                    Separador()
                    val desplazamiento = rememberScrollState()
                    Row(
                        Modifier.weight(1f).difuminado(desplazamiento).horizontalScroll(desplazamiento),
                        verticalAlignment = Alignment.CenterVertically,
                    ) { Herramientas(mando) }
                    Separador()
                    if (!corta) {
                        Paginas(mando)
                        BotonIcono(Iconos.Estrella, "Mi nube") { mando.alternar(Panel.NUBE, it) }
                    }
                    // Aquí y no entre las herramientas: siempre a la vista, sin deslizar la barra.
                    BotonIcono(Iconos.Tuerca, "Configuración") {
                        pagina.cerrarPanel()
                        mando.configurando = true
                    }
                    BotonIcono(Iconos.Mas, "Más opciones") { mando.alternar(Panel.MENU, it) }
                }
            }
            HorizontalDivider()
        }
    }
}

@Composable
private fun Separador() = VerticalDivider(Modifier.padding(horizontal = 4.dp).height(24.dp))

private const val CONFIGURAR = "Elegido. Toca otra vez para configurarlo"

@Composable
private fun Herramientas(mando: Mando) {
    val estuche = mando.pagina.estuche
    val escribe = mando.pagina.herramienta == Herramienta.LAPIZ
    TipoPincel.entries.forEach { tipo ->
        val elegido = escribe && estuche.esDeFabrica(tipo)
        // Con el color que recuerda cada uno.
        val color = remember(estuche, tipo) { estuche.elegir(tipo).actual.color }
        BotonInstrumento(tipo, color, tipo.nombre, elegido, estado = if (elegido) CONFIGURAR else null) { mando.tocar(tipo, it) }
    }
    val propio = estuche.propioElegido
    estuche.propios.forEach { uno ->
        val elegido = escribe && uno.id == propio?.id
        val color = if (uno.id == propio?.id) estuche.actual.color else uno.ajuste.color
        BotonInstrumento(uno.ajuste.tipo, color, uno.nombre, elegido, estado = if (elegido) CONFIGURAR else null) { mando.tocar(uno, it) }
    }
    Util.entries.forEachIndexed { i, util ->
        if (i > 0 && Util.entries[i - 1].grupo != util.grupo) Separador()
        val estado = if ((util == Util.BORRADOR || util == Util.ENLACE) && mando.estado(util) == true) CONFIGURAR else null
        BotonUtil(mando, util, estado = estado) { mando.tocar(util, it) }
    }
}

/** El borde se desvanece donde hay más herramientas por ver. */
private fun Modifier.difuminado(desplazamiento: ScrollState) = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
    drawContent()
    val ancho = 24.dp.toPx()
    if (desplazamiento.canScrollBackward) {
        drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), 0f, ancho), size = Size(ancho, size.height), blendMode = BlendMode.DstIn)
    }
    if (desplazamiento.canScrollForward) {
        val desde = size.width - ancho
        drawRect(
            Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), desde, size.width),
            Offset(desde, 0f), Size(ancho, size.height), blendMode = BlendMode.DstIn,
        )
    }
}

@Composable
private fun Paginas(mando: Mando) {
    val lugar = mando.lugar() ?: return
    val sitio = remember { IntArray(1) }
    Text(
        lugar.corto,
        Modifier.onGloballyPositioned { sitio[0] = (it.positionInWindow().x + it.size.width / 2f).roundToInt() }
            .heightIn(min = BOTON).clickable(role = Role.Button) { mando.alternar(Panel.PAGINAS, sitio[0]) }
            .semantics { contentDescription = lugar.texto }.wrapContentHeight().padding(horizontal = 12.dp),
        style = MaterialTheme.typography.bodyMedium,
        softWrap = false,
    )
}

/** Sobre la hoja, pegado a la barra: la vuelta a MI lector y lo que no se pudo guardar. */
@Composable
fun AvisosHoja(mando: Mando) {
    val (pagina, libreta) = mando.pagina to mando.libreta
    val hoja = pagina.hoja ?: return
    val sinGuardar = pagina.conError // puede ser otra que no sea la activa
    val error = sinGuardar?.error?.value
    val enlazado = mando.lugar()?.cuaderno?.id?.takeIf { esEnlazado(it) && !pagina.pantallaCompleta }
    val volver = libreta.volverDesde(hoja.paginaId)
    if (error == null && enlazado == null && volver == null) return
    // La barra ya aparta la de estado. En pantalla completa le toca a esto, y se deja libre el botón de salir.
    val bordes = if (pagina.pantallaCompleta) WindowInsetsSides.Top + WindowInsetsSides.Horizontal else WindowInsetsSides.Horizontal
    Column(
        Modifier.windowInsetsPadding(insetsBarra.only(bordes)).padding(horizontal = if (pagina.pantallaCompleta) BOTON + 8.dp else 0.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (volver != null) {
            Surface(Modifier.padding(4.dp), shape = MaterialTheme.shapes.extraLarge, shadowElevation = 3.dp) {
                TextButton({ libreta.volverAlEnlace(pagina) }) {
                    Text("Volver a $volver", maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
            }
        }
        if (enlazado != null) FranjaLector(remember(hoja, enlazado, libreta.atendidas) { libreta.origenDe(enlazado) }) { libreta.volverAlLibro(pagina) }
        if (sinGuardar != null) {
            Surface(Modifier.padding(8.dp), MaterialTheme.shapes.large, shadowElevation = 4.dp) {
                Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Sin guardar: $error", Modifier.weight(1f, fill = false), color = MaterialTheme.colorScheme.error)
                    TextButton(sinGuardar::reintentar) { Text("Reintentar") }
                }
            }
        }
    }
}

/** Los mensajes de la libreta, se esté escribiendo o viendo los cuadernos. */
@Composable
fun Avisos(libreta: Libreta) {
    libreta.pregunta?.let { PreguntaLector(it, libreta) }
    libreta.tamanos.revision?.let { revision ->
        AlertDialog(
            onDismissRequest = { revision.cancelada = true },
            title = { Text("Mirando qué hay escrito") },
            text = { Text("Página ${minOf(revision.hechas + 1, revision.total)} de ${revision.total}. Así, al achicar no queda nada fuera.") },
            confirmButton = { TextButton({ revision.cancelada = true }) { Text("Cancelar") } },
        )
    }
    libreta.aviso?.let { texto ->
        AlertDialog(
            onDismissRequest = { libreta.aviso = null },
            text = { Text(texto) },
            confirmButton = { TextButton({ libreta.aviso = null }) { Text("Entendido") } },
        )
    }
    libreta.salidaPendiente?.let { salir ->
        AlertDialog(
            onDismissRequest = { libreta.salidaPendiente = null },
            title = { Text("Lo último no se ha guardado") },
            text = { Text("Quédate en la página y toca Reintentar. Si sales ahora, puedes perder lo último que escribiste.") },
            confirmButton = { TextButton({ libreta.salidaPendiente = null }) { Text("Quedarme") } },
            dismissButton = {
                TextButton({
                    libreta.salidaPendiente = null
                    salir()
                }) { Text("Salir de todos modos") }
            },
        )
    }
}

private fun MedidorLapiz.Resumen?.enMs() =
    if (this == null) "—" else String.format(Locale.ROOT, "%.1f ms, peores %.1f", mitad, peor)

@Composable
fun PanelMedidor(pagina: Pagina) {
    val vista = LocalView.current
    val contexto = LocalContext.current
    val alcance = rememberCoroutineScope()
    var lectura by remember { mutableStateOf(pagina.medidor.leer()) }
    var hercios by remember { mutableIntStateOf(0) }
    val herciosEscribiendo = remember { IntArray(1) } // no es estado: cambiarlo no redibuja nada
    var trazos by remember { mutableIntStateOf(0) }
    var llenando by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        while (true) {
            // La frecuencia se mira siempre, porque la pantalla puede bajarla al dejar de escribir. Lo demás
            // espera a la pausa: hacer cuentas y redibujar este panel estropearía lo que se está midiendo.
            if (!Escritura.quieta) {
                herciosEscribiendo[0] = vista.display?.refreshRate?.roundToInt() ?: 0
            } else {
                lectura = pagina.medidor.leer()
                trazos = pagina.trazos.size
                hercios = herciosEscribiendo[0]
            }
            delay(500)
        }
    }

    val lineas = listOf(
        "Puntos por segundo: ${lectura.puntosPorSegundo ?: "—"} (al inicio ${lectura.puntosAlInicio ?: "—"})",
        "Retraso: ${lectura.retraso.enMs()} (al inicio ${lectura.retrasoAlInicioMs ?: "—"}, ahora ${lectura.retrasoMs ?: "—"})",
        "Al apoyar: ${lectura.arranque.enMs()}",
        "Al pasar a la hoja: ${lectura.cierre.enMs()}",
        "Pantalla: ${if (hercios > 0) hercios else "—"} Hz · Trazos en la hoja: $trazos",
        "Escrito: ${lectura.trazos} trazos, ${lectura.segundosEscribiendo / 60} min ${lectura.segundosEscribiendo % 60} s",
    )

    Surface(
        Modifier.windowInsetsPadding(insetsBarra.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).padding(12.dp),
        shape = MaterialTheme.shapes.medium,
        tonalElevation = 3.dp,
        shadowElevation = 3.dp,
    ) {
        Column(Modifier.padding(12.dp)) {
            lineas.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
            Text(
                if (lectura.empeoro) "El lápiz responde peor que al inicio"
                else "Levanta el lápiz tres segundos para ver las medidas. Los trazos de prueba no se guardan",
                style = MaterialTheme.typography.bodySmall,
                color = if (lectura.empeoro) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline,
            )
            Row {
                TextButton(
                    {
                        llenando = true
                        alcance.launch {
                            val hoja = pagina.hoja
                            val pincel = pagina.estuche.actual
                            pagina.agregar(withContext(Dispatchers.Default) { trazosDePrueba().con(pincel) }, hoja)
                            llenando = false
                        }
                    },
                    enabled = !llenando,
                ) { Text("+1000 trazos") }
                TextButton({
                    val equipo = "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}, v${BuildConfig.VERSION_NAME}${BuildConfig.APPLICATION_ID.substringAfter("lasnotas")}"
                    contexto.getSystemService(ClipboardManager::class.java)
                        .setPrimaryClip(ClipData.newPlainText("Medidor", (listOf(equipo) + lineas).joinToString("\n")))
                }) { Text("Copiar") }
                TextButton(pagina.medidor::reiniciar) { Text("Reiniciar") }
            }
        }
    }
}
