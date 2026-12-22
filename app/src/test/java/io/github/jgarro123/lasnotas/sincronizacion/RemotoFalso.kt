package io.github.jgarro123.lasnotas.sincronizacion

import io.github.jgarro123.lasnotas.almacen.huella
import java.io.File

/** Un Drive en memoria al que se le pueden provocar fallos. */
class RemotoFalso(var cuentaActual: String = "cuenta") : AlmacenRemoto {
    private class Archivo(val ruta: String, var datos: ByteArray, var enPapelera: Boolean = false)

    private val archivos = LinkedHashMap<String, Archivo>()
    private var siguiente = 0
    val subidas = ArrayList<String>()

    /** Se llama antes de cada subida; puede lanzar un error. */
    var antesDeGuardar: (ruta: String) -> Unit = {}

    /** Se llama después: simula una respuesta que se pierde por el camino. */
    var despuesDeGuardar: (ruta: String) -> Unit = {}
    var antesDeLeer: (ruta: String) -> Unit = {}

    override fun cuenta() = cuentaActual
    override fun listar() = archivos.filter { !it.value.enPapelera }.map { (id, a) -> ArchivoRemoto(id, a.ruta, huella(a.datos)) }
    override fun leer(id: String): ByteArray = archivos.getValue(id).let { antesDeLeer(it.ruta); it.datos }
    override fun bajar(id: String, destino: File) = destino.writeBytes(leer(id))
    override fun guardar(id: String, ruta: String, nombre: String, archivo: File) = guardar(id, ruta, nombre, archivo.readBytes())
    override fun reservarIds(cantidad: Int) = List(cantidad) { "drive-${siguiente++}" }

    override fun guardar(id: String, ruta: String, nombre: String, datos: ByteArray): ArchivoRemoto {
        antesDeGuardar(ruta)
        archivos[id]?.let { it.datos = datos } ?: archivos.put(id, Archivo(ruta, datos))
        subidas += ruta
        despuesDeGuardar(ruta)
        return ArchivoRemoto(id, ruta, huella(datos))
    }

    fun rutas() = listar().map { it.ruta }
    fun datos(ruta: String) = archivos.values.single { it.ruta == ruta && !it.enPapelera }.datos
    fun alterar(ruta: String, datos: ByteArray) { archivos.values.single { it.ruta == ruta }.datos = datos }
    fun tirar(ruta: String) { archivos.values.single { it.ruta == ruta && !it.enPapelera }.enPapelera = true }
}
