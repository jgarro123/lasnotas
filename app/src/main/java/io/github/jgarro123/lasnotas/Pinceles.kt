package io.github.jgarro123.lasnotas

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.UUID
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Lo que distingue a un pincel además del color y el grosor. Todo va de 0 a 1, salvo el ángulo.
 * Son datos nuestros: FamiliasPincel.kt los traduce a androidx.ink.
 */
data class Rasgos(
    /** Cuánto cambia el trazo con la presión. */
    val presion: Float = 0f,
    /** 0: punta igual de ancha que de alta. Cerca de 1: una plumilla muy fina. */
    val aplanado: Float = 0f,
    /** 0: esquinas en punta. 1: punta redonda. */
    val redondez: Float = 1f,
    /** Grados de la punta respecto al renglón, en sentido contrario al reloj. */
    val angulo: Float = 0f,
    val opacidad: Float = 1f,
    /** Cuánto se promedia el pulso: 1 equivale a 60 ms. Con más, la letra se deforma. */
    val suavizado: Float = 0.33f,
    /** Cuánto grano se ve. 0: relleno liso. */
    val textura: Float = 0f,
) {
    /** Dentro de los límites y sin lo que ese tipo de pincel no admite. */
    fun validosPara(tipo: TipoPincel): Rasgos {
        val base = tipo.rasgos
        fun Float.entre(rango: ClosedFloatingPointRange<Float>, siNo: Float) = if (isFinite()) coerceIn(rango) else siNo
        return Rasgos(
            presion.entre(UNIDAD, base.presion),
            if (tipo.admiteForma) aplanado.entre(APLANADO, base.aplanado) else base.aplanado,
            if (tipo.admiteForma) redondez.entre(UNIDAD, base.redondez) else base.redondez,
            if (tipo.admiteForma) angulo.entre(ANGULO, base.angulo) else base.angulo,
            opacidad.entre(OPACIDAD, base.opacidad),
            suavizado.entre(UNIDAD, base.suavizado),
            if (tipo.admiteTextura) textura.entre(UNIDAD, base.textura) else 0f,
        )
    }

    fun aJson(): JSONObject = JSONObject()
        .put("presion", decimal(presion))
        .put("aplanado", decimal(aplanado))
        .put("redondez", decimal(redondez))
        .put("angulo", decimal(angulo))
        .put("opacidad", decimal(opacidad))
        .put("suavizado", decimal(suavizado))
        .put("textura", decimal(textura))

    companion object {
        val UNIDAD = 0f..1f
        val APLANADO = 0f..0.95f
        val ANGULO = 0f..180f
        /** Un pincel invisible parecería un fallo del lápiz. */
        val OPACIDAD = 0.1f..1f

        /** Lo que falte o esté dañado toma el valor habitual de ese tipo. */
        fun deJson(json: JSONObject, tipo: TipoPincel): Rasgos {
            fun leer(clave: String) = json.optDouble(clave).toFloat()
            return Rasgos(
                leer("presion"), leer("aplanado"), leer("redondez"), leer("angulo"),
                leer("opacidad"), leer("suavizado"), leer("textura"),
            ).validosPara(tipo)
        }

        /** 0.2f se escribe 0.2, no 0.20000000298023224. */
        private fun decimal(v: Float) = v.toString().toDouble()
    }
}

