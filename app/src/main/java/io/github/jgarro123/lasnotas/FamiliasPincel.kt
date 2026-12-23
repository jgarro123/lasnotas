// androidx.ink 1.0.0 permite pinceles propios, pero los marca como API restringida para poder
// cambiarla. La versión está fijada en build.gradle.kts, así que el riesgo aparece solo al subirla:
// por eso todo lo que usa esa API está en este archivo. Ver docs/pinceles.md.
@file:SuppressLint("RestrictedApi")
@file:OptIn(ExperimentalInkCustomBrushApi::class)

package io.github.jgarro123.lasnotas

import android.annotation.SuppressLint
import androidx.ink.brush.Brush
import androidx.ink.brush.BrushBehavior
import androidx.ink.brush.BrushBehavior.DampingNode
import androidx.ink.brush.BrushBehavior.DampingSource
import androidx.ink.brush.BrushBehavior.Source
import androidx.ink.brush.BrushBehavior.SourceNode
import androidx.ink.brush.BrushBehavior.Target
import androidx.ink.brush.BrushBehavior.TargetNode
import androidx.ink.brush.BrushBehavior.ToolTypeFilterNode
import androidx.ink.brush.BrushBehavior.ValueNode
import androidx.ink.brush.BrushFamily
import androidx.ink.brush.BrushPaint
import androidx.ink.brush.BrushTip
import androidx.ink.brush.ExperimentalInkCustomBrushApi
import androidx.ink.brush.InputToolType
import androidx.ink.brush.StockBrushes
import kotlin.math.roundToLong

/** Convierte nuestros datos en el pincel que entiende androidx.ink. La familia se reutiliza. */
fun AjustePincel.aBrush(): Brush = conFamilia(Familias.de(tipo, rasgos))

/** Para el editor, que prueba decenas de variantes: no desaloja las familias en uso. */
fun AjustePincel.aBrushDePrueba(): Brush = conFamilia(Familias.crear(tipo, rasgos))

private fun AjustePincel.conFamilia(familia: BrushFamily) =
    Brush.createWithColorIntArgb(family = familia, colorIntArgb = colorTinta, size = grosor, epsilon = detalle(grosor))

/**
 * Lo que androidx.ink puede apartarse de la forma exacta. Desde 1 unidad de grosor, lo de siempre; en la letra más
 * fina, una parte de ella: con 0,05 fijo, un trazo de 0,1 saldría con esquinas.
 */
internal fun detalle(grosor: Float) = minOf(0.05f, grosor / 20)

/** Los mismos trazos hechos con otro pincel. */
fun List<Trazo>.con(ajuste: AjustePincel): List<Trazo> {
    val brush = ajuste.aBrush()
    return map { Trazo(it.tinta.copy(brush), ajuste, seGuarda = false) }
}

/** Una familia es la forma y el comportamiento de un pincel, sin color ni grosor. */
private object Familias {
    private const val MAXIMO = 64

    private val deLaBiblioteca: Map<TipoPincel, BrushFamily> by lazy {
        mapOf(
            TipoPincel.PLUMA to StockBrushes.pressurePen(),
            TipoPincel.MARCADOR to StockBrushes.marker(),
            TipoPincel.RESALTADOR to StockBrushes.highlighter(),
            TipoPincel.DISCONTINUA to StockBrushes.dashedLine(),
        )
    }

