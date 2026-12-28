package io.github.jgarro123.lasnotas

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Los iconos de las barras, dibujados aquí con una línea fina sobre una cuadrícula de 24. */
object Iconos {
    val Atras = icono("Atras", "M15 5 L8 12 L15 19")
    val Siguiente = icono("Siguiente", "M9 5 L16 12 L9 19")
    val Subir = icono("Subir", "M5 15 L12 8 L19 15")
    val Carpeta = icono("Carpeta", "M3 5 H10 L12 7 H21 V19 H3 Z M3 10 H21")
    val Bajar = icono("Bajar", "M5 9 L12 16 L19 9")
    val Deshacer = icono("Deshacer", "M8 5 L3.5 9.5 L8 14 M3.5 9.5 H14.5 C18 9.5 20.5 11.8 20.5 14.8 C20.5 17.8 18 20 14.5 20 H8")
    val Rehacer = icono("Rehacer", "M16 5 L20.5 9.5 L16 14 M20.5 9.5 H9.5 C6 9.5 3.5 11.8 3.5 14.8 C3.5 17.8 6 20 9.5 20 H16")
    val Lazo = icono(
        "Lazo",
        "M12 4 C17 4 21 6.5 21 10 C21 13.5 17 16 12 16 C7 16 3 13.5 3 10 C3 6.5 7 4 12 4 Z M7 15.5 C5 17.5 7 19 9 18 C11 17 10.5 20 8 21",
    )
    val Imagen = icono("Imagen", "M5.5 4.5 H18.5 C19.6 4.5 20.5 5.4 20.5 6.5 V17.5 C20.5 18.6 19.6 19.5 18.5 19.5 H5.5 C4.4 19.5 3.5 18.6 3.5 17.5 V6.5 C3.5 5.4 4.4 4.5 5.5 4.5 Z M3.5 16 L8.5 11 L13 15.5 L16 12.5 L20.5 17 M15.5 8.7 V8.71")
    val Texto = icono("Texto", "M5 8 V5 H19 V8 M12 5 V19 M9 19 H15")
    val Enlace = icono(
        "Enlace",
        "M9 15 L15 9 M8 11 L4.5 14.5 C1 18 6 23 9.5 19.5 L13 16 M11 8 L14.5 4.5 C18 1 23 6 19.5 9.5 L16 13",
    )
    val Hoja = icono("Hoja", "M5 3.5 H19 V20.5 H5 Z M8 7.5 H16 M8 11 H16 M8 14.5 H16 V17.5 H8 Z M12 14.5 V17.5")
    val Ampliar = icono("Ampliar", "M4 4 H12.5 V20 H4 Z M12.5 4 H15 M18 4 H20 V6.5 M20 10 V14 M20 17.5 V20 H18 M15 20 H12.5 M15 12 H17.8")
    val NuevaPagina = icono("NuevaPagina", "M14 3.5 H6 V20.5 H18.5 V8 Z M14 3.5 V8 H18.5 M12.2 11.5 V17 M9.5 14.2 H15")
    val OrganizarPaginas = icono("OrganizarPaginas", "M4 3 H10 V11 H4 Z M14 3 H20 V11 H14 Z M4 15 H10 V21 H4 Z M13 18 H21 M18 15 L21 18 L18 21")
    val Candado = icono("Candado", "M5 10.5 H19 V20 H5 Z M8 10.5 V8 C8 5.5 9.7 4 12 4 C14.3 4 16 5.5 16 8 V10.5 M12 14.5 V16")
    val Dedo = icono(
        "Dedo",
        "M9 13.5 V5.5 C9 4.4 9.8 3.6 10.8 3.6 C11.8 3.6 12.6 4.4 12.6 5.5 V11 M12.6 11 C12.6 9 16 9 16 11.2 M16 11.5 C16 9.8 19 10 19 12.2 V15.5 C19 18.6 17 20.5 14 20.5 C11.3 20.5 10 19.5 8.6 17.4 L5.6 13.4 C4.6 11.8 6.6 10.4 7.8 11.8 L9 13.5",
    )
    val Exportar = icono("Exportar", "M12 14.5 V3.5 M8 7 L12 3.5 L16 7 M8 10.5 H5 V20.5 H19 V10.5 H16")
    val InsertarPdf = icono("InsertarPdf", "M10 9 V3.5 H15.5 L20 8 V20.5 H10 V17 M15.5 3.5 V8 H20 M3.5 13 H15 M11.5 9.5 L15 13 L11.5 16.5")
    val Hecho = icono("Hecho", "M5 12.5 L10 17.5 L19 7", grosor = 2.4f)
    val PantallaCompleta = icono("PantallaCompleta", "M4 9 V4 H9 M15 4 H20 V9 M20 15 V20 H15 M9 20 H4 V15")
    val SalirPantallaCompleta = icono("SalirPantallaCompleta", "M9 4 V9 H4 M15 4 V9 H20 M9 20 V15 H4 M15 20 V15 H20")
    val Mas = icono("Mas", "M12 5 V5.01 M12 12 V12.01 M12 19 V19.01", grosor = 2.8f)
    val Tuerca = icono(
        "Tuerca",
        "M10.4 5.6 L10.6 3.1 L13.4 3.1 L13.6 5.6 L15.4 6.3 L17.3 4.7 L19.3 6.7 L17.7 8.6 L18.4 10.4 L20.9 10.6 L20.9 13.4 L18.4 13.6 L17.7 15.4 L19.3 17.3 L17.3 19.3 L15.4 17.7 L13.6 18.4 L13.4 20.9 L10.6 20.9 L10.4 18.4 L8.6 17.7 L6.7 19.3 L4.7 17.3 L6.3 15.4 L5.6 13.6 L3.1 13.4 L3.1 10.6 L5.6 10.4 L6.3 8.6 L4.7 6.7 L6.7 4.7 L8.6 6.3 Z M12 9 C13.7 9 15 10.3 15 12 C15 13.7 13.7 15 12 15 C10.3 15 9 13.7 9 12 C9 10.3 10.3 9 12 9 Z",
    )
    val Estrella = icono("Estrella", ESTRELLA)
    val EstrellaPuesta = icono("EstrellaPuesta", ESTRELLA, rellena = true)
    val Agregar = icono("Agregar", "M12 5 V19 M5 12 H19")
    val Quitar = icono("Quitar", "M6 6 L18 18 M18 6 L6 18")
    val Menos = icono("Menos", "M5 12 H19")
    val Duplicar = icono("Duplicar", "M4 4 H20 V20 H4 Z M12 8 V16 M8 12 H16")
    val Copiar = icono("Copiar", "M8.5 8.5 H20 V20 H8.5 Z M15.5 8.5 V4 H4 V15.5 H8.5")
    val Pegar = icono("Pegar", "M9 5 H5.5 V20.5 H18.5 V5 H15 M9 3.5 H15 V7 H9 Z")
    val Cortar = icono("Cortar", "M8 8 L20 17 M8 16 L20 7 M6 4 C7.7 4 9 5.3 9 7 C9 8.7 7.7 10 6 10 C4.3 10 3 8.7 3 7 C3 5.3 4.3 4 6 4 Z M6 14 C7.7 14 9 15.3 9 17 C9 18.7 7.7 20 6 20 C4.3 20 3 18.7 3 17 C3 15.3 4.3 14 6 14 Z")
    val Borrar = icono("Borrar", "M4 6.5 H20 M9 6.5 V3.8 H15 V6.5 M6 6.5 L6.8 20.3 H17.2 L18 6.5 M10.2 10.5 V16.5 M13.8 10.5 V16.5")
    val AlFrente = icono("AlFrente", "M12 3.5 L20.5 8 L12 12.5 L3.5 8 Z M3.5 12 L12 16.5 L20.5 12 M3.5 16 L12 20.5 L20.5 16")
    val Editar = icono("Editar", "M4 20 L5 15 L16 4 L20 8 L9 19 Z M13.5 6.5 L17.5 10.5")

    private const val ESTRELLA = "M12 3.6 L14.6 9 L20.5 9.8 L16.2 13.9 L17.3 19.8 L12 16.9 L6.7 19.8 L7.8 13.9 L3.5 9.8 L9.4 9 Z"

    private fun icono(nombre: String, lineas: String, grosor: Float = 1.4f, rellena: Boolean = false) =
        ImageVector.Builder(nombre, 24.dp, 24.dp, 24f, 24f).addPath(
            addPathNodes(lineas),
            fill = if (rellena) SolidColor(Color.Black) else null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = grosor,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ).build()
}
