package io.github.jgarro123.lasnotas

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Los iconos de la barra, dibujados aquí con líneas sobre una cuadrícula de 24. */
object Iconos {
    val Atras = icono("Atras", "M15 5 L8 12 L15 19")
    val Siguiente = icono("Siguiente", "M9 5 L16 12 L9 19")
    val Lapiz = icono("Lapiz", "M4 20 L5 15 L16 4 L20 8 L9 19 Z M13.5 6.5 L17.5 10.5")
    val Borrador = icono("Borrador", "M8 19 L3.5 14.5 L13.5 4.5 L20 11 L12 19 Z M8.5 9.5 L15 16 M12 19 H20")
    val Lazo = icono(
        "Lazo",
        "M12 4 C17 4 21 6.5 21 10 C21 13.5 17 16 12 16 C7 16 3 13.5 3 10 C3 6.5 7 4 12 4 Z M7 15.5 C5 17.5 7 19 9 18 C11 17 10.5 20 8 21",
    )
    val Imagen = icono("Imagen", "M4 5 H20 V19 H4 Z M4 16 L9 11 L13 15 L16 12 L20 16 M15.5 8.5 V8.51")
    val Deshacer = icono("Deshacer", "M9 5 L4 10 L9 15 M4 10 H14 C17.5 10 20 12 20 14.5 C20 17 17.5 19 14.5 19 H11")
    val Rehacer = icono("Rehacer", "M15 5 L20 10 L15 15 M20 10 H10 C6.5 10 4 12 4 14.5 C4 17 6.5 19 9.5 19 H13")
    val NuevaPagina = icono("NuevaPagina", "M12 4 H5 V20 H18 V13 M18 3 V9 M15 6 H21")
    val Mas = icono("Mas", "M12 5 V5.01 M12 12 V12.01 M12 19 V19.01", grosor = 3.5f)
    val Plegar = icono("Plegar", "M5 15 L12 8 L19 15")
    val Bajar = icono("Bajar", "M5 9 L12 16 L19 9")
    val Agregar = icono("Agregar", "M12 5 V19 M5 12 H19")
    val Quitar = icono("Quitar", "M6 6 L18 18 M18 6 L6 18")
    val Asa = icono("Asa", "M9 6 V6.01 M15 6 V6.01 M9 12 V12.01 M15 12 V12.01 M9 18 V18.01 M15 18 V18.01", grosor = 3f)
    val SalirPantallaCompleta = icono("SalirPantallaCompleta", "M9 4 V9 H4 M15 4 V9 H20 M9 20 V15 H4 M15 20 V15 H20")

    private fun icono(nombre: String, lineas: String, grosor: Float = 1.8f) =
        ImageVector.Builder(nombre, 24.dp, 24.dp, 24f, 24f).addPath(
            addPathNodes(lineas),
            stroke = SolidColor(Color.Black),
            strokeLineWidth = grosor,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ).build()
}
