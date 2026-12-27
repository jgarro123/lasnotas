package io.github.jgarro123.lasnotas

import io.github.jgarro123.lasnotas.almacen.Lado

/**
 * De -1 a 1, hacia dónde y con cuánta fuerza se desplazan las hojas al arrastrar algo hasta [zona] del borde. Crece
 * poco a poco: cerca del borde se puede soltar con calma.
 */
fun empuje(donde: Float, inicio: Float, fin: Float, zona: Float): Float {
    val hondo = maxOf(inicio + zona - donde, donde - (fin - zona), 0f)
    val fuerza = minOf(hondo / zona, 1f)
    return if (donde < (inicio + fin) / 2) -fuerza * fuerza else fuerza * fuerza
}

/**
 * Dónde cae cada hoja en la pantalla. Son solo cuentas, sin Android, para poder probar que el trazo queda
 * justo donde se apoya el lápiz.
 *
 * Todo se cuenta desde la hoja activa: [origenX] y [origenY] son el píxel donde cae su 0,0, que es la esquina
 * del **original**, no la de la hoja si se amplió por la izquierda o por arriba. Los originales de todas se ven
 * igual de anchos y alineados; lo ampliado asoma alrededor sin moverlos.
 */
class Colocacion {
    /** La que se está mostrando. Al cambiarla hay que decir cuál es la activa. */
    var tira = Tira("", emptyList())
        private set

    /** El puesto de la activa, o -1 si no hay. */
    var indice = -1
        private set

    // Lo que mide la vista, y lo que le tapan las barras por arriba y por abajo.
    var ancho = 0
    var alto = 0
    var margenArriba = 0f
    var margenAbajo = 0f

    /** 1: el original llena el ancho de la vista. */
    var aumento = 1f
    var origenX = 0f
    var origenY = 0f

    fun poner(nueva: Tira, activa: String?) {
        tira = nueva
        indice = nueva.indiceDe(activa)
    }

    /** Lo que mide de ancho cualquier original, en píxeles. */
    val anchoOriginal get() = ancho.toDouble() * aumento

    /** Píxeles por unidad de página. */
    fun escalaDe(i: Int) = (anchoOriginal / tira.hojas[i].ancho).toFloat()
    val escala get() = if (indice < 0) 0f else escalaDe(indice)

    private fun aPixel(enTira: Double) = origenY + (enTira - tira.cero(indice)) * anchoOriginal

    /** El píxel del 0,0 de la hoja [i]. */
    fun origenDe(i: Int): Double = if (i == indice) origenY.toDouble() else aPixel(tira.cero(i))

    /** Los píxeles donde empieza y acaba la hoja [i], con lo ampliado. */
    fun arribaDe(i: Int) = aPixel(tira.arriba(i))
    fun abajoDe(i: Int) = aPixel(tira.abajo(i))
    fun izquierdaDe(i: Int) = origenX + tira.hojas[i].zona.izquierda * escalaDe(i)
    fun derechaDe(i: Int) = origenX + tira.hojas[i].zona.derecha * escalaDe(i)

    /** De píxeles de la vista a la altura en la tira. */
    fun enTira(y: Float): Double = (y - origenY) / anchoOriginal + tira.cero(indice)

    val visibles get() = tira.entre(enTira(0f), enTira(alto.toFloat()))

    /** Cuántos píxeles de alto se ven de la hoja [i], sin contar lo que tapa la barra. Negativo si está lejos. */
    fun seVe(i: Int) = minOf(abajoDe(i), alto.toDouble()) - maxOf(arribaDe(i), margenArriba.toDouble())

    /** La activa pasa a ser otra: nada se mueve en la pantalla, solo se cuenta desde ella. */
    fun activar(i: Int) {
        val y = origenDe(i)
        indice = i
        origenY = y.toFloat()
    }

    /** ¿Está ese píxel sobre la hoja [i], o a menos de [holgura]? Solo mira los lados. */
    fun dentroDe(i: Int, x: Float, holgura: Float) = x >= izquierdaDe(i) - holgura && x <= derechaDe(i) + holgura

    /** El punto de la hoja activa que hay bajo ese píxel. */
    fun aPagina(x: Float, y: Float) = Punto((x - origenX) / escala, (y - origenY) / escala)

    /** De las unidades de la hoja [i] a las de la activa: la escala y dónde cae su 0,0. A los lados todas empiezan igual. */
    fun respectoALaActiva(i: Int): Pair<Float, Float> = escalaDe(i) / escala to ((origenDe(i) - origenY) / escala).toFloat()

