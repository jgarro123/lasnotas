package io.github.jgarro123.lasnotas

import android.annotation.SuppressLint
import android.app.Application
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.IntentCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException

/** Por dónde va una actualización que la persona ya aceptó. */
sealed interface FaseActualizar {
    /** [negado]: volvió de los ajustes sin darlo. */
    class Permiso(val negado: Boolean) : FaseActualizar
    data object Descargando : FaseActualizar

    /** El archivo está comprobado: falta guardar las notas antes de abrir el instalador. */
    class Descargada(val archivo: File) : FaseActualizar

    /** [confirmar] es la pantalla con la que Android pregunta; null mientras la prepara. */
    class Instalando(val confirmar: Intent?) : FaseActualizar {
        /** Ya se abrió: al girar la tableta no se abre otra vez sola. */
        var abierta = false
    }
    class Fallo(val texto: String) : FaseActualizar
}

/** El instalador de Android responde aquí, y de aquí pasa al [Actualizador] que esté abierto. */
class AvisosInstalador : BroadcastReceiver() {
    override fun onReceive(contexto: Context, aviso: Intent) {
        alRecibir?.invoke(aviso)
    }

    companion object {
        /** Solo se usa en el hilo de la interfaz. */
        var alRecibir: ((Intent) -> Unit)? = null
    }
}

/**
 * Busca versiones nuevas en GitHub y las instala: permiso, descarga, comprobación e instalador de Android.
 * Solo trabaja en la pantalla de cuadernos; al abrir una hoja se detiene.
 */
class Actualizador(app: Application) : AndroidViewModel(app) {
    private val carpeta = File(app.cacheDir, "actualizacion")
    private val preferencias = app.getSharedPreferences("actualizaciones", Context.MODE_PRIVATE)
    private val instalador = app.packageManager.packageInstaller
    private var consulta: Job? = null
    private var tarea: Job? = null
    private var alAbrir = true

    /** Lo que dejó una vez anterior. Se borra antes de descargar nada. */
    private val limpieza = viewModelScope.launch(Dispatchers.IO) {
        try {
            carpeta.deleteRecursively()
            instalador.mySessions.forEach { abandonar(it.sessionId) }
        } catch (e: Exception) {
            Log.w("Actualizador", "No se pudo limpiar lo anterior", e)
        }
    }

    @Volatile
    private var sesion: Int? = null

    /** La versión que se ofrece, o null. */
    var nueva by mutableStateOf<Actualizacion?>(null)
        private set
    var buscando by mutableStateOf(false)
        private set

    /** La respuesta a «Buscar actualizaciones». */
    var respuesta by mutableStateOf<String?>(null)
        private set
    var fase by mutableStateOf<FaseActualizar?>(null)
        private set
    var avance by mutableFloatStateOf(0f)
        private set

    init {
        AvisosInstalador.alRecibir = ::recibir
    }

    override fun onCleared() {
        AvisosInstalador.alRecibir = null
    }

    // --- Buscar ---

    /** Los cuadernos están a la vista: al abrir la app, al volver a ella o al cerrar una hoja. */
    fun alMostrar() {
        val ahora = System.currentTimeMillis()
        if (alAbrir) nueva = recordada(ahora)
        val esperabaPermiso = ahora - preferencias.getLong(PERMISO, 0) in 0 until VIDA_PERMISO
        olvidarPermiso()
        val pidiendo = fase is FaseActualizar.Permiso
        when {
            // Android puede cerrar la app al dar el permiso: por eso se anota, y no basta con la fase.
            nueva != null && (esperabaPermiso && (fase == null || pidiendo) || pidiendo && puedeInstalar()) ->
                if (puedeInstalar()) descargar() else fase = FaseActualizar.Permiso(negado = true)
            fase == null && tocaConsultar(ahora, preferencias.getLong(ULTIMA, 0), alAbrir) &&
                !hayQueEsperar(ahora, preferencias.getLong(ESPERAR, 0)) -> consultar(aMano = false)
        }
        alAbrir = false
    }

    /** Se abrió una hoja: nada de esto puede seguir mientras se escribe. */
    fun alEscribir() {
        consulta?.cancel()
        buscando = false
        cancelar()
    }

    fun buscar() {
        val ahora = System.currentTimeMillis()
        val hasta = preferencias.getLong(ESPERAR, 0)
        if (hayQueEsperar(ahora, hasta)) respuesta = textoDeConsulta(Consulta.Esperar(hasta), ahora)
        else consultar(aMano = true)
    }

