package io.github.jgarro123.lasnotas

import android.graphics.Bitmap
import androidx.ink.brush.TextureBitmapStore
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

/**
 * El grano del papel, calculado por la app. Es un mosaico: los bordes opuestos encajan, y siempre
 * sale igual, así que un trazo guardado se vuelve a ver con el mismo grano.
 *
 * No cambies las fórmulas: cambiarían los trazos ya escritos. Para otro grano, crea otra textura.
 */
object Grano {
    const val LADO = 256
    /** Más niveles no se distinguen, y cada uno ocupa 256 KB. */
    private const val NIVELES = 10
    private val coberturas = ConcurrentHashMap<Int, Float>()

    fun nivel(textura: Float) = (textura * NIVELES).roundToInt().coerceIn(0, NIVELES)

    /** Qué parte de la tinta queda sobre el papel, de media. */
    fun cobertura(textura: Float): Float {
        val nivel = nivel(textura)
        return if (nivel == 0) 1f else coberturas.getOrPut(nivel) { opacidades(nivel).average().toFloat() }
    }

    /** La opacidad de cada punto, de 0 a 1. */
    fun opacidades(nivel: Int) = FloatArray(LADO * LADO) { i ->
        val x = i % LADO
        val y = i / LADO
        // Fibras gruesas, grano medio y una pizca de ruido fino.
        val relieve = 0.45f * ruido(x, y, 8, 1) + 0.4f * ruido(x, y, 4, 2) + 0.15f * azar(x, y, 3)
        val hueco = ((relieve - 0.42f) / 0.3f).coerceIn(0f, 1f)
        1 - nivel / NIVELES.toFloat() * hueco * hueco * (3 - 2 * hueco)
    }

    /** Ruido suave: valores al azar cada [paso] puntos, unidos sin saltos. */
    private fun ruido(x: Int, y: Int, paso: Int, capa: Int): Float {
        val celdas = LADO / paso
        val cx = x / paso
        val cy = y / paso
        val u = suave((x % paso) / paso.toFloat())
        val v = suave((y % paso) / paso.toFloat())
        fun nudo(dx: Int, dy: Int) = azar((cx + dx) % celdas, (cy + dy) % celdas, capa)
        val arriba = nudo(0, 0) + (nudo(1, 0) - nudo(0, 0)) * u
        val abajo = nudo(0, 1) + (nudo(1, 1) - nudo(0, 1)) * u
        return arriba + (abajo - arriba) * v
    }

    private fun suave(t: Float) = t * t * (3 - 2 * t)

    /** Un número de 0 a 1 que solo depende de la posición. */
    private fun azar(x: Int, y: Int, capa: Int): Float {
        var h = x * 0x27D4EB2D + y * 0x165667B1 + capa * 0x5F356495
        h = (h xor (h ushr 15)) * 0x2C1B3C6D
        h = (h xor (h ushr 12)) * 0x297A2D39
        return ((h xor (h ushr 15)) ushr 8) / 0xFFFFFF.toFloat()
    }
}

/** Entrega el grano a androidx.ink. Cada nivel se calcula una vez y lo comparten todos los trazos. */
object Texturas : TextureBitmapStore {
    private const val PREFIJO = "grano-"
    private val imagenes = ConcurrentHashMap<Int, Bitmap>()

    fun id(nivel: Int) = PREFIJO + nivel

    /** Se llama al preparar el pincel, para que el primer trazo no espere. */
    fun preparar(nivel: Int): Bitmap = imagenes[nivel] ?: run {
        val opacidades = Grano.opacidades(nivel)
        val puntos = IntArray(opacidades.size) { ((opacidades[it] * 255).roundToInt() shl 24) or 0xFFFFFF }
        val nueva = Bitmap.createBitmap(puntos, Grano.LADO, Grano.LADO, Bitmap.Config.ARGB_8888)
        imagenes.putIfAbsent(nivel, nueva) ?: nueva
    }

    override fun get(clientTextureId: String): Bitmap? =
        clientTextureId.removePrefix(PREFIJO).toIntOrNull()?.takeIf { it in 1..10 }?.let(::preparar)
}
