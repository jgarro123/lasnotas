package io.github.jgarro123.lasnotas

import io.github.jgarro123.lasnotas.almacen.AlmacenNotas
import io.github.jgarro123.lasnotas.almacen.Enlace
import io.github.jgarro123.lasnotas.almacen.Etiqueta
import io.github.jgarro123.lasnotas.almacen.FECHA
import io.github.jgarro123.lasnotas.almacen.Margen
import io.github.jgarro123.lasnotas.almacen.Objeto
import io.github.jgarro123.lasnotas.almacen.Operacion
import io.github.jgarro123.lasnotas.almacen.Papel
import io.github.jgarro123.lasnotas.almacen.PeticionNota
import io.github.jgarro123.lasnotas.almacen.SesionPagina
import io.github.jgarro123.lasnotas.almacen.Texto
import io.github.jgarro123.lasnotas.almacen.almacenDePrueba
import io.github.jgarro123.lasnotas.almacen.alturaDeRaya
import io.github.jgarro123.lasnotas.almacen.citaConLetra
import io.github.jgarro123.lasnotas.almacen.conOtraForma
import io.github.jgarro123.lasnotas.almacen.enlacesDe
import io.github.jgarro123.lasnotas.almacen.imagen
import io.github.jgarro123.lasnotas.almacen.laQueVale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Poner y encontrar enlaces en las hojas abiertas, con el guardado de verdad. */
class EnlacesTest {
    @get:Rule val carpeta = TemporaryFolder()
    private lateinit var almacen: AlmacenNotas
    private lateinit var cuaderno: String
    private lateinit var pagina: Pagina
    private val nota = Enlace("nota-1", "libro-1", "adarga antigua")

    @Before fun abrir() {
        almacen = almacenDePrueba(carpeta.root)
        cuaderno = almacen.crearCuaderno("Quijote").id
        pagina = Pagina()
    }

    private fun hoja(objetos: List<Objeto> = emptyList(), margen: Margen = Margen.NADA, fondo: FondoHoja? = null): Hoja<Trazo> {
        val id = almacen.crearPagina(cuaderno).id
        return Hoja(id, emptyList(), SesionPagina(almacen, id, Runnable::run), 0, fondo = fondo, objetosIniciales = objetos, margen = margen)
    }

    /** Como la de la libreta: no existe en el disco hasta que se pone algo. */
    private fun estreno() = Hoja<Trazo>("estreno", emptyList(), SesionPagina(almacen, "estreno", Runnable::run) { almacen.estrenarPagina("estreno", cuaderno, Papel.BLANCA) }, 0)

    private fun mostrar(vararg hojas: Hoja<Trazo>) {
        val nueva = estreno()
        val tira = Tira(cuaderno, (hojas.toList() + nueva).map { FichaTira(it.paginaId, it.ancho, it.alto, margen = it.margen) })
        pagina.mostrar(hojas.last(), tira, nueva)
        hojas.forEach(pagina::cargar)
    }

    private fun pedir(enlace: Enlace = nota) = pagina.atenderEnlace(enlace) { _, _ -> 400f to 40f }
    private fun marco() = pagina.objetos.single { it.contenido is Enlace }.marco!!
    private fun texto(y: Float) = Objeto("t", FECHA, Recuadro(500f, y, 200f, 40f), Texto("Hola", 28f, 0xFF000000.toInt()))

    @Test fun vaDebajoDeLoUltimoEscritoSoloSiQuedaSitioComodo() {
        val hoja = Limites(0f, 0f, 1000f, 1414f)
        assertEquals(70f, alturaParaEnlace(hoja, null, 40f))
        assertEquals(550f, alturaParaEnlace(hoja, Limites(100f, 100f, 900f, 500f), 40f))
        assertNotNull(alturaParaEnlace(hoja, Limites(0f, 0f, 10f, 1064f), 40f))
        assertNull(alturaParaEnlace(hoja, Limites(0f, 0f, 10f, 1065f), 40f))
        assertNull(alturaParaEnlace(hoja, Limites(0f, 0f, 10f, 1500f), 40f)) // se salió por abajo
        assertEquals(1464f, alturaParaEnlace(Limites(-500f, 0f, 1000f, 2828f), Limites(0f, 0f, 10f, 1414f), 40f))
        assertEquals(-637f, alturaParaEnlace(Limites(0f, -707f, 1000f, 1414f), null, 40f))
    }

