package io.github.jgarro123.lasnotas

/** Lo que dice el lápiz de sí mismo, además de dónde está. */
enum class Senal(val nombre: String) {
    NADA("nada"), BOTON("botón pulsado"), SEGUNDO("segundo botón pulsado"), PUNTA("punta de borrador")
}

/**
 * Lo que dice el lápiz, según lo que hace cada botón. Algunos avisan de uno como si fuera la punta: no se
 * distinguen, y valen igual. El segundo solo cuenta si hay algo que usar mientras se mantiene; con los dos
 * pulsados manda el primero, salvo que el que borra sea el segundo: con ese pulsado, siempre se borra.
 */
fun Ajustes.senalDe(punta: Boolean, boton: Boolean, segundo: Boolean): Senal = when {
    punta -> Senal.PUNTA
    segundo && segundoBoton.herramienta != null && (!boton || borraSoloElSegundo) -> Senal.SEGUNDO
    boton -> Senal.BOTON
    else -> Senal.NADA
}

private val Ajustes.borraSoloElSegundo get() = segundoBoton == BotonLapiz.BORRADOR && boton != BotonLapiz.BORRADOR

/** Lo que se eligió para el botón de esa señal. */
fun Ajustes.usoDe(senal: Senal): BotonLapiz = when (senal) {
    Senal.BOTON -> boton
    Senal.SEGUNDO -> segundoBoton
    Senal.NADA, Senal.PUNTA -> BotonLapiz.NADA
}

/** Por qué no se hizo caso a la señal del lápiz. */
enum class Duda { NINGUNA, SIN_VUELO, BREVE }

/**
 * Decide si se cree al lápiz cuando dice que su botón está pulsado o que está del revés. Hundir
 * el botón tiene que borrar siempre; sin hundirlo, nunca.
 *
 * Quien quiere borrar pulsa el botón antes de tocar, así que la señal ya venía en el aire. Un falso
 * contacto aparece justo al apoyar el lápiz, por la presión: ese no vale, y se escribe.
 *
 * No conoce Android ni crea objetos: se usa al apoyar el lápiz. Tiempos en milisegundos.
 */
class FiltroLapiz {
    private var senal = Senal.NADA
    private var desde = NUNCA

    /** Hasta cuándo se sabe que estaba cerca. Muy quieto deja de avisar, pero Android dice cuándo se va o toca. */
    private var cerca = NUNCA
    private var enElAire = false

    /** Este lápiz avisa cuando está en el aire. Si no lo hace nunca, no se le puede exigir. */
    private var vuela = false

    /** El toque anterior ya se aceptó con esta señal y no se ha interrumpido: no hay que probarla otra vez. */
    private var probada = false
    private var vueloDesde = NUNCA

    /** Cuántas veces cambió la señal en este vuelo. */
    var cambios = 0
        private set

    fun flotar(nueva: Senal, t: Long) {
        if (!enElAire && t - cerca > HUECO) {
            vueloDesde = t
            cambios = 0
            empezar(nueva, t)
        } else if (nueva != senal) {
            cambios++
            empezar(nueva, t)
        }
        enElAire = true
        vuela = true
        cerca = t
    }

    /** Deja de flotar: porque toca, que es lo normal, o porque se aleja. */
    fun salir(t: Long) {
        if (enElAire) cerca = t
        enElAire = false
    }

    private fun empezar(nueva: Senal, t: Long) {
        senal = nueva
        desde = t
        probada = false
    }

    /** Qué objeción hay a [nueva] si el lápiz toca en este momento. */
    fun duda(nueva: Senal, t: Long): Duda = when {
        nueva == Senal.NADA || !vuela -> Duda.NINGUNA
        t - cerca > HUECO -> Duda.SIN_VUELO
        nueva != senal -> Duda.BREVE
        probada || cerca - desde >= SOSTENIDA -> Duda.NINGUNA
        else -> Duda.BREVE
    }

    /** La señal que vale para este toque: [Senal.NADA] si no convence. */
    fun creer(nueva: Senal, t: Long) = if (duda(nueva, t) == Duda.NINGUNA) nueva else Senal.NADA

    /** [aceptada]: la señal con que se usó el toque que termina. */
    fun levantar(nueva: Senal, aceptada: Senal, t: Long) {
        empezar(nueva, t)
        probada = nueva != Senal.NADA && nueva == aceptada
        vueloDesde = t
        cambios = 0
        enElAire = false
        cerca = t
    }

    /** Cuánto llevaba en el aire al tocar en [t], o -1 si no avisó de ello. */
    fun vuelo(t: Long) = if (t - cerca > HUECO) -1 else t - vueloDesde

    /** Cuánto llevaba en el aire con la última señal. */
    fun sostenida(t: Long) = if (t - cerca > HUECO) 0 else cerca - desde

    companion object {
        /**
         * Más que un rebote del contacto y menos que pulsar y tocar lo más deprisa posible. Con 120 (0.16.0)
         * el botón podía no borrar.
         */
        const val SOSTENIDA = 30L

        /** Si pasó más que esto desde que dejó de flotar, lo de antes ya no cuenta. */
        const val HUECO = 200L
        private const val NUNCA = Long.MIN_VALUE / 2
    }
}

