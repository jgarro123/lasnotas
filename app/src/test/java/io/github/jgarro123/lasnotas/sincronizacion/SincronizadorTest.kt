package io.github.jgarro123.lasnotas.sincronizacion

import io.github.jgarro123.lasnotas.almacen.AlmacenNotas
import io.github.jgarro123.lasnotas.almacen.Biblioteca
import io.github.jgarro123.lasnotas.almacen.ContenidoPagina
import io.github.jgarro123.lasnotas.almacen.Cuaderno
import io.github.jgarro123.lasnotas.almacen.FECHA
import io.github.jgarro123.lasnotas.almacen.Formato
import io.github.jgarro123.lasnotas.almacen.HORIZONTAL
import io.github.jgarro123.lasnotas.almacen.Margen
import io.github.jgarro123.lasnotas.almacen.PaginaGuardada
import io.github.jgarro123.lasnotas.almacen.Papel
import io.github.jgarro123.lasnotas.almacen.TipoPapel
import io.github.jgarro123.lasnotas.almacen.VERTICAL
import io.github.jgarro123.lasnotas.almacen.agregar
import io.github.jgarro123.lasnotas.almacen.almacenDePrueba
import io.github.jgarro123.lasnotas.almacen.foto
import io.github.jgarro123.lasnotas.almacen.huella
import io.github.jgarro123.lasnotas.almacen.imagen
import io.github.jgarro123.lasnotas.almacen.nombreDe
import io.github.jgarro123.lasnotas.almacen.pdf
import io.github.jgarro123.lasnotas.almacen.poner
import io.github.jgarro123.lasnotas.almacen.texto
import io.github.jgarro123.lasnotas.almacen.trazo
import io.github.jgarro123.lasnotas.sincronizacion.RemotoNoDisponible.Motivo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SincronizadorTest {
    @get:Rule
    val temporal = TemporaryFolder()
    private val remoto = RemotoFalso()

    private inner class Tableta(val nombre: String) {
        val almacen: AlmacenNotas = almacenDePrueba(File(temporal.root, "$nombre/notas"), nombre, nombre)
        val archivoEstado = File(temporal.root, "$nombre/sync.json")
        var puedeSeguir = true
        var retenidos = emptySet<String>()

        /** Cada ciclo abre todo de nuevo, como si la app se hubiera reiniciado. */
        fun sincronizador(dibujo: Int = 1) =
            Sincronizador(almacen, remoto, archivoEstado, versionDibujo = dibujo, puedeSeguir = { puedeSeguir }, retenidos = { retenidos })
        fun sincronizar() = sincronizador().sincronizar()

        fun escribir(paginaId: String, vararg ids: String) {
            almacen.anotar(paginaId, ids.mapIndexed { i, id -> trazo(id, i.toLong()) }.toTypedArray().let { agregar(*it) })
            almacen.consolidar(paginaId)
        }

        fun paginaCon(vararg ids: String): String =
            almacen.crearPagina(almacen.crearCuaderno("Cuaderno").id).id.also { escribir(it, *ids) }

        fun trazos(paginaId: String) = almacen.leerTrazos(paginaId).map { it.id }
    }

    private val a by lazy { Tableta("a") }
    private fun remota() = Formato.leerBiblioteca(Formato.descomprimir(remoto.datos(Rutas.BIBLIOTECA)))
    private fun trazosRemotos(p: String) = Formato.leerPagina(remoto.datos(Rutas.trazos(p))).trazos.map { it.id }

    @Test
    fun `sube paginas y dibujos, la biblioteca al final, y no repite`() {
        val p = a.paginaCon("x", "y")
        assertEquals(Resultado.Terminado(3, emptyList()), a.sincronizar())
        assertEquals(listOf(Rutas.trazos(p), Rutas.dibujo(p), Rutas.BIBLIOTECA), remoto.subidas)
        assertEquals(listOf("x", "y"), trazosRemotos(p))
        assertEquals(a.almacen.biblioteca, remota().biblioteca)
        assertEquals(Resultado.Terminado(0, emptyList()), a.sincronizar())
    }

    @Test
    fun `lo importado espera permiso, salvo que se cambie`() {
        val mia = a.paginaCon("x")
        val quieta = comoLlega("quieta")
        val tocada = comoLlega("tocada")
        fun cuaderno(p: String) = a.almacen.biblioteca.paginas.getValue(p).cuadernoId
        a.retenidos = setOf(cuaderno(quieta), cuaderno(tocada))
        a.sincronizar()
        assertEquals(setOf(mia), remota().biblioteca.paginas.keys)
        assertEquals(setOf(cuaderno(mia)), remota().biblioteca.cuadernos.keys)
        assertTrue(remoto.subidas.none { quieta in it || tocada in it })

        a.escribir(tocada, "nuevo")
        a.sincronizar()
        assertEquals(setOf(mia, tocada), remota().biblioteca.paginas.keys)
        assertTrue(remoto.subidas.none { quieta in it })

        a.retenidos = emptySet()
        a.sincronizar()
        assertEquals(a.almacen.biblioteca, remota().biblioteca)
        assertEquals(listOf("t-quieta"), trazosRemotos(quieta))
        assertEquals(Resultado.Terminado(0, emptyList()), a.sincronizar())
    }

    /** Un cuaderno con una hoja, tal como lo deja un paquete: con la versión 1. */
    private fun comoLlega(p: String): String {
        val datos = Formato.pagina(ContenidoPagina(p, "importado-$p", 1, FECHA, listOf(trazo("t-$p"))))
        val contenido = mapOf(p to a.almacen.incorporarPagina(p, datos))
        val cuaderno = Cuaderno("importado-$p", p, null, FECHA)
        a.almacen.incorporarBiblioteca(
            Biblioteca(cuadernos = mapOf(cuaderno.id to cuaderno), paginas = mapOf(p to PaginaGuardada(p, cuaderno.id, 0, 1, FECHA))), contenido,
        )
        return p
    }

    @Test
    fun `solo sube lo que cambio`() {
        val p = a.paginaCon("x")
        a.paginaCon("y")
        a.sincronizar()
        remoto.subidas.clear()
        a.almacen.crearCarpeta("Nueva")
        a.sincronizar()
        assertEquals(listOf(Rutas.BIBLIOTECA), remoto.subidas)
        remoto.subidas.clear()
        a.escribir(p, "z")
        a.sincronizar()
        assertEquals(listOf(Rutas.trazos(p), Rutas.dibujo(p), Rutas.BIBLIOTECA), remoto.subidas)
    }

    @Test
    fun `borrar a la papelera no quita nada de Drive`() {
        val p = a.paginaCon("x")
        a.sincronizar()
        a.almacen.borrarPagina(p)
        a.sincronizar()
        assertEquals(listOf("x"), trazosRemotos(p))
        assertTrue(remota().biblioteca.paginas.getValue(p).borradoEn != null)
    }

    @Test
    fun `sin conexion conserva todo y luego termina`() {
        val p = a.paginaCon("x")
        var permitidas = 1
        remoto.antesDeGuardar = { if (permitidas-- <= 0) throw RemotoNoDisponible(Motivo.SIN_CONEXION) }
        assertEquals(Resultado.NoDisponible(Motivo.SIN_CONEXION), a.sincronizar())
        assertEquals(listOf("x"), a.trazos(p))
        remoto.antesDeGuardar = {}
        assertEquals(Resultado.Terminado(2, emptyList()), a.sincronizar())
        assertEquals(3, remoto.rutas().size)
    }

    @Test
    fun `una respuesta perdida no crea duplicados`() {
        a.paginaCon("x")
        remoto.despuesDeGuardar = { throw RemotoNoDisponible(Motivo.SIN_CONEXION) }
        repeat(3) { a.sincronizar() }
        remoto.despuesDeGuardar = {}
        a.sincronizar()
        assertEquals(3, remoto.rutas().size)
        assertEquals(remoto.rutas().toSet().size, remoto.rutas().size)
    }

    @Test
    fun `el fallo de un archivo no detiene los demas`() {
        val p = a.paginaCon("x")
        remoto.antesDeGuardar = { if (it == Rutas.trazos(p)) throw ErrorRemoto("rechazado") }
        assertEquals(Resultado.Terminado(2, listOf("rechazado")), a.sincronizar())
        remoto.antesDeGuardar = {}
        assertEquals(Resultado.Terminado(1, emptyList()), a.sincronizar())
    }

    @Test
    fun `se detiene mientras se escribe`() {
        a.paginaCon("x")
        a.puedeSeguir = false
        assertEquals(Resultado.Pausado(0), a.sincronizar())
        a.puedeSeguir = true
        assertEquals(Resultado.Terminado(3, emptyList()), a.sincronizar())
    }

    @Test
    fun `repone lo que alguien borro o altero en Drive`() {
        val p = a.paginaCon("x")
        a.sincronizar()
        remoto.tirar(Rutas.trazos(p))
        remoto.alterar(Rutas.BIBLIOTECA, "basura".toByteArray())
        assertEquals(Resultado.Terminado(2, emptyList()), a.sincronizar())
        assertEquals(listOf("x"), trazosRemotos(p))
        assertEquals(a.almacen.biblioteca, remota().biblioteca)
    }

    @Test
    fun `mejorar los dibujos solo vuelve a subir los dibujos`() {
        val p = a.paginaCon("x")
        a.sincronizar()
        remoto.subidas.clear()
        a.sincronizador(dibujo = 2).sincronizar()
        assertEquals(listOf(Rutas.dibujo(p)), remoto.subidas)
    }

    @Test
    fun `nunca envia la biblioteca a otra cuenta`() {
        a.paginaCon("x")
        a.sincronizar()
        remoto.subidas.clear()
        remoto.cuentaActual = "otra"
        assertEquals(Resultado.OtraCuenta, a.sincronizar())
        assertTrue(remoto.subidas.isEmpty())
    }

    @Test
    fun `una instalacion nueva no tapa lo que hay en Drive`() {
        val p = a.paginaCon("x")
        a.sincronizar()
        remoto.subidas.clear()
        val b = Tableta("b")
        val q = b.paginaCon("nuevo")
        assertEquals(Resultado.RequiereRecuperar, b.sincronizar())
        assertTrue(remoto.subidas.isEmpty())

        assertEquals(Resultado.Recuperado(1, 0, emptyList()), b.sincronizador().recuperar())
        assertEquals(listOf("x"), b.trazos(p))
        assertEquals(listOf("nuevo"), b.trazos(q))
        assertEquals(Resultado.Terminado(4, emptyList()), b.sincronizar())
        assertEquals(setOf(p, q), remota().biblioteca.paginas.keys)
        assertEquals(remoto.rutas().toSet().size, remoto.rutas().size)

        // La tableta anterior se entera de que ya no es la que escribe.
        a.escribir(p, "tarde")
        assertEquals(Resultado.RequiereRecuperar, a.sincronizar())
        assertEquals(listOf("x", "tarde"), a.trazos(p))
    }

    @Test
    fun `si dos copias cambiaron la misma pagina se conservan las dos`() {
        val p = a.paginaCon("x")
        a.sincronizar()
        val b = Tableta("b")
        b.sincronizador().recuperar()
        b.escribir(p, "deB")
        b.escribir(p, "deB2")
        b.sincronizar()
        a.escribir(p, "deA")

        val resultado = a.sincronizador().recuperar() as Resultado.Recuperado
        assertEquals(1, resultado.conflictos)
        assertEquals(setOf("x", "deB", "deB2"), a.trazos(p).toSet())
        val apartada = File(temporal.root, "a/notas/conflictos").listFiles()!!.single()
        assertEquals(setOf("x", "deA"), Formato.leerPagina(apartada.readBytes()).trazos.map { it.id }.toSet())
        assertTrue(a.sincronizar() is Resultado.Terminado)
        assertEquals(a.trazos(p), trazosRemotos(p))
    }

    @Test
    fun `recuperar se puede cortar y repetir`() {
        val p = a.paginaCon("x")
        val q = a.paginaCon("y")
        a.sincronizar()
        val b = Tableta("b")
        remoto.antesDeLeer = { if (it == Rutas.trazos(q)) throw RemotoNoDisponible(Motivo.SIN_CONEXION) }
        assertEquals(Resultado.NoDisponible(Motivo.SIN_CONEXION), b.sincronizador().recuperar())
        assertEquals(Resultado.RequiereRecuperar, b.sincronizar())
        remoto.antesDeLeer = {}
        assertEquals(Resultado.Recuperado(2, 0, emptyList()), b.sincronizador().recuperar())
        assertEquals(listOf(listOf("x"), listOf("y")), listOf(b.trazos(p), b.trazos(q)))
        assertEquals(a.almacen.biblioteca.cuadernos, b.almacen.biblioteca.cuadernos)
    }

    @Test
    fun `recupera tambien paginas que nadie menciona`() {
        val p = a.paginaCon("x")
        remoto.antesDeGuardar = { if (it == Rutas.BIBLIOTECA) throw RemotoNoDisponible(Motivo.SIN_CONEXION) }
        a.sincronizar()
        remoto.antesDeGuardar = {}
        val b = Tableta("b")
        assertEquals(Resultado.RequiereRecuperar, b.sincronizar())
        assertEquals(1, (b.sincronizador().recuperar() as Resultado.Recuperado).avisos.size)
        assertEquals(listOf("x"), b.trazos(p))
    }

    @Test
    fun `una biblioteca danada en Drive no impide recuperar las paginas`() {
        val p = a.paginaCon("x")
        a.sincronizar()
        remoto.alterar(Rutas.BIBLIOTECA, "basura".toByteArray())
        val b = Tableta("b")
        assertEquals(2, (b.sincronizador().recuperar() as Resultado.Recuperado).avisos.size)
        assertEquals(listOf("x"), b.trazos(p))
        assertTrue(b.sincronizar() is Resultado.Terminado)
    }

    @Test
    fun `dos copias que cruzaron carpetas no forman un circulo`() {
        val uno = a.almacen.crearCarpeta("Uno").id
        val dos = a.almacen.crearCarpeta("Dos").id
        a.sincronizar()
        val b = Tableta("b")
        b.sincronizador().recuperar()
        b.almacen.moverCarpeta(uno, dos)
        b.sincronizar()
        a.almacen.moverCarpeta(dos, uno)
        a.sincronizador().recuperar()
        val biblioteca = a.almacen.biblioteca
        assertEquals(1, biblioteca.carpetasEn(null).size)
        assertEquals(1, biblioteca.carpetasEn(biblioteca.carpetasEn(null).single().id).size)
    }

    @Test
    fun `no toca un formato mas nuevo`() {
        a.paginaCon("x")
        a.sincronizar()
        remoto.alterar(Rutas.BIBLIOTECA, Formato.comprimir("""{"formato":99}""".toByteArray()))
        a.almacen.crearCarpeta("Otra")
        remoto.subidas.clear()
        assertEquals(Resultado.ActualizarApp, a.sincronizar())
        assertTrue(remoto.subidas.isEmpty())
    }

    // --- Tipo de hoja ---

    @Test
    fun `cambiar la hoja solo rehace los dibujos, y se recupera en otra tableta`() {
        val p = a.paginaCon("x")
        val cuaderno = a.almacen.biblioteca.paginas.getValue(p).cuadernoId
        a.sincronizar()
        remoto.subidas.clear()
        a.almacen.cambiarPapelDelCuaderno(cuaderno, Papel(TipoPapel.LINEAS))
        a.sincronizar()
        assertEquals(listOf(Rutas.dibujo(p), Rutas.BIBLIOTECA), remoto.subidas)
        assertTrue("stroke" in String(remoto.datos(Rutas.dibujo(p))))
        assertEquals(Resultado.Terminado(0, emptyList()), a.sincronizar())
        for (otra in listOf(Papel(TipoPapel.LINEAS, grosor = 2f), Papel(TipoPapel.BLANCA, colorHoja = 0xFFFFFAEE.toInt()), Papel(TipoPapel.LINEAS))) {
            remoto.subidas.clear()
            a.almacen.cambiarPapelDelCuaderno(cuaderno, otra)
            a.sincronizar()
            assertEquals(listOf(Rutas.dibujo(p), Rutas.BIBLIOTECA), remoto.subidas)
        }
        val b = Tableta("b")
        b.sincronizador().recuperar()
        assertEquals(Papel(TipoPapel.LINEAS), b.almacen.leerPagina(p).papel)
        assertEquals(listOf("x"), b.trazos(p))
    }

    @Test
    fun `ampliar una hoja solo rehace su dibujo, y llega entera a otra tableta`() {
        val p = a.paginaCon("x")
        val otra = a.paginaCon("y")
        a.sincronizar()
        remoto.subidas.clear()
        val margen = Margen(izquierda = 500f, arriba = 200f)
        a.almacen.cambiarMargenes(mapOf(p to margen))
        a.sincronizar()
        assertEquals(listOf(Rutas.dibujo(p), Rutas.BIBLIOTECA), remoto.subidas)
        a.almacen.anotar(p, agregar(trazo("fuera", 5, desde = -400f)))
        a.almacen.consolidar(p)
        a.sincronizar()

        val b = Tableta("b")
        b.sincronizador().recuperar()
        assertEquals(margen, b.almacen.leerPagina(p).margen)
        assertEquals(-400f, b.almacen.leerPagina(p).trazos.last().puntos.x[0], 0f)
        assertEquals(Margen.NADA, b.almacen.leerPagina(otra).margen)

        remoto.tirar(Rutas.BIBLIOTECA) // y si solo quedan las páginas, también
        val c = Tableta("c")
        c.sincronizador().recuperar()
        assertEquals(margen, c.almacen.leerPagina(p).margen)
    }

    // --- Imágenes y textos ---

    private val gato = Rutas.imagen(nombreDe(foto()))

    private fun Tableta.insertar(paginaId: String, id: String, foto: ByteArray = foto()) {
        almacen.recibirImagen(foto.inputStream())
        almacen.anotar(paginaId, poner(imagen(id, foto)))
        almacen.consolidar(paginaId)
    }

    private fun Tableta.objetos(p: String) = almacen.leerPagina(p).objetos.map { it.id }

    @Test
    fun `la imagen se sube una vez, tras lo escrito, y llega intacta a otra tableta`() {
        val p = a.paginaCon("x")
        a.insertar(p, "i")
        a.almacen.anotar(p, poner(texto("t", orden = 1)))
        a.almacen.consolidar(p)
        a.sincronizar()
        assertEquals(listOf(Rutas.trazos(p), Rutas.dibujo(p), Rutas.BIBLIOTECA, gato), remoto.subidas)
        assertEquals(huella(foto()), huella(remoto.datos(gato)))
        remoto.subidas.clear()
        a.insertar(p, "j")
        a.almacen.borrarPagina(p)
        a.sincronizar()
        assertTrue(gato !in remoto.subidas)

        val b = Tableta("b")
        assertEquals(Resultado.Recuperado(1, 0, emptyList()), b.sincronizador().recuperar())
        assertEquals(listOf("i", "j", "t"), b.objetos(p).sorted())
        assertEquals(a.almacen.biblioteca.paginas, b.almacen.biblioteca.paginas)
        assertEquals(huella(foto()), huella(b.almacen.imagen(nombreDe(foto()))!!))
        remoto.subidas.clear()
        b.sincronizar()
        assertTrue(gato !in remoto.subidas)
    }

    @Test
    fun `si la imagen no sube, lo escrito queda a salvo y se reintenta`() {
        val p = a.paginaCon("x")
        a.insertar(p, "i")
        remoto.antesDeGuardar = { if (it == gato) throw RemotoNoDisponible(Motivo.SIN_CONEXION) }
        assertEquals(Resultado.NoDisponible(Motivo.SIN_CONEXION), a.sincronizar())
        assertEquals(a.almacen.biblioteca, remota().biblioteca)
        remoto.antesDeGuardar = {}
        assertEquals(Resultado.Terminado(1, emptyList()), a.sincronizar())
    }

    @Test
    fun `mover y pasar hojas sube la biblioteca, no los trazos, y otra tableta lo ve en su sitio`() {
        val p = a.paginaCon("x")
        val q = a.paginaCon("y")
        val carpeta = a.almacen.crearCarpeta("Viajes").id
        a.sincronizar()
        val (deP, deQ) = listOf(p, q).map { a.almacen.biblioteca.paginas.getValue(it).cuadernoId }
        remoto.subidas.clear()
        val vuelta = a.almacen.mover(mapOf(deP to carpeta, deQ to carpeta))
        a.sincronizar()
        assertEquals(listOf(Rutas.BIBLIOTECA), remoto.subidas)
        a.almacen.pasarPagina(p, deQ)
        a.sincronizar()
        assertEquals(listOf(Rutas.BIBLIOTECA, Rutas.BIBLIOTECA), remoto.subidas)

        val b = Tableta("b")
        b.sincronizador().recuperar()
        assertEquals(listOf(q, p), b.almacen.biblioteca.paginasDe(deQ).map { it.id })
        assertEquals(listOf("x"), b.trazos(p))
        assertEquals(carpeta, b.almacen.biblioteca.cuadernos.getValue(deP).carpetaId)
        // Deshacer también sube de versión: Drive no puede volver a imponer lo de antes.
        b.almacen.mover(vuelta)
        b.sincronizar()
        assertEquals(null, remota().biblioteca.cuadernos.getValue(deP).carpetaId)
    }

    @Test
    fun `la imagen elegida para una carpeta o un cuaderno se sube una vez y llega a otra tableta`() {
        val carpeta = a.almacen.crearCarpeta("Viajes").id
        val cuaderno = a.almacen.crearCuaderno("Diario", carpeta).id
        a.almacen.cambiarImagen(carpeta, a.almacen.recibirImagen(foto().inputStream()).archivo)
        a.sincronizar()
        assertEquals(listOf(Rutas.BIBLIOTECA, gato), remoto.subidas)
        remoto.subidas.clear()
        a.almacen.cambiarImagen(cuaderno, a.almacen.recibirImagen(foto().inputStream()).archivo)
        a.sincronizar()
        assertEquals(listOf(Rutas.BIBLIOTECA), remoto.subidas)

        val b = Tableta("b")
        assertEquals(Resultado.Recuperado(0, 0, emptyList()), b.sincronizador().recuperar())
        assertEquals(a.almacen.biblioteca.carpetas, b.almacen.biblioteca.carpetas)
        assertEquals(a.almacen.biblioteca.cuadernos, b.almacen.biblioteca.cuadernos)
        assertEquals(huella(foto()), huella(b.almacen.imagen(nombreDe(foto()))!!))
    }

    @Test
    fun `una imagen alterada en Drive no se acepta, y al reponerla se rehace el dibujo`() {
        val p = a.paginaCon("x")
        a.insertar(p, "i")
        a.sincronizar()
        remoto.alterar(gato, "otra cosa".toByteArray())
        val b = Tableta("b")
        assertEquals(2, (b.sincronizador().recuperar() as Resultado.Recuperado).avisos.size)
        assertEquals(null, b.almacen.imagen(nombreDe(foto())))
        assertEquals(listOf("i"), b.objetos(p))
        assertEquals(listOf("x"), b.trazos(p))
        b.sincronizar()
        remoto.subidas.clear()
        b.almacen.recibirImagen(foto().inputStream())
        b.sincronizar()
        assertEquals(listOf(Rutas.dibujo(p), gato), remoto.subidas)
    }

    @Test
    fun `al combinar dos copias la ficha dice las imagenes de la que gano`() {
        val p = a.paginaCon("x")
        a.sincronizar()
        val b = Tableta("b")
        b.sincronizador().recuperar()
        b.insertar(p, "i")
        b.escribir(p, "z")
        b.sincronizar()
        a.escribir(p, "y")
        repeat(3) { a.almacen.moverPagina(p, a.almacen.biblioteca.paginas.getValue(p).cuadernoId) }
        a.almacen.cambiarPapel(p, Papel(TipoPapel.PUNTOS)) // su ficha es más nueva; su contenido, no
        repeat(3) { a.almacen.cambiarPapel(p, if (it % 2 == 0) Papel.BLANCA else Papel(TipoPapel.PUNTOS)) }
        assertEquals(1, (a.sincronizador().recuperar() as Resultado.Recuperado).conflictos)
        assertEquals(listOf("i"), a.objetos(p))
        assertEquals(setOf(nombreDe(foto())), a.almacen.imagenesEnUso())
        assertEquals(huella(foto()), huella(a.almacen.imagen(nombreDe(foto()))!!))
    }

    @Test
    fun `el PDF de Drive espera a saber dibujar los objetos`() {
        val p = a.paginaCon("x")
        a.almacen.anotar(p, poner(texto("t")))
        a.almacen.consolidar(p)
        Sincronizador(a.almacen, remoto, a.archivoEstado, pdf = { ByteArray(1) }).sincronizar()
        assertTrue(remoto.rutas().none { it.startsWith("pdf/") })
    }

    // --- PDF importados ---

    private val libro = pdf(VERTICAL, HORIZONTAL)
    private val original = Rutas.documento(huella(libro))

    private fun Tableta.importar() = almacen.importarPdf("Libro", null, libro.inputStream()).id
        .let { almacen.biblioteca.paginasDe(it).map { p -> p.id } }

    @Test
    fun `el original se sube una sola vez, tras lo escrito`() {
        val (p, q) = a.importar()
        a.escribir(q, "x")
        assertEquals(Resultado.Terminado(4, emptyList()), a.sincronizar())
        assertEquals(listOf(Rutas.trazos(q), Rutas.dibujo(q), Rutas.BIBLIOTECA, original), remoto.subidas)
        assertEquals(huella(libro), huella(remoto.datos(original)))
        remoto.subidas.clear()
        a.importar()
        a.escribir(p, "y")
        a.almacen.borrarPagina(q)
        a.sincronizar()
        assertEquals(listOf(Rutas.trazos(p), Rutas.dibujo(p), Rutas.BIBLIOTECA), remoto.subidas)
    }

    @Test
    fun `si el original no sube, lo escrito queda a salvo y se reintenta`() {
        a.importar()
        remoto.antesDeGuardar = { if (it == original) throw RemotoNoDisponible(Motivo.SIN_CONEXION) }
        assertEquals(Resultado.NoDisponible(Motivo.SIN_CONEXION), a.sincronizar())
        assertEquals(a.almacen.biblioteca, remota().biblioteca)
        remoto.antesDeGuardar = {}
        assertEquals(Resultado.Terminado(1, emptyList()), a.sincronizar())
        remoto.tirar(original)
        assertEquals(Resultado.Terminado(1, emptyList()), a.sincronizar())
    }

    @Test
    fun `una tableta nueva recupera el original y sus paginas sin escribir`() {
        val (p, q) = a.importar()
        a.escribir(q, "x")
        a.sincronizar()
        val b = Tableta("b")
        assertEquals(Resultado.Recuperado(1, 0, emptyList()), b.sincronizador().recuperar())
        assertEquals(a.almacen.biblioteca.paginas, b.almacen.biblioteca.paginas)
        assertEquals(a.almacen.biblioteca.cuadernos, b.almacen.biblioteca.cuadernos)
        assertEquals(huella(libro), huella(b.almacen.documento(huella(libro))!!))
        assertEquals(1, b.almacen.leerPagina(q).fondo!!.pagina)
        assertEquals(0, b.almacen.leerPagina(p).trazos.size)
        remoto.subidas.clear()
        b.sincronizar()
        assertTrue(original !in remoto.subidas)
    }

    @Test
    fun `recuperar se puede cortar mientras baja el original`() {
        a.importar()
        a.sincronizar()
        val b = Tableta("b")
        remoto.antesDeLeer = { if (it == original) throw RemotoNoDisponible(Motivo.SIN_CONEXION) }
        assertEquals(Resultado.NoDisponible(Motivo.SIN_CONEXION), b.sincronizador().recuperar())
        assertEquals(emptyList<String>(), File(temporal.root, "b/notas/documentos").list()!!.toList())
        assertEquals(Resultado.RequiereRecuperar, b.sincronizar())
        remoto.antesDeLeer = {}
        assertEquals(Resultado.Recuperado(0, 0, emptyList()), b.sincronizador().recuperar())
        assertEquals(1, b.almacen.biblioteca.cuadernos.size)
    }

    @Test
    fun `un original alterado en Drive no se acepta y quien lo tiene lo repone`() {
        a.importar()
        a.sincronizar()
        remoto.alterar(original, "otra cosa".toByteArray())
        val b = Tableta("b")
        assertEquals(2, (b.sincronizador().recuperar() as Resultado.Recuperado).avisos.size)
        assertEquals(null, b.almacen.documento(huella(libro)))
        assertEquals(2, b.almacen.biblioteca.paginas.size)
        assertTrue(a.sincronizar() is Resultado.Terminado)
        assertEquals(huella(libro), huella(remoto.datos(original)))
        assertEquals(emptyList<String>(), (b.sincronizador().recuperar() as Resultado.Recuperado).avisos)
    }

    @Test
    fun `sin biblioteca en Drive, el PDF se reconstruye con lo escrito en su sitio`() {
        val (_, q) = a.importar()
        a.escribir(q, "x")
        a.sincronizar()
        remoto.tirar(Rutas.BIBLIOTECA)
        val b = Tableta("b")
        b.sincronizador().recuperar()
        val cuaderno = b.almacen.biblioteca.cuadernos.values.single()
        assertEquals("PDF recuperado", cuaderno.nombre)
        val paginas = b.almacen.biblioteca.paginasDe(cuaderno.id)
        assertEquals(listOf(0, 1), paginas.map { it.fondo!!.pagina })
        assertEquals(q, paginas[1].id)
        assertEquals(listOf("x"), b.trazos(q))
    }

    @Test
    fun `el PDF reune las paginas del cuaderno y solo se rehace si cambian`() {
        fun ciclo(seguir: () -> Boolean = { true }) = Sincronizador(
            a.almacen, remoto, a.archivoEstado, puedeSeguir = seguir,
            pdf = { paginas -> paginas.joinToString("/") { p -> p.trazos.joinToString(",") { it.id } }.toByteArray() },
        ).sincronizar()
        val p = a.paginaCon("x")
        val cuaderno = a.almacen.biblioteca.paginas.getValue(p).cuadernoId
        val q = a.almacen.crearPagina(cuaderno).id
        a.escribir(q, "y", "z")
        ciclo()
        assertEquals("x/y,z", String(remoto.datos(Rutas.pdf(cuaderno))))
        remoto.subidas.clear()
        ciclo()
        assertEquals(emptyList<String>(), remoto.subidas)

        a.almacen.borrarPagina(q)
        var turnos = 2 // la biblioteca y el inicio del PDF; al leer la página ya se está escribiendo
        assertEquals(Resultado.Pausado(1), ciclo { turnos-- > 0 })
        assertEquals("x/y,z", String(remoto.datos(Rutas.pdf(cuaderno))))
        assertEquals(Resultado.Terminado(1, emptyList()), ciclo())
        assertEquals("x", String(remoto.datos(Rutas.pdf(cuaderno))))
    }
}
