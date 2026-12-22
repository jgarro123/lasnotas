package io.github.jgarro123.lasnotas

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.group
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** De qué está hecha cada parte de un instrumento. La [TINTA] toma el color elegido. */
enum class Material(val color: Int?) {
    TINTA(null),
    CLARO(0xFFF1F3F6.toInt()),
    METAL(0xFFC3C9D2.toInt()),
    MADERA(0xFFEBCFA3.toInt()),

    /** Sin relleno: solo el contorno. */
    LINEA(null),
}

class Parte(val material: Material, val camino: String)

/**
 * El dibujo de un instrumento, sobre una cuadrícula de [LADO]. Las partes se describen de pie, con la punta
 * abajo, y se muestran inclinadas; la muestra de su trazo queda al lado, sin inclinar.
 */
class DibujoInstrumento(
    val partes: List<Parte>,
    val muestra: String,
    /** El ancho de la muestra, según el grosor del pincel. Null si es una forma rellena. */
    val anchos: ClosedFloatingPointRange<Float>?,
    val puntaRedonda: Boolean = true,
) {
    fun ancho(parte: Float) = anchos?.let { it.start + (it.endInclusive - it.start) * parte.coerceIn(0f, 1f) }

    companion object {
        const val LADO = 48f
        const val GIRO = 45f

        /** Se distingue sobre un fondo claro y sobre uno oscuro. */
        const val BORDE = 0xFF6B7380.toInt()
        const val GROSOR_BORDE = 1.5f
    }
}

/** Son dibujos nuestros y en código: se tiñen de cualquier color y se ven nítidos a cualquier tamaño. */
val TipoPincel.figura: DibujoInstrumento
    get() = when (this) {
        TipoPincel.PLUMA -> pluma
        TipoPincel.MARCADOR -> marcador
        TipoPincel.RESALTADOR -> resaltador
        TipoPincel.DISCONTINUA -> discontinua
        TipoPincel.CALIGRAFICA -> caligrafica
        TipoPincel.BOLIGRAFO -> boligrafo
        TipoPincel.GRAFITO -> grafito
    }

private val pluma = DibujoInstrumento(
    listOf(
        Parte(Material.TINTA, "M18 -1 H30 V20 L28.5 25 H19.5 L18 20 Z"),
        Parte(Material.METAL, "M18 14 H30 V18 H18 Z"),
        Parte(Material.CLARO, "M19.5 25 H28.5 L31 34 L24 50 L17 34 Z"),
        Parte(Material.LINEA, "M24 36 V47 M22.6 34.5 A1.4 1.4 0 1 0 25.4 34.5 A1.4 1.4 0 1 0 22.6 34.5"),
    ),
    "M17 43 C23 36 26 36 27 40 C28 45 33 44 43 39", 1.6f..5f,
)

private val marcador = DibujoInstrumento(
    listOf(
        Parte(Material.CLARO, "M16 0 H32 V25 H16 Z"),
        Parte(Material.TINTA, "M16 5 H32 V18 H16 Z"),
        Parte(Material.TINTA, "M16 25 H32 L28.5 35 H19.5 Z"),
        Parte(Material.TINTA, "M20.5 35 H27.5 V44 C27.5 49.5 20.5 49.5 20.5 44 Z"),
    ),
    "M20 43 H42", 3f..8f,
)

private val resaltador = DibujoInstrumento(
    listOf(
        Parte(Material.TINTA, "M14 3 H34 V24 L30.5 31 H17.5 L14 24 Z"),
        Parte(Material.CLARO, "M14 9 H34 V18 H14 Z"),
        Parte(Material.METAL, "M17.5 31 H30.5 V37 H17.5 Z"),
        Parte(Material.TINTA, "M19 37 H29 V44 L19 50 Z"),
    ),
    "M17 42 H45", 7f..11f, puntaRedonda = false,
)

private val discontinua = DibujoInstrumento(
    listOf(
        Parte(Material.CLARO, "M19 -2 H29 V29 H19 Z"),
        Parte(Material.TINTA, "M19 2 H29 V7 H19 Z"),
        Parte(Material.TINTA, "M19 11 H29 V16 H19 Z"),
        Parte(Material.TINTA, "M19 20 H29 V25 H19 Z"),
        Parte(Material.METAL, "M19 29 H29 L26 39 H22 Z"),
        Parte(Material.TINTA, "M22.8 39 H25.2 V49 H22.8 Z"),
    ),
    "M16 43 H20.5 M27 43 H31.5 M38 43 H42.5", 2f..5f,
)

