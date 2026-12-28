package io.github.jgarro123.lasnotas

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.core.graphics.withTranslation
import io.github.jgarro123.lasnotas.almacen.Contenido
import io.github.jgarro123.lasnotas.almacen.DE_ABAJO_ARRIBA
import io.github.jgarro123.lasnotas.almacen.Enlace
import io.github.jgarro123.lasnotas.almacen.Cuadrito
import io.github.jgarro123.lasnotas.almacen.EnlaceInterno
import io.github.jgarro123.lasnotas.almacen.Imagen
import io.github.jgarro123.lasnotas.almacen.ImagenRecibida
import io.github.jgarro123.lasnotas.almacen.Objeto
import io.github.jgarro123.lasnotas.almacen.Texto
import java.time.Instant
import java.util.UUID
import kotlin.math.abs
import kotlin.math.hypot

/** Elegir, mover, agrandar y girar las imágenes y los textos de la página. */
class Objetos(private val mesa: Mesa) : Utensilio {
    private val pagina get() = mesa.pagina

    /** Un arrastre en marcha: siempre se calcula desde el principio, para no acumular errores. */
    private class Arrastre(val objeto: Objeto, val control: Control, var x: Float, var y: Float, val yaEstabaElegido: Boolean)

    private var arrastre: Arrastre? = null
    private var colocando: ColocacionCuadrito? = null
    private var punta: Punto? = null
    internal val ajustandoCuadrito get() = colocando != null || arrastre?.objeto?.esCuadro == true

    /** El objeto como va quedando. Null hasta que el toque se mueve de verdad. */
    private var provisional: Objeto? = null
    override val cambiados get() = provisional?.let { mapOf(it.id to it) }.orEmpty()
    override val marco get() = if (arrastre != null) null else pagina.elegido?.marco

