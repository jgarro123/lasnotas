package io.github.jgarro123.lasnotas.sincronizacion

import java.io.File
import java.io.IOException

/** Un archivo que ya está en Drive. [ruta] es su nombre lógico, no el que se ve en la carpeta. */
data class ArchivoRemoto(val id: String, val ruta: String, val huella: String)

/** Falló un archivo; los demás pueden continuar. */
open class ErrorRemoto(mensaje: String) : IOException(mensaje)

/** Nada más va a funcionar por ahora: se corta el ciclo y se reintenta después. */
class RemotoNoDisponible(val motivo: Motivo) : IOException(motivo.mensaje) {
    enum class Motivo(val mensaje: String) {
        SIN_CONEXION("Sin conexión. Tus notas siguen guardadas en la tableta."),
        SESION("Vuelve a conectar tu cuenta de Google."),
        SIN_ESPACIO("No queda espacio en tu Google Drive."),
        OCUPADO("Google Drive está ocupado. Se reintentará solo."),
        CONFIGURACION("Falta configurar la app en Google Cloud."),
    }
}

/**
 * Lo mínimo que se necesita de Drive. No ofrece borrar a propósito: nada de lo que hace la
 * sincronización puede eliminar una nota remota.
 */
interface AlmacenRemoto {
    /** Identificador estable de la cuenta conectada. */
    fun cuenta(): String

    /** Todos los archivos de la app que no están en la papelera de Drive. */
    fun listar(): List<ArchivoRemoto>

    fun leer(id: String): ByteArray

    /** Como [leer], pero directo a un archivo: un PDF importado puede no caber en la memoria. */
    fun bajar(id: String, destino: File)

    /** Identificadores nuevos (files.generateIds). Permiten repetir una subida sin duplicarla. */
    fun reservarIds(cantidad: Int): List<String>

    /** Crea el archivo con ese id o, si ya existe, reemplaza su contenido. [nombre] es el que se ve en Drive. */
    fun guardar(id: String, ruta: String, nombre: String, datos: ByteArray): ArchivoRemoto

    /** Como [guardar], sin cargar el archivo en la memoria. */
    fun guardar(id: String, ruta: String, nombre: String, archivo: File): ArchivoRemoto
}
