package io.github.jgarro123.lasnotas

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sin

data class Punto(val x: Float, val y: Float)

/** Lo que se puede tocar de un recuadro. [h] y [v] dicen hacia dónde queda desde el centro. */
enum class Control(internal val h: Int, internal val v: Int) {
    DENTRO(0, 0),
    ARRIBA_IZQUIERDA(-1, -1),
    ARRIBA_DERECHA(1, -1),
    ABAJO_DERECHA(1, 1),
    ABAJO_IZQUIERDA(-1, 1),
    ARRIBA(0, -1),
    DERECHA(1, 0),
    ABAJO(0, 1),
    IZQUIERDA(-1, 0),
    GIRO(0, 0);

    companion object {
        /** Cambian el tamaño sin deformar. En orden, recorren el borde. */
        val ESQUINAS = listOf(ARRIBA_IZQUIERDA, ARRIBA_DERECHA, ABAJO_DERECHA, ABAJO_IZQUIERDA)

        /** Cambian solo el ancho o solo el alto. */
        val LADOS = listOf(ARRIBA, DERECHA, ABAJO, IZQUIERDA)
    }
}

/**
 * El recuadro de lo seleccionado, sea lo que sea: solo geometría, en unidades de página.
 *
 * Para arrastrar: [controlEn] dice qué se tocó, [arrastrado] da el recuadro nuevo a partir del que
 * había al empezar, y [Transformacion] lleva el contenido de uno al otro.
 */
data class Recuadro(
    val centroX: Float,
    val centroY: Float,
    val ancho: Float,
    val alto: Float,
    /** Radianes, en el sentido del reloj, alrededor del centro. */
    val giro: Float = 0f,
) {
    /** De las medidas del propio recuadro, desde su centro, a la página. */
    private fun aPagina(x: Float, y: Float): Punto {
        val c = cos(giro)
        val s = sin(giro)
        return Punto(centroX + x * c - y * s, centroY + x * s + y * c)
    }

    private fun aPropio(x: Float, y: Float): Punto = girar(x - centroX, y - centroY, -giro)

    fun esquinas(): List<Punto> = Control.ESQUINAS.map { posicion(it) }

    /** Los límites rectos que lo contienen, aunque esté girado: izquierda, arriba, derecha y abajo. */
    fun limites(): Limites = esquinas().let { e ->
        Limites(e.minOf { it.x }, e.minOf { it.y }, e.maxOf { it.x }, e.maxOf { it.y })
    }

    /** Dónde va cada control. El de girar queda fuera, a [separacion] del lado [ladoGiro]. */
    fun posicion(control: Control, separacion: Float = 0f, ladoGiro: Control = Control.ARRIBA): Punto =
        if (control == Control.GIRO) {
            aPagina(ladoGiro.h * (ancho / 2 + separacion), ladoGiro.v * (alto / 2 + separacion))
        } else {
            aPagina(control.h * ancho / 2, control.v * alto / 2)
        }

    /** El lado para el control de girar: arriba, o el primero que no lo deje fuera de la hoja. */
    fun ladoParaGiro(separacion: Float, hoja: Limites): Control =
        listOf(Control.ARRIBA, Control.ABAJO, Control.DERECHA, Control.IZQUIERDA).firstOrNull { lado ->
            val p = posicion(Control.GIRO, separacion, lado)
            hoja.contiene(p.x, p.y)
        } ?: Control.ARRIBA

    fun contiene(x: Float, y: Float): Boolean {
        val p = aPropio(x, y)
        return abs(p.x) <= ancho / 2 && abs(p.y) <= alto / 2
    }

    /** Con [margen] a cada lado, y cada lado de al menos [minimo]: algo diminuto también se puede tocar. */
    fun holgado(margen: Float, minimo: Float = 0f) =
        copy(ancho = max(ancho + 2 * margen, minimo), alto = max(alto + 2 * margen, minimo))

    /** Qué se tocó, o null si fue fuera. [radio] es el alcance de cada control. */
    fun controlEn(
        x: Float,
        y: Float,
        radio: Float,
        separacion: Float,
        ladoGiro: Control = Control.ARRIBA,
        controles: List<Control> = Control.ESQUINAS,
    ): Control? {
        val dentro = contiene(x, y)
        // Por dentro alcanzan menos: en un recuadro pequeño siempre queda sitio para moverlo.
        val alcance = if (dentro) min(radio, min(ancho, alto) / 4) else radio
        return (controles + Control.GIRO)
            .map { control -> control to posicion(control, separacion, ladoGiro).let { hypot(it.x - x, it.y - y) } }
            .filter { (_, distancia) -> distancia <= alcance }
            .minByOrNull { (_, distancia) -> distancia }?.first
            ?: if (dentro) Control.DENTRO else null
    }

    /**
     * Cómo queda al llevar [control] desde donde se tocó hasta (x, y). Se llama siempre sobre el
     * recuadro del principio: así no se acumulan errores. Lo opuesto al control no se mueve, y el lado
     * mayor no baja de [minimo].
     */
    fun arrastrado(control: Control, desdeX: Float, desdeY: Float, x: Float, y: Float, minimo: Float): Recuadro =
        when (control) {
            Control.DENTRO -> copy(centroX = centroX + x - desdeX, centroY = centroY + y - desdeY)
            Control.GIRO -> {
                val angulo = atan2(y - centroY, x - centroX) - atan2(desdeY - centroY, desdeX - centroX)
                copy(giro = conIman(normalizado(giro + angulo)))
            }
            in Control.ESQUINAS -> escalado(control, girar(x - desdeX, y - desdeY, -giro), minimo)
            else -> estirado(control, girar(x - desdeX, y - desdeY, -giro), minimo)
        }

    private fun escalado(control: Control, avance: Punto, minimo: Float): Recuadro {
        val diagonal = ancho * ancho + alto * alto
        if (diagonal == 0f) return this
        // Solo cuenta lo que se avanza a lo largo de la diagonal: el tamaño no salta.
        val factor = 1 + (avance.x * control.h * ancho + avance.y * control.v * alto) / diagonal
        return conTamano(control, max(factor, min(1f, minimo / max(ancho, alto))).let { Punto(ancho * it, alto * it) })
    }

    private fun estirado(control: Control, avance: Punto, minimo: Float): Recuadro {
        fun lado(medida: Float, crece: Float) = max(medida + crece, min(medida, minimo))
        return conTamano(
            control,
            if (control.h != 0) Punto(lado(ancho, avance.x * control.h), alto) else Punto(ancho, lado(alto, avance.y * control.v)),
        )
    }

    /** Otro tamaño, sin mover lo que queda enfrente de [control]. */
    private fun conTamano(control: Control, tamano: Punto): Recuadro {
        val centro = aPagina(control.h * (tamano.x - ancho) / 2, control.v * (tamano.y - alto) / 2)
        return Recuadro(centro.x, centro.y, tamano.x, tamano.y, giro)
    }

    /** Otras medidas sin mover su esquina de arriba a la izquierda, con el mismo giro. */
    fun desdeSuEsquina(ancho: Float, alto: Float) = conTamano(Control.ABAJO_DERECHA, Punto(ancho, alto))

    companion object {
        private const val CUARTO = (PI / 2).toFloat()
        private const val IMAN = (3 * PI / 180).toFloat()

        fun entre(izquierda: Float, arriba: Float, derecha: Float, abajo: Float) =
            Recuadro((izquierda + derecha) / 2, (arriba + abajo) / 2, derecha - izquierda, abajo - arriba)

        /** Entre -180° y 180°. */
        private fun normalizado(angulo: Float): Float {
            val vuelta = (2 * PI).toFloat()
            return angulo - vuelta * round(angulo / vuelta)
        }

        /** Cerca de recto, queda recto. */
        private fun conIman(angulo: Float): Float {
            val recto = CUARTO * round(angulo / CUARTO)
            return if (abs(angulo - recto) < IMAN) recto else angulo
        }

        private fun girar(x: Float, y: Float, angulo: Float): Punto {
            val c = cos(angulo)
            val s = sin(angulo)
            return Punto(x * c - y * s, x * s + y * c)
        }
    }
}

