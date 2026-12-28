package io.github.jgarro123.lasnotas

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.jgarro123.lasnotas.almacen.Biblioteca
import io.github.jgarro123.lasnotas.almacen.Cuaderno

@Composable
internal fun DialogoEnlace(mando: Mando, edicion: EdicionEnlace) {
    val pagina = mando.pagina
    val red = pagina.conexiones
    val b = red.biblioteca
    val actual = pagina.tira.cuadernoId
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
            edicion.primeraHoja(hojas, ultima)?.let(edicion::elegir)
        }
        return
    }

    val inicio = edicion.destino ?: return
    val visor = remember(edicion, inicio) { edicion.visor ?: Pagina().also { edicion.visor = it } }
    CuadernoDestino(mando, visor, inicio, edicion.origen, edicion.vuelta, edicion.marca,
        ocultar = edicion.anterior?.let { Extremo(edicion.origen, it.id) },
        volver = { edicion.visor = null; edicion.cuaderno = null },
        cancelar = ::cerrar,
    ) { punto, abrir ->
        val salto = pagina.confirmarDestino(edicion, punto)
        if (salto == null) {
            cerrar()
            mando.libreta.aviso = "La hoja cambió. Vuelve a elegir el destino."
        } else if (abrir) mando.libreta.seguirZona(salto, pagina)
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

/** También sirve para elegir entre dos zonas superpuestas y para navegar con «Escribir con el dedo». */
@Composable
internal fun ListaEnlaces(mando: Mando, saltos: List<Salto>) {
    val pagina = mando.pagina
    val b = pagina.conexiones.biblioteca
    var moviendo by remember(saltos) { mutableStateOf<Salto?>(null) }
    fun cerrar() { pagina.listaEnlaces = null }
    moviendo?.let { salto ->
        if (b.disponible(salto.desde.paginaId) != null) {
            val visor = remember(salto) { Pagina() }
            CuadernoDestino(mando, visor, salto.desde.paginaId, salto.hasta.paginaId, salto.enlace.ajusteDeVuelta(), salto.marco,
                ocultar = salto.hasta, soloMover = true, volver = { moviendo = null }, cancelar = ::cerrar,
            ) { punto, _ ->
                if (punto.marco != salto.marco) mando.libreta.moverVuelta(salto, pagina, punto.marco)
                cerrar()
            }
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
