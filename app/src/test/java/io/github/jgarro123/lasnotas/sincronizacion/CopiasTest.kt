package io.github.jgarro123.lasnotas.sincronizacion

import io.github.jgarro123.lasnotas.almacen.AlmacenNotas
import io.github.jgarro123.lasnotas.almacen.VERTICAL
import io.github.jgarro123.lasnotas.almacen.agregar
import io.github.jgarro123.lasnotas.almacen.almacenDePrueba
import io.github.jgarro123.lasnotas.almacen.foto
import io.github.jgarro123.lasnotas.almacen.imagen
import io.github.jgarro123.lasnotas.almacen.nombreDe
import io.github.jgarro123.lasnotas.almacen.pdf
import io.github.jgarro123.lasnotas.almacen.poner
import io.github.jgarro123.lasnotas.almacen.quitar
import io.github.jgarro123.lasnotas.almacen.trazo
import io.github.jgarro123.lasnotas.sincronizacion.Copias.Opcion.Estado
import io.github.jgarro123.lasnotas.sincronizacion.RemotoNoDisponible.Motivo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.Duration
import java.time.Instant

class CopiasTest {
    @get:Rule
    val temporal = TemporaryFolder()
    private val remoto = RemotoFalso()
    private val lasDiez = Instant.parse("2026-12-23T10:00:00Z")
    private var ahora = lasDiez
    private fun minutos(n: Long) = lasDiez.plusSeconds(n * 60)

    private inner class Tableta(val nombre: String) {
        val raiz = File(temporal.root, "$nombre/notas")
        val almacen: AlmacenNotas = almacenDePrueba(raiz, nombre, nombre)
        var puedeSeguir = { true }
        var retenidos = emptySet<String>()

        /** Todo se abre de nuevo cada vez, como si la app se hubiera reiniciado. */
        fun copias(): Copias = Copias(
            almacen, remoto, File(temporal.root, "$nombre/copias.json"), { ahora }, { puedeSeguir() }, { sincronizador(null).olvidar(it) },
        )

        fun sincronizador(conCopias: Copias? = copias()): Sincronizador = Sincronizador(
            almacen, remoto, File(temporal.root, "$nombre/sync.json"), puedeSeguir = { puedeSeguir() }, retenidos = { retenidos }, copias = conCopias,
        )

        fun sincronizar() = sincronizador().sincronizar()
        fun historial() = (sincronizar() as Resultado.Terminado).historial

        fun escribir(paginaId: String, vararg ids: String) {
            almacen.anotar(paginaId, agregar(*ids.mapIndexed { i, id -> trazo(id, i.toLong()) }.toTypedArray()))
            almacen.consolidar(paginaId)
        }

        fun paginaCon(trazos: Int, cuaderno: String = almacen.crearCuaderno("Cuaderno").id): String =
            almacen.crearPagina(cuaderno).id.also { p -> escribir(p, *Array(trazos) { "$p-$it" }) }

        fun trazos(paginaId: String) = almacen.leerTrazos(paginaId).map { it.id }
        fun cuadernoDe(paginaId: String) = almacen.biblioteca.paginas.getValue(paginaId).cuadernoId

        /** Trae lo elegido, o todo lo que haya cambiado, y devuelve las páginas que llegaron. */
        fun traer(copia: CopiaFechada, elegir: (Copias.Opcion) -> Boolean = { it.estado != Estado.IGUAL }): Copias.Traida {
            val vista = copias().mirar(copia)
            return copias().traer(vista, vista.opciones.filter(elegir).map { it.cuaderno.id }.toSet(), "Copia")
        }

        fun paginasEn(carpetaId: String) =
            almacen.biblioteca.let { b -> b.cuadernosEn(carpetaId).flatMap { c -> b.paginasDe(c.id) } }
    }

    private val a by lazy { Tableta("a") }
    private fun enCopias() = remoto.rutas().filter { it.startsWith("copias/") }
    private fun listas() = remoto.rutas().filter { it.startsWith("copias/lista/") }

    // --- Hacerlas ---

    @Test
    fun `sin notas no hay nada que copiar`() {
        assertEquals(Historial.Igual, a.historial())
        assertTrue(enCopias().isEmpty())
    }

