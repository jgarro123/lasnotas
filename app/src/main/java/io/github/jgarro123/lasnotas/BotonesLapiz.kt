package io.github.jgarro123.lasnotas

import android.view.MotionEvent

/** Cómo dice Android que está pulsado cada botón. */
const val PRIMER_BOTON = MotionEvent.BUTTON_STYLUS_PRIMARY

/** El segundo dato es como se llamaba antes de Android 6: algunas tabletas aún lo envían así. */
const val SEGUNDO_BOTON = MotionEvent.BUTTON_STYLUS_SECONDARY or MotionEvent.BUTTON_TERTIARY

/** Los botones que hay que mirar para saber si [senal] sigue. */
fun mascaraDe(senal: Senal) = if (senal == Senal.SEGUNDO) SEGUNDO_BOTON else PRIMER_BOTON

/**
 * Una pulsación del segundo botón que hace algo una sola vez, como deshacer. Solo cuenta en el aire, y tiene
 * que verse empezar: así no se repite por tenerlo pulsado, y agarrar el lápiz con el botón hundido o rozarlo
 * mientras se escribe no deshace nada. Sigue las mismas esperas contra señales falsas que [FiltroLapiz].
 *
 * No conoce Android ni crea objetos. Tiempos en milisegundos.
 */
class PulsacionLapiz {
    private var pulsado = false
    private var desde = 0L

    /** Ya se vio suelto en este vuelo, y esta pulsación aún no hizo nada. */
    private var lista = false

    /** El lápiz flota. Verdadero una vez por pulsación, cuando ya se sabe que no es un rebote. */
    fun flotar(ahora: Boolean, t: Long): Boolean {
        // Lo de antes duró hasta este aviso: muy quieto, el lápiz solo avisa de los cambios.
        val firme = t - desde >= FiltroLapiz.SOSTENIDA
        val cumple = pulsado && lista && firme
        if (cumple) lista = false
        if (!pulsado && firme && desde != 0L) lista = true
        if (ahora != pulsado || desde == 0L) {
            pulsado = ahora
            desde = t
        }
        return cumple
    }

    /** Se fue o va a tocar la hoja: lo que venga después empieza de nuevo. */
    fun salir() {
        pulsado = false
        desde = 0L
        lista = false
    }
}