/** Los grosores están en unidades de página: 1000 equivalen al ancho de la hoja. */
enum class TipoPincel(
    val nombre: String,
    /** Los que se pueden elegir. */
    val grosores: ClosedFloatingPointRange<Float>,
    val inicial: Float,
    val color: Int,
    val rasgos: Rasgos,
    val admiteForma: Boolean = true,
    val admiteTextura: Boolean = false,
    /** Con sus rasgos habituales se dibuja con el pincel que trae androidx.ink, sin tocarlo. */
    val deLaBiblioteca: Boolean = false,
) {
    // Los rasgos de estos cuatro describen el pincel de androidx.ink; no lo sustituyen.
    PLUMA("Pluma", 0.5f..15f, 3.5f, 0xFF1B2440.toInt(), Rasgos(presion = 0.5f), deLaBiblioteca = true),
    MARCADOR("Marcador", 0.5f..30f, 6f, 0xFF1B2440.toInt(), Rasgos(), admiteTextura = true, deLaBiblioteca = true),
    RESALTADOR(
        "Resaltador", 8f..60f, 24f, 0xFFFFD600.toInt(),
        Rasgos(aplanado = 0.75f, redondez = 0.3f, angulo = 120f, opacidad = 0.45f), deLaBiblioteca = true,
    ),
    /** Los guiones giran con el trazo: la forma y el ángulo no se pueden elegir. */
    DISCONTINUA("Discontinua", 0.5f..15f, 4f, 0xFF1B2440.toInt(), Rasgos(), admiteForma = false, deLaBiblioteca = true),
    CALIGRAFICA(
        "Caligráfica", 1f..40f, 10f, 0xFF1B2440.toInt(),
        Rasgos(presion = 0.2f, aplanado = 0.85f, redondez = 0.3f, angulo = 45f, suavizado = 0.4f), admiteTextura = true,
    ),
    BOLIGRAFO("Bolígrafo", 0.5f..8f, 2.2f, 0xFF1B2440.toInt(), Rasgos(presion = 0.15f)),
    GRAFITO(
        "Grafito", 0.5f..30f, 4f, 0xFF3A3A3C.toInt(),
        Rasgos(presion = 0.6f, opacidad = 0.9f, textura = 0.6f), admiteTextura = true,
    ),
    ;

    /**
     * El menor grosor que se dibuja sin la marca de letra fina: el mínimo que ofrecía la barra hasta la 0.19.0.
     * No se cambia aunque cambien [grosores], o cambiaría lo que ya se achicó con el lazo.
     */
    val minimoSinMarca get() = when (this) {
        RESALTADOR -> 8f
        CALIGRAFICA -> 2f
        else -> 1f
    }

    // El deslizador avanza por proporción: de 0,5 a 1 recorre lo mismo que de 5 a 10.

    /** El grosor que toca en esa parte del deslizador, de 0 a 1, en décimas. */
    fun grosorEn(parte: Float) = enDecimas(grosores.start * (grosores.endInclusive / grosores.start).pow(parte))

    fun parteDe(grosor: Float) = ln(grosor.coerceIn(grosores) / grosores.start) / ln(grosores.endInclusive / grosores.start)

    /** Una décima más o menos. */
    fun grosorVecino(grosor: Float, mas: Boolean) = enDecimas(if (mas) grosor + 0.1f else grosor - 0.1f)

    private fun enDecimas(grosor: Float) = ((grosor * 10).roundToInt() / 10f).coerceIn(grosores)
}

/**
 * Un pincel configurado. Son datos propios, no objetos de la biblioteca de tinta: así se pueden
 * guardar sin depender de sus cambios, y cada trazo recuerda con qué se hizo.
 */
data class AjustePincel(
    val tipo: TipoPincel,
    val color: Int = tipo.color,
    val grosor: Float = tipo.inicial,
    val rasgos: Rasgos = tipo.rasgos,
) : Favorito {
    /** El color de la tinta. El resaltador siempre es translúcido, aunque el guardado sea opaco. */
    val colorTinta get() = conOpacidad(rasgos.opacidad)

    /**
     * El color cuando el trazo se dibuja como una forma lisa (SVG y PDF). El grano y la presión no
     * caben en un relleno liso: se representan con la opacidad media que producen.
     */
    val colorVisible: Int
        get() {
            val sombreado = if (tipo == TipoPincel.GRAFITO) (1 + opacidadMinima(rasgos.presion)) / 2 else 1f
            return conOpacidad(rasgos.opacidad * Grano.cobertura(rasgos.textura) * sombreado)
        }

    private fun conOpacidad(opacidad: Float): Int {
        val alfa = if (tipo == TipoPincel.RESALTADOR) 255 else color ushr 24
        return color and 0x00FFFFFF or ((alfa * opacidad).roundToInt() shl 24)
    }

    /**
     * Los pinceles de siempre se escriben como siempre. Los demás llevan todos sus rasgos: si algún
     * día cambian los valores habituales, lo ya escrito no cambia.
     */
    override fun aJson(): JSONObject = JSONObject()
        .put("tipo", tipo.name)
        .put("color", "#%08X".format(color))
        .put("grosor", grosor.toDouble())
        .also { if (!tipo.deLaBiblioteca || rasgos != tipo.rasgos) it.put("rasgos", rasgos.aJson()) }
        .also { if (grosor < tipo.minimoSinMarca) it.put(FINO, true) }

    companion object {
        /**
         * Marca la letra fina, elegida en la barra o traída de otra app. Sin ella manda [TipoPincel.minimoSinMarca]:
         * lo que ya se había achicado aquí con el lazo no debe cambiar de aspecto.
         */
        private const val FINO = "fino"
        private const val MINIMO_FINO = 0.05f

        /** Devuelve null si el pincel no se entiende, por ejemplo si lo creó una versión posterior. */
        fun deJson(json: JSONObject): AjustePincel? {
            val tipo = TipoPincel.entries.find { it.name == json.optString("tipo") } ?: return null
            val color = json.optString("color").removePrefix("#").toLongOrNull(16)?.toInt() ?: return null
            val grosor = json.optDouble("grosor").toFloat()
            if (grosor.isNaN()) return null
            val rasgos = json.optJSONObject("rasgos")?.let { Rasgos.deJson(it, tipo) } ?: tipo.rasgos
            val minimo = if (json.optBoolean(FINO)) MINIMO_FINO else tipo.minimoSinMarca
            return AjustePincel(tipo, color, grosor.coerceIn(minimo, tipo.grosores.endInclusive), rasgos)
        }
    }
}

