package io.github.jgarro123.lasnotas

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.jgarro123.lasnotas.almacen.Enlace
import io.github.jgarro123.lasnotas.almacen.EnlaceInterno
import io.github.jgarro123.lasnotas.almacen.Texto

/** Lo que se puede hacer con lo elegido en la hoja. [VistaOpciones] lo pone a su lado. */
@Composable
fun Opciones(mando: Mando) {
    val pagina = mando.pagina
    if (pagina.hoja == null) return
    // Con un dedo se elige una imagen o un texto sin soltar el pincel.
    if (pagina.objetoElegido != null) return OpcionesObjetos(mando)
    when (pagina.herramienta) {
        Herramienta.LAZO -> OpcionesLazo(pagina)
        Herramienta.OBJETOS -> OpcionesObjetos(mando)
        Herramienta.ENLACE -> Pildora {
            Text(if (pagina.ajustes.enlace.icono) "Toca para poner un icono" else "Rodea la zona con el lápiz",
                Modifier.padding(start = 8.dp), style = MaterialTheme.typography.bodyMedium)
            TextButton({ mando.alternar(Panel.ENLACE, pagina.ancla) }) { Text("Ajustes") }
            TextButton({ pagina.herramienta = Herramienta.LAPIZ }) { Text("Listo") }
        }
        else -> Unit
    }
}

@Composable
private fun Pildora(contenido: @Composable RowScope.() -> Unit) = Surface(shape = CircleShape, shadowElevation = 4.dp) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically, content = contenido)
}

@Composable
private fun OpcionesLazo(pagina: Pagina) {
    val seleccion = pagina.seleccion
    val trazos = seleccion.trazos
    if (trazos.isEmpty()) {
        if (seleccion.hayCopia) Pildora {
            if (seleccion.esperandoSitio) Text(if (seleccion.hojaDelCorte != null) "Toca a dónde quieres llevarlo" else "Toca donde quieras pegar", Modifier.padding(start = 8.dp))
            TextButton(seleccion::pegar) { Text("Pegar") }
            if (seleccion.esperandoSitio) BotonIcono(Iconos.Quitar, "No pegar") { seleccion.noEsperar() }
        }
        return
    }
    var eligiendoColor by remember { mutableStateOf(false) }
    Pildora {
        val color = remember(trazos) { trazos.map { it.pincel.color }.distinct().singleOrNull() }
        Muestra("Cambiar el color", color ?: trazos.first().pincel.color, elegida = false) { eligiendoColor = true }
        BotonIcono(Iconos.Duplicar, "Duplicar") { seleccion.duplicar() }
        BotonIcono(Iconos.Copiar, "Copiar") { seleccion.copiar() }
        BotonIcono(Iconos.Cortar, "Cortar") { seleccion.cortar() }
        if (seleccion.hayCopia) BotonIcono(Iconos.Pegar, "Pegar") { seleccion.pegar() }
        BotonIcono(Iconos.Borrar, "Borrar", tinta = MaterialTheme.colorScheme.error) { seleccion.borrar() }
    }
    if (eligiendoColor) SelectorColor(trazos.first().pincel.color, { eligiendoColor = false }, seleccion::colorear)
}

@Composable
private fun OpcionesObjetos(mando: Mando) {
    val pagina = mando.pagina
    var eligiendoColor by remember(pagina.objetoElegido) { mutableStateOf(false) }
    val hay = key(pagina.revision) { pagina.objetos.size } // no son estado de Compose: se releen con cada cambio
    val elegido = pagina.elegido
    if (elegido == null) {
        if (pagina.herramienta != Herramienta.OBJETOS) return // se deshizo: ya no está
        val imagen = pagina.utilObjetos == Util.IMAGEN
        Pildora {
            TextButton(mando::anadir) { Text(if (imagen) "Añadir imagen" else "Añadir texto") }
            if (hay > 0) Text("o toca lo que quieras mover", Modifier.padding(end = 8.dp), style = MaterialTheme.typography.bodySmall)
        }
        return
    }
    val texto = elegido.contenido as? Texto
    var tamano by remember(elegido) { mutableStateOf<Float?>(null) }
    tamano?.let { lado ->
        AlertDialog(onDismissRequest = { tamano = null }, title = { Text("Tamaño del icono") },
            text = { TamanoIcono(lado, { tamano = it }) },
            confirmButton = { TextButton({
                val marco = elegido.marco ?: return@TextButton
                val zona = pagina.hoja?.zona ?: return@TextButton
                pagina.cambiarObjeto(elegido, elegido.con(zona.meter(marco.copy(ancho = lado, alto = lado))))
                tamano = null
            }) { Text("Guardar") } },
            dismissButton = { TextButton({ tamano = null }) { Text("Cancelar") } })
    }
    Pildora {
        // También para quien escribe con el dedo: así, tocar la etiqueta no la sigue.
        (elegido.contenido as? EnlaceInterno)?.let { enlace ->
            val hoja = pagina.hoja ?: return@let
            val marco = elegido.marco ?: return@let
            TextButton({
                val salto = Salto(Extremo(hoja.paginaId, elegido.id), Extremo(enlace.destino, zona = enlace.vuelta), marco, enlace)
                mando.libreta.seguirZona(salto, pagina)
            }) { Text("Ir a ${pagina.conexiones.biblioteca.nombrePagina(enlace.destino)}") }
            if (!elegido.bloqueado && enlace.icono) TextButton({ tamano = marco.ancho }) { Text("Tamaño") }
            if (!elegido.bloqueado) TextButton({ pagina.edicionEnlace = EdicionEnlace(hoja.paginaId, marco, elegido, pagina.ajustes.enlace) }) { Text("Cambiar destino") }
        }
        (elegido.contenido as? Enlace)?.let { enlace ->
            TextButton({ mando.libreta.seguirEnlace(enlace, pagina) }) { Text("Ir al libro") }
            if (!elegido.bloqueado) TextButton({ pagina.cambiarForma(elegido) }) { Text(if (enlace.esCuadro) "Mostrar cita" else "Hacer cuadrito") }
        }
        if (texto != null) {
            BotonIcono(Iconos.Editar, "Editar el texto") { pagina.editandoTexto = true }
            BotonIcono(Iconos.Menos, "Letra menor") { pagina.cambiarTexto(elegido, texto.conTamano(1 / 1.15f)) }
            BotonIcono(Iconos.Agregar, "Letra mayor") { pagina.cambiarTexto(elegido, texto.conTamano(1.15f)) }
            Muestra("Cambiar el color", texto.color, elegida = false) { eligiendoColor = true }
        }
        if (hay > 1) BotonIcono(Iconos.AlFrente, "Traer al frente") { pagina.traerAlFrente(elegido) }
        BotonIcono(Iconos.Borrar, "Borrar", tinta = MaterialTheme.colorScheme.error) { pagina.borrarObjeto(elegido) }
    }
    if (eligiendoColor && texto != null) {
        SelectorColor(texto.color, { eligiendoColor = false }) { pagina.cambiarTexto(elegido, texto.copy(color = it)) }
    }
}
