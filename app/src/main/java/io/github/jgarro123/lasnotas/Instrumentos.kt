package io.github.jgarro123.lasnotas

import android.content.res.Resources
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

/** El dibujo de un instrumento, de pie y con la punta arriba. [tinta] es la parte que toma el color. */
private class Lamina(val cuerpo: Int, val tinta: Int?)

private val borrador = Lamina(R.drawable.pincel_borrador, null)

private val TipoPincel.lamina
    get() = when (this) {
        TipoPincel.PLUMA -> Lamina(R.drawable.pincel_pluma, R.drawable.pincel_pluma_tinta)
        TipoPincel.MARCADOR -> Lamina(R.drawable.pincel_marcador, R.drawable.pincel_marcador_tinta)
        TipoPincel.RESALTADOR -> Lamina(R.drawable.pincel_resaltador, R.drawable.pincel_resaltador_tinta)
        TipoPincel.DISCONTINUA -> Lamina(R.drawable.pincel_discontinua, R.drawable.pincel_discontinua_tinta)
        TipoPincel.CALIGRAFICA -> Lamina(R.drawable.pincel_caligrafica, R.drawable.pincel_caligrafica_tinta)
        TipoPincel.BOLIGRAFO -> Lamina(R.drawable.pincel_boligrafo, R.drawable.pincel_boligrafo_tinta)
        TipoPincel.GRAFITO -> Lamina(R.drawable.pincel_grafito, R.drawable.pincel_grafito_tinta)
    }

/** Se leen una vez: son quince imágenes pequeñas que se repiten en la barra, la nube y los paneles. */
private val leidas = HashMap<Int, ImageBitmap>()
private fun imagen(recursos: Resources, id: Int) = leidas.getOrPut(id) { ImageBitmap.imageResource(recursos, id) }

val MEDIDA_INSTRUMENTO = DpSize(20.dp, 64.dp)

/** Un pincel con su color o, sin [tipo], el borrador. Es un adorno: el nombre lo pone quien lo usa. */
@Composable
fun Instrumento(tipo: TipoPincel?, color: Int, modifier: Modifier = Modifier) {
    val recursos = LocalResources.current
    val lamina = tipo?.lamina ?: borrador
    val cuerpo = imagen(recursos, lamina.cuerpo)
    val tinta = lamina.tinta?.let { imagen(recursos, it) }
    Canvas(modifier.size(MEDIDA_INSTRUMENTO)) {
        val medida = IntSize(size.width.toInt(), size.height.toInt())
        // El cuerpo lleva las sombras y va encima de la tinta.
        if (tinta != null) drawImage(tinta, dstSize = medida, colorFilter = ColorFilter.tint(Color(opaco(color))), filterQuality = FilterQuality.Medium)
        drawImage(cuerpo, dstSize = medida, filterQuality = FilterQuality.Medium)
    }
}
