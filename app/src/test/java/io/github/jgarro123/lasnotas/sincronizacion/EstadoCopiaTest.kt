package io.github.jgarro123.lasnotas.sincronizacion

import io.github.jgarro123.lasnotas.almacen.Biblioteca
import io.github.jgarro123.lasnotas.almacen.Cuaderno
import io.github.jgarro123.lasnotas.almacen.FECHA
import io.github.jgarro123.lasnotas.almacen.PaginaGuardada
import io.github.jgarro123.lasnotas.almacen.agregar
import io.github.jgarro123.lasnotas.almacen.almacenDePrueba
import io.github.jgarro123.lasnotas.almacen.trazo
import io.github.jgarro123.lasnotas.sincronizacion.RemotoNoDisponible.Motivo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.Instant
import java.time.ZoneOffset

class EstadoCopiaTest {
    @get:Rule
    val temporal = TemporaryFolder()

    private val lunes = Instant.parse("2026-12-21T10:00:00Z")
    private fun horas(n: Long) = lunes.plusSeconds(n * 3600)
    private val alDia = EstadoCopia(completa = lunes, marca = "1")
    private val bien = Resultado.Terminado(3, emptyList())

    private fun aviso(e: EstadoCopia, actual: String? = "2", conectada: Boolean = true, ahora: Instant = horas(1), soloWifi: Boolean = true) =
        avisoDeCopia(e, actual, conectada, soloWifi, ahora, ZoneOffset.UTC)

    @Test
    fun `sin conectar avisa solo si hay notas`() {
        assertNull(aviso(EstadoCopia(), actual = null, conectada = false))
        assertEquals("Tus notas solo están en esta tablet", aviso(EstadoCopia(), conectada = false)!!.titulo)
        val desconectada = aviso(alDia, conectada = false, ahora = horas(72))!!
        assertEquals("Drive está desconectado", desconectada.titulo)
        assertTrue(desconectada.texto, "Última copia completa: el 21 de diciembre." in desconectada.texto)
    }

    @Test
    fun `sin nada pendiente no dice nada, aunque hayan pasado semanas o venciera el permiso`() {
        assertNull(aviso(alDia, actual = "1", ahora = horas(1000)))
        val vencido = alDia.alTerminar(Resultado.NoDisponible(Motivo.SESION), "1", "1", horas(1), horas(1))
        assertNull(aviso(vencido, actual = "1"))
        assertTrue("detenida desde hoy" in aviso(vencido, actual = "2")!!.titulo)
    }

    @Test
    fun `los dias sin wifi cuentan desde el primer cambio, no desde el ultimo`() {
        var e = alDia.alCambiar("2", horas(1))
        e = e.alCambiar("3", horas(20))
        e = e.alTerminar(Resultado.NoDisponible(Motivo.SIN_CONEXION), "3", "3", horas(21), horas(21))
        assertNull(aviso(e, "3", ahora = horas(24)))
        val tarde = aviso(e, "3", ahora = horas(50))!!
        assertEquals("Hay cambios sin copiar desde el 21 de diciembre", tarde.titulo)
        assertTrue("wifi" in tarde.texto)
        assertFalse("wifi" in aviso(e, "3", ahora = horas(50), soloWifi = false)!!.texto)
    }

    @Test
    fun `una copia completa lo borra todo, y lo escrito mientras tanto queda pendiente`() {
        val e = alDia.alTerminar(Resultado.NoDisponible(Motivo.SESION), "2", "2", horas(1), horas(1))
        assertEquals(EstadoCopia(horas(3), "2"), e.alTerminar(bien, "2", "2", horas(2), horas(3)))
        assertEquals(EstadoCopia(horas(3), "2", pendienteDesde = horas(2)), e.alTerminar(bien, "2", "3", horas(2), horas(3)))
    }

    @Test
    fun `si faltaron archivos no cuenta como completa y conserva la fecha de la ultima buena`() {
        val e = alDia.alTerminar(Resultado.Terminado(5, listOf("x", "y")), "2", "2", horas(1), horas(2))
        assertEquals(lunes, e.completa)
        val dicho = aviso(e, ahora = horas(3))!!
        assertEquals("Faltaron 2 archivos en la copia de Drive", dicho.titulo)
        // Aunque aquí no cambiara nada: algo que ya estaba no se pudo reponer.
        assertTrue(aviso(alDia.alTerminar(Resultado.Terminado(0, listOf("x")), "1", "1", horas(1), horas(2)), "1") != null)
        assertTrue(aviso(alDia.alTerminar(Resultado.NoDisponible(Motivo.SIN_ESPACIO), "1", "1", horas(1), horas(2)), "1") != null)
    }

    @Test
    fun `un problema que se repite conserva desde cuando, y quedarse sin red no lo tapa`() {
        val vencido = Resultado.NoDisponible(Motivo.SESION)
        var e = alDia.alTerminar(vencido, "2", "2", horas(1), horas(1))
        e = e.alTerminar(Resultado.NoDisponible(Motivo.SIN_CONEXION), "2", "2", horas(30), horas(30))
        e = e.alTerminar(vencido, "2", "2", horas(60), horas(60))
        assertEquals(horas(1), e.problemaDesde)
        e = e.alTerminar(Resultado.NoDisponible(Motivo.SIN_ESPACIO), "2", "2", horas(70), horas(70))
        assertEquals(Problema.SIN_ESPACIO to horas(70), e.problema to e.problemaDesde)
    }