    private val linea by lazy {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = AZUL
        }
    }
    private val relleno by lazy { Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE } }

    private fun radioDelAro(marco: Recuadro) = maxOf(ALCANCE / 2 * mesa.dp, marco.ancho * 0.72f + 3f * mesa.dp)

    private fun controlEn(elegido: Objeto?, x: Float, y: Float): Control? {
        val marco = elegido?.takeUnless { it.bloqueado }?.marco ?: return null
        val alcance = ALCANCE * mesa.dp
        if (elegido.esCuadro && marco.ancho < 2 * alcance) {
            val distancia = hypot(x - marco.centroX, y - marco.centroY)
            return Control.DENTRO.takeIf { distancia <= radioDelAro(marco) + 2f * mesa.dp }
        }
        if (elegido.esIcono && marco.ancho < alcance && marco.holgado(0f, alcance).contiene(x, y)) return Control.DENTRO
        return marco.controlEn(x, y, alcance, SEPARACION * mesa.dp, ladoGiro(marco), controles(elegido))
    }

    override fun agarra(x: Float, y: Float) = controlEn(pagina.elegido, x, y) != null

    /** Aunque esté activo un pincel, la punta puede mover el cuadrito ya seleccionado. */
    internal fun agarraCuadrito(x: Float, y: Float): Boolean {
        val elegido = pagina.elegido ?: return false
        return elegido.esCuadro && controlEn(elegido, x, y) != null
    }

    override fun bajar(x: Float, y: Float) {
        if (pagina.imagenes.esperando) {
            punta = Punto(x, y)
            mesa.redibujar()
            return
        }
        pagina.colocandoCuadrito?.let {
            colocando = it
            punta = Punto(x, y)
            mesa.redibujar()
            return
        }
        val elegido = pagina.elegido
        val control = controlEn(elegido, x, y)
        if (elegido != null && control != null) {
            arrastre = Arrastre(elegido, control, x, y, yaEstabaElegido = true)
            return
        }
        val tocado = pagina.objetos.en(x, y, mesa.dp)
        pagina.objetoElegido = tocado?.id
        if (tocado != null && !tocado.bloqueado) arrastre = Arrastre(tocado, Control.DENTRO, x, y, yaEstabaElegido = false)
        mesa.redibujar()
    }

    override fun mover(x: Float, y: Float) {
        punta?.let {
            if (hypot(x - it.x, y - it.y) >= mesa.dp) {
                punta = Punto(x, y)
                mesa.redibujar()
            }
            return
        }
        val a = arrastre ?: return
        // Un toque nunca es del todo quieto: hasta aquí todavía no se quiere mover nada.
        if (provisional == null) {
            val preciso = a.objeto.esCuadro && a.yaEstabaElegido && !mesa.tocaUnDedo
            val margen = if (mesa.tocaUnDedo) Gestos.MARGEN else if (preciso) 2f else 4f
            if (hypot(x - a.x, y - a.y) < margen * mesa.dp) return
            // Se cuenta desde aquí: sin el salto de lo recorrido mientras se decidía.
            if (!preciso) {
                a.x = x
                a.y = y
            }
        }
        val hoja = pagina.hoja ?: return
        // Al moverlo puede salirse de la hoja: al soltar se ve en cuál queda.
        provisional = if (a.control == Control.DENTRO) a.objeto.con(a.objeto.marco?.arrastrado(a.control, a.x, a.y, x, y, MINIMO))
        else arrastrado(a.objeto, a.control, a.x, a.y, x, y, hoja)
        mesa.redibujarTrazos()
        mesa.redibujar()
    }

    override val lleva get() = arrastre?.control == Control.DENTRO && provisional != null

    /** Queda en la hoja donde cae su centro o, entre dos, en la más cercana. Si no está lista, no sale de la suya. */
    private fun soltar(viejo: Objeto, movido: Objeto) {
        val hoja = pagina.hoja ?: return
        val marco = movido.marco ?: return
        val (destino, punto) = mesa.lugarDe(Punto(marco.centroX, marco.centroY))
        if (destino != null && (viejo.contenido as? EnlaceInterno)?.destino == destino.paginaId) return
        if (destino == null || destino === hoja) pagina.cambiarObjeto(viejo, movido.con(hoja.zona.retener(marco)))
        else pagina.trasladarObjeto(viejo, movido.enOtraHoja(hoja.ancho, destino, punto), destino)
    }

    override fun levantar() {
        if (punta != null && colocando == null) {
            val punto = punta
            punta = null
            if (pagina.imagenes.esperando) pagina.imagenes.pegar(punto)
            mesa.redibujar()
            return
        }
        colocando?.let { pendiente ->
            val punto = punta
            colocando = null
            punta = null
            if (punto != null) pagina.colocarCuadrito(pendiente, punto)
            mesa.redibujar()
            return
        }
        val a = arrastre
        val nuevo = provisional
        arrastre = null
        provisional = null
        when {
            a == null -> Unit
            nuevo != null && a.control == Control.DENTRO -> soltar(a.objeto, nuevo)
            nuevo != null -> pagina.cambiarObjeto(a.objeto, nuevo)
            // Segundo toque sobre un texto: volver a escribirlo.
            a.yaEstabaElegido && a.control == Control.DENTRO && a.objeto.contenido is Texto -> pagina.editandoTexto = true
        }
        mesa.redibujar()
    }

    override fun cancelar() {
        colocando = null
        punta = null
        arrastre = null
        if (provisional != null) {
            provisional = null
            mesa.redibujarTrazos()
        }
        mesa.redibujar()
    }

    override fun guardar() {
        cancelar()
        pagina.objetoElegido = null
        pagina.editandoTexto = false
    }

    override fun dibujar(canvas: Canvas) {
        if (pagina.imagenes.esperando) {
            val punto = punta ?: return
            val sitio = pagina.imagenes.marcoEn(punto) ?: return
            contorno(canvas, sitio, AZUL)
            return
        }
        colocando?.let { pendiente ->
            val punto = punta ?: return
            val marco = pendiente.cuadro.marco ?: return
            val hoja = pagina.hoja ?: return
            val escala = hoja.ancho / pendiente.origen.ancho
            if (!hoja.zona.contiene(punto.x, punto.y)) return
            val lado = (marco.ancho * escala).coerceAtLeast(Cuadrito.MINIMO)
            val sitio = hoja.zona.meter(Recuadro(punto.x, punto.y, lado, lado, marco.giro))
            canvas.withTranslation(sitio.centroX, sitio.centroY) {
                scale(lado / marco.ancho, lado / marco.ancho)
                translate(-marco.centroX, -marco.centroY)
                mesa.dibujarObjeto(this, pendiente.cuadro)
            }
            return
        }
        val objeto = provisional ?: pagina.elegido ?: return
        val marco = pagina.marcoVisible(objeto) ?: return
        val dp = mesa.dp
        if (provisional != null) dibujarLoQueSale(canvas, objeto, marco)
        if (objeto.esCuadro && marco.ancho < 2 * ALCANCE * dp) {
            // Sin manijas que tapen la flecha. Incluso en Mini se ve por dónde cogerlo.
            linea.color = AZUL
            linea.strokeWidth = 1.5f * dp
            canvas.drawCircle(marco.centroX, marco.centroY, radioDelAro(marco), linea)
            return
        }
        contorno(canvas, marco, if (objeto.bloqueado) 0xFF777C84.toInt() else AZUL)
        if (objeto.bloqueado) return
        val lado = ladoGiro(marco)
        val desde = marco.posicion(lado)
        val giro = marco.posicion(Control.GIRO, SEPARACION * dp, lado)
        canvas.drawLine(desde.x, desde.y, giro.x, giro.y, linea)
        for (p in controles(objeto).map { marco.posicion(it) } + giro) {
            canvas.drawCircle(p.x, p.y, 7 * dp, relleno)
            canvas.drawCircle(p.x, p.y, 7 * dp, linea)
        }
    }

    private fun contorno(canvas: Canvas, marco: Recuadro, color: Int) {
        linea.strokeWidth = 1.5f * mesa.dp
        linea.color = color
        val e = marco.esquinas()
        for (i in e.indices) canvas.drawLine(e[i].x, e[i].y, e[(i + 1) % 4].x, e[(i + 1) % 4].y, linea)
    }

    /** Dentro de su hoja lo sigue pintando ella, debajo de lo escrito. */
    private fun dibujarLoQueSale(canvas: Canvas, objeto: Objeto, marco: Recuadro) {
        val zona = pagina.hoja?.zona ?: return
        val l = marco.limites()
        if (l.izquierda >= zona.izquierda && l.derecha <= zona.derecha && l.arriba >= zona.arriba && l.abajo <= zona.abajo) return
        canvas.save()
        canvas.clipOutRect(zona.izquierda, zona.arriba, zona.derecha, zona.abajo)
        mesa.dibujarObjeto(canvas, objeto)
        canvas.restore()
    }

    private fun ladoGiro(marco: Recuadro): Control {
        val hoja = pagina.hoja ?: return Control.ARRIBA
        return marco.ladoParaGiro(SEPARACION * mesa.dp, hoja.zona)
    }

    /** Un texto también se puede ensanchar: los renglones se reparten otra vez. */
    private fun controles(objeto: Objeto) = when {
        objeto.contenido is Texto -> Control.ESQUINAS + Control.DERECHA + Control.IZQUIERDA
        objeto.contenido is EnlaceInterno && !objeto.esIcono -> Control.ESQUINAS + Control.LADOS
        else -> Control.ESQUINAS
    }

    private companion object {
        const val AZUL = 0xFF1E66D0.toInt()
        const val SEPARACION = 36f
    }
}

