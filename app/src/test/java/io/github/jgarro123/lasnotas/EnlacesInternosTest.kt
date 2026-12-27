package io.github.jgarro123.lasnotas

import io.github.jgarro123.lasnotas.almacen.AlmacenNotas
import io.github.jgarro123.lasnotas.almacen.Biblioteca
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

    @Test fun elPincelMarcaUnaZonaSinTintaYUnToquePequenoNoSaleDeLaHoja() {
        pagina.ajustes = Ajustes(enlace = AjusteEnlace(icono = false))
        val pincel = PincelEnlace(object : Mesa {
            override val pagina = this@EnlacesInternosTest.pagina
            override val dp = 1f
            override fun redibujar() = Unit
            override fun redibujarTrazos() = Unit
        })
        pagina.herramienta = Herramienta.ENLACE
        pincel.bajar(40f, 90f)
        pincel.cancelar()
        pincel.levantar()
        assertNull(pagina.edicionEnlace)
        pagina.apoyado()
        pincel.bajar(800f, 500f)
        pincel.mover(300f, 100f)
        pincel.mover(799f, 499f)
        pincel.levantar()
        assertNull(pagina.edicionEnlace)
        pagina.levantado()
        assertEquals(Recuadro.entre(300f, 100f, 800f, 500f), pagina.edicionEnlace!!.marco)
        pincel.bajar(1f, 1f)
        pincel.levantar()
        assertEquals(Recuadro(18f, 18f, 36f, 36f), pagina.edicionEnlace!!.marco)
        assertTrue(pagina.trazos.isEmpty())
        assertTrue(pagina.objetos.isEmpty())
        assertNull(pagina.guardarEnlace(pagina.edicionEnlace!!, EnlaceInterno(primera, vuelta)))
        unir()
        pagina.edicionEnlace = null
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
        assertEquals(4f, Ajustes.deTexto("""{"enlace":{"lado":-1}}""").enlace.lado)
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