    private fun consultar(aMano: Boolean) {
        consulta?.cancel()
        buscando = aMano
        respuesta = null
        consulta = viewModelScope.launch {
            val consultado = withContext(Dispatchers.IO) { consultarGitHub(BuildConfig.VERSION_NAME, System.currentTimeMillis()) }
            val ahora = System.currentTimeMillis()
            val resultado = consultado.consulta
            preferencias.edit().apply {
                if (resultado != Consulta.SinInternet) putLong(ULTIMA, ahora) // sin internet no se gastó ninguna
                consultado.texto?.let { putString(RESPUESTA, it) }
                if (resultado is Consulta.Esperar) putLong(ESPERAR, resultado.hasta)
                if (aMano) remove(POSPUESTA) // quien la busca quiere verla
            }.apply()
            // Con una instalación en marcha no se cambia la versión que se está instalando.
            if (fase == null) when (resultado) {
                is Consulta.Nueva -> nueva = resultado.actualizacion.takeUnless { pospuesta(it, ahora) }
                Consulta.AlDia, is Consulta.Incompleta -> nueva = null
                else -> Unit // sin respuesta sigue valiendo lo que se sabía
            }
            if (aMano) {
                buscando = false
                respuesta = textoDeConsulta(resultado, ahora)
            }
        }
    }

    /** Lo que GitHub dijo la última vez: así el aviso sale al abrir sin gastar otra consulta. */
    private fun recordada(ahora: Long): Actualizacion? = try {
        preferencias.getString(RESPUESTA, null)
            ?.let { elegirActualizacion(it, BuildConfig.VERSION_NAME) as? Consulta.Nueva }
            ?.actualizacion?.takeUnless { pospuesta(it, ahora) }
    } catch (_: JSONException) {
        null
    }

    private fun pospuesta(a: Actualizacion, ahora: Long) =
        estaPospuesta(a.version, preferencias.getString(POSPUESTA, null), preferencias.getLong(POSPUESTA_EN, 0), ahora)

    fun ahoraNo() {
        preferencias.edit().putString(POSPUESTA, nueva?.version).putLong(POSPUESTA_EN, System.currentTimeMillis()).apply()
        nueva = null
    }

    // --- Actualizar ---

    fun actualizar() {
        if (nueva == null || fase != null || BuildConfig.DEBUG) return
        if (puedeInstalar()) descargar() else fase = FaseActualizar.Permiso(negado = false)
    }

    /** Se van a abrir los ajustes: al volver se sigue solo. */
    fun esperarPermiso() = preferencias.edit().putLong(PERMISO, System.currentTimeMillis()).apply()

    private fun olvidarPermiso() = preferencias.edit().remove(PERMISO).apply()

    private fun puedeInstalar() = getApplication<Application>().packageManager.canRequestPackageInstalls()

    private fun descargar() {
        val pedida = nueva ?: return
        avance = 0f
        fase = FaseActualizar.Descargando
        trabajar {
            limpieza.join()
            val archivo = withContext(Dispatchers.IO) {
                val listo = descargarApk(
                    pedida, carpeta,
                    avance = { bajados ->
                        // De uno en uno por ciento, para no redibujar con cada trozo.
                        val nuevo = (bajados * 100 / pedida.tamano) / 100f
                        if (nuevo != avance) avance = nuevo
                    },
                    comprobar = { ensureActive() },
                )
                try {
                    comprobarFicha(fichaInstalada(), fichaDe(listo))
                } catch (e: FalloAlActualizar) {
                    listo.delete()
                    throw e
                }
                listo
            }
            fase = FaseActualizar.Descargada(archivo)
        }
    }

    /** Con las notas ya guardadas. */
    fun instalar(archivo: File) {
        if ((fase as? FaseActualizar.Descargada)?.archivo != archivo) return // se canceló mientras se guardaba
        fase = FaseActualizar.Instalando(null)
        trabajar { withContext(Dispatchers.IO) { entregar(archivo) } }
    }

