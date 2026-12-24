package io.github.jgarro123.lasnotas

import java.util.concurrent.Executor

/**
 * Tiene listas las hojas que se ven y sus vecinas, y suelta las que quedan lejos. Lee de una en una, primero
 * la más cercana, y nunca empieza mientras se escribe.
 *
 * Una hoja con cambios solo se suelta cuando ya están en el disco. Si no se pudieron guardar, se queda.
 */
class CargaHojas(
    private val pagina: Pagina,
    private val hilo: Executor,
    private val enPrincipal: (() -> Unit) -> Unit,
    /** Se llama en [hilo]. Null si no se pudo. */
    private val leer: (id: String) -> Hoja<Trazo>?,
) {
    /** De la más cercana a la más lejana. */
    private var deseadas: List<String> = emptyList()
    private var leyendo = false

    /** Con qué cuaderno abierto trabaja. Al abrir otro hay otra [CargaHojas], y esta no debe tocar nada más. */
    private var turno = -1
    private val vigente get() = turno == pagina.turno
    private val saliendo = HashSet<Hoja<Trazo>>()

    fun ver(ids: List<String>) {
        turno = pagina.turno
        deseadas = ids
        soltarLejanas()
        seguir()
    }

    /** Pide lo que falte de lo último que se quiso ver. El lienzo no lo repite si mira las mismas hojas. */
    fun seguir() {
        if (leyendo || deseadas.none(::falta)) return
        leyendo = true
        pagina.alLevantar {
            val id = if (vigente) deseadas.firstOrNull(::falta) else null
            if (id == null) leyendo = false else pedir(id)
        }
    }

    private fun falta(id: String) = id !in pagina.cargadas && id !in pagina.ilegibles && pagina.tira.indiceDe(id) >= 0

    private fun pedir(id: String) {
        hilo.execute {
            val leida = leer(id)
            // Mostrarla coloca cosas en la pantalla: tampoco se hace con el lápiz apoyado.
            enPrincipal {
                pagina.alLevantar {
                    leyendo = false
                    if (!vigente) return@alLevantar
                    if (falta(id)) if (leida != null) pagina.cargar(leida) else pagina.noSeLee(id)
                    soltarLejanas()
                    seguir()
                }
            }
        }
    }

    private fun sobra(hoja: Hoja<Trazo>) =
        hoja.paginaId !in deseadas && hoja !== pagina.hoja && hoja !== pagina.estreno && hoja.paginaId !in pagina.sujetas && pagina.cargadas[hoja.paginaId] === hoja

    private fun soltarLejanas() {
        for (hoja in pagina.cargadas.values.filter(::sobra)) {
            if (hoja.cambios == 0) {
                pagina.descargar(hoja)
                continue
            }
            if (!saliendo.add(hoja)) continue
            val cambios = hoja.cambios
            hoja.consolidar()
            // El error llega por el mismo camino: al volver ya se conoce.
            hilo.execute {
                enPrincipal {
                    saliendo -= hoja
                    if (vigente && sobra(hoja) && hoja.cambios == cambios && hoja.error.value == null) pagina.descargar(hoja)
                }
            }
        }
    }
}
