package io.github.jgarro123.lasnotas.sincronizacion

import io.github.jgarro123.lasnotas.almacen.Biblioteca
import io.github.jgarro123.lasnotas.almacen.escribirAtomico
import io.github.jgarro123.lasnotas.sincronizacion.RemotoNoDisponible.Motivo
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Qué tiene detenida la copia. Quedarse sin internet no está aquí: se arregla solo, y si dura, lo dice la fecha. */
enum class Problema { SESION, SIN_ESPACIO, CONFIGURACION, FALTARON, RECUPERAR, OTRA_CUENTA, ACTUALIZAR, ERROR }

/** Cómo va la copia en Drive, en datos y no en frases. */
data class EstadoCopia(
    /** Cuándo terminó la última en la que no faltó nada. */
    val completa: Instant? = null,
    /** Lo que se copió entonces: ver [marcaDe]. Null si hay algo que copiar sí o sí. */
    val marca: String? = null,
    /** El primer cambio que sigue sin copiar. */
    val pendienteDesde: Instant? = null,
    val problema: Problema? = null,
    val problemaDesde: Instant? = null,
    val faltaron: Int = 0,
    /** De cuándo es la última copia con fecha. */
    val conFecha: Instant? = null,
    /** Hasta que el usuario diga que la vio. */
    val alerta: Alerta? = null,
) {
    fun hayPendiente(actual: String?) = actual != null && actual != marca

    /** Se llama cuando pudo haber cambios. Solo cuenta el primero: seguir escribiendo no lo hace más reciente. */
    fun alCambiar(actual: String?, ahora: Instant): EstadoCopia = when {
        !hayPendiente(actual) -> copy(pendienteDesde = null)
        pendienteDesde == null || pendienteDesde > ahora -> copy(pendienteDesde = ahora)
        else -> this
    }

    /**
     * @param copiado la marca de lo que había al empezar.
     * @param actual la de lo que hay al terminar: se pudo escribir mientras tanto.
     */
    fun alTerminar(r: Resultado, copiado: String?, actual: String?, empezo: Instant, ahora: Instant): EstadoCopia = when (r) {
        is Resultado.Terminado ->
            when {
                r.avisos.isNotEmpty() -> con(Problema.FALTARON, ahora).copy(marca = null, faltaron = r.avisos.size)
                // Lo último sí está a salvo; lo que no cabe es la copia con fecha.
                (r.historial as? Historial.NoDisponible)?.motivo == Motivo.SIN_ESPACIO ->
                    con(Problema.SIN_ESPACIO, ahora).copy(completa = ahora, marca = null)
                else -> copy(
                    completa = ahora, marca = copiado, pendienteDesde = if (actual == copiado) null else empezo,
                    problema = null, problemaDesde = null, faltaron = 0,
                )
            }.con(r.historial)
        is Resultado.NoDisponible -> when (r.motivo) {
            Motivo.SIN_CONEXION, Motivo.OCUPADO -> this
            Motivo.SESION -> con(Problema.SESION, ahora)
            // Algo quedó sin subir, aunque aquí no haya cambiado nada: se pudo borrar en Drive.
            Motivo.SIN_ESPACIO -> con(Problema.SIN_ESPACIO, ahora).copy(marca = null)
            Motivo.CONFIGURACION -> con(Problema.CONFIGURACION, ahora)
        }
        Resultado.RequiereRecuperar -> con(Problema.RECUPERAR, ahora)
        Resultado.OtraCuenta -> con(Problema.OTRA_CUENTA, ahora)
        Resultado.ActualizarApp -> con(Problema.ACTUALIZAR, ahora)
        is Resultado.Recuperado -> copy(marca = null, problema = null, problemaDesde = null, faltaron = 0)
        is Resultado.Pausado -> this
    }.alCambiar(actual, ahora)

    private fun con(h: Historial?): EstadoCopia {
        if (h !is Historial.Hecha) return this
        val nueva = h.alerta ?: return copy(conFecha = h.fecha)
        // Si aún no vio la anterior, la copia buena sigue siendo la de entonces.
        val junta = alerta?.let {
            Alerta(it.buena, it.vaciadas + nueva.vaciadas, it.desaparecidas + nueva.desaparecidas, it.menos + nueva.menos)
        } ?: nueva
        return copy(conFecha = h.fecha, alerta = junta)
    }

    fun alFallar(ahora: Instant) = con(Problema.ERROR, ahora)

    private fun con(p: Problema, ahora: Instant) =
        copy(problema = p, problemaDesde = if (p == problema) problemaDesde ?: ahora else ahora, faltaron = 0)

    fun aTexto(): String = JSONObject()
        .putOpt("completa", completa?.toString()).putOpt("marca", marca).putOpt("pendienteDesde", pendienteDesde?.toString())
        .putOpt("problema", problema?.name).putOpt("problemaDesde", problemaDesde?.toString()).put("faltaron", faltaron)
        .putOpt("conFecha", conFecha?.toString())
        .putOpt("alerta", alerta?.let {
            JSONObject().put("buena", it.buena.toString()).put("vaciadas", it.vaciadas)
                .put("desaparecidas", it.desaparecidas).put("menos", it.menos)
        })
        .toString()

    companion object {
        /** Lo que no se entienda cuenta como que nunca se copió: ante la duda, se avisa. */
        fun deTexto(texto: String): EstadoCopia = try {
            val json = JSONObject(texto)
            fun fecha(clave: String, en: JSONObject = json) =
                en.optString(clave).takeIf { it.isNotEmpty() }?.let { runCatching { Instant.parse(it) }.getOrNull() }
            EstadoCopia(
                fecha("completa"), json.optString("marca").ifEmpty { null }, fecha("pendienteDesde"),
                Problema.entries.find { it.name == json.optString("problema") }, fecha("problemaDesde"), json.optInt("faltaron"),
                fecha("conFecha"),
                json.optJSONObject("alerta")?.let { a ->
                    fecha("buena", a)?.let { Alerta(it, a.optInt("vaciadas"), a.optInt("desaparecidas"), a.optInt("menos")) }
                },
            )
        } catch (_: JSONException) {
            EstadoCopia()
        }

        /**
         * Cambia con cada cosa que haya que copiar, y no con lo que espera permiso: por eso no es la revisión de la
         * biblioteca. Toda ficha que cambia sube de versión. Null si no hay nada.
         */
        fun marcaDe(b: Biblioteca, retenidos: Set<String>): String? {
            val copiable = b.sinIntactos(retenidos)
            val fichas = copiable.carpetas.values + copiable.cuadernos.values + copiable.paginas.values
            if (fichas.isEmpty()) return null
            return listOf(
                copiable.carpetas.size, copiable.cuadernos.size, copiable.paginas.size,
                fichas.sumOf { it.version.toLong() }, copiable.paginas.values.sumOf { it.versionContenido.toLong() },
            ).joinToString(".")
        }
    }
}