    /** Le pasa el APK al instalador de Android, que responderá a [AvisosInstalador]. */
    private fun CoroutineScope.entregar(archivo: File) {
        val app = getApplication<Application>()
        val pedido = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(app.packageName)
            setSize(archivo.length())
            setInstallReason(PackageManager.INSTALL_REASON_USER)
        }
        val id = instalador.createSession(pedido)
        var entregada = false
        try {
            instalador.openSession(id).use { abierta ->
                abierta.openWrite("app", 0, archivo.length()).use { salida ->
                    archivo.inputStream().use { copiar(it, salida) { ensureActive() } }
                    abierta.fsync(salida)
                }
                ensureActive()
                sesion = id
                // Android tiene que poder añadir su respuesta: por eso es modificable, y solo llega a esta app.
                val modificable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                val respuesta = PendingIntent.getBroadcast(
                    app, id, Intent(app, AvisosInstalador::class.java), PendingIntent.FLAG_UPDATE_CURRENT or modificable,
                )
                abierta.commit(respuesta.intentSender)
                entregada = isActive // si se canceló justo ahora, se retira
            }
        } finally {
            if (!entregada) abandonar(id)
        }
    }

    private fun recibir(aviso: Intent) {
        if (sesion == null || fase !is FaseActualizar.Instalando || aviso.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1) != sesion) return
        when (val estado = aviso.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val pantalla = IntentCompat.getParcelableExtra(aviso, Intent.EXTRA_INTENT, Intent::class.java)
                if (pantalla != null) fase = FaseActualizar.Instalando(pantalla)
                else fallar("Android no pudo abrir su instalador. Vuelve a intentarlo.")
            }
            PackageInstaller.STATUS_SUCCESS -> terminar() // casi nunca se llega a ver: Android cierra la app
            else -> {
                Log.w("Actualizador", "El instalador respondió $estado: ${aviso.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
                sesion = null
                fase = textoDelInstalador(estado, aviso.hasExtra(SIN_VERIFICAR))?.let(FaseActualizar::Fallo)
            }
        }
    }

    /** Cierra lo que esté en marcha. La versión nueva se sigue ofreciendo. */
    fun cancelar() {
        tarea?.cancel()
        olvidarPermiso()
        terminar()
    }

    fun fallar(texto: String) {
        cancelar()
        fase = FaseActualizar.Fallo(texto)
    }

    private fun terminar() {
        sesion?.let(::abandonar)
        sesion = null
        fase = null
    }

    private fun abandonar(id: Int) = try {
        instalador.abandonSession(id)
    } catch (e: SecurityException) {
        Log.i("Actualizador", "La sesión $id ya había terminado", e)
        Unit
    }

    private fun trabajar(accion: suspend CoroutineScope.() -> Unit) {
        tarea?.cancel()
        tarea = viewModelScope.launch {
            try {
                accion()
            } catch (e: CancellationException) {
                throw e // quien canceló ya cambió la fase
            } catch (e: Exception) {
                Log.e("Actualizador", "No se pudo actualizar", e)
                ensureActive()
                sesion = null
                fase = FaseActualizar.Fallo(
                    when {
                        e is FalloAlActualizar -> e.message.orEmpty()
                        faltaEspacio(e) -> "No hay espacio suficiente. Libera algo de espacio y vuelve a intentarlo."
                        else -> "No se pudo preparar la instalación. Vuelve a intentarlo."
                    },
                )
            }
        }
    }

    // --- Firmas ---

    private fun fichaInstalada(): FichaApk {
        val app = getApplication<Application>()
        return app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_SIGNING_CERTIFICATES).aFicha()
    }

    /** Null si Android no puede leer el archivo como una app. */
    @Suppress("DEPRECATION")
    @SuppressLint("PackageManagerGetSignatures") // Android 10 solo lee la firma de un archivo si también se pide así
    private fun fichaDe(archivo: File): FichaApk? = getApplication<Application>().packageManager
        .getPackageArchiveInfo(archivo.path, PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES)
        ?.aFicha()

    @Suppress("DEPRECATION")
    private fun PackageInfo.aFicha(): FichaApk {
        val certificados = signingInfo?.apkContentsSigners ?: signatures
        return FichaApk(
            packageName, longVersionCode,
            certificados.orEmpty().map { MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).enHex() }.toSet(),
        )
    }

    private companion object {
        const val RESPUESTA = "respuesta"
        const val ULTIMA = "ultima"
        const val ESPERAR = "esperar"
        const val POSPUESTA = "pospuesta"
        const val POSPUESTA_EN = "pospuestaEn"
        const val PERMISO = "permiso"
        const val VIDA_PERMISO = 10 * 60_000L

        /** PackageInstaller.EXTRA_DEVELOPER_VERIFICATION_FAILURE_REASON, que solo existe desde Android 16. */
        const val SIN_VERIFICAR = "android.content.pm.extra.DEVELOPER_VERIFICATION_FAILURE_REASON"
    }
}