    @Test
    fun `la primera copia sube el contenido y al final la lista, y no se repite`() {
        a.paginaCon(2)
        assertEquals(Historial.Hecha(lasDiez, null), a.historial())
        assertEquals(3, enCopias().size) // la página, el cuaderno y la lista
        assertEquals("copias/lista/2026-12-23T10-00-00Z", remoto.subidas.last().take(33))
        assertEquals(listOf(1 to 1), a.copias().lista().map { it.cuadernos to it.paginas })
        remoto.subidas.clear()
        ahora = minutos(500)
        assertEquals(Historial.Igual, a.historial())
        assertTrue(remoto.subidas.isEmpty())
    }

    @Test
    fun `dos cambios en la misma hora forman una sola copia, y solo sube lo nuevo`() {
        val p = a.paginaCon(2)
        repeat(3) { a.paginaCon(1) }
        a.sincronizar()
        ahora = minutos(10)
        a.escribir(p, "y")
        assertEquals(Historial.Reciente(Duration.ofMinutes(50)), a.historial())
        ahora = minutos(40)
        a.escribir(p, "z")
        assertEquals(Historial.Reciente(Duration.ofMinutes(20)), a.historial())
        assertEquals(1, listas().size)

        ahora = minutos(60)
        remoto.subidas.clear()
        assertEquals(Historial.Hecha(minutos(60), null), a.historial())
        assertEquals(3, remoto.subidas.size)
        assertEquals(2, listas().size)
    }

    @Test
    fun `nunca se reemplaza ni se quita un archivo de las copias`() {
        val p = a.paginaCon(3)
        val vistos = HashMap<String, String>()
        repeat(5) { i ->
            ahora = minutos(i * 61L)
            a.escribir(p, "n$i")
            a.sincronizar()
            val existentes = remoto.listar().filter { it.ruta.startsWith("copias/") }.associate { it.id to it.huella }
            assertTrue(existentes.entries.containsAll(vistos.entries))
            vistos += existentes
        }
        assertEquals(5, listas().size)
    }

    @Test
    fun `los PDF y las imagenes no se repiten`() {
        val importado = a.almacen.importarPdf("Guía", null, pdf(VERTICAL, VERTICAL).inputStream())
        val hoja = a.almacen.biblioteca.paginasDe(importado.id).first().id
        val foto = foto()
        a.almacen.recibirImagen(foto.inputStream())
        a.almacen.anotar(hoja, poner(imagen("o", foto)))
        a.almacen.consolidar(hoja)
        a.sincronizar()
        assertEquals(3, enCopias().size)

        // Pero vuelven con lo que se traiga, aunque la tableta sea otra.
        val b = Tableta("b")
        val traida = b.traer(b.copias().lista().single())
        assertTrue(traida.avisos.toString(), traida.avisos.isEmpty())
        assertEquals(2, b.paginasEn(traida.carpetaId).size)
        assertNotNull(b.almacen.imagen(nombreDe(foto)))
        assertNotNull(b.almacen.documento(b.paginasEn(traida.carpetaId).first().fondo!!.documentoId))
    }

    @Test
    fun `un corte a mitad no cuenta como copia y despues sigue donde iba`() {
        repeat(3) { a.paginaCon(1) }
        remoto.antesDeGuardar = { if (it.startsWith("copias/lista")) throw RemotoNoDisponible(Motivo.SIN_CONEXION) }
        assertEquals(Historial.NoDisponible(Motivo.SIN_CONEXION), a.historial())
        assertTrue(a.copias().lista().isEmpty())
        remoto.antesDeGuardar = {}
        remoto.subidas.clear()
        assertEquals(Historial.Hecha(lasDiez, null), a.historial())
        assertEquals(1, remoto.subidas.size)
    }

    @Test
    fun `se detiene si se vuelve a escribir`() {
        repeat(3) { a.paginaCon(1) }
        a.puedeSeguir = { enCopias().isEmpty() }
        assertEquals(Historial.Pausada, a.historial())
        assertTrue(listas().isEmpty())
        a.puedeSeguir = { true }
        assertEquals(Historial.Hecha(lasDiez, null), a.historial())
    }