/** Lo que alcanza un toque, en dp. */
private const val ALCANCE = 24f
private val Objeto.esIcono get() = (contenido as? EnlaceInterno)?.icono == true || (contenido as? Enlace)?.esCuadro == true

/** El de más arriba que hay en ese punto. Uno diminuto también se puede tocar. */
internal fun List<Objeto>.en(x: Float, y: Float, dp: Float): Objeto? =
    filter { it.marco?.holgado(0f, ALCANCE * dp)?.contiene(x, y) == true }.maxWithOrNull(DE_ABAJO_ARRIBA)

/** Lo mínimo que puede medir un objeto por su lado mayor, en unidades de página. */
private const val MINIMO = 20f

internal fun arrastrado(objeto: Objeto, control: Control, desdeX: Float, desdeY: Float, x: Float, y: Float, hoja: Hoja<*>): Objeto {
    val antes = objeto.marco ?: return objeto
    val minimo = when {
        (objeto.contenido as? Enlace)?.esCuadro == true -> Cuadrito.MINIMO
        objeto.esIcono -> AjusteEnlace.MINIMO
        else -> MINIMO
    }
    var marco = antes.arrastrado(control, desdeX, desdeY, x, y, minimo)
    // El centro no sale de la hoja: siempre queda algo a la vista para volver a cogerlo.
    if (control == Control.DENTRO) marco = hoja.zona.retener(marco)
    val enlace = objeto.contenido as? Enlace
    if (enlace != null && !enlace.esCuadro && control in Control.ESQUINAS) {
        // La letra crece con la etiqueta: los renglones no cambian.
        val tamano = enlace.tamano * marco.ancho / antes.ancho
        return if (tamano in Texto.TAMANOS) objeto.con(marco, enlace.copy(tamano = tamano)) else objeto
    }
    val texto = objeto.contenido as? Texto
    if (texto == null || control == Control.DENTRO || control == Control.GIRO) return objeto.con(marco)
    if (control in Control.LADOS) return objeto.con(marco.conAlto(maquetar(texto, marco.ancho).height.toFloat()))
    // Por una esquina crece la letra. Al llegar a su límite, el cuadro tampoco sigue.
    val nuevo = texto.copy(tamano = (texto.tamano * marco.ancho / antes.ancho).coerceIn(Texto.TAMANOS))
    if (nuevo.tamano == texto.tamano) return objeto
    return objeto.con(marco.conAlto(maquetar(nuevo, marco.ancho).height.toFloat()), nuevo)
}

