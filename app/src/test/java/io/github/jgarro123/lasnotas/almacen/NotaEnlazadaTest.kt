package io.github.jgarro123.lasnotas.almacen

import io.github.jgarro123.lasnotas.Limites
import io.github.jgarro123.lasnotas.Recuadro
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

private val LIBRO = "ab".repeat(32)
private val CAPITULO = "milector-capitulo-${"cd".repeat(32)}"
private const val PASAJE = "milector-pasaje-nota-1"

private fun peticion(
    tipo: String = "pasaje",
    cuaderno: String = PASAJE,
    libroId: String = LIBRO,
    yaVista: Boolean = false,
    libro: String = "El Quijote",
    nombre: String = "En un lugar",
    cita: String? = null,
    contrato: Int = 1,
    portada: String? = null,
    enlaceId: String? = null,
    enlaceTexto: String? = null,
    enlaceLetra: String? = null,
): PeticionNota {
    val datos = mapOf("tipo" to tipo, "cuadernoId" to cuaderno, "libroId" to libroId, "libro" to libro, "nombre" to nombre, "cita" to cita, "portada" to portada, "enlaceId" to enlaceId, "enlaceTexto" to enlaceTexto, "enlaceLetra" to enlaceLetra)
    return PeticionNota.leer(contrato, yaVista, datos::get)
}

class PeticionNotaTest {
    private fun rechaza(crear: () -> PeticionNota) = assertThrows(PeticionInvalida::class.java) { crear() }

    @Test fun `solo acepta lo que dice el contrato`() {
        peticion()
        peticion("capitulo", CAPITULO)
        peticion("general", "milector-general-$LIBRO")
        rechaza { peticion("capitulo") } // el id es de un pasaje
        rechaza { peticion("general", "milector-general-otro") }
        rechaza { peticion("otro") }
        rechaza { peticion(cuaderno = "id-1") } // un cuaderno propio de Las notas
        rechaza { peticion(cuaderno = "milector-pasaje-../x") }
        rechaza { peticion(cuaderno = "milector-pasaje-" + "a".repeat(90)) }
        rechaza { peticion(libroId = "a".repeat(100)) } // el de su carpeta pasaría de 100
        rechaza { peticion(nombre = " \n ") }
        rechaza { peticion(libro = "x".repeat(201)) }
        rechaza { peticion(contrato = 0) }
        assertTrue("Actualízala" in rechaza { peticion(contrato = 2) }.message!!)
    }

    @Test fun `limpia los textos y recorta la cita`() {
        val p = peticion(nombre = " Uno\n\tdos ", cita = "x".repeat(1001))
        assertEquals("Uno dos", p.nombre)
        assertEquals(1000, p.cita!!.length)
        assertNull(peticion(cita = "  ").cita)
    }

    @Test fun `la portada solo vale con la direccion exacta de su libro`() {
        val base = "content://io.github.jgarro123.milector.fileprovider/portadas/"
        assertEquals(base + LIBRO, peticion(portada = base + LIBRO).portada)
        assertNull(peticion().portada) // un MI lector anterior
        for (
            ajena in listOf(
                "", base, base + "otro", "$base$LIBRO/", "$base$LIBRO?x=1", "$base../$LIBRO", " $base$LIBRO", "$base$LIBRO\n",
                "content://otra.app/portadas/$LIBRO", "content://otra@io.github.jgarro123.milector.fileprovider/portadas/$LIBRO",
                "file:///data/$LIBRO", "https://ejemplo.com/$LIBRO", (base + LIBRO).uppercase(),
            )
        ) assertNull(ajena, peticion(portada = ajena).portada) // y la nota se abre igual
    }