/** La opacidad del grafito con el lápiz apenas apoyado; con la máxima presión siempre es 1. */
fun opacidadMinima(presion: Float) = 1 - 0.8f * presion

/** La misma lista con el elemento de [desde] en el lugar [hasta]. */
fun <T> List<T>.conMovido(desde: Int, hasta: Int): List<T> =
    if (desde !in indices || hasta !in indices) this else toMutableList().apply { add(hasta, removeAt(desde)) }

/** Un pincel creado por el usuario. Los trazos no lo mencionan: llevan su propia copia del ajuste. */
data class PincelPropio(val id: String, val nombre: String, val ajuste: AjustePincel) {
    fun aJson(): JSONObject = JSONObject().put("id", id).put("nombre", nombre).put("ajuste", ajuste.aJson())

    companion object {
        const val LARGO_NOMBRE = 40

        fun nuevoId() = UUID.randomUUID().toString()

        fun deJson(json: JSONObject): PincelPropio? {
            val id = json.optString("id").ifEmpty { return null }
            val ajuste = json.optJSONObject("ajuste")?.let(AjustePincel::deJson) ?: return null
            return PincelPropio(id, limpiarNombre(json.optString("nombre")).ifEmpty { ajuste.tipo.nombre }, ajuste)
        }

        fun limpiarNombre(nombre: String) = nombre.trim().take(LARGO_NOMBRE).trim()
    }
}

