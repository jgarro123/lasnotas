package io.github.jgarro123.secuencias

/**
 * Las que se turnan. Una se ve, otra se prepara y la tercera acaba de quitarse: la pantalla puede estar
 * terminando de dibujarla, así que no se escribe en ella todavía.
 */
private const val EN_MEMORIA = 3

/**
 * Muestra las imágenes a su ritmo, preparando siempre solo la siguiente: la memoria no depende de cuántas haya.
 * Vuelve cuando termina la última, si no es un bucle, o en cuanto [moverse] dice que no: se queda la que esté.
 *
 * @param cargar prepara la imagen de un número, desde 1, y puede escribirla sobre una que ya no se usa.
 * @return si llegó al final.
 */
internal suspend fun <F : Any> reproducir(
    ficha: Ficha,
    desde: Int,
    moverse: () -> Boolean,
    cargar: suspend (numero: Int, sobre: F?) -> F,
    mostrar: (numero: Int, imagen: F) -> Unit,
    ahora: () -> Long,
    esperar: suspend (Long) -> Unit,
): Boolean {
    val usadas = ArrayDeque<F>()
    val pausa = 1000L / ficha.porSegundo
    var numero = desde
    var cuando = ahora()
    while (true) {
        val imagen = cargar(numero, if (usadas.size == EN_MEMORIA) usadas.removeFirst() else null)
        (cuando - ahora()).let { if (it > 0) esperar(it) }
        mostrar(numero, imagen)
        usadas.addLast(imagen)
        if (!moverse()) return false
        // Si se retrasó, sigue desde ahora: nunca corre para alcanzar.
        cuando = maxOf(cuando + pausa, ahora())
        if (numero == ficha.fotogramas) {
            if (!ficha.bucle) {
                esperar(pausa) // la última también se ve
                return true
            }
            numero = 1
        } else {
            numero++
        }
    }
}
