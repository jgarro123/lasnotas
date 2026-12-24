package io.github.jgarro123.secuencias

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.IOException

/** Falso si la tablet tiene quitadas las animaciones o está ahorrando batería. */
fun animacionesPermitidas(contexto: Context): Boolean =
    ValueAnimator.areAnimatorsEnabled() && contexto.getSystemService(PowerManager::class.java)?.isPowerSaveMode != true

/** Si existe y se puede leer. Para no reservar sitio a una animación que no está. */
fun existeSecuencia(contexto: Context, nombre: String): Boolean = leerFicha(contexto.assets, nombre) != null

/**
 * Una animación hecha con PNG numerados, de `assets/secuencias/[nombre]`. Se adapta al espacio que le dé
 * [modifier]; si no fija la altura, toma la que le corresponde por su ancho.
 *
 * Solo se mueve si está a la vista, con la app abierta, y si [activa] lo permite. Al quitarla de la pantalla
 * no queda nada: ni temporizador ni imágenes. Si falta o está dañada no ocupa sitio.
 *
 * @param enfoque qué parte se conserva al recortar.
 * @param descripcion para el lector de pantalla. Null si es un adorno.
 * @param alTerminar cuando acaba una que no se repite. También si no se puede ver o moverse, para que la
 *   app nunca se quede esperándola.
 */
@Composable
fun Secuencia(
    nombre: String,
    modifier: Modifier = Modifier,
    ajuste: Ajuste = Ajuste.LLENAR,
    enfoque: Alignment = Alignment.Center,
    activa: Boolean = true,
    descripcion: String? = null,
    alTerminar: () -> Unit = {},
) {
    val contexto = LocalContext.current.applicationContext
    val terminar by rememberUpdatedState(alTerminar)
    // Es un archivo de una línea: leerlo aquí evita que lo de abajo salte al saberse la medida.
    val ficha = remember(nombre) { leerFicha(contexto.assets, nombre) }
    if (ficha == null) {
        LaunchedEffect(nombre) { terminar() }
        return
    }
    val ciclo = LocalLifecycleOwner.current.lifecycle
    var cuadro by remember(nombre) { mutableStateOf<ImageBitmap?>(null) }
    var visible by remember(nombre) { mutableStateOf(true) }
    var numero by remember(nombre) { mutableIntStateOf(1) }
    var terminada by rememberSaveable(nombre) { mutableStateOf(false) } // al girar no se repite
    val moverse = activa && visible && !terminada

    LaunchedEffect(nombre, moverse) {
        if (!moverse && cuadro != null) return@LaunchedEffect
        ciclo.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val puede = { moverse && animacionesPermitidas(contexto) }
            try {
                val enMarcha = puede()
                val desde = if (terminada) ficha.fotogramas else if (enMarcha) numero else ficha.quieto
                val llego = reproducir(
                    ficha, desde, puede,
                    cargar = { n, sobre: ImageBitmap? -> withContext(Dispatchers.IO) { leerImagen(contexto.assets, nombre, ficha, n, sobre?.asAndroidBitmap()) } },
                    mostrar = { n, imagen ->
                        if (enMarcha) numero = n // la quieta no cuenta: al volver sigue por donde iba
                        cuadro = imagen
                    },
                    ahora = SystemClock::uptimeMillis,
                    esperar = { delay(it) },
                )
                if (moverse && !ficha.bucle || llego) {
                    terminada = true
                    terminar()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("Secuencia", "Se detuvo «$nombre»", e)
                if (!terminada) terminar()
            } catch (e: OutOfMemoryError) {
                Log.w("Secuencia", "Sin memoria para «$nombre»", e)
                if (!terminada) terminar()
            }
        }
    }

    Spacer(
        modifier
            .onVisibilityChanged(minFractionVisible = 0f) { visible = it }
            .then(if (descripcion == null) Modifier else Modifier.semantics {
                contentDescription = descripcion
                role = Role.Image
            })
            .clipToBounds()
            .espacio(ficha, ajuste)
            .drawBehind {
                cuadro?.let { dibujar(it, ficha, ajuste, enfoque) }
            },
    )
}

internal fun DrawScope.dibujar(imagen: ImageBitmap, ficha: Ficha, ajuste: Ajuste, enfoque: Alignment) {
    val espacio = IntSize(size.width.toInt(), size.height.toInt())
    val (ancho, alto) = medidaEnPantalla(ficha, ajuste, espacio.width, espacio.height)
    val medida = IntSize(ancho, alto)
    drawImage(
        imagen, dstOffset = enfoque.align(medida, espacio, LayoutDirection.Ltr), dstSize = medida,
        filterQuality = if (suave(ficha, ancho)) FilterQuality.Low else FilterQuality.None,
    )
}

/** Ocupa lo mismo que ocuparía [Secuencia], sin mostrar nada ni cargar imágenes. */
@Composable
fun EspacioSecuencia(nombre: String, modifier: Modifier = Modifier, ajuste: Ajuste = Ajuste.LLENAR) {
    val contexto = LocalContext.current.applicationContext
    val ficha = remember(nombre) { leerFicha(contexto.assets, nombre) } ?: return
    Spacer(modifier.espacio(ficha, ajuste))
}

internal fun Modifier.espacio(ficha: Medida, ajuste: Ajuste) = layout { medible, limites ->
    val ancho = if (limites.hasBoundedWidth) limites.maxWidth else limites.constrainWidth(ficha.ancho)
    val alto = if (limites.hasFixedHeight) limites.maxHeight
    else limites.constrainHeight(ficha.alto * escala(ficha, ajuste, ancho, null))
    val puesto = medible.measure(limites.copy(ancho, ancho, alto, alto))
    layout(ancho, alto) { puesto.place(0, 0) }
}

internal fun ruta(nombre: String, archivo: String) = "secuencias/$nombre/$archivo"

internal fun leerFicha(recursos: AssetManager, nombre: String): Ficha? = try {
    Ficha.leer(recursos.open(ruta(nombre, "secuencia.json")).use { it.readBytes().decodeToString() })
} catch (_: java.io.FileNotFoundException) {
    null // sin animación: es normal
} catch (e: Exception) {
    Log.w("Secuencia", "No se puede usar «$nombre»", e)
    null
}

internal fun leerImagen(recursos: AssetManager, nombre: String, ficha: Ficha, numero: Int, sobre: Bitmap?): ImageBitmap {
    val opciones = BitmapFactory.Options().apply {
        inScaled = false
        inMutable = true
        inPreferredConfig = Bitmap.Config.ARGB_8888
        inBitmap = sobre
    }
    val imagen = recursos.open(ruta(nombre, Ficha.archivo(numero))).use { BitmapFactory.decodeStream(it, null, opciones) }
    if (imagen == null || imagen.width != ficha.ancho || imagen.height != ficha.alto) throw IOException("La imagen $numero no sirve.")
    return imagen.asImageBitmap()
}
