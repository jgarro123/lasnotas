package io.github.jgarro123.lasnotas

import io.github.jgarro123.lasnotas.almacen.Papel
import io.github.jgarro123.lasnotas.almacen.TipoPapel
import org.junit.Assert.assertEquals
import org.junit.Test

class AjustesTest {
    @Test fun seGuardanYSeRecuperanIguales() {
        val ajustes = Ajustes(LadoBarra.DERECHA, BotonLapiz.ULTIMO_PINCEL, zoomFijo = true, pasarDeslizando = false, opciones = false,
            hojaNueva = Papel(TipoPapel.PUNTOS, 50f, 0x80112233.toInt(), 2f, 0xFFFFFAEE.toInt()),
            favoritos = AjustesFavoritos(visible = false, plegada = true, horizontal = true, x = 0.3f, y = 0.123f))
        assertEquals(ajustes, Ajustes.deTexto(ajustes.aTexto()))
    }

    @Test fun loQueNoSeEntiendeQuedaComoDeFabrica() {
        assertEquals(Ajustes(), Ajustes.deTexto(null))
        assertEquals(Ajustes(), Ajustes.deTexto("{roto"))
        val raros = """{"hojaNueva":"x","favoritos":{"x":7,"y":"abajo","visible":3}}"""
        assertEquals(Ajustes(favoritos = AjustesFavoritos(x = 1f, y = 0.5f)), Ajustes.deTexto(raros))
        assertEquals(Ajustes(zoomFijo = true), Ajustes.deTexto("""{"lado":"ABAJO","zoomFijo":true}"""))
    }

    private val pluma = AjustePincel(TipoPincel.PLUMA)
    private val marcador = AjustePincel(TipoPincel.MARCADOR)

    @Test fun elBotonVuelveAlPincelDeAntes() {
        val usados = PincelesUsados()
        assertEquals("sin otro, el mismo", pluma, usados.antesDe(pluma))
        usados.usar(pluma)
        assertEquals("recién elegido y aún sin usar", pluma, usados.antesDe(marcador))
        usados.usar(marcador)
        assertEquals(pluma, usados.antesDe(marcador))
        usados.usar(pluma) // con el botón pulsado
        assertEquals("sigue siendo el mismo mientras no se elija otro", pluma, usados.antesDe(marcador))
    }
}

class RepartoTest {
    @Test fun enUnaTabletaCabeTodo() = assertEquals(Reparto(paginas = true, favoritos = 4, titulo = 280), repartir(1280, 6, 1f))

    @Test fun enVerticalSacrificaElNombreAntesQueLosBotones() =
        assertEquals(Reparto(paginas = true, favoritos = 4, titulo = 0), repartir(800, 6, 1f))

    @Test fun enPantallaDivididaLasPaginasPasanAlMenu() {
        assertEquals(Reparto(paginas = false, favoritos = 0, titulo = 0), repartir(360, 6, 1f))
        assertEquals(Reparto(paginas = false, favoritos = 2, titulo = 0), repartir(480, 2, 1f))
    }

    @Test fun conLetraGrandeNoSeSaleDeLaBarra() {
        for (largo in 384..1400 step 7) for (letra in listOf(1f, 1.3f, 2f)) {
            val r = repartir(largo, 6, letra)
            val ocupado = 8 * 48 + r.favoritos * 48 + r.titulo + if (r.paginas) 3 * 48 + 64 * letra else 0f
            assert(ocupado <= largo + 1) { "$largo × $letra: $r" }
        }
    }
}