    @Test fun `el enlace es opcional, va completo y solo en cuadernos que reunen pasajes`() {
        val general = "milector-general-$LIBRO"
        assertNull(peticion("general", general).enlace)
        assertEquals(Enlace("nota-1", LIBRO, "Uno dos", 13f, completa = true), peticion("general", general, enlaceId = "nota-1", enlaceTexto = " Uno\n dos ").enlace)
        assertEquals("nota-1", peticion("capitulo", CAPITULO, enlaceId = "nota-1", enlaceTexto = "x").enlace!!.enlaceId)
        // Un MI lector anterior manda 300 como mucho; uno nuevo, hasta 2000.
        for ((mandados, quedan) in listOf(1 to 1, 300 to 300, 301 to 301, 2000 to 2000, 2500 to 2000)) {
            assertEquals(quedan, peticion("general", general, enlaceId = "n", enlaceTexto = "x".repeat(mandados)).enlace!!.texto.length)
        }
        rechaza { peticion("general", general, enlaceId = "nota-1") }
        rechaza { peticion("general", general, enlaceTexto = "Uno") }
        rechaza { peticion("general", general, enlaceId = "nota-1", enlaceTexto = " \n ") }
        rechaza { peticion("general", general, enlaceId = "../x", enlaceTexto = "Uno") }
        rechaza { peticion("general", general, enlaceId = "a".repeat(101), enlaceTexto = "Uno") }
        rechaza { peticion(enlaceId = "nota-1", enlaceTexto = "Uno") } // un pasaje ya es su propio sitio
    }

    @Test fun `solo la carpeta de un libro tiene portada`() {
        assertEquals(LIBRO, libroDe("milector-libro-$LIBRO"))
        for (otra in listOf("milector-raiz", "milector-capitulos-$LIBRO", "id-1", "milector-libro-", "milector-libro-../x")) assertNull(libroDe(otra))
    }
}

class NotaEnlazadaTest {
    @get:Rule val temporal = TemporaryFolder()
    private val raiz get() = File(temporal.root, "notas")
    private lateinit var almacen: AlmacenNotas

    @Before fun abrir() {
        almacen = almacenDePrueba(raiz)
    }

    private fun reabrir() = almacenDePrueba(raiz, prefijo = "otro").also { almacen = it }
    private fun lista(p: PeticionNota = peticion(), crear: Boolean = false, restaurar: Boolean = false) =
        (almacen.abrirNota(p, crear, restaurar) as NotaPedida.Lista).paginaId
    private fun rutaDe(id: String) = almacen.biblioteca.ruta(almacen.biblioteca.cuadernos.getValue(id).carpetaId).map { it.nombre }

    @Test fun `crea las carpetas, el cuaderno y su pagina en una sola escritura`() {
        val antes = almacen.biblioteca.revision
        val pagina = lista()
        assertEquals(antes + 1, almacen.biblioteca.revision)
        reabrir()
        assertEquals(PASAJE, almacen.biblioteca.paginas.getValue(pagina).cuadernoId)
        assertEquals(listOf("Notas sueltas", "El Quijote", "MI lector"), rutaDe(PASAJE))
        lista(peticion("capitulo", CAPITULO))
        lista(peticion("general", "milector-general-$LIBRO"))
        assertEquals(listOf("Capítulos", "El Quijote", "MI lector"), rutaDe(CAPITULO))
        assertEquals(listOf("El Quijote", "MI lector"), rutaDe("milector-general-$LIBRO"))
        assertEquals(4, almacen.biblioteca.carpetas.size)
    }

    @Test fun `volver a pedirla no cambia nada, aunque se haya renombrado y movido`() {
        lista()
        val otra = almacen.crearPagina(PASAJE).id
        almacen.renombrarCuaderno(PASAJE, "Mi nombre")
        almacen.moverCuaderno(PASAJE, null)
        val antes = almacen.biblioteca
        assertEquals(otra, lista(peticion(yaVista = true)))
        assertEquals(antes, almacen.biblioteca)
    }

    @Test fun `si MI lector ya la habia visto pregunta antes de crear`() {
        val p = peticion(yaVista = true)
        val antes = almacen.biblioteca
        assertEquals(NotaPedida.Desaparecida, almacen.abrirNota(p))
        assertEquals(antes, almacen.biblioteca)
        lista(p, crear = true)
    }

