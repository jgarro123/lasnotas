package io.github.jgarro123.lasnotas

import io.github.jgarro123.lasnotas.almacen.Objeto
import io.github.jgarro123.lasnotas.almacen.SesionPagina
import io.github.jgarro123.lasnotas.almacen.almacenDePrueba
import io.github.jgarro123.lasnotas.almacen.imagen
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

    private fun conElegido(objeto: Objeto): Pagina {
        val almacen = almacenDePrueba(carpeta.root)
        val id = almacen.crearPagina(almacen.crearCuaderno("Notas").id).id
        return Pagina().apply {
            mostrar(Hoja(id, emptyList(), SesionPagina(almacen, id, Runnable::run), 0))
            agregarObjeto(objeto)
            objetoElegido = objeto.id
        }
    }

    private fun mesa(de: Pagina) = object : Mesa {
        override val pagina = de
        override val dp = 1f
        override val tocaUnDedo = true
        override fun redibujar() = Unit
        override fun redibujarTrazos() = Unit
    }

    @Test fun unDedoMueveLoElegidoYDosNoCambianNada() {
        val pagina = conElegido(imagen("i")) // en (500, 700)
        val objetos = Objetos(mesa(pagina))
        val cambios = pagina.hoja!!.cambios
        // Tiembla sin llegar a mover; luego llega el segundo dedo a mitad de un arrastre.
        objetos.bajar(500f, 700f)
        objetos.mover(505f, 705f)
        objetos.levantar()
        objetos.bajar(500f, 700f)
        objetos.mover(520f, 700f)
        objetos.mover(560f, 700f)
        assertEquals(setOf("i"), objetos.cambiados.keys)
        objetos.cancelar()
        assertEquals(emptyMap<String, Objeto>(), objetos.cambiados)
        assertEquals(cambios, pagina.hoja!!.cambios)
        assertEquals("i", pagina.objetoElegido)

        objetos.bajar(500f, 700f)
        objetos.mover(520f, 700f)
        objetos.mover(560f, 700f)
        objetos.levantar()
        assertEquals(cambios + 1, pagina.hoja!!.cambios) // un solo guardado por arrastre
        assertEquals(540f, pagina.elegido!!.marco!!.centroX, 0.01f)
    }

    @Test fun loBloqueadoNoSeAgarra() {
        val pagina = conElegido(imagen("i").con(bloqueado = true))
        val objetos = Objetos(mesa(pagina))
        assertEquals(false, objetos.agarra(500f, 700f))
        objetos.bajar(500f, 700f)
        objetos.mover(900f, 700f)
        assertEquals(emptyMap<String, Objeto>(), objetos.cambiados)
    }

    @Test fun loQueSeDeshaceDejaDeEstarElegido() {
        val pagina = conElegido(texto("t"))
        pagina.deshacer()
        assertEquals(null, pagina.objetoElegido)
    }
}
