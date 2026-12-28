package io.github.jgarro123.lasnotas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Reglas de docs/rendimiento.md que el PC no puede medir, pero sí leer en el código. Si una falla, no la
 * quites sin más: lee allí por qué existe, y qué hay que medir en la tablet antes de cambiarla.
 */
class ReglasLapizTest {
    private val carpeta = File("src/main/java/io/github/jgarro123/lasnotas")

    private fun codigo(archivo: String) = File(carpeta, archivo).readText().replace("\r\n", "\n").sinComentarios()

    private fun String.sinComentarios() = replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "").replace(Regex("(?m)(^|\\s)//.*$"), "")

    /** El cuerpo de una función de clase o de archivo: hasta la llave que cierra con su misma sangría. */
    private fun funcion(archivo: String, nombre: String): String {
        val texto = codigo(archivo)
        val inicio = Regex("(?m)^( *)[^\\n]*\\bfun $nombre\\(").find(texto) ?: error("No está $nombre en $archivo: actualiza esta prueba")
        val fin = texto.indexOf("\n${inicio.groupValues[1]}}\n", inicio.range.first)
        check(fin > 0) { "No se encuentra el final de $nombre" }
        return texto.substring(inicio.range.first, fin)
    }

    /**
     * Cada punto solo se anota, se predice y se entrega a la tinta. Todo lo que se añada aquí se repite
     * cientos de veces por segundo.
     */
    @Test fun moverElLapizNoHaceNadaMas() {
        val rama = funcion("LienzoView.kt", "alMover").substringAfter("actual != null ->").substringBefore("else -> enUso")
        assertEquals(
            """
            for (h in 0 until evento.historySize) pagina.medidor.punto(tiempoMs(evento, h))
            pagina.medidor.punto(tiempoMs(evento))
            val prediccion = predictor.predict()
            val sirve = prediccion != null && prediccion.findPointerIndex(puntero) >= 0
            trazoEnCurso.addToStroke(evento, puntero, actual, if (sirve) prediccion else null)
            prediccion?.recycle()
            """.trimIndent(),
            rama.trim().removePrefix("{").removeSuffix("}").trim().lines().joinToString("\n") { it.trim() },
        )
    }

    @Test fun cadaToqueLlegaAlLienzoSinRodeos() {
        val toque = funcion("LienzoView.kt", "onTouchEvent")
        val llamadas = Regex("\\b([a-zA-Z]+)\\(").findAll(toque).map { it.groupValues[1] }.toSet()
        val conocidas = setOf(
            "onTouchEvent", "if", "when", "esDeOtroDispositivo", "marcar", "record", "esLaMano", "alTocar", "alBajar", "alMover",
            "alLevantar", "cancelar", "alSoltar",
            "seguirComoLapiz", // solo si un lápiz que dice ser borrador está escribiendo
        )
        assertEquals(emptySet<String>(), llamadas - conocidas)
        assertTrue("if (puntaEscribe) return seguirComoLapiz(evento)" in toque)
    }

    @Test fun elBordeSePreparaConLaPuntaYSeLiberaSinIntervenirEnLosPuntosDeTinta() {
        val flotar = funcion("LienzoView.kt", "onHoverEvent")
        val filtro = flotar.substringBefore("bordeLapiz.flotar(")
        assertTrue("TOOL_TYPE_STYLUS" in filtro && "TOOL_TYPE_ERASER" in filtro && filtro != flotar)
        assertTrue("ACTION_HOVER_EXIT" in filtro && "bordeLapiz.salir(" in filtro)
        assertTrue("bordeLapiz.bajar(esLapiz," in funcion("LienzoView.kt", "alBajar"))
        assertFalse("bordeLapiz" in funcion("LienzoView.kt", "alMover"))
        assertTrue("bordeLapiz.levantar(" in funcion("LienzoView.kt", "alLevantar"))
        assertTrue("bordeLapiz.levantar(cancelado = true" in funcion("LienzoView.kt", "cancelar"))
        for (nombre in listOf("onDetachedFromWindow", "onWindowFocusChanged", "onSizeChanged")) {
            assertTrue(nombre, "bordeLapiz.reiniciar()" in funcion("LienzoView.kt", nombre))
        }
        assertTrue("pagina.atrasEnHoja(" in funcion("Interfaz.kt", "Barra"))
    }

    /** Lo que lee `revision` se redibuja con cada trazo. Solo pueden hacerlo paneles que no se ven al escribir. */
    @Test fun laInterfazNoSeRehaceConCadaTrazo() {
        val lectores = carpeta.walk().filter { it.extension == "kt" && "pagina.revision" in it.readText().sinComentarios() }.map { it.name }.toSet()
        // ImagenesLienzo no es de Compose: solo la compara al dibujar.
        assertEquals(setOf("BarraObjetos.kt", "ImagenesLienzo.kt", "Opciones.kt", "Paneles.kt"), lectores)
        assertTrue("if (pagina.nuevoTexto || pagina.editandoTexto) key(pagina.revision)" in funcion("BarraObjetos.kt", "DialogosObjetos"))
    }

    /** Un cursor del tamaño del lienzo hacía redibujar la página entera mientras el lápiz flotaba. */
    @Test fun elCursorOcupaSoloSuCirculo() {
        assertEquals(24, ladoCursor(radio = 10f, borde = 2f))
        assertTrue("setMeasuredDimension(lado, lado)" in codigo("CursorLapiz.kt"))
        assertFalse(Regex("invalidate\\(|redibujar").containsMatchIn(funcion("LienzoView.kt", "onHoverEvent")))
    }

    /**
     * Qué bloques se ven lo decide Android con la caja de cada uno. Si lo decidiera la app al dibujar, al arrastrar o
     * ampliar podría ir por detrás y faltaría tinta: todos se entregan siempre.
     */
    @Test fun todosLosBloquesSeEntreganAlDibujar() {
        val capa = codigo("CapaHoja.kt")
        assertTrue("for (bloque in bloques) canvas.drawRenderNode(bloque.nodo)" in capa)
        assertTrue("clipToBounds = caja != null" in capa)
    }

    /** Cambiar de hoja al apoyar el lápiz no lee el disco, no redibuja y no avisa a la interfaz hasta levantarlo. */
    @Test fun apoyarElLapizEnOtraHojaNoCuestaNada() {
        for (nombre in listOf("apoyarEn", "cambiarActiva")) {
            assertFalse(nombre, Regex("invalidate\\(|redibujar|encargar|aclarar\\(|congelar|alVer").containsMatchIn(funcion("LienzoView.kt", nombre)))
        }
        assertTrue("if (!tocando) avisarHoja()" in funcion("Pagina.kt", "activar"))
    }

    /** Una sola función decide con qué se borra. Nada más puede mirar el botón o la punta para elegir herramienta. */
    @Test fun nadieBorraSinPasarPorElFiltro() {
        val bajar = funcion("LienzoView.kt", "alBajar")
        assertTrue("creida = filtro.creer(senal, evento.eventTime)" in bajar)
        assertTrue("enUso = utensilios[usada]" in bajar)
        assertEquals(1, Regex("enUso = utensilios").findAll(codigo("LienzoView.kt")).count())
        val lectores = carpeta.walk().filter { it.extension == "kt" && "TOOL_TYPE_ERASER" in it.readText().sinComentarios() }.map { it.name }.toSet()
        // La prueba de botones solo lo cuenta, en su propia ventana.
        assertEquals(setOf("LienzoView.kt", "PruebaBotones.kt"), lectores)
    }

    /**
     * Android puede vaciar un RenderNode que no se está viendo, y dibujarlo vacío no da error: simplemente falta lo que
     * había. Quien guarde uno tiene que comprobarlo antes de usarlo.
     */
    @Test fun loGrabadoSeCompruebaAntesDeDibujarlo() {
        val usan = carpeta.walk().filter { it.extension == "kt" }.map { it.name to it.readText().sinComentarios() }.filter { "drawRenderNode" in it.second }.toList()
        assertTrue(usan.isNotEmpty())
        for ((archivo, texto) in usan) assertTrue(archivo, "hasDisplayList()" in texto)
    }

    /**
     * Repintar el lienzo repite todos los trazos de la hoja: con una imagen elegida, sus controles se quedan hasta
     * levantar el lápiz. Buscar qué hay bajo el dedo solo mira las imágenes y los textos.
     */
    @Test fun conAlgoElegidoApoyarElLapizTampocoRepinta() {
        val bajar = funcion("LienzoView.kt", "alBajar")
        assertFalse(Regex("invalidate\\(|redibujar|soltarElegido\\(").containsMatchIn(bajar))
        assertTrue("pagina.alLevantar(::soltarElegido)" in bajar)
        assertTrue(bajar.indexOf("apoyarEn(") < bajar.indexOf("pagina.alLevantar(")) // antes de apoyarlo se haría en el momento
        assertTrue("if (pagina.tocando && elegidoConDedo)" in codigo("LienzoView.kt"))
        assertFalse("trazos" in funcion("LienzoView.kt", "elegirEn"))
        // Esconder las opciones también repinta lo que hay debajo.
        val tocar = codigo("MainActivity.kt").substringAfter("lienzo.alTocar = {").substringBefore("lienzo.alSoltar")
        val esconden = tocar.lines().filter { "tocando" in it || "visibility" in it }.map { it.trim() }
        assertEquals(
            listOf(
                "if (pagina.abierto != null) panel.visibility = View.INVISIBLE",
                "if (opciones.height > 0 && !lienzo.siguenALaVista(evento)) opciones.tocando = true",
            ),
            esconden,
        )
        assertTrue("elegidoConDedo && evento.getToolType(0) != MotionEvent.TOOL_TYPE_FINGER" in codigo("LienzoView.kt"))
    }

    /** Si no, frenar la hoja sobre un texto elegido contaría como segundo toque y abriría el teclado. */
    @Test fun frenarLaHojaNoTocaLoElegido() {
        assertTrue("tomaObjeto = !deslizaba && agarraElDedo(evento, i)" in funcion("LienzoView.kt", "alBajar"))
        assertTrue("if (!frenaba) elegirEn(x, y)" in codigo("LienzoView.kt"))
    }

    /** Una punta sobre el cuadrito ya elegido lo mueve incluso si se estaba escribiendo. */
    @Test fun laPuntaRecogeElCuadritoAntesDeEmpezarLaTinta() {
        val bajar = funcion("LienzoView.kt", "alBajar")
        val recoger = bajar.indexOf("tomaObjeto = objetos.agarraCuadrito(")
        val colocar = bajar.indexOf("pagina.colocandoCuadrito != null || tomaObjeto -> Herramienta.OBJETOS")
        assertTrue(recoger >= 0 && colocar > recoger && colocar < bajar.indexOf("enUso = utensilios[usada]"))
        assertTrue("elegidoConDedo && !tomaObjeto" in bajar)
        assertTrue("pagina.colocandoCuadrito != null" in funcion("LienzoView.kt", "elegirEn").substringBefore("sitio.hojaEn"))
    }

    @Test fun laBarraDeImagenUsaLasAccionesYRespetaElCandado() {
        val barra = funcion("Opciones.kt", "OpcionesObjetos")
        val imagen = barra.substringAfter("if (elegido.contenido is Imagen) {", "").substringBefore("\n        }")
        val acciones = mapOf(
            "Candado" to "alternarBloqueo()", "Copiar" to "copiar()",
            "Cortar" to "copiar(cortar = true)", "Duplicar" to "duplicar()", "Pegar" to "pegar()",
        )
        for ((icono, accion) in acciones) {
            val boton = imagen.lines().single { "Iconos.$icono," in it }
            assertTrue(icono, "imagenes.$accion" in boton)
            if (icono == "Cortar") assertTrue("activa = !elegido.bloqueado" in boton)
        }
        assertTrue("\"Desbloquear\"" in imagen && "\"Bloquear\"" in imagen)
        for (icono in listOf("AlFrente", "Borrar")) {
            assertTrue(barra.lines().any { "Iconos.$icono," in it && "activo = !elegido.bloqueado" in it })
        }
    }

    @Test fun alPegarImagenSeAdmiteLaPuntaYElDedoSinActivarEnlaces() {
        val bajar = funcion("LienzoView.kt", "alBajar")
        assertTrue("pagina.imagenes.esperando -> Herramienta.OBJETOS" in bajar.substringBefore("enUso = utensilios"))
        assertTrue("pagina.imagenes.pegar(punto)" in funcion("LienzoView.kt", "pegarEn"))
        assertTrue("pagina.imagenes.esperando" in funcion("LienzoView.kt", "elegirEn").substringBefore("sitio.hojaEn"))
    }

    /** Un punto sobre una «i» no puede sacar de la hoja: los enlaces solo los sigue un dedo, y no justo después del lápiz. */
    @Test fun elLapizNuncaSigueUnEnlace() {
        val lienzo = codigo("LienzoView.kt")
        assertEquals(1, Regex("alSeguirEnlace\\(").findAll(lienzo).count())
        assertTrue("if (!gestos.lapizCerca(SystemClock.uptimeMillis(), CALMA_ENLACE)) alSeguirEnlace(enlace)" in funcion("LienzoView.kt", "elegirEn"))
        // Solo se llega ahí desde los gestos, que no ven al lápiz.
        assertEquals(2, Regex("(?<!fun )elegirEn\\(").findAll(lienzo).count())
        assertFalse("seguirEnlace" in codigo("Objetos.kt"))
        assertFalse("Runnable" in funcion("LienzoView.kt", "alBajar"))
        assertTrue("if (!tomaObjeto) return esperarSostenido()" in funcion("LienzoView.kt", "alBajar"))
    }

    /** Las cuentas del medidor no se hacen mientras se escribe. */
    @Test fun elPanelDelMedidorEsperaALaPausa() {
        val panel = funcion("Interfaz.kt", "PanelMedidor")
        assertTrue(panel.indexOf("Escritura.quieta") in 0 until panel.indexOf("lectura = pagina.medidor.leer()"))
    }
}
