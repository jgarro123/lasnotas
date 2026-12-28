package io.github.jgarro123.lasnotas

import io.github.jgarro123.lasnotas.almacen.AlmacenNotas
import io.github.jgarro123.lasnotas.almacen.Biblioteca
import io.github.jgarro123.lasnotas.almacen.BordeEnlace
import io.github.jgarro123.lasnotas.almacen.Pieza
import io.github.jgarro123.lasnotas.almacen.marcaEnlace
import io.github.jgarro123.lasnotas.almacen.Enlace
import io.github.jgarro123.lasnotas.almacen.EnlaceInterno
import io.github.jgarro123.lasnotas.almacen.FECHA
import io.github.jgarro123.lasnotas.almacen.Formato
import io.github.jgarro123.lasnotas.almacen.Objeto
import io.github.jgarro123.lasnotas.almacen.Operacion
import io.github.jgarro123.lasnotas.almacen.SesionPagina
import io.github.jgarro123.lasnotas.almacen.almacenDePrueba
import io.github.jgarro123.lasnotas.almacen.enlacesDe
import io.github.jgarro123.lasnotas.almacen.piezasDe
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EnlacesInternosTest {
    @get:Rule val carpeta = TemporaryFolder()
    private lateinit var almacen: AlmacenNotas
    private lateinit var a: String
    private lateinit var b: String
    private lateinit var primera: String
    private lateinit var segunda: String
    private lateinit var otra: String
    private val zona = Recuadro(340f, 670f, 120f, 54f)
    private val vuelta = Recuadro(200f, 100f, 36f, 36f)
    private val pagina = Pagina()

    @Before fun iniciar() {
        almacen = almacenDePrueba(carpeta.root)
        a = almacen.crearCuaderno("Álgebra").id
        b = almacen.crearCuaderno("Ejercicios").id
        primera = almacen.crearPagina(a).id
        segunda = almacen.crearPagina(a).id
        otra = almacen.crearPagina(b).id
        pagina.conexiones = Conexiones(almacen.biblioteca)
        pagina.mostrar(hoja(primera))
    }

    private fun hoja(id: String) = Hoja<Trazo>(id, emptyList(), SesionPagina(almacen, id, Runnable::run), 0,
        objetosIniciales = almacen.leerPagina(id).objetos)

    private fun unir(destino: String = otra) = pagina.guardarEnlace(EdicionEnlace(primera, zona), EnlaceInterno(destino, vuelta))!!

    @Test fun alAbrirNormalmenteElDestinoSeVeLaVueltaSinHaberNavegado() {
        val ida = unir()
        assertEquals(vuelta, ida.hasta.marcoEn(hoja(otra)))
        pagina.hoja!!.consolidar()
        val segundoArranque = almacenDePrueba(carpeta.root)
        val red = Conexiones(segundoArranque.biblioteca)
        val regreso = red.de(hoja(otra)).single()
        assertEquals(ida.desde, regreso.hasta)
        assertEquals(ida.hasta, regreso.desde)
        assertEquals(vuelta, regreso.marco)
        assertEquals(zona, regreso.hasta.marcoEn(hoja(primera)))
        assertEquals(emptyList<Objeto>(), segundoArranque.leerPagina(otra).objetos)
        assertTrue(piezasDe(segundoArranque.leerPagina(primera)).isNotEmpty())
        assertEquals(b, red.sugerencias(a).single().cuaderno.id)
        assertTrue(red.sugerencias(b).isEmpty())
    }

    @Test fun mismaLibretaDeshacerRehacerCambiarDestinoYBorrarSinVueltasHuerfanas() {
        val ida = unir(segunda)
        assertEquals(primera, pagina.conexiones.vueltas(segunda).single().hasta.paginaId)
        pagina.deshacer()
        assertTrue(pagina.conexiones.vueltas(segunda).isEmpty())
        assertTrue(pagina.conexiones.sugerencias(a).isEmpty())
        pagina.rehacer()
        val original = pagina.objetos.single()
        assertEquals(ida.desde.objetoId, original.id)
        val cambiado = zona.copy(centroX = 880f)
        pagina.cambiarObjeto(original, original.con(cambiado))
        assertEquals(cambiado, ida.desde.marcoEn(pagina.hoja!!))
        pagina.guardarEnlace(EdicionEnlace(primera, cambiado, pagina.objetos.single()), EnlaceInterno(otra, vuelta))
        assertTrue(pagina.conexiones.vueltas(segunda).isEmpty())
        assertEquals(1, pagina.conexiones.vueltas(otra).size)
        pagina.borrarObjeto(pagina.objetos.single())
        assertTrue(pagina.conexiones.vueltas(otra).isEmpty())
        pagina.deshacer()
        pagina.deshacer()
        assertEquals(1, pagina.conexiones.vueltas(segunda).size)
        assertTrue(pagina.conexiones.vueltas(otra).isEmpty())
    }

    @Test fun volverEsPorSesionYNoSeAcumulanIdasYVueltasPorElMismoEnlace() {
        val ruta = RutaEnlaces()
        val ida = unir()
        val regreso = pagina.conexiones.vueltas(otra).single()
        assertNull(ruta.ultimo)
        ruta.llegar(ida)
        assertEquals(primera, ruta.ultimo!!.desde.paginaId)
        ruta.llegar(regreso)
        assertNull(ruta.ultimo)
        ruta.llegar(regreso)
        ruta.llegar(unir(segunda))
        ruta.volver()
        assertEquals(regreso, ruta.ultimo)
        ruta.cerrar()
        assertNull(ruta.ultimo)
    }

    @Test fun recomendacionPorFrecuenciaLuegoPorFechaAisladaPorCuaderno() {
        val c = almacen.crearCuaderno("Teoría").id
        val teoria = almacen.crearPagina(c).id
        fun poner(id: String, destino: String) = Objeto(id, "2026-12-21T10:00:0${id}Z", zona, EnlaceInterno(destino, vuelta))
        fun anotar(p: String, vararg objetos: Objeto) {
            almacen.anotar(p, listOf(Operacion.Poner(objetos.toList())))
            almacen.consolidar(p)
        }
        anotar(primera, poner("1", otra), poner("3", teoria))
        anotar(otra, poner("2", segunda))
        fun red() = Conexiones(almacen.biblioteca)
        assertEquals(listOf(c, b), red().sugerencias(a).map { it.cuaderno.id })
        assertEquals(a, red().sugerencias(b).single().cuaderno.id)
        assertTrue(red().sugerencias(c).isEmpty())
        anotar(segunda, poner("4", otra))
        assertEquals(listOf(b, c), red().sugerencias(a).map { it.cuaderno.id })
        assertEquals(listOf(2, 1), red().sugerencias(a).map { it.veces })
        almacen.borrarCuaderno(b)
        assertEquals(c, red().sugerencias(a).single().cuaderno.id)
        assertTrue(red().vueltas(otra).isEmpty())
        almacen.restaurarCuaderno(b)
        assertEquals(2, red().vueltas(otra).size)
    }

    @Test fun cambiarNombreMoverYRestaurarConservanLaDireccionYElNumeroVigente() {
        unir()
        pagina.hoja!!.consolidar()
        val carpetaId = almacen.crearCarpeta("Curso").id
        val c = almacen.crearCuaderno("Tareas", carpetaId).id
        almacen.pasarPagina(otra, c)
        almacen.crearPagina(c, 0)
        almacen.renombrarCuaderno(c, "Taller")
        val biblio = almacen.biblioteca
        assertEquals("Taller · pág. 2", biblio.nombrePagina(otra))
        assertEquals(c, Conexiones(biblio).sugerencias(a).single().cuaderno.id)
        assertEquals("Curso › Taller", biblio.opcionesDeEnlace(a, primera).last().second)
        almacen.borrarCarpeta(carpetaId)
        assertNull(almacen.biblioteca.disponible(otra))
        assertTrue(Conexiones(almacen.biblioteca).sugerencias(a).isEmpty())
        almacen.restaurarCarpeta(carpetaId)
        almacen.borrarPagina(primera)
        assertTrue(Conexiones(almacen.biblioteca).vueltas(otra).isEmpty())
        almacen.restaurarPagina(primera)
        assertEquals(primera, Conexiones(almacen.biblioteca).vueltas(otra).single().hasta.paginaId)
    }

    private fun pincelDe(p: Pagina) = PincelEnlace(object : Mesa {
            override val pagina = p
            override val dp = 1f
            override fun redibujar() = Unit
            override fun redibujarTrazos() = Unit
        })
    @Test fun elBordeSigueElLapizAlEncogerYEsperaListoParaAbrirElHistorial() {
        pagina.ajustes = Ajustes(enlace = AjusteEnlace(icono = false))
        val pincel = pincelDe(pagina)
        pagina.herramienta = Herramienta.ENLACE
        pincel.bajar(40f, 90f)
        pincel.cancelar()
        pincel.levantar()
        assertNull(pagina.edicionEnlace)
        pagina.apoyado()
        pincel.bajar(800f, 500f)
        pincel.mover(300f, 100f)
        pincel.mover(600f, 400f)
        pincel.levantar()
        assertNull(pagina.edicionEnlace)
        pagina.levantado()
        assertNull(pagina.edicionEnlace)
        assertEquals(Recuadro.entre(600f, 400f, 800f, 500f), pagina.propuestaEnlace!!.marco)
        pincel.bajar(600f, 400f)
        pincel.mover(650f, 420f)
        pincel.levantar()
        assertEquals(Recuadro.entre(650f, 420f, 800f, 500f), pagina.propuestaEnlace!!.marco)
        assertNull(pagina.edicionEnlace)
        pincel.bajar(1f, 1f)
        pincel.levantar()
        assertNull(pagina.edicionEnlace)
        pagina.confirmarOrigen()
        assertEquals(Recuadro(18f, 18f, 36f, 36f), pagina.edicionEnlace!!.marco)
        assertTrue(pagina.trazos.isEmpty())
        assertTrue(pagina.objetos.isEmpty())
        assertNull(pagina.guardarEnlace(pagina.edicionEnlace!!, EnlaceInterno(primera, vuelta)))
        unir()
        pagina.edicionEnlace = null
        pagina.propuestaEnlace = null
        pincel.bajar(zona.centroX, zona.centroY)
        pincel.levantar()
        assertEquals(otra, pagina.listaEnlaces!!.single().hasta.paginaId)
        assertNull(pagina.edicionEnlace)
    }

    @Test fun miniSeMueveSinAgrandarseYSePuedeTocarConElDedoCercaDelPunto() {
        val ajuste = AjusteEnlace(lado = 4f)
        val hoja = pagina.hoja!!
        val gesto = ZonaEnlace(hoja.zona, 1f, 1f, 60f, ajuste)
        assertEquals(Recuadro(2f, 2f, 4f, 4f), gesto.marco())
        gesto.incluir(300f, 500f)
        assertEquals(Recuadro(300f, 500f, 4f, 4f), gesto.marco())
        val edicion = EdicionEnlace(primera, gesto.marco(), ajuste = ajuste)
        val marca = proponerVuelta(hoja.zona, emptyList(), edicion.vuelta.lado)
        val ida = pagina.guardarEnlace(edicion, edicion.enlace(otra, marca))!!
        assertTrue(ida.icono)
        assertTrue(pagina.conexiones.vueltas(otra).single().icono)
        assertEquals(4f, marca.ancho)
        assertEquals(ida, pagina.conexiones.en(hoja, 320f, 500f, 1f).single())
        assertTrue(pagina.conexiones.en(hoja, 320f, 500f, 1f, lapiz = true).isEmpty())
        assertEquals(gesto.marco(), pagina.objetos.single().marco)
        val grande = ZonaEnlace(hoja.zona, 1f, 1f, 12f, ajuste.copy(lado = 256f))
        assertEquals(Recuadro(128f, 128f, 256f, 256f), grande.marco())
    }

    @Test fun modoYTamanosSeRecuerdanSinCambiarZonasAnteriores() {
        val ajustes = Ajustes(enlace = AjusteEnlace(false, 4f, 7f))
        assertEquals(ajustes, Ajustes.deTexto(ajustes.aTexto()))
        assertTrue(Ajustes.deTexto("{}").enlace.icono)
        assertEquals(2f, Ajustes.deTexto("""{"enlace":{"lado":-1}}""").enlace.lado)
        val edicion = EdicionEnlace(primera, zona, ajuste = ajustes.enlace)
        val ida = pagina.guardarEnlace(edicion, edicion.enlace(otra, vuelta.copy(ancho = 4f, alto = 4f)))!!
        assertFalse(ida.icono)
        assertTrue(ida.enlace.iconoVuelta)
        pagina.hoja!!.consolidar()
        val reabierta = almacenDePrueba(carpeta.root)
        assertEquals(ida.enlace, Conexiones(reabierta.biblioteca).vueltas(otra).single().enlace)
        val antiguo = JSONObject(pagina.objetos.single().json)
        listOf("icono", "iconoVuelta", "grosor").forEach { antiguo.remove(it) }
        val antes = Objeto(antiguo.toString()).referencia!!.enlace
        assertFalse(antes.icono || antes.iconoVuelta)
        assertEquals(2f, antes.grosor)
    }

    @Test fun corregirCadaBordeYMoverDesdeElCentroSinCambiarDeTamano() {
        val z = pagina.hoja!!.zona
        val ajuste = AjusteEnlace(icono = false)
        val original = Recuadro.entre(100f, 200f, 400f, 360f)
        fun editar(x: Float, y: Float, dx: Float, dy: Float): Recuadro {
            val gesto = ZonaEnlace(z, x, y, 12f, ajuste, original)
            gesto.incluir(x + dx, y + dy)
            return gesto.marco()
        }
        assertEquals(Recuadro.entre(100f, 200f, 300f, 360f), editar(400f, 280f, -100f, 40f))
        assertEquals(Recuadro.entre(125f, 200f, 400f, 360f), editar(100f, 280f, 25f, 0f))
        assertEquals(Recuadro.entre(100f, 225f, 400f, 360f), editar(250f, 200f, 0f, 25f))
        assertEquals(Recuadro.entre(100f, 200f, 400f, 320f), editar(250f, 360f, 30f, -40f))
        assertEquals(original.copy(centroX = 260f, centroY = 300f), editar(250f, 280f, 10f, 20f))
        assertEquals(6f, editar(100f, 280f, 500f, 0f).ancho)
    }

    @Test fun dosConfirmacionesConDesplazamientoHastaLaTerceraHojaYRegresoAlMismoDestino() {
        val segundaB = almacen.crearPagina(b).id
        val terceraB = almacen.crearPagina(b).id
        val biblio = almacen.biblioteca
        pagina.conexiones = Conexiones(biblio)
        pagina.herramienta = Herramienta.ENLACE
        pagina.ajustes = Ajustes(enlace = AjusteEnlace(lado = 2f))
        pincelDe(pagina).apply { bajar(444f, 777f); levantar() }
        assertEquals(2f, pagina.propuestaEnlace!!.marco.ancho)
        assertNull(pagina.edicionEnlace)
        pagina.confirmarOrigen()
        val edicion = pagina.edicionEnlace!!
        edicion.elegir(edicion.primeraHoja(biblio.paginasDe(b), null)!!)
        val visor = Pagina().apply {
            origenExcluido = primera
            herramienta = Herramienta.ENLACE
            ajustes = Ajustes(enlace = edicion.vuelta)
            mostrar(hoja(otra), biblio.tiraDestino(otra, false))
        }
        assertEquals(listOf(otra, segundaB, terceraB), visor.tira.hojas.map { it.id })
        visor.cargar(hoja(terceraB))
        visor.activar(visor.cargadas.getValue(terceraB))
        val pincel = pincelDe(visor)
        pincel.bajar(444f, 888f)
        pincel.levantar()
        assertTrue(pagina.objetos.isEmpty() && visor.objetos.isEmpty())
        assertTrue(pagina.conexiones.sugerencias(a).isEmpty())
        assertNull(visor.edicionEnlace)
        pincel.bajar(560f, 802f)
        pincel.levantar()
        val ida = pagina.confirmarDestino(edicion, visor.propuestaEnlace!!)!!
        assertNull(pagina.confirmarDestino(edicion, visor.propuestaEnlace!!))
        assertNull(pagina.propuestaEnlace)
        assertNull(pagina.edicionEnlace)
        assertEquals(terceraB, ida.hasta.paginaId)
        assertEquals(Recuadro(560f, 802f, 2f, 2f), ida.enlace.vuelta)
        assertEquals(1, pagina.objetos.size)
        pagina.hoja!!.consolidar()
        val reabierta = almacenDePrueba(carpeta.root).biblioteca
        val ultimo = Conexiones(reabierta).sugerencias(a).single().ultima.enlace.destino
        assertEquals(terceraB, EdicionEnlace(primera, zona).primeraHoja(reabierta.paginasDe(b), ultimo)?.id)
        assertEquals(primera, Conexiones(reabierta).vueltas(terceraB).single().hasta.paginaId)
        assertTrue(almacen.leerPagina(terceraB).objetos.isEmpty())
    }

    @Test fun cancelarOApuntarALaMismaHojaNoDejaRastros() {
        pagina.herramienta = Herramienta.ENLACE
        val pincel = pincelDe(pagina)
        pincel.bajar(300f, 600f)
        pincel.levantar()
        val pendiente = pagina.propuestaEnlace!!
        pincel.bajar(100f, 200f)
        pincel.cancelar()
        assertEquals(pendiente, pagina.propuestaEnlace)
        pagina.herramienta = Herramienta.LAPIZ
        assertNull(pagina.propuestaEnlace)
        pagina.origenExcluido = primera
        pagina.herramienta = Herramienta.ENLACE
        pincel.bajar(200f, 200f)
        pincel.levantar()
        assertNull(pagina.propuestaEnlace)
        assertTrue(pagina.objetos.isEmpty() && pagina.trazos.isEmpty())
    }

    @Test fun ajustesDeLaVersionAnteriorYCorreccionDelEstiloAntesDeConfirmar() {
        val anterior = Ajustes.deTexto("""{"enlace":{"icono":false,"lado":4,"grosor":2}}""")
        assertEquals(BordeEnlace.PUNTOS, anterior.enlace.borde)
        assertEquals(0.75f, anterior.enlace.grosor)
        assertEquals(4f, anterior.enlace.lado)
        pagina.ajustes = anterior
        pagina.herramienta = Herramienta.ENLACE
        val pincel = pincelDe(pagina)
        pincel.bajar(200f, 500f)
        pincel.mover(450f, 760f)
        pincel.levantar()
        val ajustado = anterior.enlace.copy(borde = BordeEnlace.NINGUNO, ladoMarca = 2f)
        pagina.actualizarPropuesta(ajustado)
        assertEquals(Recuadro.entre(200f, 500f, 450f, 760f), pagina.propuestaEnlace!!.marco)
        pagina.confirmarOrigen()
        assertEquals(ajustado, pagina.edicionEnlace!!.ajuste)
        assertTrue(pagina.objetos.isEmpty())
    }

    @Test fun elegirElUltimoDestinoPorParejaRespetaElOrdenDeLasHojas() {
        val dos = almacen.crearPagina(b).id
        val tres = almacen.crearPagina(b).id
        val otras = almacen.crearCuaderno("Otro").id
        val distinta = almacen.crearPagina(otras).id
        val biblio = almacen.biblioteca
        val referencias = listOf(dos, tres, distinta).mapIndexed { i, id ->
            Objeto("enlace-$i", "2026-12-27T11:00:0${i}Z", zona, EnlaceInterno(id, vuelta)).referencia!!
        }
        val red = Conexiones(biblio).cambiar(primera, referencias)
        val ultima = red.sugerencias(a).first { it.cuaderno.id == b }.ultima.enlace.destino
        val nueva = EdicionEnlace(segunda, zona)
        assertEquals(tres, nueva.primeraHoja(biblio.paginasDe(b), ultima)?.id)
        assertEquals(segunda, EdicionEnlace(primera, zona).primeraHoja(biblio.paginasDe(a), primera)?.id)
    }

    @Test fun estilosPersistenEnAmbosExtremosYLaZonaInvisibleSoloExportaLaFlecha() {
        for (borde in BordeEnlace.entries) {
            val ajuste = AjusteEnlace(false, 2f, 0.25f, 0xFF9B4352.toInt(), borde, 2f)
            val preferencias = Ajustes(enlace = ajuste, ladoLector = 2f)
            assertEquals(preferencias, Ajustes.deTexto(preferencias.aTexto()))
            val edicion = EdicionEnlace(primera, zona, ajuste = ajuste)
            edicion.vuelta = ajuste
            val enlace = edicion.enlace(otra, vuelta)
            val objeto = Objeto("ejemplo", FECHA, zona, enlace)
            assertEquals(enlace, objeto.referencia!!.enlace)
            val red = pagina.conexiones.cambiar(primera, listOf(objeto.referencia))
            assertEquals(ajuste.color, red.vueltas(otra).single().enlace.color)
            val piezas = marcaEnlace(zona, enlace)
            assertEquals(2, piezas.filterIsInstance<Pieza.Formas>().size)
            assertEquals(borde == BordeEnlace.PUNTOS, piezas.any { it is Pieza.Puntos })
            assertEquals(borde == BordeEnlace.LINEA, piezas.any { it is Pieza.Lineas })
            if (borde == BordeEnlace.NINGUNO) assertEquals(2, piezas.size)
        }
    }

    @Test fun miniDelLectorMantieneLaCitaElPasajeYLasMedidasAlDesplegar() {
        val cita = Enlace("pasaje", "libro", "Texto de la cita", completa = true)
        pagina.ajustes = Ajustes.deTexto(Ajustes(ladoLector = 1f).aTexto())
        pagina.agregarObjeto(Objeto("lector", FECHA, zona, cita))
        pagina.cambiarForma(pagina.objetos.single())
        val mini = pagina.objetos.single()
        assertEquals(1f, mini.marco!!.ancho)
        assertEquals(1f, mini.marco.alto)
        assertTrue((mini.contenido as Enlace).esCuadro)
        assertEquals(mini, pagina.objetos.en(mini.marco.centroX + 10f, mini.marco.centroY, 1f))
        pagina.hoja!!.consolidar()
        assertEquals("pasaje", almacen.enlacesDe(a).single().enlaceId)
        assertTrue(almacen.enlacesDe(a).single().cuadro)
        val recargado = almacenDePrueba(carpeta.root).leerPagina(primera).objetos.single()
        assertEquals(mini.marco, recargado.marco)
        assertEquals(mini.contenido, recargado.contenido)
        val reducida = recargado.enOtraHoja(2000f, hoja(segunda), Punto(420f, 310f))
        assertEquals(1f, reducida.marco!!.ancho)
        assertTrue((reducida.contenido as Enlace).esCuadro)
        pagina.cambiarForma(mini)
        assertEquals(cita, pagina.objetos.single().contenido)
        assertEquals(zona, pagina.objetos.single().marco)
    }

    @Test fun seEmpiezaEnLaCarpetaDelCuadernoYDespuesEnElHistorial() {
        val curso = almacen.crearCarpeta("Curso").id
        almacen.mover(mapOf(a to curso))
        val biblio = almacen.biblioteca
        pagina.conexiones = Conexiones(biblio)
        val edicion = EdicionEnlace(primera, zona)
        assertFalse(edicion.mostrarHistorial(pagina.conexiones.sugerencias(a)))
        assertEquals(curso, edicion.carpetaActual(biblio, a))
        unir()
        assertTrue(edicion.mostrarHistorial(pagina.conexiones.sugerencias(a)))
        edicion.explorar(curso)
        assertFalse(edicion.mostrarHistorial(pagina.conexiones.sugerencias(a)))
        assertEquals(curso, edicion.carpetaActual(biblio, a))
        edicion.explorar(null)
        assertNull(edicion.carpetaActual(biblio, a))
    }

    @Test fun moverDesdeElDestinoConservaUnSoloEnlaceInclusoTrasReabrir() {
        val ida = unir()
        pagina.hoja!!.consolidar()
        val regreso = pagina.conexiones.vueltas(otra).single()
        val movida = vuelta.copy(centroX = 452f, centroY = 823f)
        assertEquals(movida, almacen.moverVuelta(regreso, movida)!!.single().enlace.vuelta)
        assertNull(almacen.moverVuelta(regreso, vuelta))
        val reabierta = almacenDePrueba(carpeta.root)
        val nueva = Conexiones(reabierta.biblioteca).vueltas(otra).single()
        assertEquals(ida.desde, nueva.hasta)
        assertEquals(movida, nueva.marco)
        assertEquals(zona, reabierta.leerPagina(primera).objetos.single().marco)
        assertTrue(reabierta.leerPagina(otra).objetos.isEmpty())
        val ruta = RutaEnlaces()
        ruta.llegar(ida)
        ruta.llegar(nueva)
        assertNull(ruta.ultimo)
    }

    @Test fun moverLaVueltaEnElMismoCuadernoConservaDeshacer() {
        unir(segunda)
        val original = pagina.hoja!!
        pagina.llegar(hoja(segunda))
        val regreso = pagina.conexiones.vueltas(segunda).single()
        val movida = vuelta.copy(centroX = 152f)
        assertTrue(pagina.moverVuelta(original, regreso, movida))
        assertEquals(movida, pagina.conexiones.vueltas(segunda).single().marco)
        pagina.saltar(original)
        pagina.deshacer()
        assertEquals(vuelta, pagina.conexiones.vueltas(segunda).single().marco)
    }

    @Test fun lasMarcasDeVueltaDejanSitioALasAnterioresInclusoConMargenes() {
        val limites = Limites(-200f, -90f, 1000f, 1400f)
        val anteriores = mutableListOf<Recuadro>()
        repeat(30) {
            val nueva = proponerVuelta(limites, anteriores)
            assertTrue(nueva.esquinas().all { p -> limites.contiene(p.x, p.y) })
            assertFalse(anteriores.any { r -> r.holgado(18f).contiene(nueva.centroX, nueva.centroY) })
            anteriores += nueva
        }
    }

    @Test fun losEnlacesDeNotasYDelLectorNuncaSeConfunden() {
        unir()
        pagina.agregarObjeto(Objeto("lector", FECHA, vuelta, Enlace("cita", "libro", "ejemplo")))
        pagina.hoja!!.consolidar()
        assertEquals(listOf("cita"), almacen.enlacesDe(a).map { it.enlaceId })
        assertEquals(1, pagina.conexiones.de(pagina.hoja!!).size)
        val json = JSONObject(pagina.objetos.first().json)
        assertFalse(json.has("libroId"))
        assertNull(Objeto(json.put("destino", "https://ejemplo.org").toString()).contenido)
        assertNull(Objeto(json.put("destino", otra).put("libroId", "libro").toString()).contenido)
        val antes = almacen.biblioteca
        assertEquals(antes, Formato.leerBiblioteca(Formato.biblioteca(antes, "tablet")).biblioteca)
    }

    @Test fun unaCopiaConIdsNuevosEnlazaLasHojasDeLaCopia() {
        unir()
        pagina.hoja!!.consolidar()
        val antes = almacen.biblioteca
        fun de(id: String) = Biblioteca(cuadernos = mapOf(id to antes.cuadernos.getValue(id)), paginas = antes.paginas.filterValues { it.cuadernoId == id })
        val copia = almacen.incorporarCopia("De ayer", emptyMap(), listOf(de(a), de(b))) { almacen.paginaLista(it.id)?.datos }
        val nuevo = copia.paginas.single { it.enlaces.isNotEmpty() }
        val destino = nuevo.enlaces.single().enlace.destino
        assertNotEquals(otra, destino)
        assertTrue(copia.paginas.any { it.id == destino })
        assertEquals(destino, almacen.leerPagina(nuevo.id).objetos.single().referencia!!.enlace.destino)
        assertEquals(nuevo.id, Conexiones(almacen.biblioteca).vueltas(destino).single().hasta.paginaId)
        assertEquals(1, Conexiones(almacen.biblioteca).vueltas(otra).size)
    }

    @Test fun losCambiosEnMemoriaSobrevivenALaDescargaDeLaHojaMientrasLlegaElGuardado() {
        val ida = unir(segunda)
        pagina.llegar(hoja(segunda))
        pagina.descargar(pagina.cargadas.getValue(primera))
        assertEquals(ida.desde, pagina.conexiones.de(pagina.hoja!!).single().hasta)
        almacen.renombrarCuaderno(a, "Matemáticas")
        val red = pagina.conexiones.actualizar(almacen.biblioteca)
        assertEquals(ida.desde, red.vueltas(segunda).single().hasta)
        assertEquals("Matemáticas · pág. 1", red.biblioteca.nombrePagina(primera))
    }

    @Test fun laZonaDeVueltaSeRecuperaInclusoSiSoloSeAlcanzoAGuardarElDiario() {
        unir()
        val recuperada = almacenDePrueba(carpeta.root)
        val regreso = Conexiones(recuperada.biblioteca).vueltas(otra).single()
        assertEquals(vuelta, regreso.marco)
        assertEquals(primera, regreso.hasta.paginaId)
    }

    @Test fun elegirOtraPaginaNoArrastraLaMarcaAnterior() {
        val edicion = EdicionEnlace(primera, zona)
        edicion.elegir(almacen.biblioteca.paginas.getValue(segunda))
        edicion.marca = vuelta
        edicion.elegir(almacen.biblioteca.paginas.getValue(otra))
        assertEquals(b, edicion.cuaderno)
        assertEquals(otra, edicion.destino)
        assertNull(edicion.marca)
    }
}
