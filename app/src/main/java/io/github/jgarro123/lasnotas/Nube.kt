package io.github.jgarro123.lasnotas

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Cambia algo de la nube, como su sitio o si está plegada. */
fun Pagina.cambiarFavoritos(cambio: AjustesFavoritos.() -> AjustesFavoritos) {
    ajustes = ajustes.copy(favoritos = ajustes.favoritos.cambio())
}

/** Lo que mide la nube a lo estrecho. */
private val GRUESO = 54.dp

/** El número del grosor: solo en el pincel elegido o, si es true, en todos los de la nube. */
private const val MEDIDA_EN_TODOS = false

/**
 * La nube: lo que el usuario marcó con la estrella, a un toque, flotando sobre la hoja. Aquí no se configura
 * nada. El asa va siempre primero: [VistaFavoritos] cuenta con eso para arrastrarla. Solo se recompone al
 * cambiar de herramienta o de ajustes.
 */
@Composable
fun Nube(mando: Mando) {
    val pagina = mando.pagina
    val estuche = pagina.estuche
    // El pincel se prepara al elegirlo, fuera del hilo de la interfaz: el primer trazo no espera. Va aquí
    // porque esto sigue activo con la nube oculta y en pantalla completa.
    LaunchedEffect(estuche.actual.tipo, estuche.actual.rasgos) {
        withContext(Dispatchers.Default) { estuche.actual.aBrush() }
    }

    val ajustes = pagina.ajustes.favoritos
    if (pagina.hoja == null || !ajustes.visible || estuche.favoritos.isEmpty()) return
    val escribe = pagina.herramienta == Herramienta.LAPIZ
    val medidaActual = medidaDe(estuche.actual.grosor)
    val giro = if (ajustes.horizontal) 0f else if (ajustes.x < 0.5f) 90f else -90f

    @Composable
    fun asa() {
        val alTocar = { pagina.cambiarFavoritos { copy(plegada = !plegada) } }
        if (ajustes.plegada) BotonInstrumento(
            estuche.actual.tipo, estuche.actual.color, "Desplegar mi nube. ${estuche.actual.tipo.nombre}, grosor $medidaActual", null, giro, GRUESO,
            medida = medidaActual,
        ) { alTocar() }
        else Box(
            Modifier.size(BOTON).clickable(role = Role.Button, onClick = alTocar)
                .semantics { contentDescription = "Plegar mi nube. Arrastra para moverla" },
            contentAlignment = Alignment.Center,
        ) {
            val largo = if (ajustes.horizontal) Modifier.size(4.dp, 22.dp) else Modifier.size(22.dp, 4.dp)
            Box(largo.background(MaterialTheme.colorScheme.outline, CircleShape))
            // Se escribe con uno que no está en la nube, por ejemplo tras cambiarle el grosor a un favorito.
            if (escribe && !estuche.actualEsFavorito) Medida(medidaActual, estuche.actual.color, Modifier.align(Alignment.BottomCenter))
        }
    }

    @Composable
    fun lista() = estuche.favoritos.forEach { favorito ->
        val nombre = estuche.nombreDe(favorito)
        when (favorito) {
            is AjustePincel -> {
                val elegido = escribe && favorito == estuche.actual
                val medida = medidaDe(favorito.grosor)
                // Uno propio se llama como quiso el usuario, sin su grosor.
                val completo = if (nombre.endsWith(medida)) nombre else "$nombre, grosor $medida"
                BotonInstrumento(
                    favorito.tipo, favorito.color, completo, elegido, giro, GRUESO, medida = medida.takeIf { elegido || MEDIDA_EN_TODOS },
                ) { mando.usar(favorito) }
            }
            is Tinta -> Muestra(nombre, favorito.color, elegida = false) { mando.usar(favorito) }
            is Util -> BotonUtil(mando, favorito, giro, GRUESO) { mando.usar(favorito, it) }
        }
    }

    Surface(shape = CircleShape, shadowElevation = 4.dp) {
        val desplazamiento = rememberScrollState()
        if (ajustes.horizontal) {
            Row(Modifier.padding(end = if (ajustes.plegada) 0.dp else 14.dp), verticalAlignment = Alignment.CenterVertically) {
                asa()
                if (!ajustes.plegada) Row(Modifier.weight(1f, fill = false).horizontalScroll(desplazamiento), verticalAlignment = Alignment.CenterVertically) { lista() }
            }
        } else {
            Column(Modifier.padding(bottom = if (ajustes.plegada) 0.dp else 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                asa()
                if (!ajustes.plegada) Column(Modifier.weight(1f, fill = false).verticalScroll(desplazamiento), horizontalAlignment = Alignment.CenterHorizontally) { lista() }
            }
        }
    }
}

/** El dibujo de un favorito, sin nombre. [color]: el del pincel elegido. */
@Composable
internal fun CaraFavorito(favorito: Favorito, color: Int) = Box(Modifier.size(36.dp, 44.dp).clipToBounds(), contentAlignment = Alignment.Center) {
    when (favorito) {
        is AjustePincel -> Instrumento(favorito.tipo, favorito.color)
        is Tinta -> Gota(favorito.color)
        is Util -> CaraUtil(favorito, color)
    }
}

/** Nada cambia hasta tocar «Listo»: quitar uno por error no obliga a volver a crearlo. */
@Composable
fun DialogoFavoritos(estuche: Estuche, cerrar: () -> Unit, guardar: (List<Favorito>) -> Unit) {
    var lista by remember { mutableStateOf(estuche.favoritos) }
    AlertDialog(
        onDismissRequest = cerrar,
        title = { Text("Ordenar mi nube") },
        text = {
            if (lista.isEmpty()) Text("No queda nada. Con la estrella puedes volver a poner lo que quieras.")
            Column(Modifier.verticalScroll(rememberScrollState())) {
                lista.forEachIndexed { i, favorito ->
                    val nombre = estuche.nombreDe(favorito)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CaraFavorito(favorito, estuche.actual.color)
                        Text(nombre, Modifier.weight(1f).padding(horizontal = 12.dp))
                        BotonIcono(Iconos.Subir, "Subir $nombre", i > 0) { lista = lista.conMovido(i, i - 1) }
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