    @Test fun `nunca crea otra si algo esta en la papelera`() {
        val pagina = lista()
        val enviar = listOf<() -> Unit>(
            { almacen.borrarCuaderno(PASAJE) },
            { almacen.borrarCarpeta("milector-libro-$LIBRO") },
            { almacen.borrarPagina(pagina) },
        )
        for (borrar in enviar) {
            borrar()
            val antes = almacen.biblioteca
            assertFalse((almacen.abrirNota(peticion(yaVista = true)) as NotaPedida.EnPapelera).nueva)
            assertEquals(antes, almacen.biblioteca)
            assertEquals(pagina, lista(restaurar = true))
            assertTrue(almacen.biblioteca.papelera.isEmpty())
            assertEquals(1, almacen.biblioteca.paginas.size)
            assertEquals(antes.revision + 1, almacen.biblioteca.revision)
        }
    }

    @Test fun `una nota nueva no se esconde en una carpeta borrada`() {
        lista()
        almacen.borrarCarpeta("milector-raiz")
        val capitulo = peticion("capitulo", CAPITULO)
        assertTrue((almacen.abrirNota(capitulo) as NotaPedida.EnPapelera).nueva)
        assertFalse(CAPITULO in almacen.biblioteca.cuadernos)
        lista(capitulo, restaurar = true)
        assertTrue(almacen.biblioteca.papelera.isEmpty())
        assertTrue(almacen.biblioteca.visible(almacen.biblioteca.cuadernos.getValue(CAPITULO)))
    }

    @Test fun `si se pierde la biblioteca vuelve con el mismo id, aun sin haber salido del diario`() {
        val pagina = lista()
        almacen.anotar(pagina, agregar(trazo("a")))
        val suelta = almacen.crearPagina(almacen.crearCuaderno("Propio").id).id
        almacen.anotar(suelta, agregar(trazo("b")))
        almacen.consolidar(suelta)
        raiz.listFiles()!!.filter { it.isFile }.forEach { it.delete() }
        reabrir()
        assertEquals(pagina, lista(peticion(yaVista = true)))
        assertEquals(listOf("a"), almacen.leerTrazos(pagina).map { it.id })
        assertFalse(esEnlazado(almacen.biblioteca.paginas.getValue(suelta).cuadernoId))
        assertEquals(2, almacen.avisos.size)
    }

    // --- Enlaces al libro ---

    @Test fun `la letra de la cita es opcional y una mala no estorba`() {
        fun fuente(letra: String?) = peticion("general", general, enlaceId = "nota-1", enlaceTexto = "Uno", enlaceLetra = letra).enlace!!.fuente
        assertEquals("newsreader", fuente("newsreader"))
        assertEquals("letra-del-futuro", fuente("letra-del-futuro"))
        for (mala in listOf(null, "", " ", "Literata", "../x", "a".repeat(41))) assertNull("$mala", fuente(mala))
        assertNull(peticion("general", general, enlaceLetra = "literata").enlace) // sola no pide ningún enlace
    }

    @Test fun `la forma se dice, y cambiarla cambia las medidas y la marca`() {
        val pagina = enlazar()
        val cita = citaConLetra("o", "nota-1", "x".repeat(2000), y = 700f)
        fun visto() = escaparate.enlaces(general).single()
        fun marca() = escaparate.hojas(general).single().marca
        almacen.anotar(pagina, poner(cita))
        assertFalse(visto().cuadro)
        val (antes, medidas) = marca() to listOf(visto().izquierda, visto().arriba)
        val cuadro = cita.conOtraForma(almacen.leerPagina(pagina).zona)!!
        almacen.anotar(pagina, poner(cuadro))
        assertTrue(visto().cuadro)
        assertNotEquals(antes, marca())
        assertEquals(0.036, visto().ancho.toDouble(), 0.0001)
        assertEquals(36 / 1414.0, visto().alto.toDouble(), 0.0001)
        medidas.zip(listOf(visto().izquierda, visto().arriba)).forEach { (a, b) -> assertEquals(a, b, 0.0001f) }
        assertEquals(pagina, enlazar()) // pedirlo otra vez lo encuentra: no pone una cita nueva
    }

    private val general = "milector-general-$LIBRO"
    private fun conEnlace(id: String = "nota-1", yaVista: Boolean = false) =
        peticion("general", general, yaVista = yaVista, enlaceId = id, enlaceTexto = "adarga antigua")
    private fun enlazar(p: PeticionNota = conEnlace(), restaurar: Boolean = false) =
        (almacen.abrirConEnlace(p, restaurar = restaurar) as NotaPedida.Lista).paginaId
    private fun puestos() = escaparate.enlaces(general).map { it.enlaceId to it.paginaId }

