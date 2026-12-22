package io.github.jgarro123.lasnotas.almacen

/*
 * Las notas que se abren desde MI lector: una hoja por libro, capítulo o pasaje. El acuerdo entre las dos
 * apps está en docs/puente-milector.md. Los ids los elige MI lector y no cambian nunca.
 */

const val CONTRATO = 1

private const val PREFIJO = "milector-"

/** Solo estos cuadernos se pueden abrir y leer desde MI lector. */
fun esEnlazado(cuadernoId: String) = cuadernoId.startsWith(PREFIJO)

class PeticionInvalida(mensaje: String) : Exception(mensaje)

enum class TipoNota(val clave: String, internal val cuaderno: Regex) {
    GENERAL("general", Regex("milector-general-[a-z0-9-]+")),
    CAPITULO("capitulo", Regex("milector-capitulo-[0-9a-f]{64}")),
    PASAJE("pasaje", Regex("milector-pasaje-[a-z0-9-]+")),
}

/** «Abre esta hoja, o créala». Cualquier app podría enviarla: solo existe si todo es válido, ver [leer]. */
class PeticionNota private constructor(
    val tipo: TipoNota,
    val cuadernoId: String,
    val libroId: String,
    /** MI lector ya mostró esta hoja alguna vez: si aquí no está, algo se perdió. */
    val yaVista: Boolean,
    val libro: String,
    val nombre: String,
    val cita: String?,
) {
    /** Dónde va si es nueva, de dentro hacia fuera: id y nombre. Se crean solo las que falten. */
    internal val carpetas: List<Pair<String, String>>
        get() = listOfNotNull(
            when (tipo) {
                TipoNota.GENERAL -> null
                TipoNota.CAPITULO -> "milector-capitulos-$libroId" to "Capítulos"
                TipoNota.PASAJE -> "milector-pasajes-$libroId" to "Notas sueltas"
            },
            "milector-libro-$libroId" to libro,
            "milector-raiz" to "MI lector",
        )

    companion object {
        private val ID = Regex("[a-z0-9-]{1,100}")
        private const val MAXIMO_NOMBRE = 200
        private const val MAXIMO_CITA = 300

        /** [texto] da cada dato por su clave. Lanza [PeticionInvalida], con un mensaje para mostrar. */
        fun leer(contrato: Int, yaVista: Boolean, texto: (clave: String) -> String?): PeticionNota {
            if (contrato > CONTRATO) throw PeticionInvalida("Para abrir esta nota hace falta una versión más nueva de Las notas. Actualízala.")
            fun exigir(bien: Boolean) {
                if (!bien) throw PeticionInvalida("No se pudo abrir la nota: la petición no es válida.")
            }

            fun limpio(clave: String) = texto(clave)?.replace(Regex("[\\p{Cntrl}\\s]+"), " ")?.trim()?.ifEmpty { null }
            exigir(contrato == CONTRATO)
            val tipo = TipoNota.entries.find { it.clave == texto("tipo") }
            val cuaderno = texto("cuadernoId").orEmpty()
            val libroId = texto("libroId").orEmpty()
            exigir(tipo != null && ID.matches(cuaderno) && tipo.cuaderno.matches(cuaderno) && ID.matches(libroId))
            exigir(tipo != TipoNota.GENERAL || cuaderno == "milector-general-$libroId")
            val libro = limpio("libro").orEmpty()
            val nombre = limpio("nombre").orEmpty()
            exigir(libro.length in 1..MAXIMO_NOMBRE && nombre.length in 1..MAXIMO_NOMBRE)
            return PeticionNota(tipo!!, cuaderno, libroId, yaVista, libro, nombre, limpio("cita")?.take(MAXIMO_CITA))
                .also { p -> exigir(p.carpetas.all { ID.matches(it.first) }) }
        }
    }
}

/** Qué pasó con una [PeticionNota]. Solo [Lista] pudo cambiar algo. */
sealed interface NotaPedida {
    class Lista(val paginaId: String) : NotaPedida

    /** MI lector la conocía y aquí no está: hay que preguntar antes de crear una en blanco. */
    data object Desaparecida : NotaPedida

    /** Está en la papelera o, si es [nueva], lo está la carpeta donde iría. */
    class EnPapelera(val nueva: Boolean) : NotaPedida
}
