package io.github.jgarro123.lasnotas.almacen

import io.github.jgarro123.lasnotas.AjustePincel
import io.github.jgarro123.lasnotas.TipoPincel
import org.json.JSONObject

/** La versión más alta del formato que entiende esta app. Sube solo si cambia de forma incompatible. */
const val FORMATO = 4

/**
 * El 4 añade el margen de las páginas ampliadas y el tamaño de las hojas sin PDF que no son las de siempre: sin ellos,
 * lo escrito quedaría fuera de la hoja. Solo en los archivos que lo usan.
 */
internal const val FORMATO_CON_OBJETOS = 3

/** El 3 añade el tipo de hoja y los objetos, con la misma regla que el 2: solo en los archivos que los usan. */
internal const val FORMATO_CON_FONDO = 2

/**
 * El formato 2 añade el fondo de las páginas. Solo se escribe en los archivos que lo usan: una versión
 * anterior descartaría el fondo al volver a guardar, y con el 2 se detiene sin tocar nada. Lo que no
 * tiene fondo sigue en 1 y se abre en cualquier versión.
 */
internal const val FORMATO_SIN_FONDO = 1

/** Lo escribió una versión más nueva de la app: se deja intacto, nunca se sobrescribe. */
class VersionMasNueva(que: String) : Exception("$que es de una versión más nueva de Las notas. Actualiza la app.")

/** Una hoja importada que no vino con la copia de Android. No es un daño: está en el paquete. */
class SinContenido : Exception("Falta el contenido de esta hoja importada. Toca «Importar notas» en el inicio y elige otra vez el paquete: vuelve sin duplicarse.")

class ArchivoDanado(que: String, causa: Throwable? = null) : Exception("$que está dañado.", causa)

/**
 * Lo común a carpetas, cuadernos y páginas. El id nunca cambia, aunque se renombre o se mueva.
 * [version] sube con cada edición; [borradoEn] indica que está en la papelera y desde cuándo.
 * Las fechas son ISO 8601 en UTC, como en el lector EPUB.
 */
interface Ficha {
    val id: String
    val creadoEn: String
    val actualizadoEn: String
    val version: Int
    val borradoEn: String?
}

data class Carpeta(
    override val id: String,
    val nombre: String,
    /** null: está en la raíz. */
    val carpetaId: String?,
    override val creadoEn: String,
    override val actualizadoEn: String = creadoEn,
    override val version: Int = 1,
    override val borradoEn: String? = null,
    /** La que se eligió para ella, como en [PaginaGuardada.imagenes]. Null: la de siempre. */
    val imagen: String? = null,
) : Ficha

data class Cuaderno(
    override val id: String,
    val nombre: String,
    val carpetaId: String?,
    override val creadoEn: String,
    override val actualizadoEn: String = creadoEn,
    override val version: Int = 1,
    override val borradoEn: String? = null,
    /** El de todas sus páginas, salvo las que lleven otro. Null: blanca. */
    val papel: Papel? = null,
    /** La que se eligió para él. Null: su primera página. */
    val imagen: String? = null,
) : Ficha

internal fun esHojaDeSiempre(ancho: Float, alto: Float) = ancho == 1000f && alto == 1414f

/** Lo que hay debajo de lo escrito: una página de un PDF importado. */
data class Fondo(
    /** SHA-256 del PDF original. Sirve para encontrarlo y para comprobar que está intacto. */
    val documentoId: String,
    /** Desde 0. */
    val pagina: Int,
)

/** La ficha de una página. Sus trazos van aparte, en [ContenidoPagina]. */
data class PaginaGuardada(
    override val id: String,
    val cuadernoId: String,
    val orden: Int,
    /** Sube cada vez que cambian los trazos; 0 si nunca se ha escrito en ella. */
    val versionContenido: Int = 0,
    override val creadoEn: String,
    override val actualizadoEn: String = creadoEn,
    override val version: Int = 1,
    override val borradoEn: String? = null,
    /** El tamaño también va aquí porque una página importada existe antes de que se escriba en ella. */
    val ancho: Float = 1000f,
    val alto: Float = 1414f,
    val fondo: Fondo? = null,
    /** Solo si es distinto del de su cuaderno: ver [Biblioteca.papelDe]. */
    val papel: Papel? = null,
    /** Cuántas imágenes y textos tiene. */
    val objetos: Int = 0,
    /** Qué originales necesita. Saberlo aquí evita abrir todas las páginas para averiguarlo. */
    val imagenes: List<String> = emptyList(),
    /** Lo que se amplió. [ancho] y [alto] son siempre los del original. */
    val margen: Margen = Margen.NADA,
    val enlaces: List<Referencia> = emptyList(),
) : Ficha {
    /** Una hoja sin PDF que no es la vertical de siempre. */
    val otroTamano get() = fondo == null && !esHojaDeSiempre(ancho, alto)

    /** Lo que la ficha dice de sus objetos, al día con ellos. */
    fun con(objetos: List<Objeto>) = copy(
        objetos = objetos.size, imagenes = objetos.mapNotNull { it.imagen }.distinct().sorted(),
        enlaces = objetos.mapNotNull { it.referencia },
    )
}

