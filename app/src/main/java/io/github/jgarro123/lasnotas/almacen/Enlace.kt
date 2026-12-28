package io.github.jgarro123.lasnotas.almacen

import io.github.jgarro123.lasnotas.Limites
import io.github.jgarro123.lasnotas.Recuadro
import io.github.jgarro123.lasnotas.Transformacion
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

enum class BordeEnlace(val nombre: String) {
    PUNTOS("Punteada"), LINEA("Continua"), NINGUNO("Invisible");

    companion object {
        fun leer(nombre: String) = entries.find { it.name == nombre } ?: PUNTOS
    }
}

/** El marco del objeto es la zona de origen. [vuelta] se mide en la hoja de destino. */
data class EnlaceInterno(
    val destino: String, val vuelta: Recuadro, val icono: Boolean = false, val grosor: Float = 2f,
    val iconoVuelta: Boolean = icono,
    val color: Int = COLOR_ENLACE,
    val borde: BordeEnlace = BordeEnlace.PUNTOS,
    val ladoMarca: Float = 10f,
) : Contenido

/** Resumen en la ficha de la hoja para encontrar la otra punta sin leer la tinta de todos los cuadernos. */
data class Referencia(val id: String, val creadoEn: String, val enlace: EnlaceInterno)

/**
 * Una etiqueta con una cita que lleva a su pasaje en MI lector (docs/puente-milector.md). [enlaceId] es el de la
 * entrada en el cuaderno del libro. Guarda su [libroId] para seguir sirviendo si acaba en otro cuaderno.
 *
 * [completa]: muestra la cita entera, en cursiva, con una raya encima. Las de antes se cortan a [RENGLONES] y se ven
 * siempre como el día que se pusieron: si crecieran, taparían lo escrito debajo. Por lo mismo cada una guarda su tamaño
 * y su [fuente], la letra con que se leía el libro: el id de MI lector, o null para la de siempre.
 *
 * [plegada]: null si se ve la cita. Si no, es un cuadrito con la flecha, y esto es lo que mide la cita al volver.
 */
data class Enlace(
    val enlaceId: String,
    val libroId: String,
    val texto: String,
    val tamano: Float = TAMANO,
    val completa: Boolean = false,
    val fuente: String? = null,
    val plegada: Plegada? = null,
) : Contenido {
    data class Plegada(val ancho: Float, val alto: Float)

    val letra get() = Texto(texto, tamano, TINTA, cursiva = completa, fuente = fuente)
    val esCuadro get() = plegada != null

    companion object {
        const val TAMANO = 22f
        const val RENGLONES = 2

        /** Lo que admitían las primeras etiquetas. Es también lo que queda en `texto` para una versión anterior. */
        const val MAXIMO_CORTO = 300

        /** El de las primeras con la cita entera, que lo conservan. */
        const val TAMANO_COMPLETA = 17f

        /** El de las que se ponen ahora. */
        const val TAMANO_NUEVA = 13f
        const val MAXIMO_TEXTO = 2000

        const val TINTA = 0xFF333333.toInt()
        const val FONDO = 0xFFFFFFFF.toInt()

        /** El de la raya y el borde: ni tan claro ni tan oscuro que se pierda en una hoja blanca o en una negra. */
        const val RAYA = 0xFF8A8A8A.toInt()

        private val ID = Regex("[a-z0-9-]{1,100}")
        private val FUENTE = Regex("[a-z0-9-]{1,40}")

        /** Null si no puede ser el id de una letra. Una que esta versión no tenga sí vale: se ve con la de siempre. */
        fun fuenteDe(texto: String?): String? = texto?.takeIf(FUENTE::matches)

        /** Null si algo no cumple el acuerdo: los ids vuelven a otra app. */
        fun de(
            enlaceId: String, libroId: String, texto: String, tamano: Float = TAMANO, completa: Boolean = false, fuente: String? = null,
        ): Enlace? {
            if (!ID.matches(enlaceId) || !ID.matches(libroId) || texto.isBlank() || !tamano.isFinite()) return null
            return Enlace(enlaceId, libroId, texto.hasta(if (completa) MAXIMO_TEXTO else MAXIMO_CORTO), tamano.coerceIn(Texto.TAMANOS), completa, fuente)
        }
    }
}

