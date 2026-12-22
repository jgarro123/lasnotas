package io.github.jgarro123.lasnotas

import io.github.jgarro123.lasnotas.almacen.SesionPagina
import io.github.jgarro123.lasnotas.almacen.almacenDePrueba
import io.github.jgarro123.lasnotas.almacen.texto
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PaginaTest {
    @get:Rule val carpeta = TemporaryFolder()
    private val guardado = Estuche().usar(AjustePincel(TipoPincel.MARCADOR, grosor = 12f)).alternarFavorito()

    @Test fun unaPaginaNuevaRecuperaLosFavoritos() {
        val pagina = Pagina()
        pagina.cargarEstuche { guardado.aTexto() }
        assertEquals(guardado, pagina.estuche)
    }

    @Test fun girarLaTabletaNoPierdeLoRecienCambiado() {
        val pagina = Pagina()
        pagina.cargarEstuche { null }
        pagina.estuche = guardado
        pagina.cargarEstuche { null }
        assertEquals(guardado, pagina.estuche)
    }

    @Test fun losBotonesDeDeshacerSiguenAlHistorial() {
        val almacen = almacenDePrueba(carpeta.root)
        fun hoja(): Hoja<Trazo> {
            val id = almacen.crearPagina(almacen.crearCuaderno("Notas").id).id
            return Hoja(id, emptyList(), SesionPagina(almacen, id, Runnable::run), 0)
        }
        val pagina = Pagina()
        fun botones() = pagina.puedeDeshacer to pagina.puedeRehacer
        val primera = hoja()
        pagina.mostrar(primera)
        assertEquals(false to false, botones())
        pagina.agregarObjeto(texto("a"))
        assertEquals(true to false, botones())
        pagina.deshacer()
        assertEquals(false to true, botones())
        pagina.rehacer()
        assertEquals(true to false, botones())
        // Cada hoja tiene su historial.
        pagina.mostrar(hoja())
        assertEquals(false to false, botones())
        pagina.mostrar(primera)
        assertEquals(true to false, botones())
        pagina.mostrar(null)
        assertEquals(false to false, botones())
    }
}