    @Test
    fun `sin espacio o con el permiso vencido, lo ultimo queda copiado y se dice por que no hay copia con fecha`() {
        a.paginaCon(1)
        for (motivo in listOf(Motivo.SIN_ESPACIO, Motivo.SESION)) {
            remoto.antesDeGuardar = { if (it.startsWith("copias/")) throw RemotoNoDisponible(motivo) }
            assertEquals(Historial.NoDisponible(motivo), a.historial())
        }
        assertTrue(Rutas.BIBLIOTECA in remoto.rutas())
        assertTrue(listas().isEmpty())
    }

    @Test
    fun `el fallo de un archivo deja la copia sin hacer y se cuenta`() {
        a.paginaCon(1)
        remoto.antesDeGuardar = { if (it.startsWith("copias/contenido")) throw ErrorRemoto("rechazado") }
        assertTrue(a.historial() is Historial.Fallida)
        assertTrue(listas().isEmpty())
    }

    @Test
    fun `un reloj adelantado no detiene las copias siguientes`() {
        val p = a.paginaCon(1)
        ahora = minutos(100_000)
        a.sincronizar()
        ahora = lasDiez
        a.escribir(p, "y")
        assertEquals(Historial.Hecha(lasDiez, null), a.historial())
    }

    @Test
    fun `lo importado que espera permiso tampoco va en las copias`() {
        a.paginaCon(1)
        val importado = a.almacen.crearCuaderno("Traído").id // sin tocar: sigue en la versión 1
        a.retenidos = setOf(importado)
        a.sincronizar()
        assertEquals(1, a.copias().lista().single().cuadernos)
        a.retenidos = emptySet()
        ahora = minutos(61)
        a.sincronizar()
        assertEquals(2, a.copias().lista().first().cuadernos)
    }

    @Test
    fun `repone un contenido que alguien altero en Drive`() {
        a.paginaCon(1)
        a.sincronizar()
        val pagina = remoto.subidas.first { it.startsWith("copias/contenido") }
        remoto.alterar(pagina, "basura".toByteArray())
        ahora = minutos(61)
        assertEquals(Historial.Igual, a.historial())
        assertEquals(2, remoto.rutas().count { it == pagina }) // uno nuevo: el alterado no se toca
        val b = Tableta("b")
        assertEquals(0, b.traer(b.copias().lista().single()).faltan)
    }

    // --- Cuando de golpe falta algo ---

    @Test
    fun `una pagina vaciada por error se avisa y se recupera de una fecha anterior`() {
        val p = a.paginaCon(30)
        val antes = a.trazos(p)
        a.sincronizar()
        a.almacen.anotar(p, quitar(*antes.toTypedArray()))
        a.almacen.consolidar(p)
        ahora = minutos(120)
        assertEquals(Historial.Hecha(minutos(120), Alerta(lasDiez, 1, 0, 0)), a.historial())

        val buena = a.copias().lista().last()
        assertEquals(lasDiez, buena.fecha)
        assertEquals(listOf(Estado.DISTINTO), a.copias().mirar(buena).opciones.map { it.estado })
        val traida = a.traer(buena)
        val vuelta = a.paginasEn(traida.carpetaId).single()
        assertEquals(antes, a.trazos(vuelta.id))
        assertEquals(0, traida.faltan)
        // Lo de ahora sigue como estaba, aparte.
        assertTrue(vuelta.id != p && a.trazos(p).isEmpty())
        assertEquals(2, a.almacen.biblioteca.cuadernos.size)
        // Y lo traído se copia como cualquier otra cosa.
        ahora = minutos(240)
        assertEquals(Historial.Hecha(minutos(240), null), a.historial())
    }

    @Test
    fun `borrar unos trazos o mandar una hoja a la papelera no alarma`() {
        val cuaderno = a.almacen.crearCuaderno("Uno").id
        val p = a.paginaCon(30, cuaderno)
        val q = a.paginaCon(30, cuaderno)
        a.paginaCon(5, cuaderno).also { a.sincronizar(); a.almacen.anotar(it, quitar("$it-0", "$it-1", "$it-2", "$it-3", "$it-4")) }
        a.almacen.anotar(p, quitar("$p-0", "$p-1"))
        a.almacen.consolidarTodo()
        a.almacen.borrarPagina(q)
        ahora = minutos(61)
        assertEquals(Historial.Hecha(minutos(61), null), a.historial())
    }

