package io.github.jgarro123.lasnotas.almacen

/*
 * Las notas que se abren desde MI lector: una hoja por libro, capítulo o pasaje. El acuerdo entre las dos
 * apps está en docs/puente-milector.md. Los ids los elige MI lector y no cambian nunca.
 */

const val CONTRATO = 1

private const val PREFIJO = "milector-"
private const val PREFIJO_LIBRO = "milector-libro-"
private const val PORTADAS = "content://io.github.jgarro123.milector.fileprovider/portadas/"
private val ID = Regex("[a-z0-9-]{1,100}")

/** Solo estos cuadernos se pueden abrir y leer desde MI lector. */
fun esEnlazado(cuadernoId: String) = cuadernoId.startsWith(PREFIJO)

/** El libro de MI lector al que pertenece una carpeta, o null si no es la de un libro. */
fun libroDe(carpetaId: String): String? =
    carpetaId.takeIf { it.startsWith(PREFIJO_LIBRO) }?.removePrefix(PREFIJO_LIBRO)?.takeIf(ID::matches)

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
    /** Dónde leer la portada del libro. Solo la dirección exacta del acuerdo; con otra, la nota se abre sin ella. */
    val portada: String?,
    /** El pasaje que debe quedar enlazado en el cuaderno. Null: solo abrirlo. */
    val enlace: Enlace?,
) {
    /** Dónde va si es nueva, de dentro hacia fuera: id y nombre. Se crean solo las que falten. */
    internal val carpetas: List<Pair<String, String>>
        get() = listOfNotNull(
            when (tipo) {
                TipoNota.GENERAL -> null
                TipoNota.CAPITULO -> "milector-capitulos-$libroId" to "Capítulos"
                TipoNota.PASAJE -> "milector-pasajes-$libroId" to "Notas sueltas"
            },
            "$PREFIJO_LIBRO$libroId" to libro,
            "milector-raiz" to "MI lector",
        )

    companion object {
        private const val MAXIMO_NOMBRE = 200

        /** Lo que se guarda para la franja. MI lector puede mandar menos. */
        internal const val MAXIMO_CITA = 1000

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
            val portada = texto("portada")?.takeIf { it == PORTADAS + libroId }
            // Van juntos, y solo en un cuaderno que reúne varios pasajes.
            val (enlaceId, enlaceTexto) = texto("enlaceId") to limpio("enlaceTexto")
            val conEnlace = enlaceId != null || texto("enlaceTexto") != null
            val enlace = if (conEnlace) Enlace.de(
                enlaceId.orEmpty(), libroId, enlaceTexto.orEmpty(), Enlace.TAMANO_NUEVA, completa = true,
                fuente = Enlace.fuenteDe(texto("enlaceLetra")), // si no vale, se ignora: la cita importa más que su letra
            ) else null
            exigir(!conEnlace || enlace != null && tipo != TipoNota.PASAJE)
            return PeticionNota(tipo!!, cuaderno, libroId, yaVista, libro, nombre, limpio("cita")?.take(MAXIMO_CITA), portada, enlace)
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

    /** El cuaderno está, pero la hoja con el enlace pedido se mandó a la papelera. */
    data object HojaEnPapelera : NotaPedida
}