/**
 * El mismo en otra hoja, con el centro en [centro] y, si cabe, entero dentro. Tiene otro id. Se ve igual de grande: todas
 * las hojas se muestran igual de anchas, así que cambia lo que mide en unidades de página.
 */
internal fun Objeto.enOtraHoja(anchoDe: Float, destino: Hoja<*>, centro: Punto): Objeto {
    val f = destino.ancho / anchoDe
    fun letra(tamano: Float) = (tamano * f).coerceIn(Texto.TAMANOS)
    val ajustado = when (val c = contenido) {
        is Texto -> c.copy(tamano = letra(c.tamano))
        is Enlace -> c.copy(tamano = letra(c.tamano), plegada = c.plegada?.let { Enlace.Plegada(it.ancho * f, it.alto * f) })
        else -> c
    }
    val puesto = marco?.enOtraHoja(anchoDe, destino.ancho)?.copy(centroX = centro.x, centroY = centro.y)?.dentroDe(destino.zona)
    return conId(UUID.randomUUID().toString()).con(puesto, ajustado)
}

/** Dónde poner algo nuevo: en el centro de lo que se ve. */
private fun Pagina.centro(): Punto {
    val z = zonaVisible ?: return Punto(ANCHO_PAGINA / 2, ALTO_PAGINA / 2)
    return Punto((z.izquierda + z.derecha) / 2, (z.arriba + z.abajo) / 2)
}

private fun Pagina.poner(objeto: Objeto) {
    agregarObjeto(objeto)
    herramienta = Herramienta.OBJETOS
    objetoElegido = objeto.id
}

private fun nuevoObjeto(marco: Recuadro, contenido: Contenido) =
    Objeto(UUID.randomUUID().toString(), Instant.now().toString(), marco, contenido)

/** Queda elegida, para colocarla enseguida. Ocupa como mucho seis décimos de lo que se ve. */
fun Pagina.ponerImagen(imagen: ImagenRecibida) {
    val visible = zonaVisible ?: Limites(0f, 0f, ANCHO_PAGINA, ALTO_PAGINA)
    val (ancho, alto) = encajar(imagen.medida.ancho.toFloat(), imagen.medida.alto.toFloat(), visible.ancho * 0.6f, visible.alto * 0.6f)
    val centro = centro()
    poner(nuevoObjeto(Recuadro(centro.x, centro.y, ancho, alto), Imagen(imagen.archivo)))
}

/** El mayor tamaño con esa proporción que cabe en el espacio. */
internal fun encajar(ancho: Float, alto: Float, anchoMaximo: Float, altoMaximo: Float): Pair<Float, Float> {
    val factor = minOf(anchoMaximo / ancho, altoMaximo / alto)
    // Una tira larguísima no puede quedar tan fina que no se vea ni se toque.
    return (ancho * factor).coerceAtLeast(1f) to (alto * factor).coerceAtLeast(1f)
}

fun Pagina.ponerTexto(texto: Texto) {
    val ancho = anchoNatural(texto, anchoMaximoTexto())
    val centro = centro()
    poner(nuevoObjeto(Recuadro(centro.x, centro.y, ancho, maquetar(texto, ancho).height.toFloat()), texto))
}

/** Cambia el texto, su tamaño o su color. Vacío, lo borra. */
fun Pagina.cambiarTexto(objeto: Objeto, nuevo: Texto) {
    val antes = objeto.contenido as? Texto ?: return
    val marco = objeto.marco ?: return
    if (nuevo == antes) return
    if (nuevo.texto.isBlank()) return borrarObjeto(objeto)
    // Si el cuadro estaba ajustado a su texto, se sigue ajustando; si se le dio un ancho, se respeta.
    val maximo = anchoMaximoTexto()
    val ajustado = abs(anchoNatural(antes, maximo) - marco.ancho) < 1.5f
    val ancho = if (ajustado) anchoNatural(nuevo, maximo) else marco.ancho
    cambiarObjeto(objeto, objeto.con(marco.copy(ancho = ancho).conAlto(maquetar(nuevo, ancho).height.toFloat()), nuevo))
}

private fun Pagina.anchoMaximoTexto() = (hoja?.ancho ?: ANCHO_PAGINA) * 0.7f