    @Test fun seGuardaSeSenalaYDejaElLapizListo() {
        mostrar(hoja(listOf(texto(300f))))
        pagina.herramienta = Herramienta.LAZO
        assertTrue(pedir())
        assertEquals(Recuadro.entre(70f, 370f, 470f, 410f), marco())
        assertEquals(Herramienta.LAPIZ, pagina.herramienta)
        assertNull(pagina.objetoElegido)
        assertEquals(marco().limites(), pagina.senal!!.donde)
        assertEquals(listOf("nota-1"), almacen.enlacesDe(cuaderno).map { it.enlaceId })
        pagina.deshacer()
        assertEquals(emptyList<Any>(), almacen.enlacesDe(cuaderno))
        assertEquals(listOf("t"), pagina.objetos.map { it.id })
        assertTrue(pedir()) // borrado aquí, se puede volver a pedir
        assertEquals(1, almacen.enlacesDe(cuaderno).size)
    }

    /** Dos hojas seguidas, sin espacio entre ellas: lo que pasa de 1414 hacia abajo cae en la segunda. */
    private fun mesaDeDos(primera: Hoja<Trazo>, segunda: Hoja<Trazo>?) = object : Mesa {
        override val pagina = this@EnlacesTest.pagina
        override val dp = 1f
        override fun lugarDe(punto: Punto) = if (punto.y < 1414f) primera to punto else segunda to Punto(punto.x, punto.y - 1414f)
        override fun redibujar() = Unit
        override fun redibujarTrazos() = Unit
    }

    private fun Objetos.llevar(x: Float, y: Float) {
        val m = pagina.elegido!!.marco!!
        bajar(m.centroX, m.centroY)
        mover(m.centroX + 5f, m.centroY) // hasta aquí se decide si es un toque
        mover(x, y) // la punta lleva el cuadrito al punto exacto, incluido el primer tramo
        assertTrue(lleva)
        levantar()
        assertFalse(lleva)
    }

    @Test fun unCuadritoSeLlevaAOtraHojaYSigueElegido() {
        val cuadro = citaConLetra("o", "nota-1").conOtraForma(Limites(0f, 0f, 1000f, 1414f))!!
        val segunda = hoja()
        val primera = hoja()
        mostrar(segunda, primera)
        pagina.agregarObjeto(cuadro)
        val lado = cuadro.marco!!.ancho
        val objetos = Objetos(mesaDeDos(primera, segunda))
        pagina.objetoElegido = "o"
        objetos.llevar(600f, 1714f)
        assertEquals(segunda, pagina.hoja)
        assertEquals(emptyList<Objeto>(), primera.objetos)
        val puesto = pagina.elegido!!
        assertEquals(listOf(600f, 300f, lado), puesto.marco!!.let { listOf(it.centroX, it.centroY, it.ancho) })
        assertTrue((puesto.contenido as Enlace).esCuadro)
        assertEquals((cuadro.contenido as Enlace).plegada, (puesto.contenido as Enlace).plegada)
        assertEquals(listOf(segunda.paginaId), almacen.enlacesDe(cuaderno).map { it.paginaId })
        // Justo en el borde queda entero dentro.
        pagina.deshacer()
        assertEquals(listOf("o"), primera.objetos.map { it.id })
        assertEquals(listOf(primera.paginaId), almacen.enlacesDe(cuaderno).map { it.paginaId })
        pagina.activar(primera)
        pagina.objetoElegido = "o"
        objetos.llevar(600f, 1415f)
        assertEquals(0f, pagina.elegido!!.marco!!.limites().arriba, 0.02f)
    }

    @Test fun siLaOtraHojaNoEstaListaSeQuedaEnLaSuya() {
        mostrar(hoja())
        val primera = pagina.hoja!!
        pagina.agregarObjeto(imagen("i"))
        pagina.objetoElegido = "i"
        Objetos(mesaDeDos(primera, null)).llevar(500f, 1900f)
        assertEquals(primera, pagina.hoja)
        assertEquals(1414f, pagina.elegido!!.marco!!.centroY, 0.02f)
    }