/**
 * [EstadoCopia] en el disco. Va en `noBackupFilesDir`: en otra tableta, decir que esta ya copió sería mentira.
 * Se usa desde varios hilos.
 */
class RegistroCopia(private val archivo: File) {
    @Volatile
    var estado = if (archivo.exists()) EstadoCopia.deTexto(archivo.readText()) else EstadoCopia()
        private set

    /** Primero el disco. Si no se puede escribir, lo que se sabe ahora vale más que lo anterior. */
    @Synchronized
    fun cambiar(cambio: (EstadoCopia) -> EstadoCopia): EstadoCopia {
        val nuevo = cambio(estado)
        if (nuevo != estado) {
            estado = nuevo
            escribirAtomico(archivo, nuevo.aTexto().toByteArray())
        }
        return nuevo
    }
}

/** Lo que se dice en la pantalla de cuadernos cuando la copia necesita al usuario. */
data class AvisoCopia(val titulo: String, val texto: String, val boton: String)

/** Null si no hay nada que hacer. [actual]: ver [EstadoCopia.marcaDe]. */
fun avisoDeCopia(
    e: EstadoCopia, actual: String?, conectada: Boolean, soloWifi: Boolean, ahora: Instant, zona: ZoneId = ZoneId.systemDefault(),
): AvisoCopia? {
    fun dia(i: Instant?) = i?.let { desdeCuando(it, ahora, zona) } ?: "hoy"
    val ultima = e.completa?.let { "Última copia completa: ${dia(it)}." } ?: "Todavía no hay ninguna copia completa."
    val detenida = "La copia en Drive está detenida desde ${dia(e.problemaDesde)}"

    if (!conectada) {
        if (actual == null) return null
        return AvisoCopia(
            if (e.completa == null) "Tus notas solo están en esta tablet" else "Drive está desconectado",
            "Si la tablet se pierde o se daña, ${if (e.completa == null) "no habría de dónde recuperarlas" else "se perdería lo nuevo"}. $ultima", "Conectar Drive",
        )
    }
    // No depende de lo que haya aquí: en una tableta recién instalada puede no haber nada.
    if (e.problema == Problema.RECUPERAR) {
        return AvisoCopia("Hay notas en tu Drive que no están aquí", "La copia espera a que decidas si las traes. No se ha cambiado nada en ningún lado.", "Revisarlo")
    }
    if (!e.hayPendiente(actual)) return null
    return when (e.problema) {
        Problema.SESION -> AvisoCopia(detenida, "Google pide que vuelvas a dar permiso. Tus notas siguen en la tablet. $ultima", "Arreglarlo")
        Problema.SIN_ESPACIO -> AvisoCopia(detenida, "No queda espacio en tu cuenta de Google. Libera espacio en Drive, Gmail o Fotos. $ultima", "Ver qué hacer")
        Problema.CONFIGURACION -> AvisoCopia(detenida, "${Motivo.CONFIGURACION.mensaje} $ultima", "Ver")
        Problema.OTRA_CUENTA -> AvisoCopia(detenida, "Estas notas se copian en otra cuenta de Google. Conecta esa misma cuenta. $ultima", "Arreglarlo")
        Problema.ACTUALIZAR -> AvisoCopia(detenida, "Lo que hay en Drive es de una versión más nueva. Actualiza la app. $ultima", "Ver")
        Problema.ERROR -> AvisoCopia(detenida, "Se volverá a intentar sola cada día. $ultima", "Ver")
        Problema.FALTARON -> AvisoCopia(
            if (e.faltaron == 1) "Faltó 1 archivo en la copia de Drive" else "Faltaron ${e.faltaron} archivos en la copia de Drive",
            "Pasa desde ${dia(e.problemaDesde)}. Se volverá a intentar sola. $ultima", "Ver",
        )
        else -> {
            val desde = e.pendienteDesde ?: return null
            if (ChronoUnit.HOURS.between(desde, ahora) < 24) return null
            AvisoCopia(
                "Hay cambios sin copiar desde ${dia(desde)}",
                (if (soloWifi) "La copia espera una red wifi. También puedes copiar ahora con la conexión que tengas. "
                else "No se ha podido llegar a Drive. Comprueba la conexión. ") + ultima,
                "Copiar ahora",
            )
        }
    }
}

