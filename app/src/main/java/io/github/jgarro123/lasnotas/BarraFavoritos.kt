package io.github.jgarro123.lasnotas

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Cambia algo de la barra flotante, como su sitio o si está plegada. */
fun Pagina.cambiarFavoritos(cambio: AjustesFavoritos.() -> AjustesFavoritos) {
    ajustes = ajustes.copy(favoritos = ajustes.favoritos.cambio())
}

fun Pagina.usarFavorito(favorito: AjustePincel) {
    estuche = estuche.usarFavorito(favorito)
    herramienta = Herramienta.LAPIZ
}

/**
 * Los instrumentos guardados, a un toque, flotando sobre la hoja. El asa va siempre primero:
 * [VistaFavoritos] cuenta con eso para arrastrarla. Solo se recompone al cambiar de instrumento o de ajustes.
 */
@Composable
fun BarraFavoritos(pagina: Pagina) {
    val estuche = pagina.estuche
    // El pincel se prepara al elegirlo, fuera del hilo de la interfaz: el primer trazo no espera. Va aquí
    // porque esto sigue activo con la barra oculta, sin opciones abiertas y en pantalla completa.
    LaunchedEffect(estuche.actual.tipo, estuche.actual.rasgos) { withContext(Dispatchers.Default) { estuche.actual.aBrush() } }

    val ajustes = pagina.ajustes.favoritos
    if (pagina.hoja == null || !ajustes.visible) return
    var ordenando by remember { mutableStateOf(false) }

    @Composable
    fun asa() {
        if (ajustes.plegada) {
            BotonFigurita(estuche.actual, "Desplegar favoritos", null) { pagina.cambiarFavoritos { copy(plegada = false) } }
        } else {
            BotonIcono(Iconos.Asa, "Plegar favoritos. Arrastra para mover la barra") { pagina.cambiarFavoritos { copy(plegada = true) } }
        }
    }

    @Composable
    fun lista() = estuche.favoritos.forEach { favorito ->
        BotonFavorito(favorito, estuche, pagina.herramienta == Herramienta.LAPIZ && favorito == estuche.actual) { pagina.usarFavorito(favorito) }
    }

    @Composable
    fun final() {
        BotonIcono(Iconos.Agregar, "Guardar en favoritos: ${estuche.nombreDe(estuche.actual)}", activo = !estuche.actualEsFavorito) {
            pagina.estuche = estuche.alternarFavorito()
        }
        MenuFavoritos(pagina) { ordenando = true }
    }

    Surface(shape = MaterialTheme.shapes.large, tonalElevation = 3.dp, shadowElevation = 4.dp) {
        val desplazamiento = rememberScrollState()
        if (ajustes.horizontal) {
            Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                asa()
                if (!ajustes.plegada) {
                    Row(Modifier.weight(1f, fill = false).horizontalScroll(desplazamiento)) { lista() }
                    final()
                }
            }
        } else {
            Column(Modifier.padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                asa()
                if (!ajustes.plegada) {
                    Column(Modifier.weight(1f, fill = false).verticalScroll(desplazamiento)) { lista() }
                    final()
                }
            }
        }
    }
    if (ordenando) DialogoFavoritos(estuche, { ordenando = false }) { pagina.estuche = pagina.estuche.conFavoritos(it) }
}

@Composable
private fun MenuFavoritos(pagina: Pagina, ordenar: () -> Unit) = Box {
    var abierto by remember { mutableStateOf(false) }
    val ajustes = pagina.ajustes.favoritos
    BotonIcono(Iconos.Mas, "Opciones de favoritos") { abierto = true }
    DropdownMenu(abierto, { abierto = false }) {
        @Composable
        fun opcion(texto: String, activa: Boolean = true, accion: () -> Unit) = DropdownMenuItem({ Text(texto) }, {
            abierto = false
            accion()
        }, enabled = activa)
        opcion("Ordenar y quitar", pagina.estuche.favoritos.isNotEmpty(), ordenar)
        opcion(if (ajustes.horizontal) "Poner en vertical" else "Poner en horizontal") { pagina.cambiarFavoritos { copy(horizontal = !horizontal) } }
        // Lo mismo que arrastrarla, para quien no puede.
        opcion("Pasar al otro lado") { pagina.cambiarFavoritos { copy(x = 1 - x) } }
        opcion("Ocultar la barra") { pagina.cambiarFavoritos { copy(visible = false) } }
    }
}

/** Nada cambia hasta tocar «Listo»: quitar uno por error no obliga a volver a crearlo. */
@Composable
private fun DialogoFavoritos(estuche: Estuche, cerrar: () -> Unit, guardar: (List<AjustePincel>) -> Unit) {
    var lista by remember { mutableStateOf(estuche.favoritos) }
    AlertDialog(
        onDismissRequest = cerrar,
        title = { Text("Favoritos") },
        text = {
            if (lista.isEmpty()) Text("No queda ninguno. Con «+» puedes guardar el instrumento que estés usando.")
            Column(Modifier.verticalScroll(rememberScrollState())) {
                lista.forEachIndexed { i, favorito ->
                    val nombre = estuche.nombreDe(favorito)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Figurita(favorito, 36.dp)
                        Text(nombre, Modifier.weight(1f).padding(horizontal = 12.dp))
                        BotonIcono(Iconos.Plegar, "Subir $nombre", i > 0) { lista = lista.conMovido(i, i - 1) }
                        BotonIcono(Iconos.Bajar, "Bajar $nombre", i < lista.lastIndex) { lista = lista.conMovido(i, i + 1) }
                        BotonIcono(Iconos.Quitar, "Quitar $nombre") { lista = lista - favorito }
                    }
                }
            }
        },
        confirmButton = {
            TextButton({
                cerrar()
                guardar(lista)
            }) { Text("Listo") }
        },
        dismissButton = { TextButton(cerrar) { Text("Cancelar") } },
    )
}