    @Test fun enUnaHojaDeOtroAnchoSeVeIgualDeGrande() {
        val id = almacen.crearPagina(cuaderno).id
        val doble = Hoja<Trazo>(id, emptyList(), SesionPagina(almacen, id, Runnable::run), 0, ancho = 2000f, alto = 2828f)
        val cita = citaConLetra("o", "nota-1")
        val alli = cita.enOtraHoja(1000f, doble, Punto(1000f, 900f))
        assertEquals(cita.marco!!.ancho * 2, alli.marco!!.ancho, 0.02f)
        assertEquals((cita.contenido as Enlace).tamano * 2, (alli.contenido as Enlace).tamano, 0.02f)
        assertEquals((cita.contenido as Enlace).texto, (alli.contenido as Enlace).texto)
        val cuadro = cita.conOtraForma(doble.zona)!!
        val plegada = (cuadro.contenido as Enlace).plegada!!
        assertEquals(plegada.ancho * 2, (cuadro.enOtraHoja(1000f, doble, Punto(1000f, 900f)).contenido as Enlace).plegada!!.ancho, 0.05f)
        assertEquals(56f, (texto(300f).enOtraHoja(1000f, doble, Punto(1000f, 900f)).contenido as Texto).tamano, 0.02f)
    }

    @Test fun repetirLaPeticionLoSenalaSinTocarNada() {
        mostrar(hoja())
        pedir()
        val cambios = pagina.hoja!!.cambios
        val donde = marco()
        pagina.apagarSenal()
        assertTrue(pedir(nota.copy(texto = "otra cita")))
        assertEquals(cambios, pagina.hoja!!.cambios)
        assertEquals(donde, marco())
        assertEquals("adarga antigua", (pagina.objetos.single().contenido as Enlace).texto)
        assertEquals(donde.limites(), pagina.senal!!.donde)
    }

    @Test fun dosSeguidosNoSeTapan() {
        mostrar(hoja())
        pedir()
        pedir(nota.copy(enlaceId = "nota-2"))
        val (uno, dos) = pagina.objetos.map { it.marco!!.limites() }
        assertTrue(dos.arriba >= uno.abajo + 50f)
    }

    @Test fun conLaHojaLlenaVaALaDelFinalQueEntoncesSeCrea() {
        mostrar(hoja(listOf(texto(1300f))))
        val llena = pagina.hoja
        assertEquals(1, almacen.biblioteca.paginas.size)
        assertTrue(pedir())
        assertEquals("estreno", pagina.hoja!!.paginaId)
        assertEquals(70f, marco().limites().arriba, 0.02f)
        assertEquals(listOf("estreno"), almacen.enlacesDe(cuaderno).map { it.paginaId })
        assertFalse(llena!!.objetos.any { it.contenido is Enlace })
    }

    @Test fun nuncaSePoneSobreUnPdf() {
        mostrar(hoja(fondo = FondoHoja(null, 0)))
        assertTrue(pedir())
        assertEquals("estreno", pagina.hoja!!.paginaId)
    }

    @Test fun enUnaHojaAmpliadaPorLaIzquierdaVaDentroDelOriginalYDebajoDeTodo() {
        mostrar(hoja(listOf(texto(800f).let { it.con(it.marco!!.copy(centroX = -300f)) }), Margen(izquierda = 500f)))
        assertTrue(pedir())
        assertEquals(70f, marco().limites().izquierda, 0.02f)
        assertEquals(870f, marco().limites().arriba, 0.02f)
    }

    @Test fun siEstaEnOtraHojaCargadaVaAElla() {
        val primera = hoja(listOf(Objeto("e", FECHA, Recuadro(300f, 900f, 400f, 40f), nota)))
        mostrar(primera, hoja())
        assertTrue(pedir())
        assertEquals(primera.paginaId, pagina.hoja!!.paginaId)
        assertEquals(0, primera.cambios)
        assertEquals(primera.paginaId, pagina.senal!!.paginaId)
    }

    private fun puestaEn(id: String, y: Float, cuadro: Boolean) = Objeto(id, FECHA, Recuadro(300f, y, 400f, 40f), nota).let {
        if (cuadro) it.conOtraForma(Limites(0f, 0f, 1000f, 1414f))!! else it
    }

