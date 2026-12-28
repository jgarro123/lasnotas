package io.github.jgarro123.lasnotas

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import io.github.jgarro123.lasnotas.almacen.Enlace
import io.github.jgarro123.lasnotas.almacen.Cuadrito
import io.github.jgarro123.lasnotas.almacen.EnlaceInterno
import io.github.jgarro123.lasnotas.almacen.Imagen
import io.github.jgarro123.lasnotas.almacen.Objeto
import io.github.jgarro123.lasnotas.almacen.Texto

/** Lo que se puede hacer con lo elegido en la hoja. [VistaOpciones] lo pone a su lado. */
@Composable
fun Opciones(mando: Mando) {
    val pagina = mando.pagina
    if (pagina.hoja == null) return
    if (pagina.imagenes.esperando) return Pildora {
        val cortada = pagina.imagenes.hojaDelCorte != null
        Text(if (cortada) "Toca donde quieras mover la imagen" else "Toca donde quieras pegar la imagen",
            Modifier.padding(start = 8.dp), style = MaterialTheme.typography.bodyMedium)
        AccionImagen(Iconos.Pegar, "Pegar") { pagina.imagenes.pegar() }
        TextButton(pagina.imagenes::cancelar) { Text("Cancelar") }
    }
    if (pagina.colocandoCuadrito != null) return Pildora {
        Text("Toca con el lápiz donde quieras el cuadrito", Modifier.padding(start = 8.dp), style = MaterialTheme.typography.bodyMedium)
        TextButton(pagina::cancelarCuadrito) { Text("Cancelar") }
    }
    // Con un dedo se elige una imagen o un texto sin soltar el pincel.
    if (pagina.objetoElegido != null) return OpcionesObjetos(mando)
    when (pagina.herramienta) {
        Herramienta.LAZO -> OpcionesLazo(pagina)
        Herramienta.OBJETOS -> OpcionesObjetos(mando)
        Herramienta.ENLACE -> if (pagina.propuestaEnlace?.paginaId == pagina.hoja?.paginaId) {
            ConfirmarMarca(pagina, confirmar = pagina::confirmarOrigen)
        } else Pildora {
            Text(if (pagina.ajustes.enlace.icono) "Toca para poner un icono" else "Arrastra entre dos esquinas",
                Modifier.padding(start = 8.dp), style = MaterialTheme.typography.bodyMedium)
            TextButton({ mando.alternar(Panel.ENLACE, pagina.ancla) }) { Text("Ajustes") }
            TextButton({ pagina.herramienta = Herramienta.LAPIZ }) { Text("Salir") }
        }
        else -> Unit
    }
}