    @Test fun `sin enlace se abre igual que antes`() {
        val p = peticion("general", general)
        val pagina = enlazar(p)
        almacen.crearPagina(general)
        assertEquals(lista(p), enlazar(p))
        assertFalse(pagina == enlazar(p)) // por la última, como siempre
        assertEquals(NotaPedida.Desaparecida, almacen.abrirConEnlace(peticion(yaVista = true)))
    }

    @Test fun `repetir la peticion encuentra el enlace y no crea nada`() {
        val pagina = enlazar()
        almacen.anotar(pagina, poner(enlace("o", "nota-1")))
        almacen.crearPagina(general)
        val antes = almacen.biblioteca.paginas.keys
        repeat(3) { assertEquals(pagina, enlazar()) }
        assertEquals(antes, almacen.biblioteca.paginas.keys)
        assertEquals(listOf("nota-1" to pagina), puestos())
        assertFalse(pagina == enlazar(conEnlace("nota-2"))) // otro va en la última hoja
    }

    @Test fun `un corte en cualquier paso no pierde ni duplica`() {
        val momentos = ArrayList<File>()
        fun retratar() { momentos += File(temporal.root, "momento${momentos.size}").also { raiz.copyRecursively(it) } }
        almacen.alDarPaso = { retratar() }
        val pagina = enlazar()
        retratar() // el cuaderno ya está; el enlace, todavía no
        almacen.anotar(pagina, poner(enlace("o", "nota-1")))
        almacen.consolidar(pagina)
        retratar()
        assertTrue(momentos.size > 3)
        momentos.forEachIndexed { i, momento ->
            val otra = almacenDePrueba(momento, prefijo = "tras$i")
            val donde = (otra.abrirConEnlace(conEnlace(yaVista = true)) as NotaPedida.Lista).paginaId
            assertEquals(pagina, donde)
            if (otra.enlacesDe(general).isEmpty()) otra.anotar(donde, poner(enlace("o2", "nota-1")))
            assertEquals("$i", 1, otra.enlacesDe(general).size)
            assertEquals("$i", 1, otra.biblioteca.paginas.size)
        }
    }

    @Test fun `un cuaderno que acaba en un PDF propone la ultima hoja que no lo es`() {
        val escrita = enlazar()
        almacen.anotar(escrita, agregar(trazo("a")))
        ponerPdfTras(escrita)
        assertTrue(almacen.biblioteca.paginasDe(general).last().fondo != null)
        assertEquals(escrita, enlazar())
    }

    @Test fun `un PDF puesto en una hoja vacia la deja al final, y ahi va el enlace`() {
        val vacia = enlazar()
        ponerPdfTras(vacia)
        assertEquals(listOf(true, true, false), almacen.biblioteca.paginasDe(general).map { it.fondo != null })
        assertEquals(vacia, almacen.biblioteca.paginasDe(general).last().id)
        assertEquals(vacia, enlazar())
    }

    private fun ponerPdfTras(hoja: String) =
        almacen.prepararPdf(pdf(VERTICAL, VERTICAL).inputStream()).use { almacen.insertarPdf(it, general, hoja, listOf(0, 1)) }

    @Test fun `un enlace borrado se puede volver a pedir`() {
        val pagina = enlazar()
        almacen.anotar(pagina, poner(enlace("o", "nota-1")))
        almacen.anotar(pagina, quitar("o"))
        assertEquals(emptyList<Any>(), puestos())
        assertEquals(pagina, enlazar())
    }

