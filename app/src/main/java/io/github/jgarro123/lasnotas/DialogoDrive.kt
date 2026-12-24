package io.github.jgarro123.lasnotas

import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts.StartIntentSenderForResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import io.github.jgarro123.lasnotas.sincronizacion.Llave
import io.github.jgarro123.lasnotas.sincronizacion.Problema
import io.github.jgarro123.lasnotas.sincronizacion.RedHttp
import io.github.jgarro123.lasnotas.sincronizacion.RemotoDrive
import io.github.jgarro123.lasnotas.sincronizacion.RemotoNoDisponible
import io.github.jgarro123.lasnotas.sincronizacion.desdeCuando
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Conectar la cuenta, ver cómo va la copia y traer las notas de Drive. */
@Composable
fun DialogoDrive(libreta: Libreta, verCopias: () -> Unit, cerrar: () -> Unit) {
    val contexto = LocalContext.current
    val alcance = rememberCoroutineScope()
    val cliente = remember { Identity.getAuthorizationClient(contexto) }
    var error by remember { mutableStateOf<String?>(null) }
    var conectando by remember { mutableStateOf(false) }
    var confirmando by remember { mutableStateOf(false) }

    fun fallo(e: Exception) {
        Log.w("Drive", "No se pudo conectar", e)
        conectando = false
        val codigo = (e as? ApiException)?.statusCode
        error = if (codigo == CommonStatusCodes.CANCELED) "No se conectó: cancelaste el permiso."
        else "No se pudo conectar. ${Drive.motivo(e).mensaje}" + (codigo?.let { " (código $it)" } ?: "")
    }

    fun terminar(r: AuthorizationResult) {
        val token = r.accessToken
        if (token == null || PERMISO_DRIVE !in r.grantedScopes) {
            conectando = false
            error = "Falta el permiso de Drive. Conéctate otra vez y marca la casilla de Google Drive."
            return
        }
        alcance.launch {
            try {
                val correo = withContext(Dispatchers.IO) { correoDe(token) }
                Drive.conectar(contexto, correo)
            } catch (e: IOException) {
                error = e.message
            }
            conectando = false
        }
    }

    val permiso = rememberLauncherForActivityResult(StartIntentSenderForResult()) { respuesta ->
        try {
            terminar(cliente.getAuthorizationResultFromIntent(respuesta.data))
        } catch (e: ApiException) {
            fallo(e)
        }
    }

    fun conectar(cuenta: String?) {
        error = null
        conectando = true
        cliente.authorize(Drive.solicitud(cuenta)).addOnSuccessListener { r ->
            val pendiente = r.pendingIntent
            if (r.hasResolution() && pendiente != null) permiso.launch(IntentSenderRequest.Builder(pendiente.intentSender).build())
            else terminar(r)
        }.addOnFailureListener(::fallo)
    }

    if (confirmando) {
        AlertDialog(
            onDismissRequest = { confirmando = false },
            title = { Text("Traer las notas de Drive") },
            text = {
                Text(
                    "Se juntarán con las de esta tablet. No se borra nada: si una página es distinta en los dos lados, " +
                        "se muestra la más reciente y se guarda la otra. Desde ahora, esta será la tablet que escribe en Drive.",
                )
            },
            confirmButton = {
                TextButton({
                    cerrar()
                    libreta.recuperar(contexto)
                }) { Text("Traerlas") }
            },
            dismissButton = { TextButton({ confirmando = false }) { Text("Cancelar") } },
        )
        return
    }

    val correo = Drive.correo
    val retenidos = libreta.biblioteca?.intactos(Drive.retenidos).orEmpty()
    var peso by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(retenidos) { peso = withContext(Dispatchers.IO) { Disco.abrir(contexto).peso(retenidos) } }
    AlertDialog(
        onDismissRequest = cerrar,
        title = { Text("Google Drive") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (correo == null) {
                    Text("Guarda una copia de tus notas en tu Drive, en la carpeta «Las notas». También crea un PDF de cada cuaderno para verlo en cualquier dispositivo.")
                    Text("La app solo puede ver los archivos que ella misma crea.")
                    Button({ conectar(null) }, enabled = !conectando) { Text(if (conectando) "Conectando…" else "Conectar") }
                } else {
                    Text(correo)
                    if (Drive.estado.isNotEmpty()) Text(Drive.estado)
                    Drive.copia.completa?.let { Text("Última copia completa: ${desdeCuando(it, Instant.now())}.") }
                    if (Drive.copia.problema == Problema.SESION) Text("Toca «Volver a conectar» y acepta el permiso.")
                    if (Drive.copia.problema == Problema.SIN_ESPACIO) {
                        Text("El espacio de Google se reparte entre Drive, Gmail y Fotos. Borra lo que no necesites, vacía sus papeleras y toca «Sincronizar ahora». No borres la carpeta «Las notas».")
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Solo con wifi", Modifier.weight(1f))
                        Switch(Drive.soloWifi, { Drive.usarSoloWifi(contexto, it) })
                    }
                    Drive.copia.conFecha?.let { Text("Última copia con fecha: ${desdeCuando(it, Instant.now())}.") }
                    TextButton(verCopias, enabled = !libreta.ocupada) { Text("Volver a una fecha…") }
                    if (retenidos.isNotEmpty()) {
                        val cuanto = peso?.let { " Ocupan unos ${maxOf(1, it / 1_000_000)} MB." }.orEmpty()
                        Text("${retenidos.size} cuadernos importados no se han subido.$cuanto Los que cambies sí se copian.")
                        Button({ Drive.subirRetenidos(contexto) }) { Text("Subir los importados") }
                    }
                    if (Drive.pideRecuperar) {
                        Button({ confirmando = true }, enabled = !libreta.ocupada) { Text("Traer las notas de Drive") }
                    } else {
                        Button({ Drive.programar(contexto, ahora = true) }) { Text("Sincronizar ahora") }
                    }
                    Row {
                        TextButton({ conectar(correo) }, enabled = !conectando) { Text("Volver a conectar") }
                        TextButton({ Drive.desconectar(contexto) }) { Text("Desconectar") }
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton(cerrar) { Text("Cerrar") } },
    )
}

private fun correoDe(token: String): String = RemotoDrive(RedHttp, object : Llave {
    override fun obtener() = token
    override fun descartar(token: String) = throw RemotoNoDisponible(RemotoNoDisponible.Motivo.SESION)
}).persona().correo
