package io.github.jgarro123.lasnotas

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RenderNode
import android.view.View
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import io.github.jgarro123.lasnotas.almacen.Papel
import kotlin.math.abs

/**
 * Lo ya escrito en una hoja, con su papel, su fondo y sus imágenes. Hay una por cada hoja que se ve o está
 * al lado: así, al escribir en una no se rehace el dibujo de las demás.
 *
 * Dibuja los trazos en bloques ya grabados. Al escribir solo se mira lo nuevo ([Reparto]) y se vuelve a
 * grabar el último bloque; al ampliar, ninguno. La tarjeta gráfica sí dibuja todos los que se ven cada vez que
 * esta capa se repinta: por eso nada debe repintarla mientras se escribe, y la hoja donde no se escribe se
 * [congela][congelar].
 */
@SuppressLint("ViewConstructor")
class CapaHoja(
    context: Context,
    private val pagina: Pagina,
    private val pintor: CanvasStrokeRenderer,
    /** La herramienta que se está usando en esa hoja, si es la activa. */
    private val utensilioDe: (Hoja<Trazo>) -> Utensilio?,
) : View(context) {
    private inner class Bloque(val trazos: List<Trazo>) {
        val nodo = RenderNode("trazos").apply {
            // Con su caja, la tarjeta gráfica se salta de una vez los bloques que quedan fuera de la pantalla. Lo decide
            // Android en cada fotograma, con la posición de ese momento: aquí no hay nada que pueda quedarse atrasado.
            val caja = cajaDe(trazos.map { t -> t.contorno?.let { Limites(it.left, it.top, it.right, it.bottom) } }, grabadaEscala, grabadaX, grabadaY)
            clipToBounds = caja != null
            if (caja != null) setPosition(caja.izquierda, caja.arriba, caja.derecha, caja.abajo)
            else setPosition(0, 0, this@CapaHoja.width, this@CapaHoja.height)
            val lienzo = beginRecording()
            try {
                if (caja != null) lienzo.translate(-caja.izquierda.toFloat(), -caja.arriba.toFloat())
                dibujar(lienzo, trazos, grabadaEn)
            } finally {
                endRecording()
            }
        }
    }

    /** Null si está libre para otra. */
    var hoja: Hoja<Trazo>? = null
        private set

    private val fondo = FondoLienzo(::llegoAlgo)
    private val objetos = ImagenesLienzo(pagina, ::llegoAlgo)
    private val papel = Paint().apply { color = Color.WHITE }
    private val papelHoja = PapelLienzo()
    private val resaltados = ArrayList<Bloque>()
    private val escritos = ArrayList<Bloque>()
    private var reparto = nuevoReparto()

    // De unidades de página a píxeles: donde está ahora y donde estaba al grabar los bloques.
    private val aVista = Matrix()
    private val grabadaEn = Matrix()
    private var grabadaEscala = 1f
    private var grabadaX = 0f
    private var grabadaY = 0f
    private var grabadaSobre = Papel.BLANCO
    private val ajuste = Matrix()
    private var escala = 1f
    private var origenX = 0f
    private var origenY = 0f

    init {
        visibility = INVISIBLE
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /** Un fondo o una imagen ya listos esperan a que se levante el lápiz. */
    private fun llegoAlgo() = pagina.alLevantar(::invalidate)

    private fun nuevoReparto() = Reparto<Trazo>(TRAZOS_POR_BLOQUE) { it.pincel.tipo == TipoPincel.RESALTADOR }

    fun poner(nueva: Hoja<Trazo>) {
        hoja = nueva
        reparto = nuevoReparto()
        volverAGrabar()
    }

    /** Suelta la hoja y la memoria de sus imágenes. */
    fun vaciar() {
        hoja = null
        visibility = INVISIBLE
        congelar(false)
        reparto = nuevoReparto()
        resaltados.clear()
        escritos.clear()
        fondo.soltar()
        objetos.soltar()
    }

    /** Los orígenes son del 0,0 de la página. [alto]: el de la vista, en píxeles. Lo que no se ve no se dibuja. */
    fun colocar(escala: Float, origenX: Float, origenY: Float, alto: Int) {
        val hoja = hoja ?: return
        if (escala == this.escala && origenX == this.origenX && origenY == this.origenY && visibility == VISIBLE) return
        this.escala = escala
        this.origenX = origenX
        this.origenY = origenY
        aVista.setScale(escala, escala)
        aVista.postTranslate(origenX, origenY)
        val margen = SOBRA * hoja.ancho * escala
        val seVe = origenY + hoja.zona.arriba * escala - margen < alto && origenY + hoja.zona.abajo * escala + margen > 0
        visibility = if (seVe) VISIBLE else INVISIBLE
        if (!seVe) return
        congelar(false) // moviéndose habría que repetir la foto en cada fotograma
        invalidate()
    }

    /** La hoja se quedó quieta: se prepara nítida para como se ve ahora. [pixelesFondo]: lo más que puede ocupar su PDF. */
    fun aclarar(todo: Boolean, ancho: Int, alto: Int, pixelesFondo: Float) {
        val hoja = hoja ?: return
        if (todo || abs(grabadaEn.mapRadius(1f) / escala - 1f) > 0.001f) volverAGrabar()
        fondo.encargar(hoja, escala, origenX, origenY, ancho, alto, pixelesFondo)
        objetos.encargar(hoja, escala, origenX, origenY, ancho, alto)
    }

    /**
     * La muestra como una foto: volver a pintarla no cuesta nada, por llena que esté. Solo con la hoja quieta
     * y si no se escribe en ella, porque cada cambio repite la foto entera.
     */
    fun congelar(si: Boolean) {
        val tipo = if (si) LAYER_TYPE_HARDWARE else LAYER_TYPE_NONE
        if (layerType != tipo) setLayerType(tipo, null)
    }

    /** Repite la grabación con la ampliación actual, para que los bordes queden nítidos. */
    private fun volverAGrabar() {
        resaltados.clear()
        escritos.clear()
        invalidate()
    }

    override fun hasOverlappingRendering() = false

    override fun onDraw(canvas: Canvas) {
        val hoja = hoja ?: return
        val utensilio = utensilioDe(hoja)
        val zona = hoja.zona
        canvas.save()
        canvas.concat(aVista)
        canvas.save()
        canvas.clipRect(zona.izquierda, zona.arriba, zona.derecha, zona.abajo)
        canvas.drawRect(zona.izquierda, zona.arriba, zona.derecha, zona.abajo, papel)
        val enPdf = hoja.fondo != null
        papelHoja.dibujar(canvas, if (enPdf) hoja.papel.juntoAPdf else hoja.papel, hoja.ancho, hoja.alto, hoja.margen, enPdf)
        fondo.dibujar(canvas)
        objetos.dibujar(canvas, utensilio?.cambiados.orEmpty())
        canvas.restore()
        // Lo escrito puede salirse un poco por abajo, pero no invadir la hoja siguiente.
        val sobra = SOBRA * hoja.ancho
        canvas.clipRect(-LEJOS, zona.arriba - sobra, LEJOS, zona.abajo + sobra)
        ajuste.setScale(1 / escala, 1 / escala)
        ajuste.preTranslate(-origenX, -origenY)
        canvas.concat(ajuste) // otra vez en píxeles, con el recorte puesto

        if (grabadaSobre != hoja.colorHoja) { // la tinta puede verse de otro color
            grabadaSobre = hoja.colorHoja
            resaltados.clear()
            escritos.clear()
        }
        if (resaltados.isEmpty() && escritos.isEmpty()) {
            grabadaEn.set(aVista)
            grabadaEscala = escala
            grabadaX = origenX
            grabadaY = origenY
        }
        // El resaltador va debajo de lo escrito, para que no destiña la tinta.
        reparto.actualizar(hoja.trazos, hoja.reordenes)
        dibujarBloques(canvas, utensilio, resaltados, reparto.debajo)
        dibujarBloques(canvas, utensilio, escritos, reparto.encima)
        canvas.restore()
    }

    private fun dibujarBloques(canvas: Canvas, utensilio: Utensilio?, bloques: MutableList<Bloque>, repartidos: List<List<Trazo>>) {
        // Se agrupa antes de ocultar lo que tiene una herramienta: así solo cambia el bloque afectado.
        val ocultos = utensilio?.ocultos.orEmpty()
        val sustitutos = utensilio?.sustitutos.orEmpty()
        val grupos = if (ocultos.isEmpty() && sustitutos.isEmpty()) repartidos else repartidos.map { grupo ->
            if (sustitutos.isEmpty()) grupo.filter { it !in ocultos }
            else grupo.flatMap { sustitutos[it] ?: if (it in ocultos) emptyList() else listOf(it) }
        }
        if (!canvas.isHardwareAccelerated) return grupos.forEach { dibujar(canvas, it, aVista) }

        grupos.forEachIndexed { i, grupo ->
            when {
                i >= bloques.size -> bloques.add(Bloque(grupo))
                // Android puede vaciar lo grabado mientras la hoja no se ve: dibujarlo así no pinta nada y faltaría tinta.
                bloques[i].trazos != grupo || !bloques[i].nodo.hasDisplayList() -> bloques[i] = Bloque(grupo)
            }
        }
        while (bloques.size > grupos.size) bloques.removeAt(bloques.lastIndex)

        // Lleva lo grabado con la ampliación anterior a la posición actual.
        grabadaEn.invert(ajuste)
        ajuste.postConcat(aVista)
        canvas.save()
        canvas.concat(ajuste)
        for (bloque in bloques) canvas.drawRenderNode(bloque.nodo)
        canvas.restore()
    }

    private fun dibujar(canvas: Canvas, trazos: List<Trazo>, matriz: Matrix) {
        val colorHoja = hoja?.colorHoja ?: return
        canvas.save()
        canvas.concat(matriz)
        for (trazo in trazos) pintor.draw(canvas, trazo.tintaSobre(colorHoja), matriz)
        canvas.restore()
    }

    private companion object {
        const val TRAZOS_POR_BLOQUE = 100
        const val LEJOS = 1e6f

        /** Lo que puede asomar la tinta por arriba y por abajo, en anchos de hoja: la mitad del hueco. */
        const val SOBRA = (Tira.SEPARACION / 2).toFloat()
    }
}