    @Test fun `si su hoja o su cuaderno estan en la papelera pregunta y no crea otro`() {
        val pagina = enlazar()
        almacen.anotar(pagina, poner(enlace("o", "nota-1")))
        val otra = almacen.crearPagina(general).id
        almacen.borrarPagina(pagina)
        assertEquals(NotaPedida.HojaEnPapelera, almacen.abrirConEnlace(conEnlace(yaVista = true)))
        assertTrue(escaparate.enlaces(general).single().enPapelera)
        assertEquals(pagina, enlazar(restaurar = true))
        assertFalse(escaparate.enlaces(general).single().enPapelera)
        almacen.borrarCuaderno(general)
        assertTrue(almacen.abrirConEnlace(conEnlace(yaVista = true)) is NotaPedida.EnPapelera)
        assertEquals(pagina, enlazar(restaurar = true))
        assertEquals(setOf(pagina, otra), almacen.biblioteca.paginas.keys)
    }

    @Test fun `con copias vale la primera en orden de lectura`() {
        val una = enlazar()
        val dos = almacen.crearPagina(general).id
        almacen.anotar(dos, poner(enlace("c", "nota-1")))
        assertEquals(dos, enlazar())
        almacen.anotar(una, poner(enlace("b", "nota-1", y = 900f), enlace("a", "nota-2", y = 300f)))
        assertEquals(una, enlazar())
        assertEquals(listOf("nota-2" to una, "nota-1" to una, "nota-1" to dos), puestos())
    }

    @Test fun `las medidas son fracciones de la hoja con lo ampliado`() {
        val pagina = enlazar()
        almacen.anotar(pagina, poner(enlace("o", "nota-1", y = 707f))) // 400 x 40 con el centro en (500, 707)
        fun medidas() = escaparate.enlaces(general).single().let { listOf(it.izquierda, it.arriba, it.ancho, it.alto) }
        fun cerca(vararg esperadas: Double) = medidas().zip(esperadas.toList()).forEach { (a, b) -> assertEquals(b, a.toDouble(), 0.0001) }
        cerca(0.3, 687 / 1414.0, 0.4, 40 / 1414.0)
        almacen.cambiarMargenes(mapOf(pagina to Margen(izquierda = 1000f)))
        cerca(0.65, 687 / 1414.0, 0.2, 40 / 1414.0)
        assertTrue(escaparate.enlaces("id-1").isEmpty()) // fuera de sus cuadernos no se ve nada
    }

    @Test fun `la raya no cuenta en las medidas de la etiqueta`() {
        val pagina = enlazar()
        fun medidas() = escaparate.enlaces(general).single().let { listOf(it.izquierda, it.arriba, it.ancho, it.alto) }
        almacen.anotar(pagina, poner(enlace("o", "nota-1", y = 700f)))
        val sinRaya = medidas()
        almacen.anotar(pagina, quitar("o") + poner(cita("n", "nota-1", "x".repeat(2000), y = 700f)))
        assertEquals(sinRaya, medidas())
    }

    @Test fun `lo que se sale de la hoja se recorta, y lo que no se ve no se dice`() {
        val pagina = enlazar()
        fun mover(x: Float, y: Float) = enlace("o", "nota-1").let { almacen.anotar(pagina, poner(it.con(it.marco!!.copy(centroX = x, centroY = y)))) }
        assertTrue(escaparate.enlaces(general).isEmpty())
        mover(1000f, 0f) // media etiqueta a la derecha y media arriba
        val visto = escaparate.enlaces(general).single()
        listOf(0.8, 0.0, 0.2, 20 / 1414.0).zip(listOf(visto.izquierda, visto.arriba, visto.ancho, visto.alto)).forEach { (a, b) ->
            assertEquals(a, b.toDouble(), 0.0001)
        }
        mover(1300f, 700f)
        assertTrue(escaparate.enlaces(general).isEmpty())
    }

    @Test fun `una hoja solo con un enlace cuenta como escrita, y cada cambio suyo cambia las marcas`() {
        val pagina = enlazar()
        assertFalse(escaparate.hojas(general).single().escrita)
        val marcas = HashSet<String>()
        val cuadernos = HashSet<String>()
        fun nueva() {
            val hoja = escaparate.hojas(general).single()
            assertTrue(marcas.add(hoja.marca) && cuadernos.add(escaparate.notas().single().marca))
        }
        nueva()
        val puesto = enlace("o", "nota-1")
        almacen.anotar(pagina, poner(puesto))
        nueva()
        assertTrue(escaparate.hojas(general).single().escrita)
        almacen.anotar(pagina, poner(puesto.con(puesto.marco!!.copy(centroY = 900f))))
        nueva()
        almacen.anotar(pagina, quitar("o"))
        nueva()
    }

