package io.github.jgarro123.lasnotas

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint

/**
 * Quita trazos enteros, solo la parte que toca o todo lo que se rodea, según [Pagina.borrador].
 * También se usa con el botón del lápiz y con su punta de borrador.
 *
 * Mientras se borra, la página no cambia: el lienzo dibuja [sustitutos]. Al levantar se guarda todo en
 * un solo paso de deshacer.
 */
class Borrador(private val mesa: Mesa) : Utensilio {
    /** Un trazo por el que pasa el borrador. Se prepara una vez por cada toque. */
    private class Tocado(val trazo: Trazo) {
        val guardado = trazo.aGuardado(trazo.ordenGuardado ?: 0)
        val recorrido = trazo.tinta.aRecorrido(guardado.puntos)
        var borrado = emptyList<Tramo>()
        var pedazos = emptyMap<Tramo, Trazo?>()
        var alDia = true
    }

    private val tocados = HashMap<Trazo, Tocado>()
    private val cambios = HashMap<Trazo, List<Trazo>>()
    private var alDia = true

    private var ajuste = AjusteBorrador()
    private var tocando = false
    private var x = 0f
    private var y = 0f
    private val radio get() = ajuste.tamano.radio * mesa.dp
    private val pintura = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.GRAY
    }

    /** Lo que se va rodeando, si se borra así. */
    private var camino: Camino? = null
    private val linea = Paint(pintura).apply { color = ROJO }
    private val zona = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ROJO and 0x00FFFFFF or 0x26000000 }

    override val alcance get() = mesa.pagina.borrador.let { if (it.rodear) 0f else it.tamano.radio * mesa.dp }

    override fun bajar(x: Float, y: Float) {
        ajuste = mesa.pagina.borrador
        if (ajuste.rodear) {
            camino = Camino(x, y)
            return
        }
        tocando = true
        this.x = x
        this.y = y
        mover(x, y)
    }

    override fun mover(x: Float, y: Float) {
        camino?.let {
            if (it.seguir(x, y, mesa.dp)) mesa.redibujar()
            return
        }
        // Se prueba todo lo recorrido: un movimiento rápido no se salta trazos.
        val pasada = Pasada(this.x, this.y, x, y, radio)
        val izquierda = minOf(this.x, x) - radio
        val derecha = maxOf(this.x, x) + radio
        val arriba = minOf(this.y, y) - radio
        val abajo = maxOf(this.y, y) + radio

        for (trazo in mesa.pagina.trazos) {
            val contorno = trazo.contorno ?: continue
            if (!contorno.intersects(izquierda, arriba, derecha, abajo)) continue
            if (!seBorra(trazo)) continue
            val tocado = tocados.getOrPut(trazo) { Tocado(trazo) }
            if (!ajuste.parcial && tocado.borrado.isNotEmpty()) continue
            val borrado = tocado.borrado.unir(tocado.recorrido.tocado(pasada))
            if (borrado == tocado.borrado) continue
            tocado.borrado = borrado
            tocado.alDia = false
            alDia = false
        }
        if (!alDia) mesa.redibujarTrazos()
        this.x = x
        this.y = y
        mesa.redibujar()
    }

    /**
     * Los pedazos se crean aquí, cuando el lienzo va a dibujarlos: el lápiz avisa varias veces por
     * fotograma y solo importa el último resultado.
     */
    override val sustitutos: Map<Trazo, List<Trazo>>
        get() {
            if (!alDia) tocados.values.forEach { if (!it.alDia) partir(it) }
            alDia = true
            return cambios
        }

    /** [definitivo]: para guardar. Si no, un pedazo largo puede ir en bloques, que solo sirven para verlo. */
    private fun partir(tocado: Tocado, definitivo: Boolean = false) {
        tocado.alDia = true
        val trazo = tocado.trazo
        if (!ajuste.parcial) {
            cambios[trazo] = emptyList()
            return
        }
        // Los pedazos que no cambiaron desde la última vez se aprovechan.
        val recorrido = tocado.recorrido
        val quedan = recorrido.quedan(tocado.borrado)
        val entero = quedan.singleOrNull() == recorrido.entero
        val tramos = if (entero) emptyList() else if (definitivo) quedan else quedan.flatMap(recorrido::enBloques)
        tocado.pedazos = tramos.associateWith { tocado.pedazos[it] ?: trazo.pedazo(tocado.guardado, it) }
        val pedazos = tocado.pedazos.values.filterNotNull()
        // Si algún pedazo no se pudo crear, el trazo se deja como estaba: mejor que perder tinta.
        if (entero || pedazos.size < tocado.pedazos.size) cambios.remove(trazo) else cambios[trazo] = pedazos
    }

    override fun levantar() {
        val pagina = mesa.pagina
        // Lo rodeado se busca solo al levantar: mientras el lápiz se mueve únicamente se dibuja la línea.
        val rodeados = camino?.takeIf { !it.esToque }?.dentro(pagina.trazos.filter(::seBorra)).orEmpty()
        tocados.values.forEach { if (it.borrado.isNotEmpty()) partir(it, definitivo = true) }
        val listos = HashMap(cambios)
        cancelar()
        if (rodeados.isNotEmpty()) pagina.borrar(rodeados.toSet())
        if (listos.isNotEmpty()) pagina.reemplazar(listos)
        if (ajuste.volver && pagina.herramienta == Herramienta.BORRADOR) pagina.herramienta = Herramienta.LAPIZ
    }

    private fun seBorra(trazo: Trazo) = !ajuste.soloResaltador || trazo.pincel.tipo == TipoPincel.RESALTADOR

    override fun cancelar() {
        tocando = false
        camino = null
        tocados.clear()
        alDia = true
        if (cambios.isNotEmpty()) {
            cambios.clear()
            mesa.redibujarTrazos()
        }
        mesa.redibujar()
    }

    override fun dibujar(canvas: Canvas) {
        camino?.takeIf { !it.esToque }?.dibujar(canvas, mesa.dp, linea, zona)
        if (!tocando) return
        // El borde exterior de la línea es el límite exacto de lo que toca.
        pintura.strokeWidth = mesa.dp
        canvas.drawCircle(x, y, radio - mesa.dp / 2, pintura)
    }

    private companion object {
        const val ROJO = 0xFFD32F2F.toInt()
    }
}