    @Test
    fun `si se ven muchas menos hojas o una se dano, se avisa y la copia se hace igual`() {
        val cuaderno = a.almacen.crearCuaderno("Grande").id
        repeat(20) { a.paginaCon(1, cuaderno) }
        val p = a.paginaCon(1)
        a.sincronizar()
        a.almacen.borrarCuaderno(cuaderno)
        a.escribir(p, "y")
        File(a.raiz, "paginas/$p.json.gz").writeText("basura")
        ahora = minutos(61)
        assertEquals(Historial.Hecha(minutos(61), Alerta(lasDiez, 1, 0, 20)), a.historial())
        assertEquals(listOf(1 to 1, 2 to 21), a.copias().lista().map { it.cuadernos to it.paginas })
    }

    // --- Volver a una fecha ---

    @Test
    fun `en una tableta vacia vuelve todo con sus mismos ids`() {
        val carpeta = a.almacen.crearCarpeta("Estudio").id
        val cuaderno = a.almacen.crearCuaderno("Física", carpeta).id
        val p = a.paginaCon(4, cuaderno)
        a.sincronizar()
        val b = Tableta("b")
        val copia = b.copias().lista().single()
        assertEquals(listOf(Estado.NO_ESTA), b.copias().mirar(copia).opciones.map { it.estado })
        val traida = b.traer(copia)
        assertEquals(a.trazos(p), b.trazos(p))
        assertEquals(cuaderno, b.cuadernoDe(p)) // así MI lector encuentra sus notas
        val madre = b.almacen.biblioteca.carpetasEn(traida.carpetaId).single()
        assertEquals("Estudio", madre.nombre)
        assertEquals(listOf("Física"), b.almacen.biblioteca.cuadernosEn(madre.id).map { it.nombre })

        // Drive sigue pidiendo decidir, y recuperar lo une sin duplicar.
        assertEquals(Resultado.RequiereRecuperar, b.sincronizar())
        assertTrue(b.sincronizador().recuperar() is Resultado.Recuperado)
        assertEquals(1, b.almacen.biblioteca.cuadernos.size)
        assertTrue(b.sincronizar() is Resultado.Terminado)
    }

    @Test
    fun `lo que esta igual no se ofrece, y lo tirado hoy si`() {
        val uno = a.paginaCon(1)
        val dos = a.paginaCon(1)
        a.sincronizar()
        val copia = a.copias().lista().single()
        a.almacen.crearCarpeta("Otra")
        assertTrue(a.copias().mirar(copia).opciones.all { it.estado == Estado.IGUAL })
        a.almacen.borrarCuaderno(a.cuadernoDe(dos))
        val opciones = a.copias().mirar(copia).opciones.associate { it.cuaderno.id to it.estado }
        assertEquals(mapOf(a.cuadernoDe(uno) to Estado.IGUAL, a.cuadernoDe(dos) to Estado.DISTINTO), opciones)
    }

    @Test
    fun `si se corta al traer no cambia nada`() {
        val p = a.paginaCon(30)
        a.sincronizar()
        a.escribir(p, "y")
        val antes = a.almacen.biblioteca
        remoto.antesDeLeer = { if (it.startsWith("copias/contenido")) throw RemotoNoDisponible(Motivo.SIN_CONEXION) }
        assertThrows(RemotoNoDisponible::class.java) { a.traer(a.copias().lista().single()) }
        assertEquals(antes, a.almacen.biblioteca)
        assertFalse(File(a.raiz, "restauracion").exists())
    }

    @Test
    fun `si se apaga mientras entra, queda todo o nada`() {
        val p = a.paginaCon(3)
        a.paginaCon(2, a.cuadernoDe(p))
        a.sincronizar()
        a.escribir(p, "y")
        var n = 0
        a.almacen.alDarPaso = {
            val copia = File(temporal.root, "corte-${n++}")
            a.raiz.copyRecursively(copia)
            val b = almacenDePrueba(copia).biblioteca
            assertTrue(b.cuadernos.keys.toString(), b.cuadernos.size in 1..2 && "recuperadas" !in b.cuadernos)
            assertEquals(b.cuadernos.size * 2, b.paginas.size)
            assertEquals(b.paginas.size, File(copia, "paginas").list()!!.count { it.endsWith(".json.gz") })
        }
        a.traer(a.copias().lista().single())
        assertTrue(n >= 4)
        a.almacen.alDarPaso = {}
        assertEquals(2, a.almacen.biblioteca.cuadernos.size)
    }

