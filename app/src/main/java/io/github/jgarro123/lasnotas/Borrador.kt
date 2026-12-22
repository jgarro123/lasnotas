package io.github.jgarro123.lasnotas

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.ink.geometry.ImmutableSegment
import androidx.ink.geometry.ImmutableVec
import androidx.ink.geometry.MutableParallelogram

/** Quita trazos enteros. También se usa con el botón del lápiz y con su punta de borrador. */
class Borrador(private val mesa: Mesa) : Utensilio {
    private val borrados = HashSet<Trazo>()
    override val ocultos: Set<Trazo> get() = borrados

    private var tocando = false
    private var x = 0f
    private var y = 0f
    private val franja = MutableParallelogram()
    private val radio get() = 10 * mesa.dp
    private val pintura = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.GRAY
    }

    override fun bajar(x: Float, y: Float) {
        tocando = true
        this.x = x
        this.y = y
        mover(x, y)
    }

    override fun mover(x: Float, y: Float) {
        // Se prueba toda la franja recorrida: un movimiento rápido no se salta trazos.
        val radio = radio
        franja.populateFromSegmentAndPadding(ImmutableSegment(ImmutableVec(this.x, this.y), ImmutableVec(x, y)), radio)
        val izquierda = minOf(this.x, x) - radio
        val derecha = maxOf(this.x, x) + radio
        val arriba = minOf(this.y, y) - radio
        val abajo = maxOf(this.y, y) + radio

        val antes = borrados.size
        for (candidato in mesa.pagina.trazos) {
            val contorno = candidato.contorno ?: continue
            if (candidato !in borrados && contorno.intersects(izquierda, arriba, derecha, abajo) &&
                candidato.tinta.shape.computeCoverageIsGreaterThan(franja, 0f)
            ) borrados += candidato
        }
        if (borrados.size != antes) mesa.redibujarTrazos()
        this.x = x
        this.y = y
        mesa.redibujar()
    }

    override fun levantar() {
        mesa.pagina.borrar(borrados.toSet())
        cancelar()
    }

    override fun cancelar() {
        tocando = false
        if (borrados.isNotEmpty()) {
            borrados.clear()
            mesa.redibujarTrazos()
        }
        mesa.redibujar()
    }

    override fun dibujar(canvas: Canvas) {
        if (!tocando) return
        pintura.strokeWidth = mesa.dp
        canvas.drawCircle(x, y, radio, pintura)
    }
}
