package io.github.jgarro123.lasnotas

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs

/**
 * Sostiene la nube: la coloca y la deja arrastrar por su asa. En un borde lateral se pone de pie y en
 * cualquier otro sitio, acostada.
 *
 * @param esquivar vistas hermanas que no puede tapar, todas pegadas arriba.
 */
@SuppressLint("ViewConstructor")
class VistaFavoritos(
    context: Context,
    private val pagina: Pagina,
    lienzo: LienzoView,
    private val esquivar: List<View>,
    contenido: View,
) : VistaFlotante(context, lienzo, contenido) {
    private val asa = ASA * densidad
    private val holgura = ViewConfiguration.get(context).scaledTouchSlop

    // Dónde empezó el arrastre, en píxeles de la pantalla, y dónde estaba la nube.
    private var desdeX = 0f
    private var desdeY = 0f
    private var esquinaX = 0f
    private var esquinaY = 0f
    private var enElAsa = false
    private var arrastrando = false

    init {
        esquivar.forEach { it.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> colocar() } }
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

    override fun colocar() {
        val sitio = sitio() ?: return
        // Hay más o menos espacio que cuando se midió. No se puede pedir en medio de una colocación.
        if (medidaCon != sitio.anchoMaximo to sitio.altoMaximo) post(::requestLayout)
        if (arrastrando) return
        val (x, y) = pagina.ajustes.favoritos.let { sitio.esquina(width, height, it.x, it.y) }
        ponerEn(x, y)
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
                    // El dedo llega al borde aunque la nube, acostada, ya no pueda avanzar más.
                    val dedo = (translationX + evento.x).toInt()
                    val antes = pagina.ajustes.favoritos
                    val nuevos = sitio.soltada(width, height, translationX.toInt(), translationY.toInt(), dedo, (ORILLA * densidad).toInt(), antes)
                    if (nuevos == antes) colocar() else pagina.ajustes = pagina.ajustes.copy(favoritos = nuevos) // se guarda solo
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
        /** Lo que mide el asa, en dp. */
        const val ASA = 48

        /** Hasta dónde llega el borde lateral, en dp, al soltarla. */
        const val ORILLA = 72
    }
}