    /** Con el cuaderno abierto se elige la misma copia que al abrirlo, esté donde esté la hoja activa. */
    @Test fun conCopiasVaALaPrimeraCitaYSiNoHayAlPrimerCuadrito() {
        fun comprobar(esperada: Int, y: Float, vararg copias: List<Objeto>) {
            cuaderno = almacen.crearCuaderno("Otro").id
            pagina = Pagina()
            val hojas = copias.map { suyas ->
                hoja(suyas).also { h -> if (suyas.isNotEmpty()) almacen.anotar(h.paginaId, listOf(Operacion.Poner(suyas))) }
            }
            for (activa in hojas) {
                mostrar(*hojas.toTypedArray())
                pagina.activar(activa)
                assertTrue(pedir())
                assertEquals(hojas[esperada].paginaId, pagina.hoja!!.paginaId)
                assertEquals(y, pagina.senal!!.donde.arriba, 0.05f)
                assertEquals("no se añade ni se cambia nada", listOf(0), hojas.map { it.cambios }.distinct())
            }
            val enDisco = almacen.enlacesDe(cuaderno).laQueVale { it.cuadro }!!
            assertEquals(hojas[esperada].paginaId, enDisco.paginaId)
            assertEquals(y / 1414, enDisco.arriba, 0.0001f)
        }
        comprobar(1, 280f, emptyList(), listOf(puestaEn("a", 300f, cuadro = true))) // solo como cuadrito
        comprobar(0, 280f, listOf(puestaEn("a", 300f, cuadro = true)), listOf(puestaEn("b", 500f, cuadro = true)))
        comprobar(1, 480f, listOf(puestaEn("a", 300f, cuadro = true)), listOf(puestaEn("b", 500f, cuadro = false)), listOf(puestaEn("c", 200f, cuadro = false)))
        comprobar(0, 880f, listOf(puestaEn("a", 300f, cuadro = true), puestaEn("b", 900f, cuadro = false))) // en la misma hoja
    }

    @Test fun unoQueQuedaEnteroFueraNoCuentaYSePoneOtroALaVista() {
        mostrar(hoja(listOf(Objeto("fuera", FECHA, Recuadro(1500f, 200f, 400f, 40f), nota))))
        assertTrue(pedir())
        assertEquals(270f, pagina.senal!!.donde.arriba, 0.02f)
        assertEquals(1, almacen.enlacesDe(cuaderno).size)
    }

    @Test fun alAgrandarloCreceLaLetraSinDeformarlo() {
        mostrar(hoja())
        pedir()
        val antes = pagina.objetos.single()
        val l = antes.marco!!.limites()
        val nuevo = arrastrado(antes, Control.ABAJO_DERECHA, l.derecha, l.abajo, l.derecha + 400f, l.abajo + 40f, pagina.hoja!!)
        assertEquals(800f, nuevo.marco!!.ancho, 0.1f)
        assertEquals(10f, nuevo.marco!!.ancho / nuevo.marco!!.alto, 0.01f)
        assertEquals(44f, (nuevo.contenido as Enlace).tamano, 0.05f)
    }

    private val entera = Enlace("nota-9", "libro-1", "x".repeat(2000), Enlace.TAMANO_COMPLETA, completa = true)

    @Test fun unaCitaLarguisimaVaALaHojaSiguienteSiNoDejaSitio() {
        mostrar(hoja(listOf(texto(500f)))) // acaba en 520: 570 + 600 + 260 no caben en 1414
        assertTrue(pagina.atenderEnlace(entera) { _, _ -> 860f to 600f })
        assertEquals("estreno", pagina.hoja!!.paginaId)
        assertEquals(Recuadro.entre(70f, 70f, 930f, 670f), marco())
        assertEquals(entera, pagina.objetos.single().contenido)
        // La siguiente va debajo, y su raya queda entre las dos.
        assertTrue(pagina.atenderEnlace(entera.copy(enlaceId = "nota-10")) { _, _ -> 860f to 60f })
        val nueva = pagina.objetos.last()
        val raya = alturaDeRaya(nueva.contenido as Enlace, nueva.marco!!, pagina.hoja!!.zona)!!
        assertTrue(raya > 670f && raya < nueva.marco!!.limites().arriba)
        pagina.deshacer() // la raya es suya: se va con ella
        assertEquals(listOf("nota-9"), almacen.enlacesDe(cuaderno).map { it.enlaceId })
    }