    private fun cuadro(id: String, enlaceId: String, y: Float) = citaConLetra(id, enlaceId, y = y).conOtraForma(Limites(0f, 0f, 1000f, 1414f))!!

    @Test fun `plegar, mover o agrandar un cuadrito cambia las marcas de la hoja y del cuaderno`() {
        val pagina = enlazar()
        val hojas = HashSet<String>()
        val cuadernos = HashSet<String>()
        val plegado = cuadro("o", "nota-1", 700f)
        val marco = plegado.marco!!
        for (o in listOf(
            citaConLetra("o", "nota-1", y = 700f), plegado, plegado.con(marco.copy(centroX = 800f)),
            plegado.con(marco.copy(ancho = 60f, alto = 60f)),
        )) {
            almacen.anotar(pagina, poner(o))
            assertTrue(hojas.add(escaparate.hojas(general).single().marca))
            assertTrue(cuadernos.add(escaparate.notas().single().marca))
        }
    }

    @Test fun `con una letra desconocida o imposible la nota se abre igual`() {
        for ((i, letra) in listOf("letra-del-futuro", "No Vale", "").withIndex()) {
            val p = peticion("general", general, enlaceId = "nota-$i", enlaceTexto = "adarga antigua", enlaceLetra = letra)
            assertEquals("adarga antigua", p.enlace!!.texto)
            val pagina = enlazar(p) // antes de mirar la biblioteca: al abrir se crea
            assertTrue(pagina in almacen.biblioteca.paginas)
        }
    }

    @Test fun `con copias se va a la primera cita y, si no hay, al primer cuadrito`() {
        val una = enlazar()
        val dos = almacen.crearPagina(general).id
        val tres = almacen.crearPagina(general).id
        almacen.anotar(dos, poner(cuadro("b", "nota-1", 300f)))
        assertEquals("solo como cuadrito", dos, enlazar())
        almacen.anotar(una, poner(cuadro("a", "nota-1", 300f)))
        assertEquals("el primer cuadrito", una, enlazar())
        almacen.anotar(tres, poner(citaConLetra("c", "nota-1", y = 900f)))
        assertEquals("una cita, aunque vaya después", tres, enlazar())
        almacen.anotar(dos, poner(enlace("d", "nota-1", y = 900f))) // también una de las de antes
        assertEquals("la primera cita", dos, enlazar())
        assertEquals("elegir no cambia nada", 4, escaparate.enlaces(general).size)
        assertEquals(setOf(una, dos, tres), almacen.biblioteca.paginas.keys)
    }

    @Test fun `un cuadrito a la vista gana a una cita de la papelera`() {
        val una = enlazar()
        val dos = almacen.crearPagina(general).id
        almacen.anotar(una, poner(citaConLetra("a", "nota-1")))
        almacen.anotar(dos, poner(cuadro("b", "nota-1", 300f)))
        almacen.borrarPagina(una)
        assertEquals(dos, enlazar())
        almacen.crearPagina(general)
        almacen.borrarPagina(dos)
        // Las dos borradas: se pregunta, y la que se restaura es la de la cita.
        assertEquals(NotaPedida.HojaEnPapelera, almacen.abrirConEnlace(conEnlace()))
        assertEquals(una, enlazar(restaurar = true))
        assertTrue(almacen.biblioteca.paginas.getValue(dos).borradoEn != null)
    }

    @Test fun `las medidas de un cuadrito son las de lo que se ve, recortadas a la hoja`() {
        val pagina = enlazar()
        val base = cuadro("o", "nota-1", 700f)
        fun medidas(x: Float, y: Float, lado: Float): List<Float> {
            almacen.anotar(pagina, poner(base.con(Recuadro.entre(x, y, x + lado, y + lado))))
            return escaparate.enlaces(general).single().let { listOf(it.izquierda, it.arriba, it.ancho, it.alto) }
        }
        fun cerca(esperadas: List<Double>, reales: List<Float>) = esperadas.zip(reales).forEach { (a, b) -> assertEquals("$reales", a, b.toDouble(), 0.0001) }
        cerca(listOf(0.5, 700 / 1414.0, 0.02, 20 / 1414.0), medidas(500f, 700f, 20f)) // ni la cita ni el área que se toca
        cerca(listOf(0.98, 1400 / 1414.0, 0.02, 14 / 1414.0), medidas(980f, 1400f, 40f))
    }

