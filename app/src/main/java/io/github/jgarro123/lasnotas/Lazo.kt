package io.github.jgarro123.lasnotas

/** Rodear trazos para moverlos, copiarlos o cambiarlos. Por construir. */
class Lazo(private val mesa: Mesa) : Utensilio {
    override fun bajar(x: Float, y: Float) = Unit
    override fun mover(x: Float, y: Float) = Unit
    override fun levantar() = Unit
    override fun cancelar() = mesa.redibujar()
}
