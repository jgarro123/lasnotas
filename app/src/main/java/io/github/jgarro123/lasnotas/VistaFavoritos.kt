package io.github.jgarro123.lasnotas

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import androidx.core.graphics.Insets
import kotlin.math.abs

/**
 * Sostiene la barra flotante de favoritos: la coloca, la deja arrastrar por su asa y descarta los toques de
 * la mano. Es una vista pequeña al lado del lienzo, no encima: lo que toca fuera de ella no pasa por aquí.
 *
 * @param esquivar vistas hermanas que no puede tapar, todas pegadas arriba.
 */
@SuppressLint("ViewConstructor")
class VistaFavoritos(
    context: Context,
    private val pagina: Pagina,
    private val lienzo: LienzoView,
    private val esquivar: List<View>,
    contenido: View,
) : FrameLayout(context) {
    private val densidad = resources.displayMetrics.density
    private val margen = (8 * densidad).toInt()
    private val asa = ASA * densidad
    private val holgura = ViewConfiguration.get(context).scaledTouchSlop
    private var bordes = Insets.NONE

    // Dónde empezó el arrastre, en píxeles de la pantalla, y dónde estaba la barra.
    private var desdeX = 0f
    private var desdeY = 0f
    private var esquinaX = 0f
    private var esquinaY = 0f
    private var enElAsa = false
    private var arrastrando = false

    /** El toque resultó ser de la mano: se ignora hasta que se levante. */
    private var descartado = false

    init {
        addView(contenido, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        esquivar.forEach { it.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> colocar() } }
    }

    /** Lo que ocupan las barras del sistema sobre la zona de la hoja. */
    fun apartar(nuevos: Insets) {
        bordes = nuevos
        colocar()
    }

    private fun sitio(): SitioFavoritos? {
        val zona = parent as? View ?: return null
        if (zona.width == 0 || zona.height == 0) return null
        return SitioFavoritos(
            Zona(bordes.left + margen, bordes.top + margen, zona.width - bordes.right - margen, zona.height - bordes.bottom - margen),
            esquivar.filter { it.width > 0 && it.height > 0 }.map { Zona(it.left, it.top, it.right, it.bottom) },
        )
    }

    private var medidaCon = 0 to 0

    override fun onMeasure(anchura: Int, altura: Int) {
        val sitio = sitio() ?: return super.onMeasure(anchura, altura)
        medidaCon = sitio.anchoMaximo to sitio.altoMaximo
        super.onMeasure(
            MeasureSpec.makeMeasureSpec(sitio.anchoMaximo, MeasureSpec.AT_MOST),
            MeasureSpec.makeMeasureSpec(sitio.altoMaximo, MeasureSpec.AT_MOST),
        )
    }

    override fun onLayout(cambio: Boolean, izquierda: Int, arriba: Int, derecha: Int, abajo: Int) {
        super.onLayout(cambio, izquierda, arriba, derecha, abajo)
        colocar()
    }

    private fun colocar() {
        val sitio = sitio() ?: return
        // Hay más o menos espacio que cuando se midió. No se puede pedir en medio de una colocación.
        if (medidaCon != sitio.anchoMaximo to sitio.altoMaximo) post(::requestLayout)
        if (arrastrando) return
        val (x, y) = pagina.ajustes.favoritos.let { sitio.esquina(width, height, it.x, it.y) }
        ponerEn(x, y)
    }

    private fun ponerEn(x: Int, y: Int) {
        translationX = x.toFloat()
        translationY = y.toFloat()
    }

    // --- Toques ---

    /**
     * La mano que se apoya mientras se escribe no elige nada. Si al bajar ya se sabe, el toque se rechaza
     * y Android se lo da al lienzo, igual que si la barra no estuviera: así tampoco corta el trazo.
     */
    override fun dispatchTouchEvent(evento: MotionEvent): Boolean {
        if (evento.actionMasked == MotionEvent.ACTION_DOWN) {
            descartado = false
            if (esLaMano(evento)) return false
        }
        if (descartado) return true
        if (esLaMano(evento)) {
            descartado = true
            val fin = MotionEvent.obtain(evento).apply { action = MotionEvent.ACTION_CANCEL }
            super.dispatchTouchEvent(fin)
            fin.recycle()
            return true
        }
        return super.dispatchTouchEvent(evento)
    }

    private fun esLaMano(evento: MotionEvent): Boolean {
        if (evento.flags and MotionEvent.FLAG_CANCELED != 0) return true
        return (0 until evento.pointerCount).any { i ->
            lienzo.esPalma(evento, i) || evento.getToolType(i) == MotionEvent.TOOL_TYPE_FINGER && lienzo.lapizCerca(evento.eventTime)
        }
    }

    override fun onInterceptTouchEvent(evento: MotionEvent): Boolean {
        when (evento.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                desdeX = evento.rawX
                desdeY = evento.rawY
                esquinaX = translationX
                esquinaY = translationY
                // El asa es lo primero de la barra, a lo largo.
                enElAsa = (if (pagina.ajustes.favoritos.horizontal) evento.x else evento.y) <= asa
            }
            MotionEvent.ACTION_MOVE ->
                if (enElAsa && maxOf(abs(evento.rawX - desdeX), abs(evento.rawY - desdeY)) > holgura) arrastrando = true
        }
        return arrastrando
    }

    @SuppressLint("ClickableViewAccessibility") // tocar el asa lo atiende su botón; aquí solo se arrastra
    override fun onTouchEvent(evento: MotionEvent): Boolean {
        if (!arrastrando) return false
        val sitio = sitio()
        when (evento.actionMasked) {
            MotionEvent.ACTION_MOVE -> if (sitio != null) {
                val (x, y) = sitio.limitar(
                    width, height, (esquinaX + evento.rawX - desdeX).toInt(), (esquinaY + evento.rawY - desdeY).toInt(),
                )
                ponerEn(x, y)
            }
            MotionEvent.ACTION_UP -> {
                arrastrando = false
                if (sitio != null) {
                    val favoritos = sitio.partes(width, height, translationX.toInt(), translationY.toInt(), pagina.ajustes.favoritos)
                    pagina.ajustes = pagina.ajustes.copy(favoritos = favoritos) // se guarda solo
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                arrastrando = false
                colocar() // vuelve a donde estaba
            }
        }
        return true
    }

    private companion object {
        /** Lo que mide el asa, en dp, con el borde de la barra. */
        const val ASA = 52
    }
}
