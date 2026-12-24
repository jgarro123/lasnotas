package io.github.jgarro123.lasnotas

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.jgarro123.lasnotas.almacen.CONTRATO
import io.github.jgarro123.lasnotas.almacen.PeticionInvalida
import io.github.jgarro123.lasnotas.almacen.PeticionNota
import io.github.jgarro123.lasnotas.almacen.hasta
import org.json.JSONException
import org.json.JSONObject

/*
 * El lado de Las notas del puente con MI lector (docs/puente-milector.md): recibir la petición, mostrar la
 * cita y volver al libro. Las imágenes las entrega [ProveedorLector].
 */

private const val MI_LECTOR = "io.github.jgarro123.milector"
private const val ABRIR = "io.github.jgarro123.lasnotas.ABRIR_NOTA"
private const val VER = "$MI_LECTOR.VER_NOTA"

/** El certificado con el que se firma MI lector. Es público: viaja en cada APK. */
private const val HUELLA_MI_LECTOR = "cf53d01fe5ddc81c22d9f437cc2352bbe851280d302d832a9a317623c8e216ae"

/** El nombre del paquete no basta: otra app podría usarlo si MI lector no está instalado. */
fun esMiLector(contexto: Context, paquete: String?): Boolean {
    if (paquete != MI_LECTOR) return false
    val huella = HUELLA_MI_LECTOR.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    val sistema = contexto.packageManager
    return sistema.hasSigningCertificate(paquete, huella, PackageManager.CERT_INPUT_SHA256) ||
        // Las dos en versión de pruebas, firmadas con la misma clave de desarrollo.
        BuildConfig.DEBUG && sistema.checkSignatures(contexto.packageName, paquete) == PackageManager.SIGNATURE_MATCH
}

/** Lo que pide MI lector, o null si es otra cosa. Lanza [PeticionInvalida] si no se puede atender. */
fun peticionDe(intent: Intent?): PeticionNota? {
    if (intent?.action != ABRIR) return null
    // Al reabrir la app desde «Recientes», Android repite la última petición, que ya se atendió.
    if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return null
    return try {
        PeticionNota.leer(intent.getIntExtra("contrato", 0), intent.getBooleanExtra("yaVista", false), intent::getStringExtra)
    } catch (e: RuntimeException) { // datos que ni siquiera se pueden abrir
        Log.w("PuenteLector", "Petición ilegible", e)
        throw PeticionInvalida("No se pudo abrir la nota: la petición no es válida.")
    }
}

/** De qué libro salió una nota, qué se subrayó y, en un cuaderno con enlaces, con cuál se abrió por última vez. */
data class Origen(val libroId: String?, val cita: String?, val enlaceId: String? = null) {
    fun aTexto(): String = JSONObject().putOpt("libroId", libroId).putOpt("cita", cita).putOpt("enlaceId", enlaceId).toString()

    companion object {
        /** Con un enlace no llega la cita: es el comienzo de su texto. Entero no cabría en la franja sin tapar la hoja. */
        fun de(p: PeticionNota) = Origen(p.libroId, p.cita ?: p.enlace?.texto?.let(::paraLaFranja), p.enlace?.enlaceId)

        private fun paraLaFranja(texto: String) =
            if (texto.length <= PeticionNota.MAXIMO_CITA) texto else texto.hasta(PeticionNota.MAXIMO_CITA - 1).trimEnd() + "…"

        fun deTexto(texto: String?): Origen = try {
            val datos = JSONObject(texto ?: "{}")
            fun dato(clave: String) = datos.optString(clave).ifEmpty { null }
            Origen(dato("libroId"), dato("cita"), dato("enlaceId"))
        } catch (_: JSONException) {
            Origen(null, null)
        }
    }
}

/** Se puede perder sin daño: MI lector lo envía otra vez con cada petición. */
class Origenes(contexto: Context) {
    private val guardados = contexto.getSharedPreferences("origenes", Context.MODE_PRIVATE)

    fun recordar(p: PeticionNota) = guardados.edit().putString(p.cuadernoId, Origen.de(p).aTexto()).apply()

    fun de(cuadernoId: String): Origen = Origen.deTexto(guardados.getString(cuadernoId, null))
}

/** Lleva a MI lector al sitio del libro de esta nota o, si [origen] trae un enlace, a su pasaje. False si no está instalado o no sabe hacerlo. */
fun abrirEnMiLector(contexto: Context, cuadernoId: String, origen: Origen): Boolean {
    val intent = Intent(VER).setPackage(MI_LECTOR).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        .putExtra("contrato", CONTRATO).putExtra("cuadernoId", cuadernoId)
    origen.libroId?.let { intent.putExtra("libroId", it) }
    origen.enlaceId?.let { intent.putExtra("enlaceId", it) }
    return try {
        contexto.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}

/** Encima de la hoja, sin taparla: la cita y la vuelta. Tocar la cita la muestra entera. */
@Composable
fun FranjaLector(cita: String?, volver: () -> Unit) {
    var entera by remember(cita) { mutableStateOf(false) }
    Surface(Modifier.fillMaxWidth(), color = VINO, contentColor = Color.White) {
        Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(volver, colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) { Text("‹ Volver al libro") }
            if (cita != null) {
                Text(
                    "«$cita»",
                    Modifier.weight(1f, fill = false).widthIn(max = 720.dp)
                        .clickable(onClickLabel = if (entera) "Recoger la cita" else "Ver la cita entera") { entera = !entera }
                        .padding(8.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    fontStyle = FontStyle.Italic,
                    maxLines = if (entera) Int.MAX_VALUE else 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Lo que hay que preguntar antes de abrir una nota pedida por MI lector. */
@Composable
fun PreguntaLector(pregunta: Libreta.Pregunta, libreta: Libreta) {
    val (titulo, texto, boton) = when (pregunta.motivo) {
        Libreta.Motivo.DESAPARECIDA -> Triple(
            "Esta nota no está aquí",
            "MI lector ya la había mostrado, pero Las notas no la encuentra. Puede pasar al reinstalar la app o borrar sus datos. " +
                "Si tienes otra copia, recupérala antes. ¿Quieres empezar una hoja en blanco?",
            "Empezar en blanco",
        )
        Libreta.Motivo.EN_PAPELERA -> Triple(
            "Esta nota está en la papelera",
            "«${pregunta.peticion.nombre}» se puede restaurar tal como estaba. Si se borró su carpeta, vuelve también lo demás que tenía.",
            "Restaurar y abrir",
        )
        Libreta.Motivo.HOJA_EN_PAPELERA -> Triple(
            "Esa parte está en la papelera",
            "La hoja con el enlace a este pasaje se borró. Se puede restaurar tal como estaba, en su mismo sitio del cuaderno.",
            "Restaurar y abrir",
        )
        Libreta.Motivo.CARPETA_EN_PAPELERA -> Triple(
            "Su carpeta está en la papelera",
            "La nota nueva va en una carpeta que se borró. Para crearla hay que restaurar esa carpeta, con todo lo que tenía.",
            "Restaurar y crear",
        )
    }
    AlertDialog(
        onDismissRequest = { libreta.pregunta = null },
        title = { Text(titulo) },
        text = { Text(texto) },
        confirmButton = { TextButton({ libreta.aceptar(pregunta) }) { Text(boton) } },
        dismissButton = { TextButton({ libreta.pregunta = null }) { Text("Cancelar") } },
    )
}
