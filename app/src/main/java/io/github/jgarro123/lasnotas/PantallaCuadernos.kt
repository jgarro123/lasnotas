package io.github.jgarro123.lasnotas

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.jgarro123.lasnotas.almacen.Biblioteca
import io.github.jgarro123.lasnotas.almacen.Carpeta
import io.github.jgarro123.lasnotas.almacen.Cuaderno
import io.github.jgarro123.lasnotas.almacen.Ficha
import io.github.jgarro123.lasnotas.almacen.PaginaGuardada

private sealed interface Dialogo {
    data object NuevoCuaderno : Dialogo
    data object NuevaCarpeta : Dialogo
    class Renombrar(val ficha: Ficha) : Dialogo
    class Mover(val ficha: Ficha) : Dialogo
}

/** La pantalla de inicio: carpetas, cuadernos y papelera. */
@Composable
fun PantallaCuadernos(libreta: Libreta, pagina: Pagina, exportacion: Exportacion, actualizador: Actualizador) {
    val escribiendo = pagina.hoja != null
    LaunchedEffect(escribiendo) { if (escribiendo) actualizador.alEscribir() }
    if (escribiendo) return
    val biblioteca = libreta.biblioteca
    BackHandler(enabled = libreta.enPapelera || libreta.carpeta != null) {
        if (libreta.enPapelera) libreta.enPapelera = false
        else libreta.carpeta = biblioteca?.carpetas?.get(libreta.carpeta)?.carpetaId
    }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp)) {
            AvisoActualizacion(actualizador)
            Column(Modifier.weight(1f)) {
                when {
                    biblioteca != null && libreta.enPapelera -> Papelera(biblioteca, libreta)
                    biblioteca != null -> Contenido(biblioteca, libreta, pagina, exportacion)
                    libreta.ocupada -> Text("Abriendo tus notas…")
                    else -> {
                        Text("No se pudieron abrir tus notas. No se ha borrado nada.")
                        Button(libreta::abrirBiblioteca) { Text("Reintentar") }
                    }
                }
            }
            BuscarActualizaciones(actualizador)
        }
    }
    Avisos(libreta)
    ProcesoActualizacion(actualizador, libreta, pagina)
}

