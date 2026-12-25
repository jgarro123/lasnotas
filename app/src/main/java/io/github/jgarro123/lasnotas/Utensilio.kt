package io.github.jgarro123.lasnotas

import android.graphics.Canvas
import io.github.jgarro123.lasnotas.almacen.Objeto

/** Lo que una herramienta puede usar del lienzo. */
interface Mesa {
    val pagina: Pagina

    /** Cuántas unidades de página mide un dp con la ampliación actual: para tamaños fijos en pantalla. */
    val dp: Float

    /** Toca un dedo, no el lápiz: tiembla más. */
    val tocaUnDedo: Boolean get() = false

    /** La parte de la hoja que se ve en la pantalla. */
    val visible: Limites get() = pagina.hoja?.zona ?: Limites(0f, 0f, ANCHO_PAGINA, ALTO_PAGINA)

    /** La hoja lista de la que más se ve. */
    val masVisible: Hoja<Trazo>? get() = pagina.hoja

    /** Qué hoja hay a la altura de un punto que puede caer fuera de la activa, y dónde cae en ella. La hoja es null si no está lista. */
    fun lugarDe(punto: Punto): Pair<Hoja<Trazo>?, Punto> = pagina.hoja to punto

    /** Cómo pasar de las unidades de esa hoja a las de la activa: la escala y cuánto más abajo empieza. Null si no se ve. */
    fun respectoALaActiva(id: String): Pair<Float, Float>? = if (pagina.hoja?.paginaId == id) 1f to 0f else null

    /** Pinta un objeto de la hoja activa como se ve en ella. [canvas] ya está en unidades de página. */
    fun dibujarObjeto(canvas: Canvas, objeto: Objeto) {}

    /** Vuelve a dibujar lo que pinta la herramienta. */
    fun redibujar()

    /** Vuelve a dibujar los trazos, por ejemplo si cambió [Utensilio.ocultos]. */
    fun redibujarTrazos()
}

/**
 * Una herramienta que no deja tinta: borrador, lazo… Cada una vive en su archivo y se registra en
 * [LienzoView]. Todas las coordenadas están en unidades de página.
 *
 * La tinta no pasa por aquí: el camino del lápiz sigue siendo directo.
 */
interface Utensilio {
    fun bajar(x: Float, y: Float)

    /** Ahí hay algo de lo ya elegido, aunque caiga fuera de la hoja: un control del recuadro puede asomar sobre la siguiente. */
    fun agarra(x: Float, y: Float): Boolean = false
    fun mover(x: Float, y: Float)
    fun levantar()

    /** El toque no valía (era la palma, o empezó un gesto): se descarta lo que iba haciendo. */
    fun cancelar()

    /** Lleva algo que puede ir a otra hoja: cerca del borde de la pantalla, las hojas se desplazan. */
    val lleva: Boolean get() = false

    /** Se cambió de herramienta o de página: no debe quedar nada a la vista. */
    fun guardar() = cancelar()

    /** Encima de la página, también sin tocar la pantalla mientras sea la herramienta elegida. */
    fun dibujar(canvas: Canvas) {}

    /** Trazos que el lienzo no debe dibujar porque se están borrando, o porque los pinta la herramienta. */
    val ocultos: Set<Trazo> get() = emptySet()

    /** Imágenes y textos que se están moviendo, por su id: el lienzo los dibuja así mientras tanto. */
    val cambiados: Map<String, Objeto> get() = emptyMap()

    /** Lo que está elegido, para poner al lado sus opciones. Null si no hay nada o se está moviendo. */
    val marco: Recuadro? get() = null

    /** Radio de lo que tocará, para mostrarlo al acercar el lápiz. Con 0 se ve solo un punto. */
    val alcance: Float get() = 0f

    /**
     * Trazos que por ahora se ven de otra forma: en su lugar, el lienzo dibuja los de su lista. Se
     * consulta una vez por fotograma. Avisar con [Mesa.redibujarTrazos] cuando cambie.
     */
    val sustitutos: Map<Trazo, List<Trazo>> get() = emptyMap()
}