    @Test fun siNiEnUnaHojaVaciaCabeSeEncogeAntesQueNoPonerla() {
        mostrar(hoja(listOf(texto(1300f))))
        assertTrue(pagina.atenderEnlace(entera) { e, _ -> 860f to e.tamano * 70 }) // 1190 de alto a su tamaño
        assertEquals(13.6f, (pagina.objetos.single().contenido as Enlace).tamano, 0.01f)
        assertEquals(entera.texto, (pagina.objetos.single().contenido as Enlace).texto)
    }

    @Test fun alMoverlaOAgrandarlaSuRayaVaConElla() {
        mostrar(hoja())
        pagina.atenderEnlace(entera) { _, _ -> 400f to 40f }
        val antes = pagina.objetos.single()
        fun raya(o: Objeto) = alturaDeRaya(o.contenido as Enlace, o.marco!!, pagina.hoja!!.zona)!!
        val bajada = arrastrado(antes, Control.DENTRO, 100f, 80f, 100f, 380f, pagina.hoja!!)
        assertEquals(raya(antes) + 300f, raya(bajada), 0.05f)
        assertEquals(antes.contenido, bajada.contenido)
        val l = bajada.marco!!.limites()
        val grande = arrastrado(bajada, Control.ABAJO_DERECHA, l.derecha, l.abajo, l.derecha + 400f, l.abajo + 40f, pagina.hoja!!)
        assertEquals(34f, (grande.contenido as Enlace).tamano, 0.05f)
        assertEquals(entera.texto, (grande.contenido as Enlace).texto)
    }

    private fun elEnlace() = pagina.objetos.single { it.contenido is Enlace }

    private fun elegirCita(): Objeto {
        assertTrue(pagina.atenderEnlace(entera) { _, _ -> 400f to 80f })
        val cita = elEnlace()
        pagina.objetoElegido = cita.id
        pagina.empezarCuadrito(cita)
        return cita
    }

    @Test fun hacerCuadritoEsperaLaPuntaYSeDeshaceDeUnaVez() {
        val hoja = hoja()
        mostrar(hoja)
        val cita = elegirCita()
        val utiles = Objetos(mesaDeDos(hoja, null))
        assertNull(pagina.elegido)
        assertEquals(cita, pagina.colocandoCuadrito!!.cita)
        utiles.bajar(351f, 772f)
        assertFalse(almacen.enlacesDe(cuaderno).single().cuadro)
        assertEquals(cita, elEnlace())
        utiles.levantar()
        assertNull(pagina.colocandoCuadrito)
        assertEquals(elEnlace(), pagina.elegido)
        assertEquals(Recuadro(351f, 772f, 36f, 36f), marco())
        assertTrue("el aro sirve para arrastrar", utiles.agarraCuadrito(380f, 772f))
        assertFalse("fuera del aro queda el pincel", utiles.agarraCuadrito(385f, 772f))
        assertTrue(almacen.enlacesDe(cuaderno).single().cuadro)
        assertTrue(hoja.trazos.isEmpty())
        assertEquals(Herramienta.LAPIZ, pagina.herramienta)
        pagina.deshacer()
        assertEquals(cita.json, elEnlace().json)
    }

    @Test fun cancelarLaColocacionUnaPalmaOTocarFueraNoPierdeLaCita() {
        val hoja = hoja()
        mostrar(hoja)
        val cita = elegirCita()
        val utiles = Objetos(mesaDeDos(hoja, null))
        val revision = pagina.revision
        utiles.bajar(35f, 90f)
        utiles.cancelar()
        utiles.bajar(-100f, 90f)
        utiles.levantar()
        assertNotNull(pagina.colocandoCuadrito)
        pagina.cancelarCuadrito()
        assertEquals(cita, pagina.elegido)
        assertEquals(revision, pagina.revision)
        pagina.empezarCuadrito(cita)
        pagina.deshacer()
        assertNull(pagina.colocandoCuadrito)
        assertEquals(cita, elEnlace())
        assertFalse(almacen.enlacesDe(cuaderno).single().cuadro)
    }