/** Todas las fichas. Es inmutable: la interfaz puede leerla sin bloqueos mientras se guarda otra. */
data class Biblioteca(
    /** Sube con cada guardado. Permite saber qué copia de la biblioteca es más nueva. */
    val revision: Long = 0,
    val carpetas: Map<String, Carpeta> = emptyMap(),
    val cuadernos: Map<String, Cuaderno> = emptyMap(),
    val paginas: Map<String, PaginaGuardada> = emptyMap(),
) {
    /** Los ancestros de una carpeta, empezando por ella. Se detiene si encuentra un ciclo. */
    fun ruta(carpetaId: String?): List<Carpeta> {
        val vistas = LinkedHashMap<String, Carpeta>()
        var actual = carpetas[carpetaId]
        while (actual != null && vistas.put(actual.id, actual) == null) actual = carpetas[actual.carpetaId]
        return vistas.values.toList()
    }

    // Borrar una carpeta solo la marca a ella: su contenido se oculta con ella y vuelve con ella.
    fun carpetaVisible(id: String?) = ruta(id).all { it.borradoEn == null }
    fun visible(cuaderno: Cuaderno) = cuaderno.borradoEn == null && carpetaVisible(cuaderno.carpetaId)

    fun carpetasEn(carpetaId: String?) = carpetas.values
        .filter { it.carpetaId == carpetaId && it.borradoEn == null }.sortedBy { it.nombre.lowercase() }

    fun cuadernosEn(carpetaId: String?) = cuadernos.values
        .filter { it.carpetaId == carpetaId && it.borradoEn == null }.sortedBy { it.nombre.lowercase() }

    /**
     * Las de cada cuaderno, en orden. Como nada cambia aquí dentro, se reparten una sola vez: con miles de páginas,
     * recorrerlas en cada consulta se notaría al pasar de una hoja a otra.
     */
    private val porCuaderno by lazy {
        paginas.values.filter { it.borradoEn == null }.groupBy { it.cuadernoId }
            .mapValues { (_, suyas) -> suyas.sortedWith(compareBy({ it.orden }, { it.id })) }
    }

    fun paginasDe(cuadernoId: String): List<PaginaGuardada> = porCuaderno[cuadernoId].orEmpty()

    /** Hace ya ese reparto, en el hilo que la crea: así la interfaz no lo paga nunca. */
    internal fun preparada() = also { porCuaderno; conEnlaces }

    internal val conEnlaces by lazy { paginas.filterValues { it.enlaces.isNotEmpty() }.mapValues { it.value.enlaces } }

    /** Sin los de [cuadernos] que siguen tal como llegaron. Al cambiar algo en uno, su ficha o la de su hoja sube de versión. */
    fun sinIntactos(cuadernos: Set<String>): Biblioteca {
        val fuera = intactos(cuadernos)
        return if (fuera.isEmpty()) this else copy(cuadernos = this.cuadernos - fuera, paginas = paginas.filterValues { it.cuadernoId !in fuera })
    }

    fun intactos(cuadernos: Set<String>): Set<String> {
        if (cuadernos.isEmpty()) return cuadernos
        val cambiados = paginas.values.filter { it.version > 1 }.mapTo(HashSet()) { it.cuadernoId }
        return this.cuadernos.values.filter { it.id in cuadernos && it.version == 1 && it.id !in cambiados }.mapTo(HashSet()) { it.id }
    }

    fun papelDe(pagina: PaginaGuardada): Papel = pagina.papel ?: cuadernos[pagina.cuadernoId]?.papel ?: Papel.BLANCA

    /** Todas las que usa algo, también desde la papelera: ninguna de estas sobra. */
    val imagenes: Set<String>
        get() = paginas.values.flatMapTo(HashSet()) { it.imagenes }
            .also { todas -> carpetas.values.mapNotNullTo(todas) { it.imagen } }
            .also { todas -> cuadernos.values.mapNotNullTo(todas) { it.imagen } }

    /** Lo que se borró directamente, de lo más reciente a lo más antiguo. */
    val papelera: List<Ficha>
        get() = (carpetas.values + cuadernos.values + paginas.values)
            .filter { it.borradoEn != null }.sortedByDescending { it.borradoEn }
}

