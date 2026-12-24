package io.github.jgarro123.lasnotas

import android.content.res.AssetManager
import android.graphics.Path
import android.graphics.Typeface
import android.text.StaticLayout
import android.text.TextPaint
import android.util.Log
import android.util.LruCache
import io.github.jgarro123.lasnotas.almacen.Letras
import io.github.jgarro123.lasnotas.almacen.Texto
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Los textos ya repartidos en renglones: repartirlos de nuevo en cada fotograma costaría más que dibujarlos. */
private val maquetas = LruCache<Pair<Texto, Float>, StaticLayout>(100)

/** El texto en renglones de ese ancho. Igual en el lienzo y en las copias. */
fun maquetar(texto: Texto, ancho: Float): StaticLayout = synchronized(maquetas) {
    maquetas.get(texto to ancho) ?: crearMaqueta(texto, ancho).also { maquetas.put(texto to ancho, it) }
}

private val CURSIVA: Typeface by lazy { Typeface.create(Typeface.DEFAULT, Typeface.ITALIC) }

/**
 * Las letras de los libros, en cursiva (scripts/letras-cita.py). Cada una se abre una sola vez, al repartir en renglones
 * la primera cita que la usa: con la hoja ya a la vista, mover el lápiz no la busca.
 */
object LetrasCita {
    /** Las del catálogo de MI lector, con sus mismos ids. */
    val IDS = setOf(
        "newsreader", "literata", "source-serif", "eb-garamond", "crimson", "spectral", "alegreya", "caslon", "gentium", "plex-serif", "atkinson",
    )

    fun archivo(id: String) = "letras/$id.ttf"

    @Volatile
    private var recursos: AssetManager? = null
    private val abiertas = ConcurrentHashMap<String, Typeface>()

    /** Se llama al abrir las notas: antes no hay ninguna cita que dibujar. */
    fun preparar(assets: AssetManager) {
        recursos = assets
    }

    /** Con una letra desconocida o que falte, la de siempre. */
    fun de(id: String?): Typeface {
        if (id == null || id !in IDS) return CURSIVA
        val origen = recursos ?: return CURSIVA
        return abiertas.getOrPut(id) {
            try {
                Typeface.createFromAsset(origen, archivo(id))
            } catch (e: RuntimeException) {
                Log.w("Textos", "No se pudo abrir la letra $id", e)
                CURSIVA
            }
        }
    }
}

private fun crearMaqueta(texto: Texto, ancho: Float): StaticLayout {
    // Medida lineal: los renglones se parten igual con cualquier ampliación.
    val pintura = TextPaint(TextPaint.ANTI_ALIAS_FLAG or TextPaint.LINEAR_TEXT_FLAG or TextPaint.SUBPIXEL_TEXT_FLAG).apply {
        textSize = texto.tamano
        color = texto.color
        if (texto.cursiva) typeface = LetrasCita.de(texto.fuente)
    }
    return StaticLayout.Builder.obtain(texto.texto, 0, texto.texto.length, pintura, ceil(ancho).toInt().coerceAtLeast(1))
        .setIncludePad(false)
        .build()
}

/** Lo que ocupa sin partir renglones, hasta [maximo]. */
fun anchoNatural(texto: Texto, maximo: Float): Float {
    val maqueta = maquetar(texto, maximo)
    return ((0 until maqueta.lineCount).maxOf { maqueta.getLineWidth(it) } + 2).coerceIn(texto.tamano, maximo)
}

/** El mismo recuadro con otro alto, sin mover su lado de arriba. */
fun Recuadro.conAlto(nuevo: Float): Recuadro {
    val baja = (nuevo - alto) / 2
    return copy(centroX = centroX - baja * sin(giro), centroY = centroY + baja * cos(giro), alto = nuevo)
}

private val cortados = LruCache<Triple<Texto, Float, Int>, Texto>(100)
private val encajados = LruCache<Triple<Texto, Float, Float>, Texto>(100)

/** La forma de las letras que muestra el lienzo. Los emojis son imágenes, no formas, y no salen. */
object LetrasAndroid : Letras {
    override fun cortar(texto: Texto, ancho: Float, renglones: Int): Texto = synchronized(cortados) {
        val clave = Triple(texto, ancho, renglones)
        cortados.get(clave) ?: cortado(texto, ancho, renglones).also { cortados.put(clave, it) }
    }

    private fun cortado(texto: Texto, ancho: Float, renglones: Int): Texto {
        val entero = maquetar(texto, ancho)
        if (entero.lineCount <= renglones) return texto
        var fin = entero.getLineEnd(renglones - 1)
        while (fin > 1) {
            if (texto.texto[fin - 1].isHighSurrogate()) fin-- // no se parte un emoji
            val intento = texto.copy(texto = texto.texto.take(fin).trimEnd() + "…")
            if (crearMaqueta(intento, ancho).lineCount <= renglones) return intento
            fin--
        }
        return texto.copy(texto = "…")
    }

    override fun encajar(texto: Texto, ancho: Float, alto: Float): Texto = synchronized(encajados) {
        val clave = Triple(texto, ancho, alto)
        encajados.get(clave) ?: encajado(texto, ancho, alto).also { encajados.put(clave, it) }
    }

    private fun encajado(texto: Texto, ancho: Float, alto: Float): Texto {
        // Casi siempre cabe tal cual: el alto se midió con esta misma letra. Medio punto es del redondeo.
        if (maquetar(texto, ancho).height <= alto + 0.5f) return texto
        var intento = texto
        while (intento.tamano > MINIMO_LETRA) {
            intento = intento.copy(tamano = intento.tamano * 0.98f)
            if (crearMaqueta(intento, ancho).height <= alto + 0.5f) break
        }
        return intento
    }

    override fun de(texto: Texto, ancho: Float): List<FloatArray> {
        val maqueta = maquetar(texto, ancho)
        val camino = Path()
        return (0 until maqueta.lineCount).flatMap { i ->
            maqueta.paint.getTextPath(
                texto.texto, maqueta.getLineStart(i), maqueta.getLineVisibleEnd(i),
                maqueta.getLineLeft(i), maqueta.getLineBaseline(i).toFloat(), camino,
            )
            if (camino.isEmpty) emptyList() else separarContornos(camino.approximate(0.05f))
        }
    }
}

private const val MINIMO_LETRA = 2f

/**
 * `Path.approximate` da todos los contornos seguidos, como avance, x, y… Donde uno acaba y empieza otro
 * hay un salto: cambia la posición pero no el avance.
 */
internal fun separarContornos(puntos: FloatArray): List<FloatArray> {
    val salida = ArrayList<FloatArray>()
    var actual = ArrayList<Float>()
    for (i in 0 until puntos.size - 2 step 3) {
        val x = puntos[i + 1]
        val y = puntos[i + 2]
        if (i > 0 && puntos[i] == puntos[i - 3]) {
            // Un avance diminuto también se redondea a cero, pero no se mueve de sitio.
            if (hypot(x - puntos[i - 2], y - puntos[i - 1]) < 0.01f) continue
            salida += actual.toFloatArray()
            actual = ArrayList()
        }
        actual += x
        actual += y
    }
    salida += actual.toFloatArray()
    return salida.filter { it.size >= 6 }
}