    /** Las usadas hace más tiempo se olvidan; los trazos que las usan conservan la suya. */
    private val creadas = object : LinkedHashMap<Pair<TipoPincel, Rasgos>, BrushFamily>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<Pair<TipoPincel, Rasgos>, BrushFamily>) = size > MAXIMO
    }

    fun de(tipo: TipoPincel, rasgos: Rasgos): BrushFamily {
        if (tipo.deLaBiblioteca && rasgos == tipo.rasgos) return deLaBiblioteca.getValue(tipo)
        // La opacidad va en el color: dos pinceles que solo difieren en ella comparten familia.
        val clave = tipo to rasgos.copy(opacidad = 1f)
        synchronized(creadas) { creadas[clave] }?.let { return it }
        val nueva = crear(tipo, rasgos)
        return synchronized(creadas) { creadas.getOrPut(clave) { nueva } }
    }

    fun crear(tipo: TipoPincel, rasgos: Rasgos): BrushFamily {
        // Los tipos nuevos parten del marcador: punta redonda, sin más comportamiento que
        // desvanecer la parte del trazo que se predice.
        val base = deLaBiblioteca[tipo] ?: deLaBiblioteca.getValue(TipoPincel.MARCADOR)
        val punta = base.coats.single().tip
        return BrushFamily(
            tip = if (tipo.admiteForma) {
                punta.copy(
                    scaleX = 1f,
                    scaleY = 1 - rasgos.aplanado,
                    cornerRounding = rasgos.redondez,
                    rotationDegrees = -rasgos.angulo, // en pantalla, la y crece hacia abajo
                    behaviors = comportamientos(tipo, rasgos, punta),
                )
            } else {
                punta.copy(behaviors = comportamientos(tipo, rasgos, punta))
            },
            paint = relleno(rasgos),
            inputModel = BrushFamily.SlidingWindowModel(
                windowDurationMillis = (rasgos.suavizado * 60).roundToLong().coerceAtLeast(1),
                upsamplingFrequencyHz = 180, // la de fábrica
            ),
        )
    }

    private fun relleno(rasgos: Rasgos): BrushPaint {
        val nivel = Grano.nivel(rasgos.textura)
        if (nivel == 0) return BrushPaint()
        Texturas.preparar(nivel)
        // Fijo a la página, como el grano de un papel: no se desliza al escribir ni al ampliar.
        return BrushPaint(listOf(BrushPaint.TextureLayer(Texturas.id(nivel), sizeX = LADO_GRANO, sizeY = LADO_GRANO)))
    }

    private fun comportamientos(tipo: TipoPincel, rasgos: Rasgos, punta: BrushTip): List<BrushBehavior> {
        val lista = when (tipo) {
            TipoPincel.PLUMA -> punta.behaviors.mapNotNull { conPresion(it, rasgos.presion * 2) }.toMutableList()
            else -> punta.behaviors.toMutableList()
        }
        when (tipo) {
            // La pluma de fábrica solo reacciona al apretar mucho. Por encima de lo habitual,
            // responde además en todo el recorrido.
            TipoPincel.PLUMA -> lista += grosorPorPresion(((rasgos.presion - 0.5f) * 2).coerceAtLeast(0f))
            TipoPincel.GRAFITO -> {
                lista += grosorPorPresion(rasgos.presion * 0.4f)
                if (rasgos.presion > 0) {
                    lista += BrushBehavior(
                        listOf(TargetNode(Target.OPACITY_MULTIPLIER, opacidadMinima(rasgos.presion), 1f, amortiguada(presionDelLapiz()))),
                    )
                }
                // Con el lápiz tumbado sombrea: más ancho y más claro. El doble es el máximo de androidx.ink.
                lista += BrushBehavior(listOf(TargetNode(Target.SIZE_MULTIPLIER, 1f, 2f, amortiguada(inclinacion()))))
                lista += BrushBehavior(listOf(TargetNode(Target.OPACITY_MULTIPLIER, 1f, 0.6f, amortiguada(inclinacion()))))
            }
            else -> lista += grosorPorPresion(rasgos.presion)
        }
        return lista
    }

    /** Vacío si no hay sensibilidad: un comportamiento sin efecto también cuesta. */
    private fun grosorPorPresion(fuerza: Float): List<BrushBehavior> =
        if (fuerza <= 0) emptyList()
        else listOf(
            BrushBehavior(
                listOf(TargetNode(Target.SIZE_MULTIPLIER, 1 - 0.7f * fuerza, 1 + 0.7f * fuerza, amortiguada(presionDelLapiz()))),
            ),
        )

    /** El dedo y el ratón no miden presión de verdad: se quedan con el grosor elegido. */
    private fun presionDelLapiz() =
        ToolTypeFilterNode(setOf(InputToolType.STYLUS), SourceNode(Source.NORMALIZED_PRESSURE, 0f, 1f))

    /** De 40° a 65° respecto a la vertical. Al escribir, la mano suele quedarse por debajo. */
    private fun inclinacion() =
        ToolTypeFilterNode(setOf(InputToolType.STYLUS), SourceNode(Source.TILT_IN_RADIANS, 0.7f, 1.13f))

    /** Evita escalones visibles cuando el sensor salta. */
    private fun amortiguada(valor: ValueNode) = DampingNode(DampingSource.TIME_IN_SECONDS, 0.025f, valor)

    /** Repite un comportamiento con su efecto multiplicado, si depende de la presión. Null si queda sin efecto. */
    private fun conPresion(original: BrushBehavior, factor: Float): BrushBehavior? {
        val nodo = original.terminalNodes.singleOrNull() as? TargetNode ?: return original
        if (!nodo.input.usaPresion()) return original
        if (factor == 0f) return null // androidx.ink rechaza los rangos vacíos
        fun escalar(v: Float) = 1 + (v - 1) * factor
        return BrushBehavior(
            listOf(TargetNode(nodo.target, escalar(nodo.targetModifierRangeStart), escalar(nodo.targetModifierRangeEnd), nodo.input)),
        )
    }

    private fun ValueNode.usaPresion(): Boolean = when (this) {
        is SourceNode -> source == Source.NORMALIZED_PRESSURE
        is DampingNode -> input.usaPresion()
        is ToolTypeFilterNode -> input.usaPresion()
        else -> false
    }

    /** Lado del mosaico en unidades de página: un punto del grano ocupa cerca de un píxel sin ampliar. */
    private const val LADO_GRANO = 128f
}