/** Qué falta de golpe y qué se puede hacer. */
fun textoDeAlerta(a: Alerta, ahora: Instant, zona: ZoneId = ZoneId.systemDefault()): String {
    fun hojas(n: Int) = if (n == 1) "1 hoja" else "$n hojas"
    val partes = buildList {
        if (a.vaciadas > 0) add(hojas(a.vaciadas) + if (a.vaciadas == 1) " que tenía algo escrito está casi vacía o no se puede leer." else " que tenían algo escrito están casi vacías o no se pueden leer.")
        if (a.desaparecidas > 0) add(hojas(a.desaparecidas) + if (a.desaparecidas == 1) " ya no está ni en la papelera." else " ya no están ni en la papelera.")
        if (a.menos > 0) add("Hay ${hojas(a.menos)} menos a la vista.")
    }
    return partes.joinToString(" ") + " Si no fuiste tú, puedes traerlas de una copia anterior, que sigue en Drive. " +
        "La última que las tenía se hizo ${desdeCuando(a.buena, ahora, zona)}."
}

/** «hoy», «ayer» o la fecha. */
fun desdeCuando(momento: Instant, ahora: Instant, zona: ZoneId = ZoneId.systemDefault()): String {
    val dia = momento.atZone(zona).toLocalDate()
    val hoy = ahora.atZone(zona).toLocalDate()
    return when {
        dia >= hoy -> "hoy"
        dia == hoy.minusDays(1) -> "ayer"
        else -> "el " + DateTimeFormatter.ofPattern(if (dia.year == hoy.year) "d 'de' MMMM" else "d 'de' MMMM 'de' yyyy", ESPANOL).format(dia)
    }
}

private val ESPANOL = Locale.forLanguageTag("es")