private val caligrafica = DibujoInstrumento(
    listOf(
        Parte(Material.TINTA, "M22 -3 H26 L29 22 H19 Z"),
        Parte(Material.METAL, "M19 22 H29 V27 H19 Z"),
        Parte(Material.CLARO, "M20 27 H28 L31.5 43 L16.5 50 Z"),
        Parte(Material.LINEA, "M24 33 V46 M20.5 40 L28.5 36.5"),
    ),
    "M18 43 C23 34 27 33 29 38 C30 41 32 41 44 33 C36 45 28 48 26 43 C25 40 23 40 18 43 Z", null,
)

private val boligrafo = DibujoInstrumento(
    listOf(
        Parte(Material.METAL, "M22 -4 H26 V2 H22 Z"),
        Parte(Material.TINTA, "M19 2 H29 V24 H19 Z"),
        Parte(Material.METAL, "M27.5 4 H31.5 V18 H27.5 Z"),
        Parte(Material.CLARO, "M19 24 H29 V35 H19 Z"),
        Parte(Material.LINEA, "M19 28 H29 M19 31.5 H29"),
        Parte(Material.METAL, "M19 35 H29 L25.2 46 H22.8 Z"),
        Parte(Material.TINTA, "M22.8 46 H25.2 V49 H22.8 Z"),
    ),
    "M16 43 C18 36 22 36 21 41 C20 45 25 44 26 40 C27 36 31 37 30 41 C29 45 35 43 43 41", 1.3f..3f,
)

private val grafito = DibujoInstrumento(
    listOf(
        Parte(Material.CLARO, "M18 -1 H30 V4 H18 Z"),
        Parte(Material.METAL, "M18 4 H30 V8 H18 Z"),
        Parte(Material.TINTA, "M18 8 H30 V31 H18 Z"),
        Parte(Material.LINEA, "M22 8 V31 M26 8 V31"),
        Parte(Material.MADERA, "M18 31 L20 33 L22 31 L24 33 L26 31 L28 33 L30 31 L24 50 Z"),
        Parte(Material.TINTA, "M21.8 43 H26.2 L24 50 Z"),
    ),
    "M17 45 L23 37 L24 45 L30 36 L31 44 L37 35 L38 42 L43 35", 1.4f..4f,
)

/** Qué tan grueso es, de 0 a 1, dentro de lo que admite su tipo. */
val AjustePincel.parteGrosor get() = (grosor - tipo.grosores.start) / (tipo.grosores.endInclusive - tipo.grosores.start)

/** El instrumento con su color y una muestra de su trazo. Es un adorno: el nombre lo pone quien la usa. */
@Composable
fun Figurita(pincel: AjustePincel, lado: Dp, sobrePapel: Boolean = false) {
    // Con el tema oscuro va sobre un fondo claro, como el papel: si no, la tinta oscura no se vería.
    val fondo = if (sobrePapel || isSystemInDarkTheme()) Modifier.background(Color(PAPEL), RoundedCornerShape(lado / 5)) else Modifier
    Image(remember(pincel) { pincel.dibujo() }, null, fondo.size(lado).padding(lado / 16))
}

private const val PAPEL = 0xFFF7F5FA

private fun AjustePincel.dibujo(): ImageVector {
    val figura = tipo.figura
    val tinta = Color(color or (0xFF shl 24))
    val borde = SolidColor(Color(DibujoInstrumento.BORDE))
    val trazo = SolidColor(Color(colorVisible))
    val ancho = figura.ancho(parteGrosor)
    return ImageVector.Builder(tipo.name, 48.dp, 48.dp, DibujoInstrumento.LADO, DibujoInstrumento.LADO)
        .addPath(
            addPathNodes(figura.muestra),
            fill = if (ancho == null) trazo else null,
            stroke = if (ancho == null) null else trazo,
            strokeLineWidth = ancho ?: 0f,
            strokeLineCap = if (figura.puntaRedonda) StrokeCap.Round else StrokeCap.Butt,
            strokeLineJoin = StrokeJoin.Round,
        )
        .group(rotate = DibujoInstrumento.GIRO, pivotX = DibujoInstrumento.LADO / 2, pivotY = DibujoInstrumento.LADO / 2) {
            for (parte in figura.partes) addPath(
                addPathNodes(parte.camino),
                fill = if (parte.material == Material.TINTA) SolidColor(tinta) else parte.material.color?.let { SolidColor(Color(it)) },
                stroke = borde,
                strokeLineWidth = DibujoInstrumento.GROSOR_BORDE,
                strokeLineJoin = StrokeJoin.Round,
                strokeLineCap = StrokeCap.Round,
            )
        }
        .build()
}
