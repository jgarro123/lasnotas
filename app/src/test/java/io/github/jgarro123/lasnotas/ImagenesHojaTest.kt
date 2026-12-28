package io.github.jgarro123.lasnotas

import io.github.jgarro123.lasnotas.almacen.AlmacenNotas
import io.github.jgarro123.lasnotas.almacen.Imagen
import io.github.jgarro123.lasnotas.almacen.Recorte
import io.github.jgarro123.lasnotas.almacen.SesionPagina
import io.github.jgarro123.lasnotas.almacen.almacenDePrueba
import io.github.jgarro123.lasnotas.almacen.foto
import io.github.jgarro123.lasnotas.almacen.imagen
import io.github.jgarro123.lasnotas.almacen.texto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ImagenesHojaTest {
    @get:Rule val carpeta = TemporaryFolder()
    private lateinit var almacen: AlmacenNotas
    private lateinit var cuaderno: String
    private lateinit var origen: Hoja<Trazo>
    private val pagina = Pagina()
    private val imagenes = pagina.imagenes
    private val utiles = Objetos(object : Mesa {
        override val pagina = this@ImagenesHojaTest.pagina
        override val dp = 1f
        override fun redibujar() = Unit
        override fun redibujarTrazos() = Unit
    })

    private fun hoja(id: String = almacen.crearPagina(cuaderno).id, ancho: Float = 1000f) =
        Hoja<Trazo>(id, emptyList(), SesionPagina(almacen, id, Runnable::run), 0,
            objetosIniciales = almacen.leerPagina(id).objetos, ancho = ancho, alto = ancho * 1.414f)

    private fun guardadas(en: Hoja<Trazo> = origen) = almacen.leerPagina(en.paginaId).objetos

    @Before fun preparar() {
        almacen = almacenDePrueba(carpeta.root)
        cuaderno = almacen.crearCuaderno("C").id
        almacen.recibirImagen(foto().inputStream())
        origen = hoja()
        pagina.mostrar(origen)
        pagina.agregarObjeto(imagen("foto"))
        pagina.objetoElegido = "foto"
    }

    @Test fun bloquearSeGuardaYDesbloquearSeDeshace() {
        imagenes.alternarBloqueo()
        assertTrue(pagina.elegido!!.bloqueado)
        origen.consolidar()
        pagina.mostrar(hoja(origen.paginaId))
        utiles.bajar(500f, 700f)
        utiles.levantar()
        assertTrue(pagina.elegido!!.bloqueado)
        assertFalse(utiles.agarra(500f, 700f))
        imagenes.alternarBloqueo()
        assertTrue(utiles.agarra(500f, 700f))
        assertFalse(guardadas().single().bloqueado)
        pagina.deshacer()
        assertTrue(guardadas().single().bloqueado)
        pagina.rehacer()
        assertFalse(guardadas().single().bloqueado)
    }

    @Test fun bloqueadaNoSeMueveNiCambiaDeOrdenNiSeCortaNiSeBorra() {
        imagenes.alternarBloqueo()
        val bloqueada = pagina.elegido!!
        val cambios = origen.cambios
        for (punto in listOf(Punto(500f, 700f), Punto(700f, 850f), Punto(500f, 514f))) {
            assertFalse(utiles.agarra(punto.x, punto.y))
        }
        utiles.bajar(500f, 700f)
        utiles.mover(600f, 720f)
        utiles.mover(650f, 820f)
        utiles.levantar()
        imagenes.copiar(cortar = true)
        assertFalse(imagenes.esperando)
        assertFalse(imagenes.hayCopia)
        pagina.traerAlFrente(bloqueada)
        pagina.borrarObjeto(bloqueada)
        assertEquals(cambios, origen.cambios)
        assertEquals(bloqueada.json, guardadas().single().json)
    }

    @Test fun duplicarConservaArchivoGiroYRecorteYDejaLaCopiaLibreYElegida() {
        val inicial = pagina.elegido!!
        val foto = inicial.con(Recuadro(500f, 700f, 200f, 300f, 0.4f),
            Imagen(inicial.imagen!!, Recorte(0.25f, 0f, 0.75f, 1f)), bloqueado = true)
        pagina.cambiarObjeto(inicial, foto)
        imagenes.duplicar()
        val nueva = pagina.elegido!!
        assertNotEquals(foto.id, nueva.id)
        assertFalse(nueva.bloqueado)
        assertEquals(foto.contenido, nueva.contenido)
        assertEquals(foto.marco!!.copy(centroX = 524f, centroY = 724f), nueva.marco)
        assertTrue(nueva.orden > foto.orden)
        assertFalse(imagenes.hayCopia)
        assertEquals(2, guardadas().size)
        pagina.deshacer()
        assertEquals(foto.json, guardadas().single().json)
        pagina.rehacer()
        assertEquals(2, guardadas().size)
    }

    @Test fun copiarUnaBloqueadaConElLapizRespetaElOriginalYSePegaUnaSolaVez() {
        imagenes.alternarBloqueo()
        val original = pagina.elegido!!
        imagenes.copiar()
        assertNull(pagina.elegido)
        assertTrue(imagenes.esperando)
        assertFalse(imagenes.ocultar(origen, original))
        utiles.bajar(400f, 200f)
        utiles.mover(600f, 300f)
        assertEquals(1, guardadas().size)
        utiles.levantar()
        assertFalse(imagenes.esperando)
        assertEquals(2, guardadas().size)
        assertEquals(original.json, guardadas().single { it.id == "foto" }.json)
        val copia = pagina.elegido!!
        assertFalse(copia.bloqueado)
        assertEquals(Recuadro(600f, 300f, 400f, 300f), copia.marco)
        assertEquals(original.imagen, copia.imagen)
        assertTrue(pagina.trazos.isEmpty())
        assertEquals(Herramienta.LAPIZ, pagina.herramienta)
        utiles.levantar()
        assertEquals(2, pagina.objetos.size)
    }

    @Test fun pegarSinPuntoDesplazaCadaCopiaYDuplicarNoReemplazaElPortapapeles() {
        imagenes.copiar()
        imagenes.pegar()
        assertEquals(524f, pagina.elegido!!.marco!!.centroX)
        pagina.agregarObjeto(imagen("otra").con(Recuadro(100f, 100f, 40f, 50f)))
        pagina.objetoElegido = "otra"
        imagenes.duplicar()
        assertEquals(40f, pagina.elegido!!.marco!!.ancho)
        imagenes.pegar()
        assertEquals(Recuadro(548f, 748f, 400f, 300f), pagina.elegido!!.marco)
        assertEquals(5, pagina.objetos.map { it.id }.distinct().size)
    }

    @Test fun cortarOcultaSinBorrarYCancelarODeshacerRecuperaLaFoto() {
        val foto = pagina.elegido!!
        val cambios = origen.cambios
        imagenes.copiar(cortar = true)
        assertTrue(imagenes.ocultar(origen, foto))
        assertEquals(foto.json, guardadas().single().json)
        assertTrue(origen.paginaId in pagina.sujetas)
        imagenes.cancelar()
        assertFalse(imagenes.ocultar(origen, foto))
        assertFalse(origen.paginaId in pagina.sujetas)
        assertEquals("foto", pagina.objetoElegido)
        imagenes.copiar(cortar = true)
        pagina.deshacer()
        assertFalse(imagenes.esperando)
        assertEquals(cambios, origen.cambios)
        assertEquals(foto.json, guardadas().single().json)
    }

    @Test fun tocarFueraOCancelarElGestoNoConfirmaUnCorte() {
        imagenes.copiar(cortar = true)
        utiles.bajar(700f, 200f)
        utiles.cancelar()
        utiles.bajar(-2f, 255f)
        utiles.levantar()
        assertTrue(imagenes.esperando)
        pagina.herramienta = Herramienta.BORRADOR
        assertFalse(imagenes.esperando)
        assertEquals(Recuadro(500f, 700f, 400f, 300f), guardadas().single().marco)
    }

    @Test fun cortarEnLaMismaHojaConservaElIdYNoSeSalePorElBorde() {
        imagenes.copiar(cortar = true)
        imagenes.pegar(Punto(2f, 5f))
        assertEquals("foto", pagina.elegido!!.id)
        assertEquals(Recuadro(200f, 150f, 400f, 300f), guardadas().single().marco)
        pagina.deshacer()
        assertEquals(Recuadro(500f, 700f, 400f, 300f), guardadas().single().marco)
        pagina.rehacer()
        assertEquals(200f, guardadas().single().marco!!.centroX)
    }

    @Test fun cortarEnOtraHojaCambiaLaEscalaYSeDeshaceDeUnaVez() {
        val destino = hoja(ancho = 500f)
        pagina.cargar(destino)
        imagenes.copiar(cortar = true)
        pagina.activar(destino)
        imagenes.pegar(Punto(200f, 300f))
        assertTrue(guardadas().isEmpty())
        assertEquals(Recuadro(200f, 300f, 200f, 150f), guardadas(destino).single().marco)
        assertEquals(guardadas(destino).single().id, pagina.objetoElegido)
        pagina.deshacer()
        assertTrue(guardadas(destino).isEmpty())
        assertEquals("foto", guardadas().single().id)
        pagina.rehacer()
        assertTrue(guardadas().isEmpty())
        assertEquals(1, guardadas(destino).size)
    }

    @Test fun pegarUnaCopiaEnOtroCuadernoConservaElOriginalYElArchivo() {
        val destino = hoja(almacen.crearPagina(almacen.crearCuaderno("Otro").id).id)
        val foto = pagina.elegido!!
        imagenes.copiar()
        pagina.mostrar(null)
        pagina.mostrar(destino)
        assertTrue(imagenes.esperando)
        imagenes.pegar(Punto(405f, 255f))
        assertEquals(foto.json, guardadas().single().json)
        val pegada = guardadas(destino).single()
        assertEquals(foto.imagen, pegada.imagen)
        assertNotEquals(foto.id, pegada.id)
        assertEquals(405f, pegada.marco!!.centroX)
        pagina.deshacer()
        assertTrue(guardadas(destino).isEmpty())
        assertEquals(foto.json, guardadas().single().json)
    }

    @Test fun pegarDesdeLaBarraTrasCortarDejaLaFotoVisibleYSeleccionada() {
        imagenes.copiar(cortar = true)
        imagenes.pegar()
        assertEquals("foto", pagina.objetoElegido)
        assertEquals(524f, pagina.elegido!!.marco!!.centroX)
        assertFalse(imagenes.ocultar(origen, pagina.elegido!!))
        assertEquals(1, guardadas().size)
        pagina.deshacer()
        assertEquals(500f, guardadas().single().marco!!.centroX)
    }

    @Test fun cortarEnOtroCuadernoYDeshacerDevuelveLaFotoAlPrimero() {
        val destino = hoja(almacen.crearPagina(almacen.crearCuaderno("Otro").id).id)
        imagenes.copiar(cortar = true)
        pagina.mostrar(null)
        assertEquals("foto", guardadas().single().id)
        pagina.mostrar(destino)
        imagenes.pegar(Punto(400f, 200f))
        assertTrue(guardadas().isEmpty())
        assertEquals(1, guardadas(destino).size)
        pagina.deshacer()
        assertEquals("foto", guardadas().single().id)
        assertTrue(guardadas(destino).isEmpty())
    }

    @Test fun siLaFotoCambioMientrasEstabaCortadaNoSeQuitaLaNueva() {
        imagenes.copiar(cortar = true)
        val original = pagina.objetos.single()
        val fija = original.con(bloqueado = true)
        pagina.cambiarObjeto(original, fija)
        assertFalse(imagenes.ocultar(origen, fija))
        imagenes.pegar(Punto(400f, 200f))
        assertEquals(fija.json, guardadas().single { it.id == "foto" }.json)
        assertFalse(pagina.elegido!!.bloqueado)
    }

    @Test fun losBotonesDeImagenNoCambianUnTexto() {
        pagina.agregarObjeto(texto("texto"))
        pagina.objetoElegido = "texto"
        val cambios = origen.cambios
        imagenes.alternarBloqueo()
        imagenes.copiar()
        imagenes.duplicar()
        assertFalse(imagenes.hayCopia)
        assertEquals(cambios, origen.cambios)
    }
}