/**
 * Una página completa. Los trazos van en unidades de página: el lado corto mide 1000. Una hoja en
 * blanco es de 1000 x 1414; la de un PDF tiene su propia forma y puede ser horizontal.
 */
class ContenidoPagina(
    val paginaId: String,
    val cuadernoId: String,
    val version: Int,
    val escritoEn: String,
    val trazos: List<TrazoGuardado>,
    val ancho: Float = 1000f,
    val alto: Float = 1414f,
    val fondo: Fondo? = null,
    val papel: Papel = Papel.BLANCA,
    /** Van entre la hoja y la tinta, según su orden. */
    val objetos: List<Objeto> = emptyList(),
    /** Lo que se amplió alrededor de [ancho] x [alto]. */
    val margen: Margen = Margen.NADA,
) {
    /** Toda la hoja, con lo ampliado. Empieza en 0,0 solo si no creció por la izquierda ni por arriba. */
    val zona get() = margen.zona(ancho, alto)

    /** Lo que se pinta antes que nada. Debajo de un PDF siempre es blanco. */
    val colorHoja get() = if (fondo == null) papel.colorHoja else Papel.BLANCO

    /** Con lo que manda la biblioteca: el archivo de la página puede tener lo de antes. */
    fun con(papel: Papel, margen: Margen) =
        ContenidoPagina(paginaId, cuadernoId, version, escritoEn, trazos, ancho, alto, fondo, papel, objetos, margen)
}

/**
 * Un trazo con sus puntos originales y su pincel. No depende de androidx.ink.
 * [orden] decide qué trazo queda encima; así un trazo que se deshace y vuelve recupera su lugar.
 */
class TrazoGuardado(
    val id: String,
    val orden: Long,
    val creadoEn: String,
    val pincel: PincelGuardado,
    val puntos: Puntos,
    val entrada: Entrada = Entrada.LAPIZ,
    /** Para que un pincel con textura al azar se vea siempre igual. */
    val semilla: Int = 0,
    /** Tamaño físico de una unidad de página al escribir; algunos pinceles lo usan. */
    val cmPorUnidad: Float? = null,
)

enum class Entrada(val clave: String) { LAPIZ("lapiz"), DEDO("dedo"), RATON("raton"), OTRA("otra") }

/**
 * El pincel de un trazo, tal como lo escribió la app ([AjustePincel.aJson]). Se conserva el JSON
 * original y se vuelve a guardar sin cambios: un pincel que esta versión no conozca no se pierde.
 */
class PincelGuardado(val json: String) {
    constructor(ajuste: AjustePincel) : this(ajuste.aJson().toString())

    /** El pincel para dibujar. Si no se conoce, una pluma con el color y el grosor que se entiendan. */
    val ajuste: AjustePincel

    /** false: [ajuste] es solo una aproximación. Nunca se debe guardar en lugar del original. */
    val conocido: Boolean

    init {
        val datos = JSONObject(json)
        val leido = AjustePincel.deJson(datos)
        conocido = leido != null
        ajuste = leido ?: AjustePincel(
            TipoPincel.PLUMA,
            datos.optString("color").removePrefix("#").toLongOrNull(16)?.toInt() ?: TipoPincel.PLUMA.color,
            datos.optDouble("grosor").toFloat().takeIf { it.isFinite() && it > 0 } ?: TipoPincel.PLUMA.inicial,
        )
    }
}

/** Los puntos tal como los entregó el lápiz. Los canales que el lápiz no tiene son null. */
class Puntos(
    val x: FloatArray,
    val y: FloatArray,
    /** Milisegundos desde el inicio del trazo. */
    val tiempo: IntArray,
    /** De 0 a 1. */
    val presion: FloatArray? = null,
    /** Radianes. */
    val inclinacion: FloatArray? = null,
    /** Radianes. */
    val orientacion: FloatArray? = null,
) {
    val cantidad get() = x.size

    init {
        require(y.size == x.size && tiempo.size == x.size) { "Canales de distinto tamaño" }
        require(listOfNotNull(presion, inclinacion, orientacion).all { it.size == x.size }) { "Canales de distinto tamaño" }
    }
}
