package io.github.jgarro123.lasnotas

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.jgarro123.lasnotas.almacen.Cuaderno
import io.github.jgarro123.lasnotas.almacen.PaginaGuardada
import io.github.jgarro123.lasnotas.almacen.esEnlazado
import java.io.IOException
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException

@Composable
fun Barra(
    pagina: Pagina,
    libreta: Libreta,
    exportacion: Exportacion,
    verMedidor: Boolean,
    alternarMedidor: () -> Unit,
    ajustar: () -> Unit,
) {
    BackHandler(enabled = pagina.hoja != null) { libreta.salir(pagina) }
    BackHandler(enabled = pagina.hoja != null && pagina.pantallaCompleta) { pagina.pantallaCompleta = false }
    if (pagina.hoja != null) Avisos(libreta)
    LaunchedEffect(pagina.tecleando) { if (!pagina.tecleando) libreta.atender() }
    var ajustando by rememberSaveable { mutableStateOf(false) }
    if (ajustando) DialogoAjustes(pagina.ajustes, { ajustando = false }) { pagina.ajustes = it }
    if (pagina.pantallaCompleta) return

    val lado = pagina.ajustes.lado
    val vertical = lado != LadoBarra.ARRIBA
    val bordes = when (lado) {
        LadoBarra.ARRIBA -> WindowInsetsSides.Top + WindowInsetsSides.Horizontal
        LadoBarra.IZQUIERDA -> WindowInsetsSides.Left + WindowInsetsSides.Vertical
        LadoBarra.DERECHA -> WindowInsetsSides.Right + WindowInsetsSides.Vertical
    }
    // Con la barra flotante a la vista no se repiten aquí.
    val favoritos = if (pagina.ajustes.favoritos.visible) emptyList() else pagina.estuche.favoritos
    Surface(tonalElevation = 3.dp) {
        BoxWithConstraints(Modifier.windowInsetsPadding(insetsBarra.only(bordes))) {
            val largo = if (vertical) maxHeight else maxWidth
            val reparto = repartir(largo.value.toInt(), favoritos.size, LocalDensity.current.fontScale)
            val lugar = pagina.hoja?.let { lugarDe(it.paginaId, libreta) }
            Tira(
                vertical,
                inicio = {
                    BotonIcono(Iconos.Atras, "Volver a los cuadernos") { libreta.cerrarCuaderno(pagina) }
                    if (!vertical && lugar != null && reparto.titulo > 0) {
                        Text(
                            lugar.cuaderno.nombre,
                            Modifier.width(reparto.titulo.dp).padding(horizontal = 8.dp),
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                centro = {
                    Herramientas(pagina)
                    favoritos.take(reparto.favoritos).forEach { favorito ->
                        BotonFavorito(favorito, pagina.estuche, pagina.herramienta == Herramienta.LAPIZ && favorito == pagina.estuche.actual) {
                            pagina.usarFavorito(favorito)
                        }
                    }
                },
                fin = {
                    if (lugar != null) {
                        if (reparto.paginas) BotonesPagina(lugar, vertical, pagina, libreta)
                        MenuHoja(lugar, !reparto.paginas, pagina, libreta, exportacion, verMedidor, alternarMedidor, ajustar) { ajustando = true }
                    }
                },
            )
        }
    }
}

/** Sus opciones son lo que se puede hacer con lo elegido: no tiene sentido plegarlas. */
private val Herramienta.siempreConOpciones get() = this == Herramienta.LAZO || this == Herramienta.OBJETOS

@Composable
private fun Herramientas(pagina: Pagina) {
    val elegida = pagina.herramienta
    val abiertas = pagina.ajustes.opciones

    /** Tocar la que ya está elegida abre o cierra sus opciones. */
    @Composable
    fun herramienta(cual: Herramienta, icono: ImageVector, nombre: String, tinta: Int? = null) = BotonIcono(
        icono, nombre,
        elegido = elegida == cual,
        estado = if (elegida != cual || cual.siempreConOpciones) null else if (abiertas) "Opciones abiertas" else "Opciones cerradas",
        tinta = tinta,
    ) {
        if (elegida != cual) pagina.herramienta = cual
        else if (!cual.siempreConOpciones) pagina.ajustes = pagina.ajustes.copy(opciones = !abiertas)
    }
    herramienta(Herramienta.LAPIZ, Iconos.Lapiz, pagina.estuche.actual.tipo.nombre, pagina.estuche.actual.color)
    herramienta(Herramienta.BORRADOR, Iconos.Borrador, "Borrador")
    herramienta(Herramienta.LAZO, Iconos.Lazo, "Lazo")
    herramienta(Herramienta.OBJETOS, Iconos.Imagen, "Imagen y texto")
    key(pagina.revision) { // el historial no es estado de Compose: se relee con cada cambio
        BotonIcono(Iconos.Deshacer, "Deshacer", pagina.puedeDeshacer, alTocar = pagina::deshacer)
        BotonIcono(Iconos.Rehacer, "Rehacer", pagina.puedeRehacer, alTocar = pagina::rehacer)
    }
}

/** Sobre la hoja: lo que no se pudo guardar y las opciones de la herramienta elegida. */
@Composable
fun PanelHerramienta(pagina: Pagina, libreta: Libreta) {
    val hoja = pagina.hoja ?: return
    val herramienta = pagina.herramienta
    // La barra de arriba ya aparta la de estado. A un lado, o sin barra, le toca al panel.
    val bordes = when {
        pagina.pantallaCompleta -> WindowInsetsSides.Top + WindowInsetsSides.Horizontal
        pagina.ajustes.lado == LadoBarra.ARRIBA -> WindowInsetsSides.Horizontal
        pagina.ajustes.lado == LadoBarra.IZQUIERDA -> WindowInsetsSides.Top + WindowInsetsSides.Right
        else -> WindowInsetsSides.Top + WindowInsetsSides.Left
    }
    val error = hoja.error.value
    val conOpciones = herramienta.siempreConOpciones || pagina.ajustes.opciones && !pagina.pantallaCompleta
    val enlazado = lugarDe(hoja.paginaId, libreta)?.cuaderno?.id?.takeIf { esEnlazado(it) && !pagina.pantallaCompleta }
    if (error == null && !conOpciones && enlazado == null) return

    Column(
        // En pantalla completa se deja libre el botón de salir.
        Modifier.windowInsetsPadding(insetsBarra.only(bordes)).padding(horizontal = if (pagina.pantallaCompleta) BOTON + 8.dp else 0.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (enlazado != null) FranjaLector(remember(hoja, enlazado, libreta.atendidas) { libreta.origenDe(enlazado).cita }) { libreta.volverAlLibro(pagina) }
        if (error != null) {
            PanelFlotante {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Sin guardar: $error", Modifier.weight(1f, fill = false), color = MaterialTheme.colorScheme.error)
                    TextButton(hoja::reintentar) { Text("Reintentar") }
                }
            }
        }
        if (conOpciones) {
            PanelFlotante {
                when (pagina.herramienta) {
                    Herramienta.LAPIZ -> {
                        TiposPincel(pagina)
                        BarraPincel(pagina.estuche, conFavoritos = !pagina.ajustes.favoritos.visible) { pagina.estuche = it }
                    }
                    Herramienta.BORRADOR -> BarraBorrador(pagina)
                    Herramienta.LAZO -> BarraLazo(pagina)
                    Herramienta.OBJETOS -> BarraObjetos(pagina, libreta)
                }
            }
        }
    }
}

@Composable
private fun TiposPincel(pagina: Pagina) = Row(verticalAlignment = Alignment.CenterVertically) {
    Row(
        Modifier.weight(1f, fill = false).horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TipoPincel.entries.forEach { tipo ->
            FilterChip(
                pagina.herramienta == Herramienta.LAPIZ && pagina.estuche.esDeFabrica(tipo),
                {
                    pagina.estuche = pagina.estuche.elegir(tipo)
                    pagina.herramienta = Herramienta.LAPIZ
                },
                { Text(tipo.nombre) },
                // Con el color y el grosor que recuerda cada uno.
                leadingIcon = { Figurita(remember(pagina.estuche, tipo) { pagina.estuche.elegir(tipo).actual }, 28.dp) },
            )
        }
    }
    BotonIcono(Iconos.Plegar, "Ocultar opciones") { pagina.ajustes = pagina.ajustes.copy(opciones = false) }
}

/** Dónde estamos: el cuaderno y la página [i] de [paginas]. */
private class Lugar(val cuaderno: Cuaderno, val paginas: List<PaginaGuardada>, val i: Int) {
    val texto get() = "Página ${i + 1} de ${paginas.size}"
}

@Composable
private fun lugarDe(paginaId: String, libreta: Libreta): Lugar? {
    val biblioteca = libreta.biblioteca ?: return null
    val cuaderno = biblioteca.cuadernos[biblioteca.paginas[paginaId]?.cuadernoId] ?: return null
    val paginas = remember(biblioteca, cuaderno.id) { biblioteca.paginasDe(cuaderno.id) }
    return Lugar(cuaderno, paginas, paginas.indexOfFirst { it.id == paginaId })
}

@Composable
private fun BotonesPagina(lugar: Lugar, vertical: Boolean, pagina: Pagina, libreta: Libreta) {
    val (paginas, i) = lugar.paginas to lugar.i
    BotonIcono(Iconos.Atras, "Página anterior", i > 0) { libreta.irA(paginas[i - 1].id, pagina) }
    Text(
        if (vertical) "${i + 1}\nde ${paginas.size}" else "${i + 1} de ${paginas.size}",
        Modifier.semantics { contentDescription = lugar.texto },
        style = if (vertical) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodyMedium,
        textAlign = TextAlign.Center,
        softWrap = false,
    )
    BotonIcono(Iconos.Siguiente, "Página siguiente", i < paginas.lastIndex) { libreta.irA(paginas[i + 1].id, pagina) }
    BotonIcono(Iconos.NuevaPagina, "Nueva página") { libreta.nuevaPagina(lugar.cuaderno.id, i + 1, pagina) }
}

/** Las opciones menos usadas y, si no caben en la barra, las de página. */
@Composable
private fun MenuHoja(
    lugar: Lugar,
    conPaginas: Boolean,
    pagina: Pagina,
    libreta: Libreta,
    exportacion: Exportacion,
    verMedidor: Boolean,
    alternarMedidor: () -> Unit,
    ajustar: () -> Unit,
    abrirAjustes: () -> Unit,
) {
    val (paginas, i) = lugar.paginas to lugar.i
    var menu by remember { mutableStateOf(false) }
    var eligiendoHoja by remember { mutableStateOf(false) }
    if (eligiendoHoja) DialogoTipoHoja(paginas[i].id, pagina, libreta) { eligiendoHoja = false }

    Box {
        BotonIcono(Iconos.Mas, "Más opciones") { menu = true }
        DropdownMenu(menu, { menu = false }) {
            @Composable
            fun opcion(texto: String, activa: Boolean = true, accion: () -> Unit) = DropdownMenuItem({ Text(texto) }, {
                menu = false
                accion()
            }, enabled = activa)
            if (conPaginas) {
                Text(lugar.texto, Modifier.padding(horizontal = 12.dp, vertical = 8.dp), style = MaterialTheme.typography.labelLarge)
                opcion("Página anterior", i > 0) { libreta.irA(paginas[i - 1].id, pagina) }
                opcion("Página siguiente", i < paginas.lastIndex) { libreta.irA(paginas[i + 1].id, pagina) }
                opcion("Nueva página") { libreta.nuevaPagina(lugar.cuaderno.id, i + 1, pagina) }
                HorizontalDivider()
            }
            opcion("Pantalla completa") { pagina.pantallaCompleta = true }
            opcion("Ajustar zoom", accion = ajustar)
            opcion("Configurar la hoja") { eligiendoHoja = true }
            opcion(if (pagina.ajustes.zoomFijo) "Desbloquear zoom" else "Bloquear zoom") {
                pagina.ajustes = pagina.ajustes.copy(zoomFijo = !pagina.ajustes.zoomFijo)
            }
            opcion(if (pagina.conDedo) "Dejar de escribir con el dedo" else "Escribir con el dedo") {
                pagina.conDedo = !pagina.conDedo
            }
            opcion(if (pagina.ajustes.favoritos.visible) "Ocultar barra de favoritos" else "Mostrar barra de favoritos") {
                pagina.cambiarFavoritos { copy(visible = !visible) }
            }
            opcion("Barra, lápiz y gestos") { abrirAjustes() }
            opcion(if (verMedidor) "Ocultar medidor" else "Mostrar medidor", accion = alternarMedidor)
            opcion("Exportar a PDF") { exportacion.elegir(libreta.biblioteca, lugar.cuaderno.id, pagina.hoja) }
            opcion("Mandar página a la papelera") {
                val vecina = paginas.getOrNull(i + 1) ?: paginas.getOrNull(i - 1)
                libreta.borrarPagina(paginas[i].id, vecina?.id, pagina)
            }
        }
    }
}

/** Los mensajes de la libreta, se esté escribiendo o viendo los cuadernos. */
@Composable
fun Avisos(libreta: Libreta) {
    libreta.pregunta?.let { PreguntaLector(it, libreta) }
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

/** Se consulta una vez por pantalla, no cada vez que se vuelve a los cuadernos. */
@Composable
fun buscarVersionNueva(): Actualizacion? {
    var nueva by remember { mutableStateOf<Actualizacion?>(null) }
    LaunchedEffect(Unit) { nueva = withContext(Dispatchers.IO) { comprobar() } }
    return nueva
}

@Composable
fun AvisoActualizacion(nueva: Actualizacion?) {
    val navegador = LocalUriHandler.current
    nueva?.let {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Hay una versión nueva: ${it.version}")
            Button({ navegador.openUri(it.url) }) { Text("Descargar") }
        }
    }
}

/** Sin internet no se molesta: se volverá a comprobar la próxima vez que se abra la app. */
private fun comprobar(): Actualizacion? = try {
    buscarActualizacion(BuildConfig.VERSION_NAME)
} catch (error: IOException) {
    Log.w("Actualizaciones", "Sin respuesta de GitHub", error)
    null
} catch (error: JSONException) {
    Log.w("Actualizaciones", "Respuesta de GitHub inesperada", error)
    null
}

@Composable
fun PanelMedidor(pagina: Pagina) {
    val vista = LocalView.current
    val contexto = LocalContext.current
    val alcance = rememberCoroutineScope()
    var lectura by remember { mutableStateOf(pagina.medidor.leer()) }
    var hercios by remember { mutableIntStateOf(0) }
    var llenando by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        while (true) {
            lectura = pagina.medidor.leer()
            // Se lee cada vez: la pantalla puede cambiar de frecuencia mientras se escribe.
            hercios = vista.display?.refreshRate?.roundToInt() ?: 0
            delay(500)
        }
    }

    val trazos = key(pagina.revision) { pagina.trazos.size }
    val lineas = listOf(
        "Puntos por segundo: ${lectura.puntosPorSegundo ?: "—"} (al inicio ${lectura.puntosAlInicio ?: "—"})",
        "Retraso estimado: ${lectura.retrasoMs ?: "—"} ms (al inicio ${lectura.retrasoAlInicioMs ?: "—"})",
        "Peores momentos: ${lectura.retrasoPeorMs ?: "—"} ms",
        "Pantalla: $hercios Hz · Trazos: $trazos",
        "Escribiendo: ${lectura.segundosEscribiendo / 60} min ${lectura.segundosEscribiendo % 60} s",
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
                if (lectura.empeoro) "El lápiz responde peor que al inicio" else "Los trazos de prueba no se guardan",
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
                    val equipo = "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}, v${BuildConfig.VERSION_NAME}"
                    contexto.getSystemService(ClipboardManager::class.java)
                        .setPrimaryClip(ClipData.newPlainText("Medidor", (listOf(equipo) + lineas).joinToString("\n")))
                }) { Text("Copiar") }
                TextButton(pagina.medidor::reiniciar) { Text("Reiniciar") }
            }
        }
    }
}
