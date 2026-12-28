package io.github.jgarro123.lasnotas

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.core.graphics.Insets

/**
 * Algo que flota junto al lienzo, no encima: lo que toca fuera no pasa por aquí. Descarta los toques de la
 * mano que se apoya mientras se escribe.
 */
@SuppressLint("ViewConstructor")
abstract class VistaFlotante(context: Context, private val lienzo: LienzoView, contenido: View) : FrameLayout(context) {
    protected val densidad = resources.displayMetrics.density
    protected val margen = (8 * densidad).toInt()
    protected var bordes: Insets = Insets.NONE
        private set

    /** El toque resultó ser de la mano: se ignora hasta que se levante. */
    private var descartado = false

    init {
        addView(contenido, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    /** Lo que ocupan las barras del sistema, y lo que esté pegado arriba, sobre la zona de la hoja. */
    fun apartar(nuevos: Insets) {
        if (nuevos == bordes) return
        bordes = nuevos
        requestLayout()
        colocar()
    }

    protected abstract fun colocar()

    override fun onLayout(cambio: Boolean, izquierda: Int, arriba: Int, derecha: Int, abajo: Int) {
        super.onLayout(cambio, izquierda, arriba, derecha, abajo)
        colocar()
    }

    protected fun ponerEn(x: Int, y: Int) {
        translationX = x.toFloat()
        translationY = y.toFloat()
    }

    /**
     * La mano que se apoya mientras se escribe no elige nada. Si al bajar ya se sabe, el toque se rechaza
     * y Android se lo da al lienzo, igual que si esto no estuviera: así tampoco corta el trazo.
     */
    override fun dispatchTouchEvent(evento: MotionEvent): Boolean {
        if (evento.actionMasked == MotionEvent.ACTION_DOWN) {
            descartado = false
            if (lienzo.esLaMano(evento)) return false
        }
        if (descartado) return true
        if (lienzo.esLaMano(evento)) {
            descartado = true
            val fin = MotionEvent.obtain(evento).apply { action = MotionEvent.ACTION_CANCEL }
            super.dispatchTouchEvent(fin)
            fin.recycle()
            return true
        }
        return super.dispatchTouchEvent(evento)
    }
}

/** El panel que se despliega bajo la barra. */
@SuppressLint("ViewConstructor")
class VistaPanel(
    context: Context,
    private val pagina: Pagina,
    lienzo: LienzoView,
    private val nube: View,
    contenido: View,
) : VistaFlotante(context, lienzo, contenido) {
    override fun onMeasure(anchura: Int, altura: Int) {
        val zona = parent as? View
        val alto = (zona?.height ?: 0).takeIf { it > 0 } ?: MeasureSpec.getSize(altura)
        super.onMeasure(anchura, MeasureSpec.makeMeasureSpec((alto - bordes.top - bordes.bottom - 2 * margen).coerceAtLeast(0), MeasureSpec.AT_MOST))
    }

    override fun colocar() {
        // Se escondió al tocar la hoja. Ya vacío, queda listo para el siguiente.
        if (height == 0) visibility = VISIBLE
        val zona = parent as? View ?: return
        var minimo = bordes.left + margen
        var maximo = zona.width - bordes.right - margen - width
        // Si cabe, no tapa la nube que esté de pie en un borde.
        if (nube.height > nube.width && nube.width > 0) {
            val fin = (nube.translationX + nube.width).toInt() + margen
            val inicio = nube.translationX.toInt() - margen - width
            if (nube.translationX < zona.width / 2f) minimo = maxOf(minimo, minOf(fin, maximo)) else maximo = minOf(maximo, maxOf(inicio, minimo))
        }
        ponerEn((pagina.ancla - width / 2).coerceAtMost(maximo).coerceAtLeast(minimo), bordes.top + margen)
    }
}

/** Las opciones de lo elegido con el lazo, o de una imagen o un texto: siempre a su lado. */
@SuppressLint("ViewConstructor")
class VistaOpciones(context: Context, lienzo: LienzoView, contenido: View) : VistaFlotante(context, lienzo, contenido) {
    private var marco: RectF? = null

    /** Llega mientras se dibuja: colocarla puede esperar al siguiente fotograma. */
    fun seguir(nuevo: RectF?) {
        if (nuevo == marco) return
        marco = nuevo
        post(::colocar)
    }

    /** Mientras se rodea o se mueve algo no estorba. */
    var tocando = false
        set(nuevo) {
            field = nuevo
            visibility = if (nuevo) INVISIBLE else VISIBLE
        }

    override fun colocar() {
        val zona = parent as? View ?: return
        val arriba = bordes.top + margen
        val abajo = zona.height - bordes.bottom - margen - height
        val m = marco
        val x = (m?.centerX() ?: (zona.width / 2f)) - width / 2f
        val hueco = (if (cerca) 12f else SEPARACION) * densidad
        val y = when {
            m == null -> arriba.toFloat() // aún no hay nada elegido: solo se puede pegar
            m.top - hueco - height >= arriba -> m.top - hueco - height
            else -> m.bottom + hueco
        }
        ponerEn(
            x.toInt().coerceAtMost(zona.width - bordes.right - margen - width).coerceAtLeast(bordes.left + margen),
            y.toInt().coerceAtMost(abajo).coerceAtLeast(arriba),
        )
    }

    var cerca = false
        set(valor) {
            if (field == valor) return
            field = valor
            colocar()
        }

    private companion object {
        /** En dp. Deja libre el control de girar. */
        const val SEPARACION = 52f
    }
}
