package io.github.jgarro123.secuencias

import android.content.Context
import android.content.res.AssetManager
import android.os.SystemClock
import android.util.Log
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import kotlin.random.Random

/** Las que se turnan en un sitio, y lo que mide ese sitio. Lo escribe `montar.mjs` en `<sitio>.json`. */
internal class Turno(override val ancho: Int, override val alto: Int, val animaciones: List<Animacion>) : Medida {
    /** @property entera no tiene la medida del sitio: se ve completa dentro, apoyada abajo. */
    class Animacion(val carpeta: String, val entera: Boolean, val ficha: Ficha)

    companion object {
        /** Se salta las que falten o no sirvan. Null si no queda ninguna. */
        fun leer(texto: String, ficha: (carpeta: String) -> Ficha?): Turno? = JSONObject(texto).run {
            val ancho = getInt("ancho")
            val alto = getInt("alto")
            require(ancho > 0 && alto > 0) { "Medida no válida: $ancho x $alto." }
            val lista = getJSONArray("animaciones")
            val animaciones = (0 until lista.length()).mapNotNull { i ->
                val a = lista.getJSONObject(i)
                val carpeta = a.getString("carpeta")
                ficha(carpeta)?.let { Animacion(carpeta, a.optBoolean("entera"), it) }
            }
            if (animaciones.isEmpty()) null else Turno(ancho, alto, animaciones)
        }
    }
}

internal enum class Fin { COMPLETA, DANADA, PARADA }

/**
 * Muestra una detrás de otra: primero [desde] y luego al azar, sin repetir la misma dos veces seguidas mientras
 * haya otra. Una dañada no vuelve a salir. Termina si [ver] dice que se paró, o si no queda ninguna buena.
 */
internal suspend fun turnar(cuantas: Int, desde: Int, azar: Random, ver: suspend (cual: Int) -> Fin) {
    val buenas = (0 until cuantas).toMutableList()
    var cual = desde
    while (true) {
        when (ver(cual)) {
            Fin.PARADA -> return
            Fin.DANADA -> buenas -= cual
            Fin.COMPLETA -> Unit
        }
        cual = buenas.filter { it != cual }.randomOrNull(azar) ?: buenas.firstOrNull() ?: return
    }
}

/** Por cuál empezar: una al azar que no sea [anterior], la última que se vio, si hay otra. */
internal fun primera(carpetas: List<String>, anterior: String?, azar: Random): Int =
    carpetas.indices.filter { carpetas[it] != anterior }.randomOrNull(azar) ?: 0

/** Cuál fue la última que se vio en cada sitio, también en la apertura anterior. */
private fun vistas(contexto: Context) = contexto.getSharedPreferences("secuencias", Context.MODE_PRIVATE)

private fun Turno.alAzar(contexto: Context, sitio: String) =
    primera(animaciones.map { it.carpeta }, vistas(contexto).getString(sitio, null), Random.Default)

private fun anotar(contexto: Context, sitio: String, carpeta: String) = vistas(contexto).edit().putString(sitio, carpeta).apply()

/** Si hay alguna que se pueda ver. Para no reservar sitio en balde. */
fun existenSecuencias(contexto: Context, sitio: String): Boolean = leerTurno(contexto.assets, sitio) != null

/** Ocupa lo mismo que [Secuencias], sin mostrar nada ni cargar imágenes. */
@Composable
fun EspacioSecuencias(sitio: String, modifier: Modifier = Modifier) {
    val contexto = LocalContext.current.applicationContext
    val turno = remember(sitio) { leerTurno(contexto.assets, sitio) } ?: return
    Spacer(modifier.espacio(turno, Ajuste.LLENAR))
}

/**
 * Varias animaciones que se turnan en el mismo sitio, según `assets/secuencias/[sitio].json`. Salen al azar,
 * sin repetir la última que se vio aunque se haya cerrado la app. El espacio es siempre el mismo, mida lo que mida cada una.
 *
 * Como [Secuencia], solo se mueve a la vista y con la app abierta, y nunca tiene dos animaciones cargadas: hasta
 * que está lista la primera imagen de una se sigue viendo la última de la anterior. Sin animaciones, se queda
 * quieta una, también al azar. Si se vuelve a mostrar tras girar o desplazar, sigue por donde iba.
 *
 * @param descripcion para el lector de pantalla. Null si es un adorno.
 */