/** Los pinceles del usuario: cada tipo recuerda su último color y grosor. */
data class Estuche(
    val elegido: TipoPincel = TipoPincel.PLUMA,
    private val ajustes: Map<TipoPincel, AjustePincel> = emptyMap(),
    /** Lo que está en la nube, en su orden: pinceles, colores y otras herramientas. */
    val favoritos: List<Favorito> = emptyList(),
    val propios: List<PincelPropio> = emptyList(),
    /** Un pincel con rasgos propios. Va aparte para que los de fábrica sigan siendo de fábrica. */
    private val enUso: AjustePincel? = null,
    private val propioId: String? = null,
) {
    val actual: AjustePincel get() = enUso ?: ajustes[elegido] ?: AjustePincel(elegido)
    val actualEsFavorito get() = actual in favoritos
    val propioElegido: PincelPropio? get() = propios.find { it.id == propioId }

    fun esDeFabrica(tipo: TipoPincel) = enUso == null && elegido == tipo

    fun elegir(tipo: TipoPincel) = copy(elegido = tipo, enUso = null, propioId = null)

    fun usar(ajuste: AjustePincel) =
        if (ajuste.rasgos == ajuste.tipo.rasgos) elegir(ajuste.tipo).copy(ajustes = ajustes + (ajuste.tipo to ajuste))
        else copy(elegido = ajuste.tipo, enUso = ajuste, propioId = null)

    fun usarPropio(propio: PincelPropio) = copy(elegido = propio.ajuste.tipo, enUso = propio.ajuste, propioId = propio.id)

    /** Cambia lo que se está usando. Un pincel propio no se modifica: al tocarlo otra vez vuelve como se guardó. */
    fun retocar(color: Int = actual.color, grosor: Float = actual.grosor): Estuche {
        val nuevo = actual.copy(color = color, grosor = grosor)
        return if (enUso != null) copy(enUso = nuevo) else usar(nuevo)
    }

    /** Si es uno de los pinceles propios, tal como se guardó, también queda elegido como tal. */
    fun usarFavorito(favorito: AjustePincel) = propios.find { it.ajuste == favorito }?.let(::usarPropio) ?: usar(favorito)

    /** «Pluma 3,5», o el nombre que le puso el usuario. */
    fun nombreDe(favorito: Favorito) = when (favorito) {
        is AjustePincel -> propios.find { it.ajuste == favorito }?.nombre ?: "${favorito.tipo.nombre} %.1f".format(favorito.grosor)
        is Tinta -> "Color ${nombreDeColor(favorito.color)}"
        is Util -> favorito.nombre
    }

    fun conFavoritos(lista: List<Favorito>) = copy(favoritos = lista.distinct())

    fun alternar(favorito: Favorito) = copy(favoritos = if (favorito in favoritos) favoritos - favorito else favoritos + favorito)

    fun alternarFavorito() = alternar(actual)

    /** Lo añade o reemplaza al que tenga el mismo id, y lo deja elegido. */
    fun guardarPropio(propio: PincelPropio): Estuche {
        val limpio = propio.copy(
            nombre = PincelPropio.limpiarNombre(propio.nombre).ifEmpty { propio.ajuste.tipo.nombre },
            ajuste = propio.ajuste.copy(
                grosor = propio.ajuste.grosor.coerceIn(propio.ajuste.tipo.grosores),
                rasgos = propio.ajuste.rasgos.validosPara(propio.ajuste.tipo),
            ),
        )
        // Si estaba en favoritos, allí también cambia: es el mismo instrumento.
        val viejo = propios.find { it.id == limpio.id }?.ajuste
        val favoritos = favoritos.map { if (it == viejo) limpio.ajuste else it }.distinct()
        val lista = if (propios.any { it.id == limpio.id }) propios.map { if (it.id == limpio.id) limpio else it } else propios + limpio
        return copy(propios = lista, favoritos = favoritos).usarPropio(limpio)
    }

    /** La copia queda al lado del original y elegida. */
    fun duplicarPropio(id: String, nuevoId: String = PincelPropio.nuevoId()): Estuche {
        val i = propios.indexOfFirst { it.id == id }
        if (i < 0) return this
        val copia = propios[i].copy(id = nuevoId, nombre = nombreDeCopia(propios[i].nombre))
        return copy(propios = propios.take(i + 1) + copia + propios.drop(i + 1)).usarPropio(copia)
    }

    /** Lo escrito con él no cambia. Si estaba en uso, vuelve el pincel de fábrica del mismo tipo. */
    fun borrarPropio(id: String) =
        copy(propios = propios.filter { it.id != id }).let { if (propioId == id) it.elegir(elegido) else it }

    private fun nombreDeCopia(nombre: String): String {
        val usados = propios.map { it.nombre }
        return generateSequence(1) { it + 1 }
            .map { if (it == 1) " (copia)" else " (copia $it)" }
            .map { nombre.take(PincelPropio.LARGO_NOMBRE - it.length).trim() + it }
            .first { it !in usados }
    }

    fun aTexto(): String = JSONObject()
        .put("version", 1)
        .put("elegido", elegido.name)
        .put("ajustes", JSONArray(ajustes.values.map { it.aJson() }))
        .put("favoritos", JSONArray(favoritos.map { it.aJson() }))
        .put("propios", JSONArray(propios.map { it.aJson() }))
        .putOpt("enUso", enUso?.aJson())
        .putOpt("propioId", propioId)
        .toString()

    companion object {
        /** Lo que no se entienda se omite: un dato dañado no debe impedir abrir la app. */
        fun deTexto(texto: String?): Estuche {
            if (texto == null) return Estuche()
            return try {
                val json = JSONObject(texto)
                val enUso = json.optJSONObject("enUso")?.let(AjustePincel::deJson)
                Estuche(
                    elegido = enUso?.tipo ?: TipoPincel.entries.find { it.name == json.optString("elegido") } ?: TipoPincel.PLUMA,
                    ajustes = leer(json.optJSONArray("ajustes"), AjustePincel::deJson).associateBy { it.tipo },
                    favoritos = leer(json.optJSONArray("favoritos"), ::favoritoDeJson).distinct(),
                    propios = leer(json.optJSONArray("propios"), PincelPropio::deJson).distinctBy { it.id },
                    enUso = enUso,
                    propioId = if (enUso == null) null else json.optString("propioId").ifEmpty { null },
                )
            } catch (_: JSONException) {
                Estuche()
            }
        }

        private fun <T : Any> leer(lista: JSONArray?, convertir: (JSONObject) -> T?): List<T> =
            (0 until (lista?.length() ?: 0)).mapNotNull { i -> lista!!.optJSONObject(i)?.let(convertir) }
    }
}
