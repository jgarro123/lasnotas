package io.github.jgarro123.lasnotas.almacen

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class MoverTest {
    @get:Rule
    val temporal = TemporaryFolder()
    private val raiz get() = File(temporal.root, "notas")
    private lateinit var almacen: AlmacenNotas
    private val b get() = almacen.biblioteca

    @Before
    fun abrir() {
        almacen = almacenDePrueba(raiz)
    }

    private fun reabrir() = almacenDePrueba(raiz, prefijo = "otro").also { almacen = it }
    private fun carpetaDe(id: String) = b.carpetas[id]?.carpetaId ?: b.cuadernos[id]?.carpetaId
    private fun orden(cuaderno: String) = b.paginasDe(cuaderno).map { it.id }
    private fun rechaza(accion: () -> Unit) {
        val antes = b
        assertThrows(IllegalArgumentException::class.java, accion)
        assertEquals(antes, b)
        reabrir()
        assertEquals(antes, b)
    }

    // --- Carpetas y cuadernos ---

    @Test
    fun `varios se mueven en un solo guardado y vuelven de una vez a su lugar`() {
        val origen = almacen.crearCarpeta("Origen").id
        val destino = almacen.crearCarpeta("Destino").id
        val dentro = almacen.crearCarpeta("Dentro", origen).id
        val uno = almacen.crearCuaderno("Uno", origen).id
        val dos = almacen.crearCuaderno("Dos").id
        val antes = b

        val vuelta = almacen.mover(listOf(dentro, uno, dos).associateWith { destino })
        assertEquals("un solo guardado", antes.revision + 1, b.revision)
        assertEquals(mapOf(dentro to origen, uno to origen, dos to null), vuelta)
        reabrir()
        assertEquals(listOf(destino, destino, destino), listOf(dentro, uno, dos).map(::carpetaDe))
        assertEquals("Drive ve el cambio", listOf(2, 2, 2), listOf(b.carpetas.getValue(dentro).version, b.cuadernos.getValue(uno).version, b.cuadernos.getValue(dos).version))
        assertEquals("lo demás no se toca", antes.carpetas.getValue(destino), b.carpetas.getValue(destino))

        almacen.mover(vuelta)
        assertEquals(antes.revision + 2, b.revision)
        assertEquals(listOf(origen, origen, null), listOf(dentro, uno, dos).map(::carpetaDe))
    }

    @Test
    fun `si uno no puede ir no se mueve ninguno`() {
        val a = almacen.crearCarpeta("A").id
        val hija = almacen.crearCarpeta("Hija", a).id
        val nieta = almacen.crearCarpeta("Nieta", hija).id
        val suelto = almacen.crearCuaderno("Suelto").id
        val tirado = almacen.crearCuaderno("Tirado").id
        val papelera = almacen.crearCarpeta("Papelera").id
        almacen.borrarCuaderno(tirado)
        almacen.borrarCarpeta(papelera)
        rechaza { almacen.mover(mapOf(suelto to nieta, a to nieta)) } // dentro de lo que contiene
        rechaza { almacen.mover(mapOf(suelto to a, a to a)) }
        rechaza { almacen.mover(mapOf(suelto to a, tirado to a)) }
        rechaza { almacen.mover(mapOf(suelto to papelera)) }
        rechaza { almacen.mover(mapOf(suelto to a, "no-existe" to a)) }
        rechaza { almacen.mover(mapOf(suelto to "no-existe")) }
    }

    @Test
    fun `mover a donde ya esta no guarda nada`() {
        val a = almacen.crearCarpeta("A").id
        val uno = almacen.crearCuaderno("Uno", a).id
        val antes = b
        assertEquals(emptyMap<String, String?>(), almacen.mover(mapOf(uno to a)))
        assertEquals(antes, b)
    }

    @Test
    fun `una carpeta se lleva todo lo suyo, tambien lo que tenia en la papelera`() {
        val a = almacen.crearCarpeta("A").id
        val z = almacen.crearCarpeta("Z").id
        val uno = almacen.crearCuaderno("Uno", a).id
        val tirado = almacen.crearCuaderno("Tirado", a).id
        almacen.borrarCuaderno(tirado)
        val antes = b
        almacen.mover(mapOf(a to z))
        assertEquals("sus cuadernos no cambian", antes.cuadernos, b.cuadernos)
        assertEquals(listOf("A", "Z"), b.ruta(b.cuadernos.getValue(uno).carpetaId).map { it.nombre })
        almacen.restaurarCuaderno(tirado)
        assertEquals(a, carpetaDe(tirado))
    }

    // --- Hojas ---

    private fun hojas(cuaderno: String, cuantas: Int) = List(cuantas) { almacen.crearPagina(cuaderno).id }

    @Test
    fun `una hoja pasa al final de otro cuaderno, y vuelve a su lugar`() {
        val uno = almacen.crearCuaderno("Uno").id
        val dos = almacen.crearCuaderno("Dos").id
        val (a, medio, c) = hojas(uno, 3)
        val (x, y) = hojas(dos, 2)
        val antes = b
        val lugar = almacen.pasarPagina(medio, dos)
        assertEquals(antes.revision + 1, b.revision)
        reabrir()
        assertEquals(listOf(a, c), orden(uno))
        assertEquals(listOf(x, y, medio), orden(dos))
        assertEquals("solo cambia su ficha", antes.paginas - medio, b.paginas - medio)
        almacen.devolverPagina(lugar)
        assertEquals(listOf(a, medio, c), orden(uno))
        assertEquals(listOf(x, y), orden(dos))
        assertEquals(antes.paginas - medio, b.paginas - medio)
        assertEquals(3, b.paginas.getValue(medio).version)
    }

    @Test
    fun `vuelve a su lugar aunque otra hoja lo ocupara`() {
        val uno = almacen.crearCuaderno("Uno").id
        val dos = almacen.crearCuaderno("Dos").id
        val (a, medio, c) = hojas(uno, 3)
        val lugar = almacen.pasarPagina(medio, dos)
        val nueva = almacen.crearPagina(uno, 1).id
        assertEquals(listOf(a, nueva, c), orden(uno))
        almacen.devolverPagina(lugar)
        assertEquals(listOf(a, medio, nueva, c), orden(uno))
    }

    @Test
    fun `no se mezcla con las que el otro cuaderno tenia en la papelera`() {
        val dos = almacen.crearCuaderno("Dos").id
        val (x, y) = hojas(dos, 2)
        almacen.borrarPagina(y)
        val p = almacen.crearPagina(almacen.crearCuaderno("Uno").id).id
        almacen.pasarPagina(p, dos)
        almacen.restaurarPagina(y)
        assertEquals(listOf(x, y, p), orden(dos))
    }

    @Test
    fun `la unica hoja deja su cuaderno vacio, no lo borra`() {
        val uno = almacen.crearCuaderno("Uno").id
        val p = almacen.crearPagina(uno).id
        almacen.pasarPagina(p, almacen.crearCuaderno("Dos").id)
        assertNull(b.cuadernos.getValue(uno).borradoEn)
        assertEquals(emptyList<String>(), orden(uno))
    }

    @Test
    fun `conserva lo escrito, lo que esta en el diario, las imagenes, el margen y su aspecto`() {
        val lineas = Papel(TipoPapel.LINEAS)
        val uno = almacen.crearCuaderno("Uno", papel = lineas).id
        val dos = almacen.crearCuaderno("Dos", papel = Papel(TipoPapel.PUNTOS)).id
        val p = almacen.crearPagina(uno).id
        almacen.recibirImagen(foto().inputStream())
        almacen.anotar(p, agregar(trazo("a")) + poner(imagen("i")))
        almacen.consolidar(p)
        almacen.cambiarMargenes(mapOf(p to Margen(derecha = 200f)))
        almacen.anotar(p, agregar(trazo("b", 1))) // solo en el diario
        val archivo = File(raiz, "paginas/$p.json.gz").readBytes()
        val margen = b.paginas.getValue(p).margen
        val version = b.paginas.getValue(p).versionContenido

        val lugar = almacen.pasarPagina(p, dos)
        assertArrayEquals("no se reescribe", archivo, File(raiz, "paginas/$p.json.gz").readBytes())
        assertEquals("Drive no vuelve a subir los trazos", version, b.paginas.getValue(p).versionContenido)
        reabrir() // al abrir se consolida el diario
        val hoja = almacen.leerPagina(p)
        assertEquals(listOf("a", "b"), hoja.trazos.map { it.id })
        assertEquals(listOf("i"), hoja.objetos.map { it.id })
        assertEquals(dos, hoja.cuadernoId)
        assertEquals(lineas, hoja.papel)
        assertEquals(margen, hoja.margen)
        assertEquals(setOf(nombreDe(foto())), almacen.imagenesEnUso())

        almacen.devolverPagina(lugar)
        assertEquals(lineas, b.papelDe(b.paginas.getValue(p)))
        assertNull("vuelve a heredarlo", b.paginas.getValue(p).papel)
        assertEquals(listOf("a", "b"), almacen.leerTrazos(p).map { it.id })
    }

    @Test
    fun `una hoja de un PDF se lleva su fondo y su tamano`() {
        val libro = almacen.importarPdf("Libro", null, pdf(VERTICAL, HORIZONTAL).inputStream()).id
        val dos = almacen.crearCuaderno("Dos").id
        val (_, segunda) = orden(libro)
        val antes = b.paginas.getValue(segunda)
        almacen.pasarPagina(segunda, dos)
        assertEquals(emptyList<String>(), reabrir().avisos)
        val despues = b.paginas.getValue(segunda)
        assertEquals(listOf(antes.fondo, antes.ancho, antes.alto), listOf(despues.fondo, despues.ancho, despues.alto))
        assertEquals("no se recupera otra en su lugar", 1, orden(libro).size)
    }

    @Test
    fun `las de MI lector no salen de su cuaderno ni entra ninguna`() {
        val datos = mapOf("tipo" to "general", "cuadernoId" to "milector-general-l1", "libroId" to "l1", "libro" to "Inventado", "nombre" to "Notas")
        val suya = (almacen.abrirNota(PeticionNota.leer(1, false, datos::get)) as NotaPedida.Lista).paginaId
        val propio = almacen.crearCuaderno("Propio").id
        val mia = almacen.crearPagina(propio).id
        rechaza { almacen.pasarPagina(suya, propio) }
        rechaza { almacen.pasarPagina(mia, "milector-general-l1") }
        // El cuaderno y sus carpetas sí se mueven: su id no cambia y el libro lo sigue encontrando.
        val otra = almacen.crearCarpeta("Otra").id
        almacen.mover(mapOf("milector-general-l1" to otra))
        assertEquals(suya, (almacen.abrirNota(PeticionNota.leer(1, true, datos::get)) as NotaPedida.Lista).paginaId)
        assertEquals(otra, carpetaDe("milector-general-l1"))
    }

    @Test
    fun `no se pasa a un cuaderno borrado, al mismo ni desde la papelera`() {
        val uno = almacen.crearCuaderno("Uno").id
        val dos = almacen.crearCuaderno("Dos").id
        val (p, q) = hojas(uno, 2)
        almacen.borrarPagina(q)
        rechaza { almacen.pasarPagina(p, uno) }
        rechaza { almacen.pasarPagina(q, dos) }
        almacen.borrarCuaderno(dos)
        rechaza { almacen.pasarPagina(p, dos) }
        assertFalse(b.paginas.isEmpty())
    }
}