/** Como `take`, sin dejar medio emoji al final. */
internal fun String.hasta(maximo: Int) = take(maximo).let { if (it.length < length && it.last().isHighSurrogate()) it.dropLast(1) else it }

/** Las medidas de la etiqueta, en alturas de letra. */
object Etiqueta {
    /** Aire a los lados, y arriba y abajo. */
    const val LADO = 0.5f
    const val ARRIBA = 0.3f
    const val FLECHA = 0.7f

    /** Donde empieza el texto, después de la flecha. */
    const val TEXTO = LADO + FLECHA + 0.35f

    /** Lo que no es texto a lo ancho. */
    const val SOBRA = TEXTO + LADO
    const val ESQUINA = 0.5f

    /** De la etiqueta a la raya que la separa de la nota anterior. */
    const val HASTA_RAYA = 1.2f

    /** En unidades de página: es igual de fina en todas. */
    const val GROSOR_RAYA = 1.5f

    /** El borde fino, también en unidades de página: sin él, una etiqueta blanca no se vería en una hoja blanca. */
    const val BORDE = 1f

    /** «↗» en un cuadro de 1 x 1. Se dibuja: muchas letras no la tienen, y como emoji no saldría en las copias. */
    val FORMA_FLECHA = listOf(
        floatArrayOf(0.25f, 0f, 1f, 0f, 1f, 0.75f, 0.84f, 0.75f, 0.84f, 0.16f, 0.25f, 0.16f),
        floatArrayOf(0f, 0.89f, 0.84f, 0.05f, 0.95f, 0.16f, 0.11f, 1f),
    )
}

/** Las medidas del cuadrito, en partes de su lado. */
object Cuadrito {
    /** Un lado menor dejaría de reconocerse como cuadrito al volver a leer la cita. */
    const val MINIMO = 1f
    /** El de uno nuevo, en unidades de página: unos 7 mm en un A4. */
    const val LADO = 36f
    const val ESQUINA = 0.2f
    const val BORDE = 0.05f
    const val FLECHA = 0.5f
}

/**
 * La misma etiqueta en su otra forma, desde la misma esquina y dentro de la hoja. Null si no es un enlace. La cita
 * vuelve con las medidas que tenía.
 */
internal fun Objeto.conOtraForma(zona: Limites, lado: Float = Cuadrito.LADO): Objeto? {
    val enlace = contenido as? Enlace ?: return null
    val antes = marco ?: return null
    val nuevo = if (enlace.plegada == null) enlace.copy(plegada = Enlace.Plegada(antes.ancho, antes.alto)) else enlace.copy(plegada = null)
    val despues = if (enlace.plegada == null) antes.desdeSuEsquina(lado, lado) else enlace.plegada.let { antes.desdeSuEsquina(it.ancho, it.alto) }
    return con(zona.meter(despues), nuevo)
}

/** De abajo arriba. Los cuadritos van por delante de todo: uno tapado por una foto no se vería ni se podría tocar. */
internal val DE_ABAJO_ARRIBA = compareBy<Objeto>({ it.contenido is EnlaceInterno || (it.contenido as? Enlace)?.esCuadro == true }, { it.orden })

/**
 * A qué altura va la raya de esta etiqueta, o null si no lleva o cae fuera de la hoja. Cruza la hoja entera y sigue
 * recta aunque la etiqueta se gire: al moverla solo importa a qué altura está.
 */
internal fun alturaDeRaya(enlace: Enlace, marco: Recuadro, zona: Limites): Float? {
    if (!enlace.completa || enlace.esCuadro) return null
    val y = marco.limites().arriba - Etiqueta.HASTA_RAYA * enlace.tamano
    return y.takeIf { it > zona.arriba && it < zona.abajo }
}

