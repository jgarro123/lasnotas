package io.github.jgarro123.lasnotas

import org.junit.Assert.assertEquals
import org.junit.Test

class PaginaTest {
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
}
