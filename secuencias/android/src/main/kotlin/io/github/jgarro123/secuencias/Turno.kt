package io.github.jgarro123.secuencias

import android.content.Context
import android.content.res.AssetManager
import android.os.SystemClock
import android.util.Log
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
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
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import org.json.JSONObject
import kotlin.random.Random

/** Las que se turnan en un sitio, y lo que mide ese sitio. Lo escribe `montar.mjs` en `<sitio>.json`. */
internal class Turno(override val ancho: Int, override val alto: Int, val animaciones: List<Animacion>) : Medida {
    /**
     * @property entera no tiene la medida del sitio: se ve completa dentro, apoyada abajo.
     * @property lugar dónde queda a lo ancho si es [entera]: 0 a la izquierda, 0,5 en el centro y 1 a la derecha.
     * @property entrada la primera imagen en la que ya se ve algo, desde 1.
     */
    class Animacion(val carpeta: String, val entera: Boolean, val lugar: Float, val entrada: Int, val ficha: Ficha)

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
                ficha(carpeta)?.let {
                    val lugar = a.optDouble("lugar", 0.5).toFloat().coerceIn(0f, 1f)
                    Animacion(carpeta, a.optBoolean("entera"), lugar, a.optInt("entrada", 1).coerceIn(1, it.fotogramas), it)
                }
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

/**
 * Las que se turnan en un sitio, y por dónde van. Lo crea [recordarSecuencias] y lo muestra [Secuencias], que puede
 * estar en más de un lugar: todos ven la misma imagen, así que se puede pasar de uno a otro sin que se note.
 */
@Stable
class EstadoSecuencias internal constructor(internal val turno: Turno, internal var cual: Int, internal var numero: Int) {
    internal var cuadro by mutableStateOf<Pair<Turno.Animacion, ImageBitmap>?>(null)

    /** Cuántos espacios de los que la muestran están a la vista. Sin ninguno, no se mueve ni carga nada. */
    internal var espacios by mutableIntStateOf(0)

    /** Si ya hay algo que ver. */
    val lista get() = cuadro != null

    /** Lo que le falta a la que se ve, en milisegundos. */
    val quedan get() = turno.animaciones[cual].ficha.let { (it.fotogramas - numero + 1) * 1000L / it.porSegundo }
}

/**
 * Varias animaciones que se turnan en el mismo sitio, según `assets/secuencias/[sitio].json`. Salen al azar, sin
 * repetir la última que se vio aunque se haya cerrado la app. Null si no hay ninguna que sirva.
 *
 * Solo se mueven mientras haya un [Secuencias] a la vista y la app abierta, y nunca hay dos animaciones cargadas:
 * hasta que está lista la primera imagen de una se sigue viendo la última de la anterior. Sin animaciones, se queda
 * quieta una, también al azar. Al girar sigue por donde iba; al volver a crearla, empieza otra.
 *
 * @param enLoVisible la primera empieza donde ya se ve algo, sin el descanso: para una entrada.
 */
@Composable
fun recordarSecuencias(sitio: String, enLoVisible: Boolean = false): EstadoSecuencias? {
    val contexto = LocalContext.current.applicationContext
    val turno = remember(sitio) { leerTurno(contexto.assets, sitio) } ?: return null
    val estado = rememberSaveable(sitio, saver = guardador(turno)) {
        val cual = turno.alAzar(contexto, sitio)
        EstadoSecuencias(turno, cual, if (enLoVisible) turno.animaciones[cual].entrada else 1)
    }
    val ciclo = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(estado) {
        snapshotFlow { estado.espacios > 0 }.collectLatest { aLaVista ->
            if (aLaVista) ciclo.repeatOnLifecycle(Lifecycle.State.STARTED) { mover(contexto, sitio, estado) }
        }
    }
    return estado
}

private fun guardador(turno: Turno) = listSaver<EstadoSecuencias, Int>(
    save = { listOf(it.cual, it.numero) },
    restore = { (cual, numero) -> EstadoSecuencias(turno, cual.coerceIn(turno.animaciones.indices), numero) },
)

private suspend fun mover(contexto: Context, sitio: String, estado: EstadoSecuencias) {
    val animaciones = estado.turno.animaciones
    val cargar: suspend (Turno.Animacion, Int, ImageBitmap?) -> ImageBitmap = { a, n, sobre ->
        withContext(Dispatchers.IO) { leerImagen(contexto.assets, a.carpeta, a.ficha, n, sobre?.asAndroidBitmap()) }
    }
    val puede = { animacionesPermitidas(contexto) }
    if (puede()) {
        turnar(animaciones.size, estado.cual, Random.Default) { i ->
            val a = animaciones[i]
            if (i != estado.cual) {
                estado.cual = i
                estado.numero = 1
            }
            anotar(contexto, sitio, a.carpeta)
            val llego = siSePuede(a.carpeta) {
                reproducir<ImageBitmap>(
                    a.ficha, estado.numero.coerceIn(1, a.ficha.fotogramas), puede,
                    cargar = { n, sobre -> cargar(a, n, sobre) },
                    mostrar = { n, imagen ->
                        estado.numero = n
                        estado.cuadro = a to imagen
                    },
                    ahora = SystemClock::uptimeMillis,
                    esperar = { delay(it) },
                )
            }
            if (llego != false) estado.numero = 1
            when (llego) {
                null -> Fin.DANADA
                true -> Fin.COMPLETA
                false -> Fin.PARADA
            }
        }
    }
    // Sin animaciones, aunque se hayan quitado a mitad de una: la que tocaba, quieta. Si no se puede ver, otra.
    if (!puede()) {
        val candidatas = animaciones.sortedByDescending { it === animaciones[estado.cual] }
        candidatas.firstNotNullOfOrNull { a -> siSePuede(a.carpeta) { a to cargar(a, a.ficha.quieto, null) } }?.let {
            estado.cuadro = it
            anotar(contexto, sitio, it.first.carpeta)
        }
    }
}

/**
 * Muestra [estado]. El espacio es siempre el mismo, mida lo que mida cada animación.
 *
 * @param oculta guarda el sitio sin dibujar: la misma se está viendo en otro lugar. Se mira al dibujar, para que el
 *   paso de uno a otro sea en el mismo instante.
 * @param descripcion para el lector de pantalla. Null si es un adorno.
 */
@Composable
fun Secuencias(estado: EstadoSecuencias, modifier: Modifier = Modifier, oculta: () -> Boolean = { false }, descripcion: String? = null) {
    var visible by remember(estado) { mutableStateOf(true) }
    val cuenta = visible
    DisposableEffect(estado, cuenta) {
        if (cuenta) estado.espacios++
        onDispose { if (cuenta) estado.espacios-- }
    }
    Spacer(
        modifier
            .onVisibilityChanged(minFractionVisible = 0f) { visible = it }
            .then(if (descripcion == null) Modifier else Modifier.semantics {
                contentDescription = descripcion
                role = Role.Image
            })
            .clipToBounds()
            .espacio(estado.turno, Ajuste.LLENAR)
            .drawBehind {
                if (oculta()) return@drawBehind
                val (a, imagen) = estado.cuadro ?: return@drawBehind
                if (a.entera) dibujar(imagen, a.ficha, Ajuste.CABER, BiasAlignment(2 * a.lugar - 1, 1f))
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