    // --- Lo que puede ver MI lector ---

    private val escaparate get() = EscaparateLector(almacen)

    @Test fun `solo ve sus cuadernos`() {
        val suya = lista()
        val propio = almacen.crearCuaderno("Diario").id
        val privada = almacen.crearPagina(propio).id
        assertEquals(listOf(PASAJE), escaparate.notas().map { it.cuadernoId })
        assertTrue(escaparate.hojas(propio).isEmpty())
        assertNull(escaparate.pagina(privada))
        assertNull(escaparate.pagina("no-existe"))
        assertEquals(suya, escaparate.pagina(suya)!!.first.paginaId)
        almacen.crearPagina(PASAJE)
        almacen.moverPagina(suya, propio) // ya no es suya
        assertNull(escaparate.pagina(suya))
    }

    @Test fun `la marca cambia con todo lo visible y con nada mas`() {
        val pagina = lista()
        val vistas = ArrayList<String>()
        fun cambia(accion: () -> Unit) {
            accion()
            val hoja = escaparate.hojas(PASAJE).single { it.paginaId == pagina }
            assertEquals(hoja.marca, escaparate.pagina(pagina)!!.second)
            assertTrue(Regex("[0-9a-f]+").matches(hoja.marca))
            assertFalse(hoja.marca in vistas)
            vistas += hoja.marca
            val nota = escaparate.notas().single().marca
            assertFalse(nota in vistas)
            vistas += nota
        }
        cambia {}
        assertFalse(escaparate.hojas(PASAJE).single().escrita)
        cambia { almacen.anotar(pagina, agregar(trazo("a"))) } // aún en el diario
        assertTrue(escaparate.hojas(PASAJE).single().escrita)
        cambia { almacen.anotar(pagina, poner(texto("t"))) }
        val hoja = Papel(TipoPapel.CUADRICULA)
        cambia { almacen.cambiarPapel(pagina, hoja) }
        cambia { almacen.cambiarPapel(pagina, hoja.copy(separacion = 50f)) }
        cambia { almacen.cambiarPapel(pagina, hoja.copy(color = 0xFF112233.toInt())) }
        cambia { almacen.cambiarPapel(pagina, hoja.copy(color = 0x80112233.toInt())) }
        cambia { almacen.cambiarPapel(pagina, hoja.copy(grosor = 2f)) }
        cambia { almacen.cambiarMargenes(mapOf(pagina to Margen(derecha = 500f))) }
        cambia { almacen.cambiarPapel(pagina, hoja.copy(colorHoja = 0xFFFFFAEE.toInt())) }
        cambia { almacen.cambiarPapel(pagina, Papel(TipoPapel.BLANCA, colorHoja = 0xFFFFFAEE.toInt())) }
        val antes = escaparate.notas().single().marca
        almacen.renombrarCuaderno(PASAJE, "Otro nombre")
        reabrir()
        assertEquals(antes, escaparate.notas().single().marca)
        almacen.crearPagina(PASAJE)
        assertNotEquals(antes, escaparate.notas().single().marca)
    }

    @Test fun `dice que esta en la papelera y con que hojas`() {
        val una = lista()
        val dos = almacen.crearPagina(PASAJE).id
        almacen.borrarPagina(una)
        assertFalse(escaparate.notas().single().enPapelera)
        assertEquals(listOf(dos to false, una to true), escaparate.hojas(PASAJE).map { it.paginaId to it.enPapelera })
        almacen.borrarPagina(dos)
        assertTrue(escaparate.notas().single().enPapelera)
        almacen.restaurarPagina(dos)
        almacen.borrarCarpeta("milector-raiz")
        assertTrue(escaparate.notas().single().enPapelera)
    }
}
