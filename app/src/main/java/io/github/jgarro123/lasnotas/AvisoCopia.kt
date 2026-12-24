package io.github.jgarro123.lasnotas

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.jgarro123.lasnotas.almacen.Biblioteca
import io.github.jgarro123.lasnotas.sincronizacion.AvisoCopia
import io.github.jgarro123.lasnotas.sincronizacion.EstadoCopia
import io.github.jgarro123.lasnotas.sincronizacion.avisoDeCopia
import io.github.jgarro123.lasnotas.sincronizacion.textoDeAlerta
import java.time.Instant

/**
 * Lo que hay que decir de la copia, o null. No depende de que la copia haya podido correr: se calcula con lo
 * guardado y la hora al mostrar los cuadernos, así que también sale tras días sin wifi. Al escribir no se llama.
 */
@Composable
fun avisoActual(biblioteca: Biblioteca?): AvisoCopia? {
    var ahora by remember { mutableStateOf(Instant.now()) }
    LifecycleResumeEffect(Unit) {
        ahora = Instant.now()
        onPauseOrDispose {}
    }
    if (biblioteca == null) return null
    val retenidos = Drive.retenidos
    val marca = remember(biblioteca, retenidos) { EstadoCopia.marcaDe(biblioteca, retenidos) }
    return avisoDeCopia(Drive.copia, marca, Drive.correo != null, Drive.soloWifi, ahora)
}

/** Arriba de los cuadernos, solo si la copia necesita algo. */
@Composable
fun TarjetaCopia(aviso: AvisoCopia?, resolver: () -> Unit) {
    if (aviso == null) return
    Card(
        Modifier.fillMaxWidth().padding(bottom = 12.dp),
        colors = CardDefaults.cardColors(MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(aviso.titulo, style = MaterialTheme.typography.titleMedium)
            Text(aviso.texto)
            Button(resolver) { Text(aviso.boton) }
        }
    }
}

/** Entre una copia y la siguiente faltan notas. Se queda hasta que el usuario la atienda. */
@Composable
fun TarjetaAlerta(verCopias: () -> Unit) {
    val alerta = Drive.copia.alerta ?: return
    Card(
        Modifier.fillMaxWidth().padding(bottom = 12.dp),
        colors = CardDefaults.cardColors(MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Revisa tus notas: falta algo", style = MaterialTheme.typography.titleMedium)
            Text(textoDeAlerta(alerta, Instant.now()))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (Drive.correo != null) Button(verCopias) { Text("Ver las copias") }
                TextButton(Drive::alertaVista) { Text("Fui yo, está bien") }
            }
        }
    }
}

@Composable
fun TarjetaTrayendo() {
    if (!Drive.trayendo) return
    Card(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Trayendo tus notas de la copia…", style = MaterialTheme.typography.titleMedium)
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text("Lo que tienes ahora no cambia. Si se corta, puedes empezar de nuevo.")
        }
    }
}

/** Una línea, sin tarjeta: esperan por decisión del usuario y siguen en su paquete. */
@Composable
fun LineaImportados(biblioteca: Biblioteca, ver: () -> Unit) {
    val retenidos = Drive.retenidos
    if (Drive.correo == null || retenidos.isEmpty()) return
    val cuantos = remember(biblioteca, retenidos) { biblioteca.intactos(retenidos).size }
    if (cuantos == 0) return
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Text(
            if (cuantos == 1) "1 cuaderno importado aún no tiene copia en Drive." else "$cuantos cuadernos importados aún no tienen copia en Drive.",
            Modifier.weight(1f, fill = false), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
        )
        TextButton(ver) { Text("Ver") }
    }
}
