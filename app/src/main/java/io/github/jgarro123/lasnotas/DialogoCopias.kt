package io.github.jgarro123.lasnotas

import android.util.Log
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.jgarro123.lasnotas.sincronizacion.CopiaFechada
import io.github.jgarro123.lasnotas.sincronizacion.Copias
import io.github.jgarro123.lasnotas.sincronizacion.Copias.Opcion.Estado
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val espanol = Locale.forLanguageTag("es")

internal fun nombreDeCopia(fecha: Instant, zona: ZoneId = ZoneId.systemDefault()) =
    "Copia del " + DateTimeFormatter.ofPattern("d 'de' MMMM 'de' yyyy, H:mm", espanol).format(fecha.atZone(zona))

private fun cuando(fecha: Instant) = DateTimeFormatter.ofPattern("EEEE d 'de' MMMM 'de' yyyy, H:mm", espanol)
    .format(fecha.atZone(ZoneId.systemDefault())).replaceFirstChar { it.titlecase(espanol) }

private fun cuantos(cuadernos: Int, paginas: Int) =
    (if (cuadernos == 1) "1 cuaderno" else "$cuadernos cuadernos") + " · " + if (paginas == 1) "1 página" else "$paginas páginas"

internal fun textoDeTraida(t: Copias.Traida): String = buildList {
    add("Se trajeron ${cuantos(t.cuadernos, t.paginas)}. Están en esta carpeta nueva; lo que ya tenías no ha cambiado.")
    if (t.faltan > 0) add(if (t.faltan == 1) "1 página llegó vacía: su contenido no está en la copia." else "${t.faltan} páginas llegaron vacías: su contenido no está en la copia.")
    addAll(t.avisos)
}.joinToString("\n")

/** Elegir un día, ver qué había y traerlo aparte. */
@Composable
fun DialogoCopias(libreta: Libreta, cerrar: () -> Unit) {
    val contexto = LocalContext.current.applicationContext
    var copias by remember { mutableStateOf<List<CopiaFechada>?>(null) }
    var elegida by remember { mutableStateOf<CopiaFechada?>(null) }
    var vista by remember { mutableStateOf<Copias.Vista?>(null) }
    var marcados by remember { mutableStateOf<Set<String>>(emptySet()) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(elegida) {
        error = null
        try {
            val copia = elegida
            if (copia == null) {
                if (copias == null) copias = withContext(Dispatchers.IO) { Drive.copias(contexto) }
            } else {
                val nueva = withContext(Dispatchers.IO) { Drive.mirarCopia(contexto, copia) }
                // Lo que está igual no hace falta traerlo, y lo que ya estaba en la papelera se elige a mano.
                marcados = nueva.opciones.filter { it.estado != Estado.IGUAL && !it.cuaderno.enPapelera }.mapTo(HashSet()) { it.cuaderno.id }
                vista = nueva
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Drive", "No se pudieron ver las copias", e)
            error = e.message ?: "No se pudo leer la copia."
        }
    }

    val abierta = vista
    AlertDialog(
        onDismissRequest = cerrar,
        title = { Text(elegida?.let { nombreDeCopia(it.fecha) } ?: "Volver a una fecha") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val lista = copias
                when {
                    error != null -> Text(error.orEmpty(), color = MaterialTheme.colorScheme.error)
                    elegida == null && lista == null || elegida != null && abierta == null -> Text("Buscando en tu Drive…")
                    elegida == null && lista != null -> {
                        Text(if (lista.isEmpty()) "Todavía no hay ninguna copia con fecha. La primera se hace al sincronizar." else "Elige una copia para ver qué había ese día. No cambia nada todavía.")
                        LazyColumn(Modifier.heightIn(max = 400.dp)) {
                            items(lista, { it.id }) { copia ->
                                Column(Modifier.fillMaxWidth().clickable(role = Role.Button) { elegida = copia }.padding(vertical = 12.dp)) {
                                    Text(cuando(copia.fecha))
                                    Text(cuantos(copia.cuadernos, copia.paginas), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    abierta != null -> Cuadernos(abierta, marcados) { marcados = it }
                }
            }
        },
        confirmButton = {
            if (abierta != null) {
                TextButton({
                    cerrar()
                    libreta.traerCopia(abierta, marcados)
                }, enabled = marcados.isNotEmpty() && !libreta.ocupada) { Text(if (marcados.size == 1) "Traer 1 cuaderno" else "Traer ${marcados.size} cuadernos") }
            } else TextButton(cerrar) { Text("Cerrar") }
        },
        dismissButton = {
            if (elegida != null) {
                TextButton({
                    vista = null
                    elegida = null
                }) { Text("Otra fecha") }
            }
        },
    )
}

@Composable
private fun Cuadernos(vista: Copias.Vista, marcados: Set<String>, marcar: (Set<String>) -> Unit) {
    val distintos = vista.opciones.filter { it.estado != Estado.IGUAL }
    val iguales = vista.opciones.size - distintos.size
    Text(
        if (distintos.isEmpty()) "Todo lo de ese día está igual ahora. No hace falta traer nada."
        else "Entran en una carpeta nueva, aparte. Lo que tienes ahora no se borra ni se cambia." +
            if (iguales == 0) "" else if (iguales == 1) " Otro cuaderno está igual que ese día." else " Otros $iguales están igual que ese día.",
    )
    LazyColumn(Modifier.heightIn(max = 360.dp)) {
        items(distintos, { it.cuaderno.id }) { opcion ->
            val c = opcion.cuaderno
            val marcado = c.id in marcados
            Row(
                Modifier.fillMaxWidth().toggleable(marcado, role = Role.Checkbox) { marcar(if (it) marcados + c.id else marcados - c.id) }.padding(vertical = 8.dp),
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) {
                Checkbox(marcado, null)
                Column {
                    Text(c.nombre)
                    Text(
                        listOfNotNull(
                            if (c.paginas == 1) "1 página" else "${c.paginas} páginas",
                            if (opcion.estado == Estado.NO_ESTA) "ya no está en la tablet" else "ahora es distinto",
                            if (c.enPapelera) "estaba en la papelera" else null,
                        ).joinToString(" · "),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
