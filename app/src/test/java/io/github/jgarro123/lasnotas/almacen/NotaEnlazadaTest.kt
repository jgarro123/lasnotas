package io.github.jgarro123.lasnotas.almacen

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
): PeticionNota {
    val datos = mapOf("tipo" to tipo, "cuadernoId" to cuaderno, "libroId" to libroId, "libro" to libro, "nombre" to nombre, "cita" to cita, "portada" to portada)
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
        val p = peticion(nombre = " Uno\n\tdos ", cita = "x".repeat(400))
        assertEquals("Uno dos", p.nombre)
        assertEquals(300, p.cita!!.length)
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
