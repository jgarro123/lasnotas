package io.github.jgarro123.lasnotas

import io.github.jgarro123.lasnotas.almacen.Papel
import io.github.jgarro123.lasnotas.almacen.TipoPapel
import org.junit.Assert.assertEquals
import org.junit.Test

class AjustesTest {
    @Test fun seGuardanYSeRecuperanIguales() {
        val ajustes = Ajustes(BotonLapiz.NADA, BotonLapiz.DESHACER, haySegundo = true, botonNoBorra = true, zoomFijo = true, pantallaEncendida = false,
            dosDedos = AccionToque.NADA, tresDedos = AccionToque.DESHACER,
            hojaNueva = Papel(TipoPapel.PUNTOS, 50f, 0x80112233.toInt(), 2f, 0xFFFFFAEE.toInt()),
            favoritos = AjustesFavoritos(visible = false, plegada = true, horizontal = true, x = 0.3f, y = 0.123f))
        assertEquals(ajustes, Ajustes.deTexto(ajustes.aTexto()))
    }

    @Test fun loQueNoSeEntiendeQuedaComoDeFabrica() {
        assertEquals(Ajustes(), Ajustes.deTexto(null))
        assertEquals(Ajustes(), Ajustes.deTexto("{roto"))
        val raros = """{"hojaNueva":"x","favoritos":{"x":7,"y":"abajo","visible":3}}"""
        assertEquals(Ajustes(favoritos = AjustesFavoritos(x = 1f, y = 0.5f)), Ajustes.deTexto(raros))
        assertEquals(Ajustes(zoomFijo = true), Ajustes.deTexto("""{"boton":"RAYO","zoomFijo":true}"""))
    }

    @Test fun loGuardadoPorVersionesAnterioresNoSePierde() {
        // La barra podía ir a un lado, y la página pasarse deslizando: ya no existe, pero lo demás se conserva.
        val anterior = """{"lado":"IZQUIERDA","boton":"LAZO","opciones":false,"pasarDeslizando":false,"favoritos":{"visible":false,"x":0.3,"y":0.2}}"""
        assertEquals(Ajustes(BotonLapiz.LAZO, favoritos = AjustesFavoritos(visible = false, x = 0.3f, y = 0.2f)), Ajustes.deTexto(anterior))
    }

    @Test fun laPantallaVieneEncendidaTambienAlActualizar() {
        assertEquals(true, Ajustes().pantallaEncendida)
        assertEquals(Ajustes(zoomFijo = true, pantallaEncendida = true), Ajustes.deTexto("""{"zoomFijo":true}"""))
        assertEquals(false, Ajustes.deTexto("""{"pantallaEncendida":false}""").pantallaEncendida)
    }

    @Test fun losToquesConVariosDedosSiguenComoEstabanAlActualizar() {
        val guardado = Ajustes.deTexto("""{"boton":"LAZO","zoomFijo":true}""")
        assertEquals(AccionToque.DESHACER to AccionToque.REHACER, guardado.dosDedos to guardado.tresDedos)
        val apagado = Ajustes.deTexto("""{"dosDedos":"NADA","tresDedos":"SALTAR"}""")
        assertEquals("se apagan por separado", AccionToque.NADA to AccionToque.REHACER, apagado.dosDedos to apagado.tresDedos)
    }

    @Test fun elSegundoBotonNoHaceNadaHastaElegirlo() {
        assertEquals(BotonLapiz.NADA, Ajustes.deTexto("""{"boton":"BORRADOR"}""").segundoBoton)
        assertEquals("el primero no deshace", BotonLapiz.BORRADOR, Ajustes.deTexto("""{"boton":"DESHACER"}""").boton)
    }

    /** En la 0.16.0 el ajuste se entendía al revés: quien lo encendió se quedó sin el botón. */
    @Test fun elBotonVuelveABorrarAlActualizar() {
        assertEquals(Ajustes(), Ajustes.deTexto("""{"boton":"BORRADOR","lapizNoBorra":true}"""))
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
