package io.github.jgarro123.lasnotas

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ArchivosExportadosTest {
    @get:Rule
    val temporal = TemporaryFolder()

    @Test
    fun `solo se aceptan intervalos que existen`() {
        assertEquals(2..5, intervalo("2", " 5 ", 9))
        assertEquals(3..3, intervalo("3", "3", 3))
        assertEquals(1..9, intervalo("1", "9", 9))
        for ((a, b) in listOf("0" to "3", "5" to "2", "1" to "10", "" to "3", "x" to "3", "-1" to "3", "1" to "99999999999")) {
            assertNull("$a a $b", intervalo(a, b, 9))
        }
    }

    @Test
    fun `el nombre dice que paginas lleva`() {
        assertEquals("Física ñ.pdf", nombreDePdf("Física ñ", 1..4, 4))
        assertEquals("Física - página 2.pdf", nombreDePdf("Física", 2..2, 4))
        assertEquals("Física - páginas 2 a 4.pdf", nombreDePdf("Física", 2..4, 4))
        assertEquals("Una.pdf", nombreDePdf("Una", 1..1, 1))
    }

    @Test
    fun `el nombre siempre sirve como archivo`() {
        fun nombre(cuaderno: String) = nombreDePdf(cuaderno, 1..1, 1)
        assertEquals("a b c.pdf", nombre("a/b\\:*?\"<>|\n c"))
        assertEquals("etc passwd.pdf", nombre("../etc/passwd"))
        assertEquals("oculto.pdf", nombre(".oculto. "))
        assertEquals("fdp.exe.pdf", nombre("\u202Efdp.exe"))
        assertEquals("_CON.pdf", nombre("CON"))
        for (vacio in listOf("", "  ", "///", "...")) assertEquals("Cuaderno.pdf", nombre(vacio))
    }

    @Test
    fun `un nombre largo cabe y no parte un emoji`() {
        val nombre = nombreDePdf("😀".repeat(100), 100..200, 300)
        assertTrue(nombre.toByteArray().size <= 240)
        assertEquals("😀".repeat(45) + " - páginas 100 a 200.pdf", nombre)
    }

    @Test
    fun `el archivo terminado queda con su nombre`() {
        val archivos = ArchivosExportados(temporal.root)
        val uno = archivos.crear("a.pdf") { it.write(1) }
        val otro = archivos.crear("a.pdf") { it.write(2) }
        assertEquals("a.pdf", uno.name)
        assertArrayEquals(byteArrayOf(1), uno.readBytes())
        assertArrayEquals(byteArrayOf(2), otro.readBytes())
        assertEquals(listOf("a.pdf"), uno.parentFile!!.list()!!.toList())
        archivos.borrar(uno)
        assertFalse(uno.parentFile!!.exists())
        assertTrue(otro.exists())
    }

    @Test
    fun `si falla a mitad no queda nada y el error llega`() {
        val archivos = ArchivosExportados(temporal.root)
        val error = assertThrows(IOException::class.java) {
            archivos.crear("a.pdf") {
                it.write(ByteArray(1000))
                throw IOException("write failed: ENOSPC (No space left on device)")
            }
        }
        assertEquals("write failed: ENOSPC (No space left on device)", error.message)
        assertEquals(0, temporal.root.list()!!.size)
    }

    @Test
    fun `la limpieza respeta lo reciente`() {
        var ahora = System.currentTimeMillis()
        val archivos = ArchivosExportados(temporal.root) { ahora }
        val viejo = archivos.crear("viejo.pdf") {}
        viejo.parentFile!!.setLastModified(ahora - 25 * 3_600_000L)
        val nuevo = archivos.crear("nuevo.pdf") {}
        archivos.limpiar()
        assertFalse(viejo.parentFile!!.exists())
        assertTrue(nuevo.exists())
        ahora += 25 * 3_600_000L
        archivos.limpiar()
        assertEquals(0, temporal.root.list()!!.size)
    }

    @Test
    fun `solo borra lo suyo`() {
        val ajeno = temporal.newFile("ajeno.pdf")
        ArchivosExportados(temporal.newFolder("exportar")).borrar(ajeno)
        assertTrue(ajeno.exists())
        ArchivosExportados(temporal.root.resolve("no existe")).limpiar()
    }

    @Test
    fun `la copia es exacta y se puede cancelar`() {
        val datos = ByteArray(200_000) { it.toByte() }
        val salida = ByteArrayOutputStream()
        copiar(ByteArrayInputStream(datos), salida) {}
        assertArrayEquals(datos, salida.toByteArray())

        var turnos = 0
        val parcial = ByteArrayOutputStream()
        assertThrows(InterruptedException::class.java) {
            copiar(ByteArrayInputStream(datos), parcial) { if (++turnos == 2) throw InterruptedException() }
        }
        assertTrue(parcial.size() in 1 until datos.size)
    }

    @Test
    fun `los mensajes distinguen la falta de espacio`() {
        val lleno = IOException("copia", IOException("write failed: ENOSPC (No space left on device)"))
        assertTrue(mensajeDeFallo(lleno).startsWith("No hay espacio"))
        assertEquals("Tal cual", mensajeDeFallo(FalloAlExportar("Tal cual", lleno)))
        assertTrue("sin permiso" in mensajeDeFallo(IOException("sin permiso")))
    }
}
