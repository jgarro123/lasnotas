package io.github.jgarro123.lasnotas

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import io.github.jgarro123.lasnotas.almacen.Lado
import io.github.jgarro123.lasnotas.almacen.Margen

/**
 * Añadir espacio alrededor de la página. Un toque en un lado pone media, entera o nada; para otra medida se arrastra
 * desde él, o se usan − y +. Mientras se arrastra solo cambia este dibujo: la hoja, una vez, al soltar.
 */
@Composable
internal fun PanelAmpliar(mando: Mando) {
    val (pagina, libreta) = mando.pagina to mando.libreta
    val biblioteca = libreta.biblioteca ?: return
    val hoja = pagina.hoja ?: return
    val ficha = biblioteca.paginas[hoja.paginaId]
    val margen = ficha?.let(libreta.tamanos::margenDe) ?: hoja.margen
    var todas by rememberSaveable { mutableStateOf(false) }
    var ultimo by rememberSaveable { mutableStateOf<Lado?>(null) }

    fun poner(lado: Lado, parte: Float) {
        ultimo = lado
        if (todas) libreta.tamanos.ampliarTodas(pagina, lado, parte) else libreta.ampliar(pagina, lado, parte)
    }

    Titulo("Ampliar la página")
    Esquema(margen, hoja.ancho, hoja.alto, ::poner)
    ultimo?.let { lado ->
        val parte = margen.parte(lado, hoja.ancho, hoja.alto)
        val tope = maxOf(margen.tope(lado, hoja.ancho, hoja.alto), parte)
        Row(Modifier.fillMaxWidth(), Arrangement.Center, Alignment.CenterVertically) {
            BotonIcono(Iconos.Menos, "Menos espacio", parte > 0f) { poner(lado, partePorPasos(parte, sube = false, tope)) }
            Text("${lado.nombre}: ${nombreParte(parte).lowercase()}", Modifier.padding(horizontal = 12.dp).semantics { liveRegion = LiveRegionMode.Polite })
            BotonIcono(Iconos.Agregar, "Más espacio", parte < tope - 0.005f) { poner(lado, partePorPasos(parte, sube = true, tope)) }
        }
    }
    Alcance(todas) { todas = it }

    val cambio = libreta.tamanos.cambioCuaderno?.takeIf { it.cuadernoId == pagina.tira.cuadernoId }
    val aviso = if (todas) cambio?.texto else libreta.tamanos.aviso
    if (aviso != null) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(aviso, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium)
            if (todas && cambio?.sePuedeDeshacer == true) TextButton({ libreta.tamanos.deshacerTodas(pagina) }) { Text("Deshacer") }
        }
    }
    // En una hoja sin PDF, el espacio nuevo sigue con el fondo que ya tiene.
    if (hoja.fondo != null) {
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        Text("Fondo del espacio nuevo", Modifier.padding(bottom = 4.dp), style = MaterialTheme.typography.labelLarge)
        val delCuaderno = biblioteca.cuadernos[pagina.tira.cuadernoId]?.papel
        val papel = (if (todas) delCuaderno else null) ?: ficha?.let(biblioteca::papelDe) ?: hoja.papel
        MuestrasFondo(papel, hoja.paginaId, todas, enPdf = true) { mando.ponerFondo(it, todas) }
    }
}