/**
 * El texto tal como se ve en su etiqueta. Uno completo no se corta: si en esta tableta ocupara más que donde se puso,
 * por tener otra letra, se encoge lo justo para no salirse sobre lo escrito.
 */
internal fun Letras.deEtiqueta(enlace: Enlace, anchoTexto: Float, altoMarco: Float): Texto =
    if (enlace.completa) encajar(enlace.letra, anchoTexto, altoMarco - 2 * Etiqueta.ARRIBA * enlace.tamano)
    else cortar(enlace.letra, anchoTexto, Enlace.RENGLONES)

/** La etiqueta como formas: su raya, el borde, el fondo y, encima, la flecha y las letras. [zona]: la hoja entera. */
internal fun piezasDe(enlace: Enlace, marco: Recuadro, letras: Letras, zona: Limites): List<Pieza> {
    if (enlace.esCuadro) return piezasDeCuadro(marco)
    val s = enlace.tamano
    val anchoTexto = (marco.ancho - Etiqueta.SOBRA * s).coerceAtLeast(1f)
    val texto = letras.deEtiqueta(enlace, anchoTexto, marco.alto)
    val raya = alturaDeRaya(enlace, marco, zona)?.let { y ->
        Pieza.Lineas(Enlace.RAYA, Etiqueta.GROSOR_RAYA, floatArrayOf(zona.izquierda, y, zona.derecha, y))
    }
    val flecha = Etiqueta.FORMA_FLECHA.map { it.puesta(Etiqueta.LADO * s, Etiqueta.ARRIBA * s + 0.25f * s, Etiqueta.FLECHA * s) }
    val renglones = letras.de(texto, anchoTexto).map { it.puesta(Etiqueta.TEXTO * s, Etiqueta.ARRIBA * s) }
    return listOfNotNull(raya) + fondoDe(marco, Etiqueta.ESQUINA * s, Etiqueta.BORDE) + Pieza.Formas(Enlace.TINTA, (flecha + renglones).enSuSitio(marco))
}

internal const val COLOR_ENLACE = 0xFF048464.toInt()

internal fun tintaFlecha(color: Int): Int {
    val luz = 299 * (color shr 16 and 255) + 587 * (color shr 8 and 255) + 114 * (color and 255)
    return if (luz > 154000) Enlace.TINTA else Enlace.FONDO
}

/** Puntos espaciados en unidades de hoja, también al exportar y con la zona girada. */
internal fun puntosEnlace(marco: Recuadro, grosor: Float): FloatArray {
    val esquinas = marco.esquinas()
    val paso = maxOf(5f, grosor * 3f)
    fun cantidad(lado: Float) = (lado / paso).toInt().coerceIn(1, 4096)
    val nx = cantidad(marco.ancho)
    val ny = cantidad(marco.alto)
    val puntos = FloatArray(4 * (nx + ny))
    var k = 0
    for (i in esquinas.indices) {
        val a = esquinas[i]
        val b = esquinas[(i + 1) % 4]
        val n = if (i % 2 == 0) nx else ny
        for (j in 0 until n) {
            val t = j.toFloat() / n
            puntos[k++] = a.x + (b.x - a.x) * t
            puntos[k++] = a.y + (b.y - a.y) * t
        }
    }
    return puntos
}