data class Limites(val izquierda: Float, val arriba: Float, val derecha: Float, val abajo: Float) {
    val ancho get() = derecha - izquierda
    val alto get() = abajo - arriba

    fun contiene(x: Float, y: Float) = x in izquierda..derecha && y in arriba..abajo

    /** El mismo recuadro con su centro dentro: siempre queda algo a la vista para volver a cogerlo. */
    fun retener(r: Recuadro) = r.copy(centroX = r.centroX.coerceIn(izquierda, derecha), centroY = r.centroY.coerceIn(arriba, abajo))

    /** El mismo recuadro entero dentro, corriéndolo lo justo. Si no cabe, queda a la vista su comienzo. */
    fun meter(r: Recuadro): Recuadro {
        val l = r.limites()
        val dx = maxOf(minOf(0f, derecha - l.derecha), izquierda - l.izquierda)
        val dy = maxOf(minOf(0f, abajo - l.abajo), arriba - l.arriba)
        return r.copy(centroX = r.centroX + dx, centroY = r.centroY + dy)
    }
}

/** Lo que hay que hacerle al contenido de un recuadro para que ocupe otro. */
class Transformacion(de: Recuadro, a: Recuadro) {
    val escalaX = razon(a.ancho, de.ancho) ?: razon(a.alto, de.alto) ?: 1f
    val escalaY = razon(a.alto, de.alto) ?: escalaX

    /** Cuánto cambia un grosor. Sin deformar, es la escala. */
    val escala get() = (escalaX + escalaY) / 2
    val giro = a.giro - de.giro

    private val xx: Float
    private val xy: Float
    private val yx: Float
    private val yy: Float
    private val dx: Float
    private val dy: Float

    init {
        // Quitar el giro anterior, escalar y poner el nuevo.
        val c = cos(de.giro)
        val s = sin(de.giro)
        val nc = cos(a.giro)
        val ns = sin(a.giro)
        xx = nc * escalaX * c + ns * escalaY * s
        xy = nc * escalaX * s - ns * escalaY * c
        yx = ns * escalaX * c - nc * escalaY * s
        yy = ns * escalaX * s + nc * escalaY * c
        dx = a.centroX - xx * de.centroX - xy * de.centroY
        dy = a.centroY - yx * de.centroX - yy * de.centroY
    }

    fun x(x: Float, y: Float) = xx * x + xy * y + dx
    fun y(x: Float, y: Float) = yx * x + yy * y + dy

    /** Otro recuadro que se mueve junto con el primero. */
    fun de(otro: Recuadro) = Recuadro(
        x(otro.centroX, otro.centroY), y(otro.centroX, otro.centroY),
        otro.ancho * escalaX, otro.alto * escalaY, otro.giro + giro,
    )

    /** Para `Matrix.setValues`. */
    fun valores() = floatArrayOf(xx, xy, dx, yx, yy, dy, 0f, 0f, 1f)

    private fun razon(nuevo: Float, viejo: Float) = if (viejo > 0) nuevo / viejo else null
}
