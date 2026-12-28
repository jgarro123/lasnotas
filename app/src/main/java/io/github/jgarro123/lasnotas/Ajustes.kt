package io.github.jgarro123.lasnotas

import io.github.jgarro123.lasnotas.almacen.Formato
import io.github.jgarro123.lasnotas.almacen.BordeEnlace
import io.github.jgarro123.lasnotas.almacen.COLOR_ENLACE
import io.github.jgarro123.lasnotas.almacen.Cuadrito
import io.github.jgarro123.lasnotas.almacen.Papel
import org.json.JSONException
import org.json.JSONObject

/** Qué se usa mientras se mantiene pulsado un botón del lápiz. */
enum class BotonLapiz(val nombre: String, val herramienta: Herramienta?) {
    BORRADOR("Borrador", Herramienta.BORRADOR),
    LAZO("Lazo", Herramienta.LAZO),
    ULTIMO_PINCEL("Último pincel", Herramienta.LAPIZ),
    /** Una vez por pulsación, y solo para el segundo botón: ver [PulsacionLapiz]. */
    DESHACER("Deshacer", null),
    NADA("Nada", null);

    companion object {
        val DEL_PRIMERO = entries - DESHACER
    }
}

/** Lo que hace un toque breve con varios dedos. Hoy solo se enciende o se apaga; se guarda así para poder elegirlo. */
enum class AccionToque { NADA, DESHACER, REHACER }

/** El tamaño se mide en la hoja. El alcance del dedo se calcula aparte, en pantalla. */
data class AjusteEnlace(
    val icono: Boolean = true, val lado: Float = 16f, val grosor: Float = 0.75f,
    val color: Int = COLOR_ENLACE, val borde: BordeEnlace = BordeEnlace.PUNTOS, val ladoMarca: Float = 10f,
) {
    companion object {
        const val MINIMO = 2f
        const val MAXIMO = 256f
    }
}

/** Cómo le gusta escribir al usuario. Se conserva al cerrar la app. */
data class Ajustes(
    val boton: BotonLapiz = BotonLapiz.BORRADOR,
    val segundoBoton: BotonLapiz = BotonLapiz.NADA,
    /** La prueba de botones lo detectó alguna vez: esta tablet sí avisa de él. */
    val haySegundo: Boolean = false,
    /**
     * Ni los botones ni la punta borran: solo el borrador elegido en la barra. En la 0.16.0 se guardaba como
     * «lapizNoBorra», con un nombre que se entendía al revés: aquello no se lee, y el botón vuelve a borrar.
     */
    val botonNoBorra: Boolean = false,
    val zoomFijo: Boolean = false,
    val dosDedos: AccionToque = AccionToque.DESHACER,
    val tresDedos: AccionToque = AccionToque.REHACER,
    /** Con una hoja abierta, la pantalla no se apaga sola: se puede leer o pensar sin tocarla. */
    val pantallaEncendida: Boolean = true,
    /** La hoja con que empiezan los cuadernos nuevos, o null si es la blanca. */
    val hojaNueva: Papel? = null,
    val favoritos: AjustesFavoritos = AjustesFavoritos(),
    val enlace: AjusteEnlace = AjusteEnlace(),
    val ladoLector: Float = Cuadrito.LADO,
) {
    fun aTexto(): String = JSONObject()
        .put("boton", boton.name)
        .put("segundoBoton", segundoBoton.name)
        .put("haySegundo", haySegundo)
        .put("botonNoBorra", botonNoBorra)
        .put("zoomFijo", zoomFijo)
        .put("dosDedos", dosDedos.name)
        .put("tresDedos", tresDedos.name)
        .put("pantallaEncendida", pantallaEncendida)
        .putOpt("hojaNueva", hojaNueva?.let(Formato::papel))
        .put("favoritos", favoritos.aJson())
        .put("ladoLector", ladoLector)
        .put("enlace", JSONObject().put("icono", enlace.icono).put("lado", enlace.lado).put("grosor", enlace.grosor)
            .put("color", Formato.color(enlace.color)).put("borde", enlace.borde.name).put("ladoMarca", enlace.ladoMarca))
        .toString()

    companion object {
        /** Lo que falte o no se entienda queda como viene de fábrica. */
        fun deTexto(texto: String?): Ajustes {
            val json = try {
                JSONObject(texto ?: return Ajustes())
            } catch (_: JSONException) {
                return Ajustes()
            }
            val base = Ajustes()
            return Ajustes(
                boton = BotonLapiz.DEL_PRIMERO.find { it.name == json.optString("boton") } ?: base.boton,
                segundoBoton = BotonLapiz.entries.find { it.name == json.optString("segundoBoton") } ?: base.segundoBoton,
                haySegundo = json.optBoolean("haySegundo", base.haySegundo),
                botonNoBorra = json.optBoolean("botonNoBorra", base.botonNoBorra),
                zoomFijo = json.optBoolean("zoomFijo", base.zoomFijo),
                dosDedos = json.accion("dosDedos", base.dosDedos),
                tresDedos = json.accion("tresDedos", base.tresDedos),
                pantallaEncendida = json.optBoolean("pantallaEncendida", base.pantallaEncendida),
                hojaNueva = Formato.leerPapel(json, "hojaNueva"),
                favoritos = AjustesFavoritos.deJson(json.optJSONObject("favoritos")),
                ladoLector = json.optDouble("ladoLector", base.ladoLector.toDouble()).toFloat().coerceIn(Cuadrito.MINIMO, AjusteEnlace.MAXIMO),
                enlace = json.optJSONObject("enlace")?.let {
                    AjusteEnlace(it.optBoolean("icono", true),
                        it.optDouble("lado", 16.0).toFloat().coerceIn(AjusteEnlace.MINIMO, AjusteEnlace.MAXIMO),
                        if (!it.has("borde") && it.optDouble("grosor") == 2.0) base.enlace.grosor
                        else it.optDouble("grosor", 0.75).toFloat().coerceIn(0.25f, 8f),
                        Formato.leerColor(it) ?: COLOR_ENLACE, BordeEnlace.leer(it.optString("borde")),
                        it.optDouble("ladoMarca", 10.0).toFloat().coerceIn(2f, 36f))
                } ?: base.enlace,
            )
        }

        private fun JSONObject.accion(clave: String, deFabrica: AccionToque) =
            AccionToque.entries.find { it.name == optString(clave) } ?: deFabrica
    }
}

/** Recuerda con qué se ha escrito, para que el botón del lápiz pueda volver al pincel de antes. */
class PincelesUsados {
    private var ultimo: AjustePincel? = null
    private var anterior: AjustePincel? = null

    fun usar(pincel: AjustePincel) {
        if (pincel == ultimo) return
        anterior = ultimo
        ultimo = pincel
    }

    /** El último pincel usado que no sea [elegido] o, si no hay otro, el mismo. */
    fun antesDe(elegido: AjustePincel): AjustePincel =
        ultimo?.takeIf { it != elegido } ?: anterior?.takeIf { it != elegido } ?: elegido
}
