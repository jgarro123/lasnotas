package io.github.jgarro123.lasnotas

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import io.github.jgarro123.lasnotas.almacen.Biblioteca
import io.github.jgarro123.lasnotas.almacen.Carpeta
import io.github.jgarro123.lasnotas.almacen.esEnlazado

private val VERDE = Color(0xFF0C544C)
private val CLARO = Color(0xFFD9D9D9)

/** Una figura sobre una cuadrícula de 400. Sin [grosor] va rellena. */
internal class Mancha(camino: String, val color: Color, val grosor: Float = 0f) {
    val camino by lazy { PathParser().parsePathString(camino).toPath() }
}

private fun circulo(x: Int, y: Int, r: Int, color: Color) = Mancha("M${x - r} ${y}A$r $r 0 1 1 ${x + r} ${y}A$r $r 0 1 1 ${x - r} ${y}Z", color)

/** El dibujo que distingue a cada carpeta. */
internal enum class Obra(private val fondo: Color, vararg figuras: Mancha) {
    OLA(
        ESMERALDA,
        Mancha("M-20 300C80 40 170 40 170 190S260 360 300 190 400 60 430 120", VERDE, 74f),
        Mancha("M-20 300C80 40 170 40 170 190S260 360 300 190 400 60 430 120", Color.White, 5f),
    ),
    SOL(
        VERDE, circulo(150, 235, 118, Color.White), Mancha("M60 330L350 60", ESMERALDA, 46f),
        Mancha("M290 330H360M290 300H360M290 270H360", Color.White, 7f),
    ),
    MONTANAS(
        CLARO, Mancha("M0 400V210L110 120L200 220L290 90L400 230V400Z", VERDE), Mancha("M0 400V300L150 210L260 310L400 250V400Z", ESMERALDA),
        circulo(110, 76, 40, Color.Black),
    ),
    BROTES(
        ESMERALDA, Mancha("M60 400C60 200 200 200 200 60M200 400C200 260 330 260 330 90M130 400C130 300 60 280 40 190", VERDE, 30f),
        circulo(200, 60, 38, Color.White), circulo(330, 90, 30, Color.Black), circulo(40, 190, 26, CLARO),
    ),
    TAZA(
        VERDE, Mancha("M70 210H330A130 130 0 0 1 70 210Z", Color.White),
        Mancha("M140 170C110 130 170 110 140 62M200 170C170 130 230 110 200 62M260 170C230 130 290 110 260 62", ESMERALDA, 18f),
    ),

    /** Solo para lo que viene de MI lector. */
    LECTOR(
        VINO, Mancha("M40 90C360 20 380 120 200 140S20 220 190 220 390 260 220 300 60 340 330 360", Color.White, 26f),
        circulo(318, 88, 34, Color(0xFF808080)),
    ),
    ;

    private val figuras = figuras.toList()

    /** Cubre todo el espacio, recortando lo que sobre. */
    fun dibujar(en: DrawScope) = with(en) {
        drawRect(fondo)
        val lado = maxOf(size.width, size.height)
        translate((size.width - lado) / 2, (size.height - lado) / 2) {
            scale(lado / 400, Offset.Zero) {
                for (f in figuras) {
                    if (f.grosor == 0f) drawPath(f.camino, f.color)
                    else drawPath(f.camino, f.color, style = Stroke(f.grosor, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
        }
    }
}

/** El nombre de la carpeta lo pone quien lo usa: esto es un adorno. */
@Composable
internal fun DibujoCarpeta(obra: Obra, modifier: Modifier) = Canvas(modifier.clipToBounds()) { obra.dibujar(this) }

/**
 * Qué dibujo lleva cada carpeta. Se reparten por orden de creación: no cambian al renombrar, mover o borrar
 * otras, porque las borradas siguen contando.
 */
internal fun obrasDe(biblioteca: Biblioteca): Map<String, Obra> {
    val delLector = biblioteca.cuadernos.values.filter { esEnlazado(it.id) }.flatMapTo(HashSet()) { c -> biblioteca.ruta(c.carpetaId).map { it.id } }
    val (suyas, propias) = biblioteca.carpetas.values.partition { esEnlazado(it.id) || it.id in delLector }
    val libres = Obra.entries - Obra.LECTOR
    return suyas.associate { it.id to Obra.LECTOR } +
        propias.sortedWith(compareBy(Carpeta::creadoEn, Carpeta::id)).mapIndexed { i, c -> c.id to libres[i % libres.size] }
}