/** La página en pequeño, con sitio para otra igual a cada lado. */
@Composable
private fun Esquema(margen: Margen, ancho: Float, alto: Float, poner: (Lado, Float) -> Unit) {
    // Con el original tan grande como quepa, y sitio para tres a lo ancho y a lo alto.
    val escala = min(ANCHO_ESQUEMA / (3 * ancho), ALTO_ESQUEMA / (3 * alto))
    val w = escala * ancho
    val h = escala * alto
    var tirando by remember { mutableStateOf<Lado?>(null) }
    var parte by remember { mutableFloatStateOf(0f) } // la del lado del que se tira
    var alTope by remember { mutableStateOf(false) }
    val visible = tirando?.let { margen.con(it, parte * if (it.horizontal) ancho else alto) } ?: margen
    // Un margen traído de otro sitio puede pasar de una página: aquí se dibuja hasta donde hay sitio, y la cifra dice cuánto es.
    val zona = Lado.entries.fold(visible) { m, l -> m.con(l, minOf(m[l], if (l.horizontal) ancho else alto)) }.zona(ancho, alto)

    Box(Modifier.fillMaxWidth(), Alignment.Center) {
        Box(Modifier.size(w * 3, h * 3)) {
            Box(
                Modifier.offset(w + escala * zona.izquierda, h + escala * zona.arriba).size(escala * zona.ancho, escala * zona.alto)
                    .background(ESMERALDA.copy(alpha = 0.18f)).border(2.dp, ESMERALDA),
            )
            Box(
                Modifier.offset(w, h).size(w, h).background(MaterialTheme.colorScheme.surface).border(1.dp, MaterialTheme.colorScheme.onSurface),
                Alignment.Center,
            ) { Text("Tu página", fontSize = 12.sp, lineHeight = 14.sp, textAlign = TextAlign.Center) }
            for (lado in Lado.entries) {
                val puesta = margen.parte(lado, ancho, alto)
                val tope = maxOf(margen.tope(lado, ancho, alto), puesta)
                Zona(
                    lado, if (tirando == lado) parte else puesta, tope,
                    sitio = when (lado) {
                        Lado.IZQUIERDA -> Modifier.offset(0.dp, h)
                        Lado.ARRIBA -> Modifier.offset(w, 0.dp)
                        Lado.DERECHA -> Modifier.offset(w * 2, h)
                        Lado.ABAJO -> Modifier.offset(w, h * 2)
                    }.size(w, h),
                    largo = if (lado.horizontal) w else h,
                    tocar = { poner(lado, siguienteParte(puesta, tope)) },
                    tirar = { quiere ->
                        tirando = lado
                        parte = parteArrastrada(quiere, tope)
                        alTope = quiere > tope + 0.02f
                    },
                    soltar = {
                        val final = parte
                        tirando = null
                        if (it && final != puesta) poner(lado, final)
                    },
                )
            }
        }
    }
    val texto = if (tirando == null) "Toca un lado: media, entera o nada. Para otra medida, arrastra desde él."
    else nombreParte(parte) + if (alTope) ": es lo más que cabe" else ""
    Text(texto, Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(top = 6.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall)
}

/** Un lado: se toca o se arrastra. [largo]: lo que mide el original en esa dirección. */
@Composable
private fun Zona(
    lado: Lado, parte: Float, tope: Float, sitio: Modifier, largo: Dp, tocar: () -> Unit, tirar: (Float) -> Unit, soltar: (Boolean) -> Unit,
) {
    val pixeles = with(LocalDensity.current) { largo.toPx() }
    val sentido = if (lado == Lado.DERECHA || lado == Lado.ABAJO) 1 else -1
    val puede = tope > 0.005f
    val alTirar by rememberUpdatedState(tirar)
    val alSoltar by rememberUpdatedState(soltar)
    val inicial by rememberUpdatedState(parte)
    var quiere by remember { mutableFloatStateOf(0f) }
    val color = if (puede) ESMERALDA else MaterialTheme.colorScheme.outline
    val forma = RoundedCornerShape(8.dp)
    Box(
        sitio.padding(1.dp).clip(forma).border(BorderStroke(1.dp, color.copy(alpha = 0.5f)), forma)
            .draggable(
                rememberDraggableState { avance ->
                    quiere += sentido * avance / pixeles
                    alTirar(quiere)
                },
                if (lado.horizontal) Orientation.Horizontal else Orientation.Vertical,
                enabled = puede,
                onDragStarted = { quiere = inicial },
                onDragStopped = { alSoltar(true) },
            )
            .clickable(puede, role = Role.Button, onClick = tocar)
            .semantics {
                contentDescription = "Ampliar, ${lado.nombre.lowercase()}"
                stateDescription = if (puede) nombreParte(parte) else "La página ya no puede crecer más"
            },
        Alignment.Center,
    ) {
        Text(if (parte < 0.005f) "+" else nombreParte(parte), color = MaterialTheme.colorScheme.onSurface, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

private val ANCHO_ESQUEMA = 240.dp
private val ALTO_ESQUEMA = 300.dp