    @Test
    fun `lo que falte en Drive no impide traer lo demas`() {
        val p = a.paginaCon(3)
        val q = a.paginaCon(2, a.cuadernoDe(p))
        a.sincronizar()
        val huella = a.almacen.huellaPagina(p)
        remoto.tirar(RutasCopia.contenido(huella))
        val b = Tableta("b")
        val traida = b.traer(b.copias().lista().single())
        assertEquals(1, traida.faltan)
        assertEquals(a.trazos(q), b.trazos(q))
        assertTrue(b.trazos(p).isEmpty())
    }

    @Test
    fun `traer una version vieja no pierde la mas nueva que solo estaba en Drive`() {
        val p = a.paginaCon(3)
        a.sincronizar()
        ahora = minutos(10)
        a.escribir(p, "nuevo")
        a.sincronizar() // aún sin copia con fecha
        val nueva = remoto.datos(Rutas.trazos(p))
        val b = Tableta("b")
        b.traer(b.copias().lista().single())
        assertEquals(3, b.trazos(p).size)
        assertTrue(b.almacen.conflictos().values.single().readBytes().contentEquals(nueva))
    }

    @Test
    fun `lo apartado por conflicto tambien se copia y vuelve`() {
        val p = a.paginaCon(1)
        a.almacen.guardarConflicto("$p-0123456789ab.json.gz", byteArrayOf(1, 2, 3))
        a.sincronizar()
        val b = Tableta("b")
        b.traer(b.copias().lista().single())
        assertTrue(b.almacen.tieneConflicto("$p-0123456789ab.json.gz"))
        b.almacen.guardarConflicto("../fuera.json.gz", byteArrayOf(1))
        assertFalse(File(b.raiz, "fuera.json.gz").exists())
    }

    // --- Con la 0.20.0 ---

    @Test
    fun `con el Drive de una version anterior solo se anade la copia`() {
        a.paginaCon(2)
        a.sincronizador(conCopias = null).sincronizar()
        val antes = remoto.listar()
        remoto.subidas.clear()
        assertEquals(Historial.Hecha(lasDiez, null), a.historial())
        assertTrue(remoto.subidas.all { it.startsWith("copias/") })
        assertTrue(remoto.listar().containsAll(antes))
    }

    @Test
    fun `quien no sabe de copias no las confunde con notas`() {
        val p = a.paginaCon(2)
        a.sincronizar()
        for (ruta in enCopias()) {
            assertNull(Rutas.paginaDe(ruta))
            assertNull(Rutas.documentoDe(ruta))
            assertNull(Rutas.imagenDe(ruta))
            assertFalse(ruta == Rutas.BIBLIOTECA || ruta.startsWith("dibujos/") || ruta.startsWith("pdf/"))
        }
        val copias = remoto.listar().filter { it.ruta.startsWith("copias/") }
        assertEquals(0, (a.sincronizador(conCopias = null).sincronizar() as Resultado.Terminado).subidos)
        val b = Tableta("b")
        assertEquals(Resultado.Recuperado(1, 0, emptyList()), b.sincronizador(conCopias = null).recuperar())
        assertEquals(a.trazos(p), b.trazos(p))
        b.sincronizador(conCopias = null).sincronizar()
        assertTrue(remoto.listar().containsAll(copias))
    }

    @Test
    fun `si en Drive solo quedan copias no se pide recuperar`() {
        a.paginaCon(1)
        a.sincronizar()
        remoto.rutas().filter { !it.startsWith("copias/") }.forEach(remoto::tirar)
        val b = Tableta("b")
        assertTrue(b.sincronizar() is Resultado.Terminado)
        assertEquals(1, b.traer(b.copias().lista().last()).cuadernos)
    }

    @Test
    fun `una copia de una version mas nueva se dice, no se malinterpreta`() {
        a.paginaCon(1)
        a.sincronizar()
        val lista = listas().single()
        remoto.alterar(lista, io.github.jgarro123.lasnotas.almacen.Formato.comprimir("""{"formatoCopia":9}""".toByteArray()))
        assertThrows(io.github.jgarro123.lasnotas.almacen.VersionMasNueva::class.java) { a.copias().mirar(a.copias().lista().single()) }
    }
}