    /** Un punto contado desde la hoja activa, que puede caer fuera de ella: qué hoja hay a esa altura y dónde cae en ella. */
    fun desdeLaActiva(p: Punto): Pair<Int, Punto>? {
        if (indice < 0 || ancho == 0) return null
        val y = origenY + p.y * escala
        val i = tira.en(enTira(y))
        return i to Punto(p.x * escala / escalaDe(i), ((y - origenDe(i)) / escalaDe(i)).toFloat())
    }

    /** Qué hoja hay bajo ese píxel, sea o no la activa, y en qué punto suyo. Null si es la mesa. */
    fun hojaEn(x: Float, y: Float): Pair<Int, Punto>? {
        if (indice < 0 || ancho == 0) return null
        val i = tira.en(enTira(y))
        val punto = Punto((x - origenX) / escalaDe(i), ((y - origenDe(i)) / escalaDe(i)).toFloat())
        return (i to punto).takeIf { tira.hojas[i].zona.contiene(punto.x, punto.y) }
    }

    // --- Encuadrar y ampliar ---

    /** Con qué aumento cabe a lo ancho la hoja activa, con lo ampliado. */
    val aumentoCompleta get() = tira.hojas[indice].let { it.ancho / it.zona.ancho }

    /** Hasta la mitad de la vista, como siempre, o hasta que quepa la más ancha del cuaderno. */
    val aumentoMinimo get() = minOf(MINIMO, (1 / (1 + tira.izquierda + tira.derecha)).toFloat())

    /** El borde de arriba de la hoja activa, justo bajo la barra. */
    fun subir() {
        origenY = (margenArriba + (tira.cero(indice) - tira.arriba(indice)) * anchoOriginal).toFloat()
    }

    /** La hoja activa desde su esquina, entera a lo ancho o con el aumento que hubiera. */
    fun encuadrar(conservarAumento: Boolean) {
        if (!conservarAumento) aumento = aumentoCompleta
        origenX = -tira.hojas[indice].zona.izquierda * escala
        subir()
        limitar()
    }

    /**
     * La hoja activa se ve entera a lo ancho. Si otra del cuaderno es más ancha, también se podría correr de lado,
     * pero al bajar con el dedo un poco torcido sería un estorbo.
     */
    val cabeALoAncho get() = indice >= 0 && izquierdaDe(indice) >= -1f && derechaDe(indice) <= ancho + 1f

    /** Esa altura de la hoja activa, a tres décimos de lo que se ve: arriba queda contexto y debajo, sitio para escribir. */
    fun acercar(y: Float, centroX: Float? = null) {
        if (centroX != null) origenX = ancho / 2f - centroX * escala
        origenY = margenArriba + (alto - margenArriba) * 0.3f - y * escala
        limitar()
    }

    /** Deja a la vista lo que se acaba de añadir en ese lado, alejando solo si hace falta y se permite. */
    fun mostrar(lado: Lado, conservarAumento: Boolean) {
        if (!conservarAumento && aumento > aumentoCompleta) mover(0f, margenArriba, 0f, margenArriba, aumentoCompleta / aumento)
        when (lado) {
            Lado.IZQUIERDA -> origenX += maxOf(0f, -izquierdaDe(indice))
            Lado.DERECHA -> origenX -= maxOf(0f, derechaDe(indice) - ancho)
            Lado.ARRIBA -> subir()
            Lado.ABAJO -> Unit // está más abajo, donde ya se va a buscar
        }
        limitar()
    }

    /** Lo que estaba en (xAntes, yAntes) pasa a (x, y), [factor] veces más grande. */
    fun mover(xAntes: Float, yAntes: Float, x: Float, y: Float, factor: Float) {
        val nuevo = (aumento * factor).coerceIn(aumentoMinimo, MAXIMO)
        val veces = nuevo / aumento
        aumento = nuevo
        origenX = x - (xAntes - origenX) * veces
        origenY = y - (yAntes - origenY) * veces
        limitar()
    }

    fun limitar() {
        origenX = limitarX(origenX)
        origenY = limitarY(origenY)
    }

    /** El mismo tope para todo el cuaderno: si dependiera de la hoja que se ve, al bajar saltaría de lado. */
    fun limitarX(x: Float) = limitarTira(x, tira.izquierda * anchoOriginal, (1 + tira.derecha) * anchoOriginal, ancho.toFloat(), 0f, 0f)

    fun limitarY(y: Float): Float {
        val cero = tira.cero(indice)
        return limitarTira(y, cero * anchoOriginal, (tira.alto - cero) * anchoOriginal, alto.toFloat(), margenArriba, margenAbajo)
    }

    companion object {
        const val MINIMO = 0.5f

        /** Se mide sobre el original: ampliar la hoja no quita aumento para escribir pequeño. */
        const val MAXIMO = 8f
    }
}