    @Test
    fun `las notas que esperan en Drive se avisan aunque aqui no haya nada`() {
        val e = EstadoCopia().alTerminar(Resultado.RequiereRecuperar, null, null, lunes, lunes)
        assertEquals("Hay notas en tu Drive que no están aquí", aviso(e, actual = null)!!.titulo)
        val traidas = e.alTerminar(Resultado.Recuperado(4, 0, emptyList()), null, "5", lunes, horas(1))
        assertNull(aviso(traidas, "5", ahora = horas(2)))
    }

    @Test
    fun `un reloj atrasado no hace esperar mas de un dia`() {
        val e = alDia.alCambiar("2", horas(5000)).alCambiar("2", horas(1))
        assertTrue(aviso(e, "2", ahora = horas(26)) != null)
    }

    @Test
    fun `se guarda y se lee igual, y lo danado cuenta como sin copiar`() {
        val archivo = File(temporal.root, "copia.json")
        val e = EstadoCopia(lunes, "2", horas(1), Problema.FALTARON, horas(2), 4)
        RegistroCopia(archivo).cambiar { e }
        assertEquals(e, RegistroCopia(archivo).estado)
        archivo.writeText("{a medias")
        assertEquals(EstadoCopia(), RegistroCopia(archivo).estado)
        assertEquals(EstadoCopia(), EstadoCopia.deTexto("""{"completa":"ayer","problema":"OTRO"}"""))
    }

    @Test
    fun `la copia con fecha deja su dia y su alerta, que se junta con la que no se ha visto`() {
        fun con(alerta: Alerta?, fecha: Instant) = Resultado.Terminado(1, emptyList(), Historial.Hecha(fecha, alerta))
        var e = alDia.alTerminar(con(Alerta(lunes, 1, 0, 0), horas(2)), "2", "2", horas(1), horas(2))
        e = e.alTerminar(con(Alerta(horas(2), 2, 1, 0), horas(5)), "3", "3", horas(4), horas(5))
        e = e.alTerminar(con(null, horas(9)), "4", "4", horas(8), horas(9))
        assertEquals(horas(9), e.conFecha)
        assertEquals(Alerta(lunes, 3, 1, 0), e.alerta)
        assertEquals(e, EstadoCopia.deTexto(e.aTexto()))
        val dicho = textoDeAlerta(e.alerta!!, horas(9), ZoneOffset.UTC)
        assertTrue(dicho, "3 hojas que tenían algo escrito" in dicho && "se hizo hoy" in dicho)
    }

    @Test
    fun `si lo unico que no cabe es la copia con fecha, se avisa y lo ultimo cuenta como copiado`() {
        val r = Resultado.Terminado(1, emptyList(), Historial.NoDisponible(Motivo.SIN_ESPACIO))
        val e = alDia.alTerminar(r, "2", "2", horas(1), horas(2))
        assertEquals(horas(2), e.completa)
        assertTrue("No queda espacio" in aviso(e, ahora = horas(3))!!.texto)
        assertEquals(horas(2), e.alTerminar(r, "2", "2", horas(30), horas(31)).problemaDesde)
    }

    @Test
    fun `la marca cambia con cada cosa que haya que copiar`() {
        val almacen = almacenDePrueba(File(temporal.root, "notas"))
        fun marca() = EstadoCopia.marcaDe(almacen.biblioteca, emptySet())
        val vistas = ArrayList<String?>()
        vistas += marca()
        assertNull(marca())
        val carpeta = almacen.crearCarpeta("Una").id
        vistas += marca()
        val cuaderno = almacen.crearCuaderno("Dos").id
        vistas += marca()
        val p = almacen.crearPagina(cuaderno).id
        vistas += marca()
        almacen.renombrarCarpeta(carpeta, "Otra")
        vistas += marca()
        almacen.moverCuaderno(cuaderno, carpeta)
        vistas += marca()
        almacen.anotar(p, agregar(trazo("x")))
        almacen.consolidar(p)
        vistas += marca()
        almacen.borrarPagina(p)
        vistas += marca()
        assertEquals(vistas.size, vistas.toSet().size)
        assertEquals(marca(), marca())
    }

    @Test
    fun `lo importado que espera permiso no cuenta hasta que se cambia o se permite`() {
        val propio = Cuaderno("propio", "Mío", null, FECHA)
        val importado = Cuaderno("importado", "Traído", null, FECHA)
        val hoja = PaginaGuardada("h", "importado", 0, 1, FECHA)
        fun marca(retenidos: Set<String>, pagina: PaginaGuardada = hoja, conImportado: Boolean = true) = EstadoCopia.marcaDe(
            Biblioteca(
                cuadernos = listOfNotNull(propio, importado.takeIf { conImportado }).associateBy { it.id },
                paginas = if (conImportado) mapOf("h" to pagina) else emptyMap(),
            ),
            retenidos,
        )
        val espera = setOf("importado")
        assertEquals(marca(espera, conImportado = false), marca(espera))
        assertNotEquals(marca(espera), marca(emptySet()))
        assertNotEquals(marca(espera), marca(espera, hoja.copy(version = 2)))
    }

    @Test
    fun `dice el dia como lo diria una persona`() {
        fun dicho(momento: String) = desdeCuando(Instant.parse(momento), horas(0), ZoneOffset.UTC)
        assertEquals("hoy", dicho("2026-12-21T00:01:00Z"))
        assertEquals("hoy", dicho("2027-01-01T00:00:00Z")) // el reloj se movió
        assertEquals("ayer", dicho("2026-12-20T23:59:00Z"))
        assertEquals("el 3 de diciembre", dicho("2026-12-03T08:00:00Z"))
        assertEquals("el 3 de diciembre de 2025", dicho("2025-12-03T08:00:00Z"))
    }
}