@Composable
fun Secuencias(sitio: String, modifier: Modifier = Modifier, activa: Boolean = true, descripcion: String? = null) {
    val contexto = LocalContext.current.applicationContext
    val turno = remember(sitio) { leerTurno(contexto.assets, sitio) } ?: return
    val ciclo = LocalLifecycleOwner.current.lifecycle
    var cuadro by remember(sitio) { mutableStateOf<Pair<Turno.Animacion, ImageBitmap>?>(null) }
    var visible by remember(sitio) { mutableStateOf(true) }
    var cual by rememberSaveable(sitio) { mutableIntStateOf(turno.alAzar(contexto, sitio)) }
    var numero by rememberSaveable(sitio) { mutableIntStateOf(1) }
    val moverse = activa && visible

    LaunchedEffect(sitio, moverse) {
        if (!moverse && cuadro != null) return@LaunchedEffect
        val cargar: suspend (Turno.Animacion, Int, ImageBitmap?) -> ImageBitmap = { a, n, sobre ->
            withContext(Dispatchers.IO) { leerImagen(contexto.assets, a.carpeta, a.ficha, n, sobre?.asAndroidBitmap()) }
        }
        val puede = { moverse && animacionesPermitidas(contexto) }
        ciclo.repeatOnLifecycle(Lifecycle.State.STARTED) {
            if (puede()) {
                turnar(turno.animaciones.size, cual.coerceIn(turno.animaciones.indices), Random.Default) { i ->
                    val a = turno.animaciones[i]
                    if (i != cual) {
                        cual = i
                        numero = 1
                    }
                    anotar(contexto, sitio, a.carpeta)
                    val llego = siSePuede(a.carpeta) {
                        reproducir<ImageBitmap>(
                            a.ficha, numero.coerceIn(1, a.ficha.fotogramas), puede,
                            cargar = { n, sobre -> cargar(a, n, sobre) },
                            mostrar = { n, imagen ->
                                numero = n
                                cuadro = a to imagen
                            },
                            ahora = SystemClock::uptimeMillis,
                            esperar = { delay(it) },
                        )
                    }
                    if (llego != false) numero = 1
                    when (llego) {
                        null -> Fin.DANADA
                        true -> Fin.COMPLETA
                        false -> Fin.PARADA
                    }
                }
            }
            // Sin animaciones, aunque se hayan quitado a mitad de una: la que tocaba, quieta. Si no se puede ver, otra.
            if (!puede()) {
                val candidatas = turno.animaciones.sortedByDescending { it === turno.animaciones.getOrNull(cual) }
                candidatas.firstNotNullOfOrNull { a -> siSePuede(a.carpeta) { a to cargar(a, a.ficha.quieto, null) } }?.let {
                    cuadro = it
                    anotar(contexto, sitio, it.first.carpeta)
                }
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
            .espacio(turno, Ajuste.LLENAR)
            .drawBehind {
                val (a, imagen) = cuadro ?: return@drawBehind
                if (a.entera) dibujar(imagen, a.ficha, Ajuste.CABER, Alignment.BottomCenter)
                else dibujar(imagen, a.ficha, Ajuste.LLENAR, Alignment.Center)
            },
    )
}

/** Null si no se pudo: una animación dañada no puede tumbar la app. */
private suspend fun <T : Any> siSePuede(nombre: String, hacer: suspend () -> T): T? = try {
    hacer()
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Log.w("Secuencia", "Se detuvo «$nombre»", e)
    null
} catch (e: OutOfMemoryError) {
    Log.w("Secuencia", "Sin memoria para «$nombre»", e)
    null
}

private fun leerTurno(recursos: AssetManager, sitio: String): Turno? = try {
    Turno.leer(recursos.open("secuencias/$sitio.json").use { it.readBytes().decodeToString() }) { leerFicha(recursos, it) }
} catch (_: java.io.FileNotFoundException) {
    null // sin animaciones: es normal
} catch (e: Exception) {
    Log.w("Secuencia", "No se puede usar «$sitio»", e)
    null
}
