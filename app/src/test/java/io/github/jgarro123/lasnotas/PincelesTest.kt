package io.github.jgarro123.lasnotas

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PincelesTest {
    private val roja = AjustePincel(TipoPincel.PLUMA, 0xFFD32F2F.toInt(), 5.5f)
    private val verde = AjustePincel(TipoPincel.RESALTADOR, 0xFF7CB342.toInt(), 30f)

    @Test fun cadaTipoRecuerdaSuColorYGrosor() {
        val estuche = Estuche().usar(roja).usar(verde)
        assertEquals(verde, estuche.actual)
        assertEquals(roja, estuche.elegir(TipoPincel.PLUMA).actual)
        assertEquals(AjustePincel(TipoPincel.MARCADOR), estuche.elegir(TipoPincel.MARCADOR).actual)
    }

    @Test fun marcarDosVecesQuitaElFavorito() {
        val con = Estuche().usar(roja).alternarFavorito()
        assertTrue(con.actualEsFavorito)
        assertFalse(con.alternarFavorito().actualEsFavorito)
    }

    @Test fun seGuardaYSeRecuperaIgual() {
        val estuche = Estuche().usar(roja).alternarFavorito().usar(verde).alternarFavorito()
        assertEquals(estuche, Estuche.deTexto(estuche.aTexto()))
    }

    @Test fun losDatosDanadosNoImpidenAbrir() {
        assertEquals(Estuche(), Estuche.deTexto(null))
        assertEquals(Estuche(), Estuche.deTexto("{roto"))
    }

    @Test fun omiteSoloElPincelDesconocido() {
        val texto = Estuche().usar(roja).alternarFavorito().aTexto()
            .replace("\"favoritos\":[", "\"favoritos\":[{\"tipo\":\"ACUARELA\",\"color\":\"#FF000000\",\"grosor\":3},")
        assertEquals(listOf(roja), Estuche.deTexto(texto).favoritos)
    }

    @Test fun corrigeUnGrosorFueraDeRango() {
        val texto = Estuche().usar(roja.copy(grosor = 900f)).aTexto()
        assertEquals(15f, Estuche.deTexto(texto).actual.grosor)
    }

    // --- Compatibilidad ---

    @Test fun losPincelesDeSiempreSeEscribenComoSiempre() {
        val json = roja.aJson()
        assertEquals(setOf("tipo", "color", "grosor"), json.keys().asSequence().toSet())
        assertEquals("#FFD32F2F", json.getString("color"))
    }

    @Test fun leeElEstucheDeLaVersionAnterior() {
        val estuche = Estuche.deTexto(
            """{"version":1,"elegido":"RESALTADOR","ajustes":[{"tipo":"RESALTADOR","color":"#FF7CB342","grosor":30}],
               "favoritos":[{"tipo":"PLUMA","color":"#FFD32F2F","grosor":5.5},{"tipo":"RESALTADOR","color":"#FF7CB342","grosor":30}]}""",
        )
        assertEquals(verde, estuche.actual)
        assertEquals(listOf(roja, verde), estuche.favoritos)
        assertTrue(estuche.propios.isEmpty())
    }

    @Test fun losColoresDeSiempreNoCambian() {
        assertEquals(roja.color, roja.colorTinta)
        assertEquals(roja.color, roja.colorVisible)
        assertEquals(0x737CB342, verde.colorTinta)
        assertEquals(0x737CB342, verde.colorVisible)
    }

    // --- Letra fina ---

    private val deEscribir = TipoPincel.entries - TipoPincel.RESALTADOR - TipoPincel.CALIGRAFICA

    @Test fun sePuedeEscribirConMedioPunto() {
        for (tipo in deEscribir) {
            assertEquals(tipo.name, 0.5f, tipo.grosores.start)
            val fino = AjustePincel(tipo, grosor = 0.5f)
            assertTrue(fino.aJson().getBoolean("fino"))
            assertEquals(fino, AjustePincel.deJson(fino.aJson()))
            val estuche = Estuche().usar(fino).alternarFavorito().guardarPropio(PincelPropio("a", "Fino", fino))
            assertEquals(estuche, Estuche.deTexto(estuche.aTexto()))
            assertEquals(0.5f, estuche.actual.grosor)
        }
    }

    /** Lo que el lazo achicó antes de poder elegir 0,5 no lleva la marca: se sigue viendo con el mínimo de entonces. */
    @Test fun loAchicadoAntesNoCambiaDeAspecto() {
        for (tipo in TipoPincel.entries) {
            val antes = when (tipo) {
                TipoPincel.RESALTADOR -> 8f
                TipoPincel.CALIGRAFICA -> 2f
                else -> 1f
            }
            val leido = AjustePincel.deJson(JSONObject("""{"tipo":"$tipo","color":"#FF000000","grosor":0.6}"""))!!
            assertEquals(tipo.name, antes, leido.grosor)
            assertFalse(leido.aJson().has("fino"))
        }
    }

    @Test fun elDeslizadorVaYVuelveYDaDecimas() {
        for (tipo in TipoPincel.entries) {
            assertEquals(tipo.name, tipo.grosores.start, tipo.grosorEn(0f))
            assertEquals(tipo.name, tipo.grosores.endInclusive, tipo.grosorEn(1f))
            assertEquals(tipo.name, 1f, tipo.parteDe(tipo.grosores.endInclusive), 0.0001f)
            var g = tipo.grosores.start
            while (g < tipo.grosores.endInclusive) {
                assertEquals(tipo.name, g, tipo.grosorEn(tipo.parteDe(g)))
                val siguiente = tipo.grosorVecino(g, mas = true)
                assertTrue(tipo.name, siguiente > g)
                assertEquals(tipo.name, g, tipo.grosorVecino(siguiente, mas = false))
                g = siguiente
            }
            assertEquals(g, tipo.grosorVecino(g, mas = true))
            assertEquals(tipo.grosores.start, tipo.grosorVecino(tipo.grosores.start, mas = false))
        }
        assertTrue("lo fino tiene sitio", TipoPincel.PLUMA.parteDe(1f) > 0.2f)
        assertEquals("un grosor antiguo sin redondear", 3.6f, TipoPincel.PLUMA.grosorVecino(3.47f, mas = true))
    }

    @Test fun enUnaPortadaLoFinoSeRefuerza() {
        val portada = 0.48f
        assertEquals(0.5f, refuerzo(AjustePincel(TipoPincel.GRAFITO, grosor = 0.5f), portada), 0.001f)
        assertEquals(0f, refuerzo(AjustePincel(TipoPincel.PLUMA, grosor = 1f), portada), 0.001f)
        assertEquals("a tamaño de lectura, nada", 0f, refuerzo(AjustePincel(TipoPincel.PLUMA, grosor = 0.5f), 1.6f), 0f)
        assertEquals("lo importado no se toca", 0f, refuerzo(AjustePincel(TipoPincel.BOLIGRAFO, grosor = 0.35f), portada), 0f)
    }

    // --- Rasgos ---

    private val rara = AjustePincel(
        TipoPincel.CALIGRAFICA, 0xFF2E8B57.toInt(), 12f,
        Rasgos(presion = 0.7f, aplanado = 0.4f, redondez = 0.1f, angulo = 77f, opacidad = 0.55f, suavizado = 0.9f, textura = 0.3f),
    )

    @Test fun elPincelLlevaTodosSusRasgos() {
        val rasgos = setOf("presion", "aplanado", "redondez", "angulo", "opacidad", "suavizado", "textura")
        assertEquals(rara, AjustePincel.deJson(rara.aJson()))
        assertEquals(rasgos, rara.aJson().getJSONObject("rasgos").keys().asSequence().toSet())
        // También con los valores habituales: podrían cambiar en otra versión.
        for (tipo in listOf(TipoPincel.CALIGRAFICA, TipoPincel.BOLIGRAFO, TipoPincel.GRAFITO)) {
            val json = AjustePincel(tipo).aJson()
            assertEquals(rasgos, json.getJSONObject("rasgos").keys().asSequence().toSet())
            assertEquals(AjustePincel(tipo), AjustePincel.deJson(json))
        }
    }

    @Test fun losRasgosHabitualesDeCadaTipoSonValidos() {
        for (tipo in TipoPincel.entries) assertEquals(tipo.name, tipo.rasgos, tipo.rasgos.validosPara(tipo))
    }

    @Test fun corrigeLosRasgosFueraDeRango() {
        fun leer(tipo: TipoPincel, rasgos: String) =
            AjustePincel.deJson(JSONObject("""{"tipo":"$tipo","color":"#FF000000","grosor":5,"rasgos":$rasgos}"""))!!.rasgos
        assertEquals(
            Rasgos(1f, 0.95f, 0f, 180f, 0.1f, 0f, 1f),
            leer(TipoPincel.CALIGRAFICA, """{"presion":9,"aplanado":1,"redondez":-1,"angulo":1e9,"opacidad":0,"suavizado":-3,"textura":7}"""),
        )
        assertEquals(TipoPincel.GRAFITO.rasgos, leer(TipoPincel.GRAFITO, """{"presion":"mucha","opacidad":null}"""))
        // Lo que un tipo no admite no se cuela.
        val discontinua = leer(TipoPincel.DISCONTINUA, """{"aplanado":0.5,"angulo":30,"textura":1,"opacidad":0.5}""")
        assertEquals(TipoPincel.DISCONTINUA.rasgos.copy(opacidad = 0.5f), discontinua)
    }

    @Test fun laOpacidadYElGranoAclaranLaFormaLisa() {
        assertEquals(0x80, AjustePincel(TipoPincel.MARCADOR, rasgos = Rasgos(opacidad = 0.5f)).colorVisible ushr 24)
        val grafito = AjustePincel(TipoPincel.GRAFITO)
        assertTrue((grafito.colorVisible ushr 24) in 100..200)
        assertEquals(grafito.color and 0xFFFFFF, grafito.colorVisible and 0xFFFFFF)
        assertTrue(grafito.colorVisible ushr 24 < grafito.colorTinta ushr 24)
    }

    // --- Pinceles propios ---

    private val mio = PincelPropio("a", "Títulos", rara)

    @Test fun unPincelPropioNoAlteraElDeFabrica() {
        val estuche = Estuche().guardarPropio(mio)
        assertEquals(rara, estuche.actual)
        assertEquals(mio, estuche.propioElegido)
        assertFalse(estuche.esDeFabrica(TipoPincel.CALIGRAFICA))
        assertEquals(AjustePincel(TipoPincel.CALIGRAFICA), estuche.elegir(TipoPincel.CALIGRAFICA).actual)
    }

    @Test fun retocarNoCambiaElPincelGuardado() {
        val retocado = Estuche().guardarPropio(mio).retocar(color = 0xFFFF0000.toInt(), grosor = 20f)
        assertEquals(20f, retocado.actual.grosor)
        assertEquals(rara.rasgos, retocado.actual.rasgos)
        assertEquals(mio, retocado.propioElegido)
        assertEquals(rara, retocado.usarPropio(mio).actual)
        assertEquals(retocado, Estuche.deTexto(retocado.aTexto()))
    }

    @Test fun editarReemplazaYConservaElLugar() {
        val otro = PincelPropio("b", "Otro", roja)
        val estuche = Estuche().guardarPropio(mio).guardarPropio(otro).guardarPropio(mio.copy(nombre = "  Subtítulos "))
        assertEquals(listOf("Subtítulos", "Otro"), estuche.propios.map { it.nombre })
    }

    @Test fun sinNombreTomaElDelTipo() {
        assertEquals("Caligráfica", Estuche().guardarPropio(mio.copy(nombre = "  ")).propios.single().nombre)
    }

    @Test fun guardarCorrigeLosValores() {
        val roto = mio.copy(ajuste = rara.copy(grosor = 999f, rasgos = rara.rasgos.copy(angulo = Float.NaN)))
        val guardado = Estuche().guardarPropio(roto).actual
        assertEquals(40f, guardado.grosor)
        assertEquals(45f, guardado.rasgos.angulo)
    }

    @Test fun lasCopiasTienenNombrePropio() {
        val estuche = Estuche().guardarPropio(mio).duplicarPropio("a", "b").duplicarPropio("a", "c")
        assertEquals(listOf("Títulos", "Títulos (copia 2)", "Títulos (copia)"), estuche.propios.map { it.nombre })
        assertEquals("c", estuche.propioElegido?.id)
        val largo = Estuche().guardarPropio(mio.copy(nombre = "x".repeat(90))).duplicarPropio("a", "b")
        assertTrue(largo.propios.all { it.nombre.length <= PincelPropio.LARGO_NOMBRE })
        assertEquals(estuche, estuche.duplicarPropio("no existe"))
    }

    @Test fun borrarElQueSeUsaVuelveAlDeFabrica() {
        val estuche = Estuche().guardarPropio(mio).alternarFavorito().borrarPropio("a")
        assertTrue(estuche.propios.isEmpty())
        assertTrue(estuche.esDeFabrica(TipoPincel.CALIGRAFICA))
        assertEquals("los favoritos no se tocan", listOf(rara), estuche.favoritos)
        val otro = Estuche().guardarPropio(mio).elegir(TipoPincel.PLUMA)
        assertEquals(TipoPincel.PLUMA, otro.borrarPropio("a").elegido)
    }

    @Test fun losPropiosSeRecuperanYLosDanadosSeOmiten() {
        val estuche = Estuche().usar(roja).alternarFavorito().guardarPropio(mio)
        assertEquals(estuche, Estuche.deTexto(estuche.aTexto()))
        val texto = estuche.aTexto().replace("\"propios\":[", "\"propios\":[7,{\"id\":\"z\"},{\"nombre\":\"sin id\"},")
        assertEquals(listOf(mio), Estuche.deTexto(texto).propios)
    }

    @Test fun unFavoritoConRasgosPropiosNoCambiaElDeFabrica() {
        val estuche = Estuche().usar(rara)
        assertEquals(rara, estuche.actual)
        assertEquals(AjustePincel(TipoPincel.CALIGRAFICA), estuche.elegir(TipoPincel.CALIGRAFICA).actual)
    }

    // --- Favoritos ---

    @Test fun unFavoritoPropioSeEligeConSuNombre() {
        val estuche = Estuche().guardarPropio(mio).alternarFavorito().elegir(TipoPincel.PLUMA)
        assertEquals("Títulos", estuche.nombreDe(rara))
        assertEquals("Pluma %.1f".format(5.5f), estuche.nombreDe(roja))
        assertEquals(mio, estuche.usarFavorito(rara).propioElegido)
        assertEquals(roja, estuche.usarFavorito(roja).actual)
        assertEquals(null, estuche.usarFavorito(roja).propioElegido)
    }

    @Test fun editarUnPincelPropioActualizaSuFavorito() {
        val estuche = Estuche().usar(roja).alternarFavorito().guardarPropio(mio).alternarFavorito()
        val azul = rara.copy(color = 0xFF1E66D0.toInt())
        assertEquals(listOf(roja, azul), estuche.guardarPropio(mio.copy(ajuste = azul)).favoritos)
    }

    @Test fun losFavoritosSeOrdenanYSeRecuerdan() {
        val lista = listOf(roja, verde, rara)
        assertEquals(listOf(verde, roja, rara), lista.conMovido(1, 0))
        assertEquals(listOf(verde, rara, roja), lista.conMovido(0, 2))
        assertEquals(lista, lista.conMovido(2, 3))
        assertEquals(lista, lista.conMovido(-1, 0))
        val estuche = Estuche().conFavoritos(lista.conMovido(2, 0) + roja)
        assertEquals(listOf(rara, roja, verde), Estuche.deTexto(estuche.aTexto()).favoritos)
    }
}
