package io.github.jgarro123.lasnotas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NubeTest {
    private val roja = AjustePincel(TipoPincel.PLUMA, 0xFFD32F2F.toInt(), 5.5f)

    @Test fun guardaPincelesHerramientasYColoresEnSuOrden() {
        val lista = listOf(Util.LAZO, roja, Tinta(0xFF048464.toInt()), Util.BORRADOR, roja.copy(grosor = 9f))
        assertEquals(lista, Estuche.deTexto(Estuche().conFavoritos(lista).aTexto()).favoritos)
    }

    @Test fun todasLasHerramientasPuedenEstar() {
        val estuche = Util.entries.fold(Estuche()) { e, util -> e.alternar(util) }
        assertEquals(Util.entries.toList(), Estuche.deTexto(estuche.aTexto()).favoritos)
    }

    @Test fun losFavoritosDeAntesSiguenEstando() {
        val anterior = """{"version":1,"elegido":"PLUMA","favoritos":[{"tipo":"PLUMA","color":"#FFD32F2F","grosor":5.5}]}"""
        assertEquals(listOf(roja), Estuche.deTexto(anterior).favoritos)
    }

    @Test fun loQueNoSeEntiendeSeOmiteSinPerderLoDemas() {
        val raro = """{"favoritos":[{"util":"REGLA"},{"tinta":"verde"},{"util":"LAZO"},{"tipo":"PLUMA","color":"#FFD32F2F","grosor":5.5}]}"""
        assertEquals(listOf(Util.LAZO, roja), Estuche.deTexto(raro).favoritos)
    }

    @Test fun marcarDosVecesLoQuita() = assertTrue(Estuche().alternar(Util.PDF).alternar(Util.PDF).favoritos.isEmpty())

    @Test fun cadaUnoTieneNombre() {
        val estuche = Estuche()
        assertEquals("Lazo", estuche.nombreDe(Util.LAZO))
        assertEquals("Color rojo", estuche.nombreDe(Tinta(0xFFD32F2F.toInt())))
        assertEquals("Color #123456", estuche.nombreDe(Tinta(0xFF123456.toInt())))
    }
}

class PaletasTest {
    private val rojo = 0xFFD32F2F.toInt()
    private val azul = 0xFF1E66D0.toInt()

    @Test fun losRecientesNoSeRepitenYSonPocos() {
        val usados = (1..10).fold(Paletas()) { p, n -> p.usado(n) }.usado(9)
        assertEquals(listOf(9, 10, 8, 7, 6, 5).map(::opaco), usados.recientes)
    }

    @Test fun seGuardanYSeRecuperanIguales() {
        val paletas = Paletas().usado(rojo).usado(azul).crear("Clase", rojo).alternar("Clase", azul)
        assertEquals(listOf(Paleta("Clase", listOf(rojo, azul))), paletas.propias)
        assertEquals(paletas, Paletas.deTexto(paletas.aTexto()))
        assertEquals(Paletas(), Paletas.deTexto(null))
        assertEquals(Paletas(), Paletas.deTexto("{roto"))
    }

    @Test fun losNombresNoSeRepiten() {
        val una = Paletas().crear("Clase", rojo)
        assertEquals(una, una.crear(" clase ", azul))
        assertEquals(una, una.crear("  ", azul))
        assertEquals("tampoco los de fábrica", una, una.crear("Suaves", azul))
    }

    @Test fun elCodigoSoloValeCompleto() {
        assertEquals(azul, colorDeCodigo("#1e66d0"))
        assertEquals(azul, colorDeCodigo(codigoDe(azul)))
        assertNull(colorDeCodigo("#1E66D"))
        assertNull(colorDeCodigo("#1E66DZ"))
        assertNull(colorDeCodigo("-1E66D"))
    }

    @Test fun lasDeFabricaTienenDoceColoresOpacosDistintos() {
        for (paleta in paletasDeFabrica) {
            assertEquals(paleta.nombre, 12, paleta.colores.distinct().size)
            assertTrue(paleta.nombre, paleta.colores.all { it == opaco(it) })
        }
    }
}