    @Test fun puedoNavegarYColocarEnOtraHojaSinDuplicarLaCita() {
        val origen = hoja()
        val destino = hoja()
        mostrar(destino, origen)
        val cita = elegirCita()
        pagina.activar(destino)
        assertTrue(origen.paginaId in pagina.sujetas)
        val utiles = Objetos(mesaDeDos(destino, null))
        utiles.bajar(30f, 40f)
        utiles.mover(150f, 300f)
        utiles.levantar()
        assertTrue(origen.objetos.isEmpty())
        assertEquals(destino.paginaId, almacen.enlacesDe(cuaderno).single().paginaId)
        assertEquals(Recuadro(150f, 300f, 36f, 36f), pagina.elegido!!.marco)
        pagina.deshacer()
        assertEquals(cita.json, origen.objetos.single().json)
        assertTrue(destino.objetos.isEmpty())
        assertEquals(origen.paginaId, almacen.enlacesDe(cuaderno).single().paginaId)
    }

    @Test fun elLapizMueveElMiniElegidoYNoAtrapaLaEscrituraDeAlLado() {
        val hoja = hoja()
        mostrar(hoja)
        pagina.ajustes = Ajustes(ladoLector = 1f)
        elegirCita()
        val utiles = Objetos(mesaDeDos(hoja, null))
        utiles.bajar(360f, 420f)
        utiles.levantar()
        val mini = pagina.elegido!!
        assertTrue(utiles.agarraCuadrito(360f, 420f))
        assertTrue(utiles.agarraCuadrito(368f, 420f))
        assertTrue(utiles.agarraCuadrito(372f, 420f))
        assertFalse(utiles.agarraCuadrito(400f, 420f))
        utiles.bajar(368f, 420f)
        utiles.mover(369f, 420f)
        assertFalse(utiles.lleva)
        utiles.mover(508f, 750f)
        utiles.levantar()
        assertEquals(Recuadro(500f, 750f, 1f, 1f), pagina.elegido!!.marco)
        assertEquals(mini.contenido, pagina.elegido!!.contenido)
        assertTrue(hoja.trazos.isEmpty())
        pagina.deshacer()
        assertEquals(mini.json, elEnlace().json)
        pagina.objetoElegido = null
        assertFalse(utiles.agarraCuadrito(360f, 420f))
    }

    @Test fun elDeslizadorPrevisualizaYGuardaUnaVezSinMoverElCentro() {
        mostrar(hoja())
        elegirCita()
        val utiles = Objetos(mesaDeDos(pagina.hoja!!, null))
        utiles.bajar(701f, 503f)
        utiles.levantar()
        val cuadro = pagina.elegido!!
        val revision = pagina.revision
        for (lado in listOf(70f, 256f, 32f, 3f, 1f)) {
            pagina.probarLado(cuadro, lado)
            assertEquals(Recuadro(701f, 503f, lado, lado), pagina.marcoVisible(cuadro))
            assertEquals(cuadro, pagina.elegido)
            assertEquals(revision, pagina.revision)
        }
        pagina.terminarLado(cuadro, guardar = true)
        assertNull(pagina.vistaCuadrito)
        assertEquals(1f, Ajustes.deTexto(pagina.ajustes.aTexto()).ladoLector)
        assertEquals(Recuadro(701f, 503f, 1f, 1f), pagina.elegido!!.marco)
        assertEquals(revision + 1, pagina.revision)
        pagina.deshacer()
        assertEquals(cuadro.json, elEnlace().json)
        pagina.rehacer()
        pagina.cambiarForma(elEnlace())
        assertEquals(entera, elEnlace().contenido)
        assertEquals(400f, marco().ancho)
        assertEquals(80f, marco().alto)
        pagina.empezarCuadrito(elEnlace())
        utiles.bajar(120f, 150f)
        utiles.levantar()
        assertEquals(1f, marco().ancho)
    }

    @Test fun descartarElDeslizadorNoGuardaYElBloqueoSeRespeta() {
        mostrar(hoja())
        elegirCita()
        val utiles = Objetos(mesaDeDos(pagina.hoja!!, null))
        utiles.bajar(1f, 1f)
        utiles.levantar()
        val cuadro = pagina.elegido!!
        pagina.probarLado(cuadro, 128f)
        assertEquals(0f, pagina.marcoVisible(cuadro)!!.limites().izquierda, 0.01f)
        pagina.terminarLado(cuadro, guardar = false)
        assertEquals(cuadro.marco, pagina.marcoVisible(cuadro))
        assertEquals(36f, pagina.ajustes.ladoLector)
        val bloqueado = cuadro.con(bloqueado = true)
        pagina.cambiarObjeto(cuadro, bloqueado)
        assertFalse(utiles.agarraCuadrito(18f, 18f))
        pagina.probarLado(bloqueado, 5f)
        assertNull(pagina.vistaCuadrito)
    }

