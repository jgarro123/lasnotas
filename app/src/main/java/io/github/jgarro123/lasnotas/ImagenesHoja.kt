package io.github.jgarro123.lasnotas

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.jgarro123.lasnotas.almacen.Imagen
import io.github.jgarro123.lasnotas.almacen.Objeto
import java.time.Instant
import java.util.UUID

/** Las copias guardan la referencia al archivo y el encuadre, sin cargar otra vez la foto. */
internal class ImagenesHoja(private val pagina: Pagina) {
    private class Copia(val foto: Objeto, val ancho: Float, val origen: String) {
        val veces = hashMapOf(origen to 1)
    }

    private var copia by mutableStateOf<Copia?>(null)
    val hayCopia get() = copia != null
    var esperando by mutableStateOf(false)
        private set
    private var corte: Hoja<Trazo>? = null
    val hojaDelCorte get() = corte?.paginaId

    private fun elegida() = pagina.elegido?.takeIf { it.contenido is Imagen && it.marco != null }

    fun alternarBloqueo() {
        val foto = elegida() ?: return
        pagina.cambiarObjeto(foto, foto.con(bloqueado = !foto.bloqueado))
    }

    fun duplicar() {
        val hoja = pagina.hoja ?: return
        val foto = elegida() ?: return
        val marco = foto.marco?.paraCopia(pagina.zonaVisible ?: hoja.zona, hoja.zona, vez = 1) ?: return
        insertar(foto, marco)
    }

    /** Cortar solo oculta la imagen hasta pegar. Cerrar la app en mitad del gesto conserva el original. */
    fun copiar(cortar: Boolean = false) {
        val hoja = pagina.hoja ?: return
        val foto = elegida() ?: return
        if (esperando || cortar && foto.bloqueado) return
        pagina.seleccion.noEsperar()
        copia = Copia(foto, hoja.ancho, hoja.paginaId)
        corte = hoja.takeIf { cortar }
        esperando = true
        pagina.objetoElegido = null
        pagina.alCambiar?.invoke(hoja)
    }

    fun ocultar(hoja: Hoja<Trazo>?, foto: Objeto): Boolean {
        val origen = corte ?: return false
        return hoja?.paginaId == origen.paginaId && foto.json == copia?.foto?.json
    }

    fun cancelar() {
        if (!esperando) return
        val anterior = copia
        if (anterior != null && pagina.hoja?.paginaId == anterior.origen && pagina.objetos.any { it.id == anterior.foto.id }) {
            pagina.objetoElegido = anterior.foto.id
        }
        terminar()
    }

    private fun terminar() {
        if (!esperando) return
        val origen = copia?.let { pagina.cargadas[it.origen] }
        corte = null
        esperando = false
        if (origen != null) pagina.alCambiar?.invoke(origen)
    }

    /** El mismo marco durante el gesto y al soltar, aun en una hoja de diferente ancho. */
    fun marcoEn(punto: Punto?): Recuadro? {
        val hoja = pagina.hoja ?: return null
        val actual = copia ?: return null
        val marco = actual.foto.marco?.enOtraHoja(actual.ancho, hoja.ancho) ?: return null
        if (punto != null) {
            if (!hoja.zona.contiene(punto.x, punto.y)) return null
            return marco.paraCopiaEn(punto, hoja.zona)
        }
        return marco.paraCopia(pagina.zonaVisible ?: hoja.zona, hoja.zona, actual.veces[hoja.paginaId] ?: 0)
    }

    /** Pegar sin indicar un punto usa la hoja más visible. Al repetirlo, cada copia queda un poco corrida. */
    fun pegar(punto: Punto? = null) {
        val actual = copia ?: return
        if (punto == null) pagina.seleccion.mesa?.masVisible?.let(pagina::activar)
        val hoja = pagina.hoja ?: return
        val marco = marcoEn(punto) ?: return
        val origen = corte?.let { pagina.cargadas[it.paginaId] ?: it }
        // Al reabrir un cuaderno puede haber otra instancia. Nunca quitar una foto que alguien cambió.
        val original = origen?.objetos?.find { it.id == actual.foto.id && it.json == actual.foto.json && !it.bloqueado }
        terminar()
        actual.veces[hoja.paginaId] = (actual.veces[hoja.paginaId] ?: 0) + 1
        when {
            origen == null || original == null -> insertar(actual.foto, marco)
            origen === hoja -> {
                if (original.marco != marco) pagina.cambiarObjeto(original, original.con(marco))
                pagina.objetoElegido = original.id
            }
            else -> pagina.trasladarObjeto(original, original.conId(UUID.randomUUID().toString()).con(marco), hoja, origen)
        }
    }

    private fun insertar(foto: Objeto, marco: Recuadro) {
        val nueva = foto.copia(UUID.randomUUID().toString(), Instant.now().toString(), marco)
        pagina.agregarObjeto(nueva)
        pagina.objetoElegido = nueva.id
    }
}