/** Con qué se usa un toque del lápiz, una vez creída su señal. [elegida]: la herramienta de la barra. */
fun Ajustes.herramientaCon(senal: Senal, elegida: Herramienta): Herramienta {
    val pedida = if (senal == Senal.PUNTA) Herramienta.BORRADOR else usoDe(senal).herramienta
    return if (pedida == null || pedida == Herramienta.BORRADOR && botonNoBorra) elegida else pedida
}

/**
 * Los últimos toques del lápiz, para saber por qué se borró. Solo en memoria y sin nada de lo escrito.
 * Los sitios se reparten al empezar y se reutilizan: anotar no crea objetos ni ocurre con cada punto.
 */
class RegistroLapiz(capacidad: Int = 40) {
    class Toque {
        var hora = 0L
        var empezo = 0L
        var dura = -1L
        var dispositivo = 0
        var conDedo = false

        /** Lo que dijo el lápiz al tocar y al levantarse, y si se le hizo caso. */
        var senal = Senal.NADA
        var alSoltar = Senal.NADA
        var duda = Duda.NINGUNA
        var vuelo = -1L
        var sostenida = 0L
        var cambiosAntes = 0
        var cambiosDurante = 0

        var elegida = Herramienta.LAPIZ
        var usada = Herramienta.LAPIZ

        /** Lo que tiene elegido el botón que estaba pulsado. */
        var ajuste = BotonLapiz.NADA
        var botonNoBorra = false

        /** Todos los botones que dice Android, también los que la app no usa. */
        var botones = 0

        /** Dónde se eligió el borrador la última vez y cuánto hacía, o -1 si nadie lo eligió. */
        var borradorDesde = ""
        var borradorHace = -1L
        var soltoElBoton = false

        val borro get() = usada == Herramienta.BORRADOR
        val quisoBorrar get() = usada == Herramienta.BORRADOR || senal == Senal.PUNTA || ajuste == BotonLapiz.BORRADOR
    }

    private val toques = Array(capacidad) { Toque() }
    private var cuantos = 0
    private var borradorDesde = ""
    private var borradorEn = -1L

    fun eligioBorrador(desde: String, t: Long) {
        borradorDesde = desde
        borradorEn = t
    }

    /** El sitio para un toque nuevo, con lo de la vez anterior borrado. */
    fun nuevo(t: Long, hora: Long): Toque = toques[cuantos++ % toques.size].apply {
        this.hora = hora
        empezo = t
        dura = -1
        cambiosDurante = 0
        soltoElBoton = false
        borradorDesde = this@RegistroLapiz.borradorDesde
        borradorHace = if (borradorEn < 0) -1 else t - borradorEn
    }

    /** Del más reciente al más antiguo. */
    fun ultimos(): List<Toque> = List(minOf(cuantos, toques.size)) { toques[(cuantos - 1 - it) % toques.size] }

    fun vaciar() {
        cuantos = 0
    }
}

/** Qué se hizo con el toque y por qué, en una frase. */
fun RegistroLapiz.Toque.titulo(): String {
    val hizo = when (usada) {
        Herramienta.LAPIZ -> "Escribió"
        Herramienta.BORRADOR -> "Borró"
        Herramienta.LAZO -> "Usó el lazo"
        Herramienta.OBJETOS -> "Usó imágenes y texto"
        Herramienta.ENLACE -> "Marcó una zona para enlazar"
    }
    if (usada != elegida || usada == Herramienta.LAPIZ && duda == Duda.NINGUNA && ajuste == BotonLapiz.ULTIMO_PINCEL) {
        return "$hizo por ${if (senal == Senal.PUNTA) "la punta de borrador" else botonDe(senal)} del lápiz"
    }
    if (borro) return "$hizo porque el borrador estaba elegido"
    if (!quisoBorrar) return hizo
    val aviso = if (senal == Senal.PUNTA) "la punta" else botonDe(senal)
    return when {
        duda == Duda.SIN_VUELO -> "$hizo. Se ignoró $aviso: el lápiz no avisó antes de tocar"
        duda == Duda.BREVE -> "$hizo. Se ignoró $aviso: apareció justo al tocar"
        else -> "$hizo. Se ignoró $aviso: tienes puesto que el botón no borre"
    }
}

private fun botonDe(senal: Senal) = if (senal == Senal.SEGUNDO) "el segundo botón" else "el botón"

fun RegistroLapiz.Toque.detalle(): String = buildList {
    if (conDedo) add("Fue con el dedo")
    else {
        add(if (vuelo < 0) "En el aire: sin avisos" else "En el aire: $vuelo ms, los últimos $sostenida ms igual; cambios: $cambiosAntes")
        add("Al tocar: ${senal.nombre} (botones: $botones)")
        if (dura >= 0) {
            val cambios = if (cambiosDurante == 0) "el botón no cambió" else "cambios del botón: $cambiosDurante"
            add("Durante $dura ms: $cambios; al soltar, ${alSoltar.nombre}")
        }
        if (soltoElBoton) add("Dejó de borrar al soltar el botón")
    }
    if (borro && usada == elegida && borradorHace >= 0) add("El borrador se eligió en $borradorDesde ${borradorHace / 1000} s antes")
}.joinToString("\n")