/** El centro queda transparente para poder enlazar una imagen, una fórmula o una línea de escritura. */
internal fun marcaEnlace(marco: Recuadro, enlace: EnlaceInterno): List<Pieza> {
    val lado = if (enlace.icono) min(marco.ancho, marco.alto) else minOf(enlace.ladoMarca, marco.ancho, marco.alto)
    val marca = marco.desdeSuEsquina(lado, lado)
    val flecha = Etiqueta.FORMA_FLECHA.map { it.puesta(lado * 0.25f, lado * 0.25f, lado * 0.5f) }
    val fondo = cuadroRedondo(lado, lado, lado * 0.24f)
    return listOfNotNull(
        if (enlace.icono) null else when (enlace.borde) {
            BordeEnlace.PUNTOS -> Pieza.Puntos(enlace.color, enlace.grosor / 2, puntosEnlace(marco, enlace.grosor))
            BordeEnlace.LINEA -> Pieza.Lineas(enlace.color, enlace.grosor, hueco(marco).extremos)
            BordeEnlace.NINGUNO -> null
        },
        Pieza.Formas(enlace.color, listOf(fondo).enSuSitio(marca)),
        Pieza.Formas(tintaFlecha(enlace.color), flecha.enSuSitio(marca)),
    )
}

private fun piezasDeCuadro(marco: Recuadro): List<Pieza> {
    val lado = marco.ancho
    val aire = (1 - Cuadrito.FLECHA) / 2 * lado
    val flecha = Etiqueta.FORMA_FLECHA.map { it.puesta(aire, aire, Cuadrito.FLECHA * lado) }
    return fondoDe(marco, Cuadrito.ESQUINA * lado, Cuadrito.BORDE * lado) + Pieza.Formas(Enlace.TINTA, flecha.enSuSitio(marco))
}

/** El borde es otro cuadro debajo, que asoma: así todo son rellenos y ningún formato necesita saber de bordes. */
private fun fondoDe(marco: Recuadro, esquina: Float, borde: Float): List<Pieza> {
    val dentro = cuadroRedondo(marco.ancho - 2 * borde, marco.alto - 2 * borde, esquina - borde).puesta(borde, borde)
    return listOf(
        Pieza.Formas(Enlace.RAYA, listOf(cuadroRedondo(marco.ancho, marco.alto, esquina)).enSuSitio(marco)),
        Pieza.Formas(Enlace.FONDO, listOf(dentro).enSuSitio(marco)),
    )
}

private fun FloatArray.puesta(x: Float, y: Float, escala: Float = 1f) = FloatArray(size) { i -> this[i] * escala + if (i % 2 == 0) x else y }

/** De las medidas del propio cuadro, desde su esquina, a la página. */
internal fun List<FloatArray>.enSuSitio(marco: Recuadro): List<FloatArray> {
    val aSuSitio = Transformacion(Recuadro.entre(0f, 0f, marco.ancho, marco.alto), marco)
    return map { forma ->
        FloatArray(forma.size) { i ->
            val x = forma[i - i % 2]
            val y = forma[i - i % 2 + 1]
            if (i % 2 == 0) aSuSitio.x(x, y) else aSuSitio.y(x, y)
        }
    }
}

private fun cuadroRedondo(ancho: Float, alto: Float, esquina: Float): FloatArray {
    val r = min(esquina, min(ancho, alto) / 2)
    val centros = listOf(ancho - r to r, ancho - r to alto - r, r to alto - r, r to r) // desde arriba a la derecha
    return centros.flatMapIndexed { cuarto, (x, y) ->
        (0..PASOS).flatMap { paso ->
            val angulo = (cuarto - 1 + paso.toDouble() / PASOS) * PI / 2
            listOf(x + r * cos(angulo).toFloat(), y + r * sin(angulo).toFloat())
        }
    }.toFloatArray()
}

private const val PASOS = 6

/** Un enlace puesto en una hoja. Las medidas son fracciones de la imagen completa de esa hoja. */
class EnlacePuesto(
    val enlaceId: String,
    val paginaId: String,
    val enPapelera: Boolean,
    val izquierda: Float,
    val arriba: Float,
    val ancho: Float,
    val alto: Float,
    /** Se ve como cuadrito: no abre un tramo de la hoja. */
    val cuadro: Boolean = false,
)

/** De arriba abajo y, a la misma altura, de izquierda a derecha. */
internal fun List<Objeto>.enOrdenDeLectura() =
    filter { it.marco != null }.sortedWith(compareBy({ it.marco!!.limites().arriba }, { it.marco!!.limites().izquierda }))