@Composable
internal fun ConfirmarMarca(pagina: Pagina, confirmar: () -> Unit, ir: (() -> Unit)? = null, activo: Boolean = true) {
    Pildora {
        BotonIcono(Iconos.Quitar, "Descartar marca") { pagina.propuestaEnlace = null }
        if (ir != null) TextButton(ir, enabled = activo) { Text("Listo e ir") }
        Button(confirmar, enabled = activo) { Text("Listo") }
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
            if (imagen && pagina.imagenes.hayCopia) AccionImagen(Iconos.Pegar, "Pegar") { pagina.imagenes.pegar() }
            if (hay > 0) Text("o toca lo que quieras mover", Modifier.padding(end = 8.dp), style = MaterialTheme.typography.bodySmall)
        }
        return
    }
    val texto = elegido.contenido as? Texto
    var tamano by remember(elegido) { mutableStateOf<Float?>(null) }
    var estilo by remember(elegido) { mutableStateOf(false) }
    if (estilo) CambiarEstilo(pagina, elegido) { estilo = false }
    tamano?.let { lado ->
        AlertDialog(onDismissRequest = { tamano = null }, title = { Text("Tamaño del icono") },
            text = {
                Column {
                    TamanoIcono(lado, { tamano = it })
                    if (lado <= 3f) Text("Se verá como un punto. Amplía la hoja para verlo mejor.", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton({
                val marco = elegido.marco ?: return@TextButton
                val zona = pagina.hoja?.zona ?: return@TextButton
                val nuevo = marco.copy(ancho = lado, alto = lado)
                pagina.cambiarObjeto(elegido, elegido.con(zona.meter(nuevo)))
                tamano = null
            }) { Text("Guardar") } },
            dismissButton = { TextButton({ tamano = null }) { Text("Cancelar") } })
    }
    Pildora {
        if (elegido.contenido is Imagen) {
            val imagenes = pagina.imagenes
            AccionImagen(Iconos.Candado, if (elegido.bloqueado) "Desbloquear" else "Bloquear") { imagenes.alternarBloqueo() }
            AccionImagen(Iconos.Copiar, "Copiar") { imagenes.copiar() }
            AccionImagen(Iconos.Cortar, "Cortar", activa = !elegido.bloqueado) { imagenes.copiar(cortar = true) }
            AccionImagen(Iconos.Duplicar, "Duplicar") { imagenes.duplicar() }
            if (imagenes.hayCopia) BotonIcono(Iconos.Pegar, "Pegar imagen") { imagenes.pegar() }
        }
        // También para quien escribe con el dedo: así, tocar la etiqueta no la sigue.
        (elegido.contenido as? EnlaceInterno)?.let { enlace ->
            val hoja = pagina.hoja ?: return@let
            val marco = elegido.marco ?: return@let
            TextButton({
                val salto = Salto(Extremo(hoja.paginaId, elegido.id), Extremo(enlace.destino, zona = enlace.vuelta), marco, enlace)
                mando.libreta.seguirZona(salto, pagina)
            }) { Text("Ir a ${pagina.conexiones.biblioteca.nombrePagina(enlace.destino)}") }
            if (!elegido.bloqueado && enlace.icono) TextButton({ tamano = marco.ancho }) { Text("Tamaño") }
            if (!elegido.bloqueado) TextButton({ estilo = true }) { Text("Estilo") }
            if (!elegido.bloqueado) TextButton({ pagina.edicionEnlace = EdicionEnlace(hoja.paginaId, marco, elegido, pagina.ajustes.enlace) }) { Text("Cambiar destino") }
        }
        (elegido.contenido as? Enlace)?.let { enlace ->
            TextButton({ mando.libreta.seguirEnlace(enlace, pagina) }) { Text("Ir al libro") }
            if (!elegido.bloqueado) {
                if (enlace.esCuadro) {
                    TamanoCuadrito(pagina, elegido)
                    TextButton({ pagina.cambiarForma(elegido) }) { Text("Mostrar cita") }
                } else {
                    TextButton({ pagina.empezarCuadrito(elegido) }) { Text("Hacer cuadrito") }
                }
            }
        }
        if (texto != null) {
            BotonIcono(Iconos.Editar, "Editar el texto") { pagina.editandoTexto = true }
            BotonIcono(Iconos.Menos, "Letra menor") { pagina.cambiarTexto(elegido, texto.conTamano(1 / 1.15f)) }
            BotonIcono(Iconos.Agregar, "Letra mayor") { pagina.cambiarTexto(elegido, texto.conTamano(1.15f)) }
            Muestra("Cambiar el color", texto.color, elegida = false) { eligiendoColor = true }
        }
        if (hay > 1) BotonIcono(Iconos.AlFrente, "Traer al frente", activo = !elegido.bloqueado) { pagina.traerAlFrente(elegido) }
        BotonIcono(Iconos.Borrar, "Borrar", activo = !elegido.bloqueado, tinta = MaterialTheme.colorScheme.error) { pagina.borrarObjeto(elegido) }
    }
    if (eligiendoColor && texto != null) {
        SelectorColor(texto.color, { eligiendoColor = false }) { pagina.cambiarTexto(elegido, texto.copy(color = it)) }
    }
}

@Composable
private fun AccionImagen(icono: ImageVector, nombre: String, activa: Boolean = true, alTocar: () -> Unit) {
    TextButton(alTocar, enabled = activa) {
        Icon(icono, contentDescription = null)
        Text(nombre, Modifier.padding(start = 4.dp))
    }
}

@Composable
private fun TamanoCuadrito(pagina: Pagina, cuadro: Objeto) {
    val lado = pagina.marcoVisible(cuadro)?.ancho ?: return
    DisposableEffect(pagina, cuadro) {
        onDispose { pagina.terminarLado(cuadro, guardar = false) }
    }
    Box(Modifier.width(300.dp)) {
        TamanoIcono(lado, { pagina.probarLado(cuadro, it) }, { pagina.terminarLado(cuadro, guardar = true) },
            minimo = Cuadrito.MINIMO)
    }
}