    @Test fun cambiarDeFormaEsUnSoloPasoYSeGuarda() {
        mostrar(hoja())
        pagina.atenderEnlace(entera) { _, _ -> 860f to 200f }
        val cita = elEnlace()
        pagina.objetoElegido = cita.id
        pagina.cambiarForma(cita)
        assertTrue((elEnlace().contenido as Enlace).esCuadro)
        assertEquals("sigue elegido, para moverlo", cita.id, pagina.elegido!!.id)
        assertTrue(almacen.enlacesDe(cuaderno).single().cuadro)
        pagina.deshacer()
        assertEquals(cita.json, elEnlace().json)
        assertFalse(almacen.enlacesDe(cuaderno).single().cuadro)
        pagina.rehacer()
        pagina.cambiarForma(elEnlace())
        assertEquals(entera, elEnlace().contenido)
        assertEquals(cita.marco!!.limites().derecha, marco().limites().derecha, 0.05f)
        // Los nuevos llegan siempre como cita, y pedir uno que ya es cuadrito solo lo señala.
        pagina.cambiarForma(elEnlace())
        val cuadro = elEnlace()
        assertTrue(pagina.atenderEnlace(entera) { _, _ -> 860f to 200f })
        assertEquals(cuadro.json, elEnlace().json)
        assertEquals(cuadro.marco!!.limites(), pagina.senal!!.donde)
    }

    @Test fun unoBloqueadoNoCambiaDeForma() {
        mostrar(hoja(listOf(citaConLetra("e", "nota-9").con(bloqueado = true))))
        pagina.cambiarForma(elEnlace())
        assertFalse((elEnlace().contenido as Enlace).esCuadro)
    }

    @Test fun elCuadritoSeAgrandaYSeAchicaSinTocarSuCita() {
        mostrar(hoja())
        pagina.atenderEnlace(entera) { _, _ -> 860f to 200f }
        pagina.cambiarForma(elEnlace())
        val cuadro = elEnlace()
        val l = cuadro.marco!!.limites()
        fun hasta(d: Float) = arrastrado(cuadro, Control.ABAJO_DERECHA, l.derecha, l.abajo, l.derecha + d, l.abajo + d, pagina.hoja!!)
        assertEquals(136f, hasta(100f).marco!!.ancho, 0.05f)
        assertEquals("admite medidas menores que el mínimo anterior", 8f, hasta(-28f).marco!!.ancho, 0.05f)
        assertEquals(2f, hasta(-34f).marco!!.ancho, 0.05f)
        assertEquals("el cuadrito llega hasta una unidad", 1f, hasta(-500f).marco!!.ancho, 0.05f)
        for (d in listOf(100f, -500f)) {
            assertEquals(hasta(d).marco!!.ancho, hasta(d).marco!!.alto, 0.01f)
            assertEquals(cuadro.contenido, hasta(d).contenido)
            assertEquals(l.izquierda, hasta(d).marco!!.limites().izquierda, 0.05f)
        }
    }

    @Test fun unCuadritoDiminutoSobreUnaFotoSePuedeTocar() {
        val foto = imagen("foto", orden = 9) // de 300, 550 a 700, 850, y puesta después
        val cuadro = citaConLetra("e", "nota-9").conOtraFormaEn(500f, 700f)
        val objetos = listOf(cuadro, foto)
        assertEquals("e", objetos.en(500f, 700f, 1f)!!.id)
        assertEquals("un poco al lado también", "e", objetos.en(511f, 711f, 1f)!!.id)
        assertEquals("foto", objetos.en(520f, 700f, 1f)!!.id)
        assertEquals("e", listOf(foto.con(orden = 99), cuadro).en(500f, 700f, 1f)!!.id) // ni trayendo la foto al frente
    }

    private fun Objeto.conOtraFormaEn(x: Float, y: Float) = con(Recuadro(x, y, 20f, 20f), (contenido as Enlace).copy(plegada = Enlace.Plegada(400f, 40f)))