@Composable
private fun Contenido(biblioteca: Biblioteca, libreta: Libreta, pagina: Pagina, exportacion: Exportacion) {
    var verDrive by remember { mutableStateOf(false) }
    var dialogo by remember { mutableStateOf<Dialogo?>(null) }
    val carpetas = remember(biblioteca, libreta.carpeta) { biblioteca.carpetasEn(libreta.carpeta) }
    val cuadernos = remember(biblioteca, libreta.carpeta) { biblioteca.cuadernosEn(libreta.carpeta) }
    val paginas = remember(biblioteca) {
        biblioteca.paginas.values.filter { it.borradoEn == null }.groupingBy { it.cuadernoId }.eachCount()
    }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            TextButton({ libreta.carpeta = null }) { Text("Cuadernos", style = MaterialTheme.typography.titleLarge) }
            biblioteca.ruta(libreta.carpeta).reversed().forEach { carpeta ->
                Text("›")
                TextButton({ libreta.carpeta = carpeta.id }) {
                    Text(carpeta.nombre, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        TextButton({ verDrive = true }) { Text(if (Drive.pideRecuperar) "Drive: revisar" else "Drive") }
        TextButton({ libreta.enPapelera = true }) { Text("Papelera") }
        OutlinedButton({ dialogo = Dialogo.NuevaCarpeta }) { Text("Nueva carpeta") }
        BotonImportarPdf(libreta, pagina)
        Button({ dialogo = Dialogo.NuevoCuaderno }) { Text("Nuevo cuaderno") }
    }

    if (carpetas.isEmpty() && cuadernos.isEmpty()) {
        Text("Aquí no hay nada todavía. Crea un cuaderno para empezar a escribir.", Modifier.padding(12.dp))
    }
    LazyVerticalGrid(
        GridCells.Adaptive(260.dp),
        Modifier.padding(top = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(carpetas, key = { it.id }) { carpeta ->
            Tarjeta(
                carpeta.nombre, "Carpeta", { libreta.carpeta = carpeta.id },
                { dialogo = Dialogo.Renombrar(carpeta) }, { dialogo = Dialogo.Mover(carpeta) },
            ) { libreta.cambiar { it.borrarCarpeta(carpeta.id) } }
        }
        items(cuadernos, key = { it.id }) { cuaderno ->
            val n = paginas[cuaderno.id] ?: 0
            Tarjeta(
                cuaderno.nombre, if (n == 1) "1 página" else "$n páginas", { libreta.abrirCuaderno(cuaderno.id, pagina) },
                { dialogo = Dialogo.Renombrar(cuaderno) }, { dialogo = Dialogo.Mover(cuaderno) },
                exportar = { exportacion.elegir(biblioteca, cuaderno.id) },
            ) { libreta.cambiar { it.borrarCuaderno(cuaderno.id) } }
        }
    }

    if (verDrive) DialogoDrive(libreta) { verDrive = false }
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
        is Dialogo.Mover -> ElegirCarpeta(biblioteca, d.ficha, cerrar) { destino ->
            libreta.cambiar {
                if (d.ficha is Carpeta) it.moverCarpeta(d.ficha.id, destino) else it.moverCuaderno(d.ficha.id, destino)
            }
        }
    }
}

@Composable
private fun Tarjeta(
    nombre: String,
    detalle: String,
    abrir: () -> Unit,
    renombrar: () -> Unit,
    mover: () -> Unit,
    exportar: (() -> Unit)? = null,
    borrar: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Card(abrir) {
        Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(nombre, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(detalle, style = MaterialTheme.typography.bodySmall)
            }
            Box {
                TextButton({ menu = true }, Modifier.semantics { contentDescription = "Opciones de $nombre" }) { Text("⋮") }
                DropdownMenu(menu, { menu = false }) {
                    listOf("Cambiar nombre" to renombrar, "Mover" to mover, "Exportar a PDF" to exportar, "Mandar a la papelera" to borrar)
                        .forEach { (texto, accion) ->
                            if (accion != null) DropdownMenuItem({ Text(texto) }, {
                                menu = false
                                accion()
                            })
                        }
                }
            }
        }
    }
}

@Composable
private fun Papelera(biblioteca: Biblioteca, libreta: Libreta) {
    val borrados = remember(biblioteca) { biblioteca.papelera }
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton({ libreta.enPapelera = false }) { Text("‹ Cuadernos") }
        Text("Papelera", style = MaterialTheme.typography.titleLarge)
    }
    Text(
        if (borrados.isEmpty()) "La papelera está vacía." else "Nada se borra solo: puedes restaurarlo cuando quieras.",
        Modifier.padding(12.dp),
    )
    LazyColumn {
        items(borrados, key = { it.id }) { ficha ->
            Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(ficha.nombre(biblioteca), Modifier.weight(1f))
                TextButton({
                    libreta.cambiar {
                        when (ficha) {
                            is Carpeta -> it.restaurarCarpeta(ficha.id)
                            is Cuaderno -> it.restaurarCuaderno(ficha.id)
                            else -> it.restaurarPagina(ficha.id)
                        }
                    }
                }) { Text("Restaurar") }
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

@Composable
private fun ElegirCarpeta(biblioteca: Biblioteca, ficha: Ficha, cerrar: () -> Unit, elegir: (String?) -> Unit) {
    // Una carpeta no puede ir dentro de sí misma ni de lo que contiene.
    val destinos = remember(biblioteca) {
        biblioteca.carpetas.values
            .filter { c -> biblioteca.carpetaVisible(c.id) && biblioteca.ruta(c.id).none { it.id == ficha.id } }
            .map { c -> c.id to biblioteca.ruta(c.id).reversed().joinToString(" › ") { it.nombre } }
            .sortedBy { it.second.lowercase() }
    }
    AlertDialog(
        onDismissRequest = cerrar,
        title = { Text("Mover «${ficha.nombre(biblioteca)}» a…") },
        text = {
            LazyColumn(Modifier.heightIn(max = 400.dp)) {
                items(listOf(null to "Cuadernos (inicio)") + destinos) { (id, nombre) ->
                    Text(
                        nombre,
                        Modifier.fillMaxWidth().clickable {
                            cerrar()
                            elegir(id)
                        }.padding(12.dp),
                    )
                }
            }
        },
        confirmButton = { TextButton(cerrar) { Text("Cancelar") } },
    )
}