/**
 * De varias copias de un enlace en orden de lectura, a cuál se va: la primera que se ve como cita y, si no hay, el primer
 * cuadrito. MI lector sigue la misma regla.
 */
internal fun <T> List<T>.laQueVale(esCuadro: (T) -> Boolean): T? = firstOrNull { !esCuadro(it) } ?: firstOrNull()

/**
 * Los enlaces de un cuaderno: primero los de las hojas activas, en orden de lectura, y después los de la papelera. Si
 * hay copias de uno salen todas: cuál vale lo dice [laQueVale]. Lo que se sale de la hoja se recorta, y uno que queda entero fuera no está: no se
 * ve ni se puede tocar. Una hoja que no se puede leer no oculta las demás.
 */
fun AlmacenNotas.enlacesDe(cuadernoId: String): List<EnlacePuesto> {
    // Con el diario ya en su archivo, la ficha dice si hay objetos: solo se abren esas hojas.
    biblioteca.paginas.values.filter { it.cuadernoId == cuadernoId }.forEach { runCatching { consolidar(it.id) } }
    val borradas = biblioteca.paginas.values.filter { it.cuadernoId == cuadernoId && it.borradoEn != null }.sortedBy { it.orden }
    return (biblioteca.paginasDe(cuadernoId) + borradas).filter { it.objetos > 0 }.flatMap { ficha ->
        val hoja = runCatching { leerPagina(ficha.id) }.getOrNull() ?: return@flatMap emptyList()
        val zona = hoja.zona
        hoja.objetos.enOrdenDeLectura().mapNotNull { objeto ->
            val enlace = objeto.contenido as? Enlace ?: return@mapNotNull null
            val l = objeto.marco!!.limites()
            fun x(v: Float) = ((v - zona.izquierda) / zona.ancho).coerceIn(0f, 1f)
            fun y(v: Float) = ((v - zona.arriba) / zona.alto).coerceIn(0f, 1f)
            val ancho = x(l.derecha) - x(l.izquierda)
            val alto = y(l.abajo) - y(l.arriba)
            if (ancho <= 0 || alto <= 0) return@mapNotNull null
            EnlacePuesto(enlace.enlaceId, ficha.id, ficha.borradoEn != null, x(l.izquierda), y(l.arriba), ancho, alto, enlace.esCuadro)
        }
    }
}

/**
 * Como [AlmacenNotas.abrirNota] y, si la petición trae un enlace, dice en qué hoja está o en cuál convendría ponerlo.
 * No lo pone: eso lo hace la hoja abierta, que sabe dónde hay sitio y permite deshacerlo. Si se corta entre medias
 * queda el cuaderno sin el enlace, y al repetir la petición se sigue desde ahí.
 */
fun AlmacenNotas.abrirConEnlace(p: PeticionNota, crear: Boolean = false, restaurar: Boolean = false): NotaPedida {
    val abierta = abrirNota(p, crear, restaurar)
    val enlace = p.enlace
    if (abierta !is NotaPedida.Lista || enlace == null) return abierta
    // Un cuadrito a la vista gana a una cita de la papelera.
    val (borrados, activos) = enlacesDe(p.cuadernoId).filter { it.enlaceId == enlace.enlaceId }.partition { it.enPapelera }
    val puesto = activos.laQueVale { it.cuadro } ?: borrados.laQueVale { it.cuadro }
    if (puesto != null) {
        if (puesto.enPapelera && !restaurar) return NotaPedida.HojaEnPapelera
        if (puesto.enPapelera) restaurarPagina(puesto.paginaId)
        return NotaPedida.Lista(puesto.paginaId)
    }
    return NotaPedida.Lista(biblioteca.paginasDe(p.cuadernoId).lastOrNull { it.fondo == null }?.id ?: abierta.paginaId)
}