    /** El catálogo de MI lector, su licencia y nada más. */
    @Test fun cadaLetraDelLibroTieneSuArchivoYSuLicencia() {
        val carpetaLetras = File("src/main/assets/letras")
        assertEquals(11, LetrasCita.IDS.size)
        assertEquals(LetrasCita.IDS, carpetaLetras.list { _, nombre -> nombre.endsWith(".ttf") }!!.map { it.removeSuffix(".ttf") }.toSet())
        for (id in LetrasCita.IDS) {
            val letra = File("src/main/assets", LetrasCita.archivo(id)).readBytes()
            assertEquals(id, listOf<Byte>(0, 1, 0, 0), letra.take(4)) // TTF: Android no abre woff2
            assertTrue(id, "SIL OPEN FONT LICENSE" in File(carpetaLetras, "licencias/$id.txt").readText())
        }
    }

    @Test fun laEtiquetaBlancaSeReconoceEnUnaHojaBlancaYSeLee() {
        assertTrue(Etiqueta.BORDE > 0 && contraste(Enlace.RAYA, Enlace.FONDO) >= 3f)
        assertTrue(contraste(Enlace.TINTA, Enlace.FONDO) >= 7f)
    }

    @Test fun laRayaSeDistingueEnCualquierHojaBlancaONegra() {
        for (hoja in listOf(0xFFFFFFFF.toInt(), 0xFFFFFAEE.toInt(), 0xFF202020.toInt(), 0xFF000000.toInt())) {
            assertTrue("%08X".format(hoja), contraste(Enlace.RAYA, hoja) >= 3f)
        }
    }

    /** La señal lleva los dos colores de la etiqueta: uno se distingue en una hoja blanca y el otro en una negra. */
    @Test fun laSenalSeDistingueEnCualquierHoja() {
        for (hoja in listOf(0xFFFFFFFF.toInt(), 0xFFFFFAEE.toInt(), 0xFF808080.toInt(), 0xFF202020.toInt(), 0xFF000000.toInt())) {
            assertTrue("%08X".format(hoja), maxOf(contraste(Enlace.TINTA, hoja), contraste(Enlace.FONDO, hoja)) >= 3f)
        }
    }

    @Test fun seRecuerdaConQueEnlaceSeAbrioAunqueSeCierreLaApp() {
        fun pedida(vararg extra: Pair<String, String>) = PeticionNota.leer(1, false, (mapOf(
            "tipo" to "general", "cuadernoId" to "milector-general-libro-1", "libroId" to "libro-1", "libro" to "El Quijote", "nombre" to "Notas",
        ) + extra)::get)
        fun recordado(p: PeticionNota) = Origen.deTexto(Origen.de(p).aTexto())
        val id = "0b8f1c52-6a1e-4c0a-9f3e-2d7b5a9c1e44"
        assertEquals(Origen("libro-1", "adarga antigua", id), recordado(pedida("enlaceId" to id, "enlaceTexto" to "adarga antigua")))
        val deLarga = recordado(pedida("enlaceId" to id, "enlaceTexto" to "x".repeat(2000)))
        assertEquals("x".repeat(999) + "…", deLarga.cita)
        assertEquals(Origen("libro-1", "una cita"), recordado(pedida("cita" to "una cita"))) // sin enlace, como siempre
        assertEquals(Origen("libro-1", null), Origen.deTexto("""{"libroId":"libro-1"}""")) // lo guardado por una versión anterior
        assertEquals(Origen(null, null), Origen.deTexto(null))
        assertEquals(Origen(null, null), Origen.deTexto("dañado"))
    }

    @Test fun aMiLectorSeLeDiceUnCuadernoDeEseLibro() {
        val capitulo = "milector-capitulo-${"cd".repeat(32)}"
        assertEquals(capitulo, cuadernoDelEnlace(capitulo, "libro-1", nota))
        assertEquals("milector-general-libro-1", cuadernoDelEnlace(capitulo, "otro-libro", nota))
        assertEquals("milector-general-libro-1", cuadernoDelEnlace(capitulo, null, nota))
        assertEquals("milector-general-libro-1", cuadernoDelEnlace("id-1", null, nota)) // se copió a un cuaderno propio
        assertEquals("milector-general-libro-1", cuadernoDelEnlace("milector-general-libro-1", null, nota))
    }
}
