package io.github.jgarro123.lasnotas

import android.accounts.Account
import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.os.Process
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.PeriodicWorkRequest
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import io.github.jgarro123.lasnotas.almacen.AlmacenNotas
import io.github.jgarro123.lasnotas.sincronizacion.AlmacenRemoto
import io.github.jgarro123.lasnotas.sincronizacion.CopiaFechada
import io.github.jgarro123.lasnotas.sincronizacion.Copias
import io.github.jgarro123.lasnotas.sincronizacion.EstadoCopia
import io.github.jgarro123.lasnotas.sincronizacion.Historial
import io.github.jgarro123.lasnotas.sincronizacion.Llave
import io.github.jgarro123.lasnotas.sincronizacion.RedHttp
import io.github.jgarro123.lasnotas.sincronizacion.RegistroCopia
import io.github.jgarro123.lasnotas.sincronizacion.RemotoDrive
import io.github.jgarro123.lasnotas.sincronizacion.RemotoNoDisponible
import io.github.jgarro123.lasnotas.sincronizacion.RemotoNoDisponible.Motivo
import io.github.jgarro123.lasnotas.sincronizacion.Resultado
import io.github.jgarro123.lasnotas.sincronizacion.Sincronizador
import java.io.File
import java.io.IOException
import java.text.DateFormat
import java.time.Duration
import java.time.Instant
import java.util.Date
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** Solo da acceso a los archivos que crea la propia app. */
const val PERMISO_DRIVE = "https://www.googleapis.com/auth/drive.file"

/** Cuándo se tocó el lienzo por última vez: la sincronización espera mientras se escribe. */
object Escritura {
    @Volatile
    private var ultima = -PAUSA

    fun marcar() {
        ultima = SystemClock.uptimeMillis()
    }

    /** Ya no se está en la hoja: no hace falta esperar la pausa. */
    fun terminar() {
        ultima = SystemClock.uptimeMillis() - PAUSA
    }

    val quieta get() = SystemClock.uptimeMillis() - ultima >= PAUSA
    private const val PAUSA = 3_000L
}

/** La conexión con Google Drive: con qué cuenta, cuándo se sincroniza y cómo va. */
object Drive {
    private lateinit var preferencias: SharedPreferences

    /** La cuenta conectada, o null. */
    var correo by mutableStateOf<String?>(null)
        private set
    var soloWifi by mutableStateOf(true)
        private set
    var estado by mutableStateOf("")
        private set

    /** Desde cuándo falta copiar algo y qué lo detiene. De aquí sale el aviso de los cuadernos. */
    var copia by mutableStateOf(EstadoCopia())
        private set
    private lateinit var registro: RegistroCopia

    /** Drive tiene notas que esta tableta no conoce: hace falta que el usuario decida. */
    var pideRecuperar by mutableStateOf(false)
        private set

    /**
     * Cuadernos importados que esperan permiso para subir: pueden ser más de un giga. En cuanto se cambia algo en
     * uno, ese ya se copia: lo que se escribe aquí nunca se queda sin copia.
     */
    var retenidos by mutableStateOf<Set<String>>(emptySet())
        private set

    @Synchronized
    fun iniciar(contexto: Context) {
        if (::preferencias.isInitialized) return
        preferencias = contexto.applicationContext.getSharedPreferences("drive", Context.MODE_PRIVATE)
        correo = preferencias.getString("correo", null)
        soloWifi = preferencias.getBoolean("soloWifi", true)
        // Un «Sincronizando…» guardado es de una vez que Android cerró la app a mitad.
        estado = preferencias.getString("estado", "").orEmpty().takeUnless { it.endsWith("…") }.orEmpty()
        pideRecuperar = preferencias.getBoolean("pideRecuperar", false)
        retenidos = preferencias.getStringSet(RETENIDOS, null).orEmpty().toSet()
        registro = RegistroCopia(File(contexto.noBackupFilesDir, "copia.json"))
        copia = registro.estado
    }

    private fun marca(almacen: AlmacenNotas) = EstadoCopia.marcaDe(almacen.biblioteca, retenidos)

    /** En segundo plano: escribe en el disco. Si no se puede, el aviso usa lo que se sabe y no se pierde ninguna copia. */
    private fun registrar(cambio: (EstadoCopia) -> EstadoCopia) {
        try {
            registro.cambiar(cambio)
        } catch (e: IOException) {
            Log.w("Drive", "No se pudo anotar cómo va la copia", e)
        }
        copia = registro.estado
    }

    /** Hay que traer algo de una copia: la subida en curso cede el paso en cuanto termina su archivo. */
    var trayendo by mutableStateOf(false)
        private set

    /** Qué hay en Drive, para elegir. En segundo plano y sin esperar a la subida en curso. */
    fun copias(contexto: Context): List<CopiaFechada> = copiasDe(contexto, Disco.abrir(contexto)).lista()
    fun mirarCopia(contexto: Context, copia: CopiaFechada): Copias.Vista = copiasDe(contexto, Disco.abrir(contexto)).mirar(copia)

    fun traerCopia(contexto: Context, almacen: AlmacenNotas, vista: Copias.Vista, elegidos: Set<String>): Copias.Traida {
        trayendo = true
        try {
            return synchronized(this) { copiasDe(contexto, almacen).traer(vista, elegidos, nombreDeCopia(vista.copia.fecha)) }
        } finally {
            trayendo = false
        }
    }

    private fun copiasDe(contexto: Context, almacen: AlmacenNotas) = Copias(
        almacen, remoto(contexto), indice(contexto), olvidar = { sincronizador(contexto, almacen, remoto(contexto)) { true }.olvidar(it) },
    )

    fun alertaVista() = Disco.hilo.execute { registrar { it.copy(alerta = null) } }

    fun anotarFallo() = registrar { it.alFallar(Instant.now()) }

    /** Ya se copió hace poco y no hay nada nuevo: la revisión diaria puede esperar a mañana. */
    fun recienCopiado(almacen: AlmacenNotas): Boolean {
        val e = copia
        return e.problema == null && !e.hayPendiente(marca(almacen)) &&
            e.completa?.let { Instant.now() in it..it.plusSeconds(3600) } == true
    }

    /** Se llama antes de que existan: queda en el disco antes de volver. */
    fun retener(cuadernos: Set<String>) = synchronized(permiso) { guardarRetenidos(retenidos + cuadernos) }

    fun subirRetenidos(contexto: Context) {
        synchronized(permiso) { guardarRetenidos(emptySet()) }
        programar(contexto)
    }

    /** Aparte del cerrojo de [sincronizar], que puede durar lo que dure una subida. */
    private val permiso = Any()

    @SuppressLint("ApplySharedPref") // hay que saber que ya está escrito
    private fun guardarRetenidos(cuadernos: Set<String>) {
        preferencias.edit().putStringSet(RETENIDOS, cuadernos).commit()
        retenidos = cuadernos
    }

    fun conectar(contexto: Context, correo: String) {
        this.correo = correo
        preferencias.edit().putString("correo", correo).apply()
        anotar("Conectado. Preparando la primera copia…")
        Disco.hilo.execute { registrar { it.copy(problema = null, problemaDesde = null) } }
        programar(contexto)
    }

    /**
     * Solo olvida la cuenta en esta tableta. No retira el permiso en Google: como MI lector puede
     * usar el mismo proyecto, quitarlo desde aquí podría desconectarlo también a él.
     */
    fun desconectar(contexto: Context) {
        WorkManager.getInstance(contexto).apply {
            cancelUniqueWork(TAREA)
            cancelUniqueWork(DIARIA)
            cancelUniqueWork(HISTORIAL)
        }
        correo = null
        preferencias.edit().remove("correo").apply()
        anotar("")
    }

    fun usarSoloWifi(contexto: Context, si: Boolean) {
        soloWifi = si
        preferencias.edit().putBoolean("soloWifi", si).apply()
        programar(contexto)
    }

    /** Android la ejecuta cuando haya la red elegida, aunque la app ya no esté a la vista. */
    fun programar(contexto: Context, ahora: Boolean = false) {
        if (correo == null) return
        val delAjuste = if (soloWifi) NetworkType.UNMETERED else NetworkType.CONNECTED
        val red = if (ahora) NetworkType.CONNECTED else delAjuste
        val tarea = OneTimeWorkRequest.Builder(TareaDrive::class.java)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(red).build())
            .setInitialDelay(if (ahora) 0 else 5, TimeUnit.SECONDS)
            .build()
        // La nueva reemplaza a la anterior, que se detiene entre un archivo y otro sin perder lo subido.
        WorkManager.getInstance(contexto).enqueueUniqueWork(TAREA, ExistingWorkPolicy.REPLACE, tarea)
        if (ahora) anotar("Esperando conexión…")

        // Una vez al día aunque no se abra la app. Tiene su propio nombre: ni una cancela a la otra, ni corren a la
        // vez, porque [sincronizar] solo deja pasar a una. Volver a pedirla conserva el turno que ya tenía.
        val diaria = PeriodicWorkRequest.Builder(TareaDrive::class.java, 1, TimeUnit.DAYS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(delAjuste).build())
            .setInputData(Data.Builder().putBoolean(DIARIA, true).build())
            .build()
        WorkManager.getInstance(contexto).enqueueUniquePeriodicWork(DIARIA, ExistingPeriodicWorkPolicy.UPDATE, diaria)

        // Después de lo que se esté guardando. No espera a la red: sin wifi también hay que saber desde cuándo falta.
        val app = contexto.applicationContext
        Disco.hilo.execute {
            try {
                val almacen = Disco.abrir(app)
                registrar { it.alCambiar(marca(almacen), Instant.now()) }
            } catch (e: Exception) {
                Log.w("Drive", "No se pudo mirar qué falta copiar", e)
            }
        }
    }

    /** Una sola a la vez: la tarea nueva espera a que la reemplazada termine su archivo. */
    @Synchronized
    fun sincronizar(contexto: Context, almacen: AlmacenNotas, puedeSeguir: () -> Boolean): Resultado {
        if (!puedeSeguir()) return Resultado.Pausado(0)
        anotar("Sincronizando…")
        val empezo = Instant.now()
        val sinGuardar = almacen.consolidarTodo()
        val copiado = marca(almacen)
        val r = sincronizador(contexto, almacen, remoto(contexto)) { puedeSeguir() && !trayendo }.sincronizar().let {
            // Lo que no se pudo pasar a su archivo tampoco se copió: no está completa.
            if (it is Resultado.Terminado) it.copy(avisos = it.avisos + sinGuardar + (it.historial as? Historial.Fallida)?.avisos.orEmpty()) else it
        }
        ((r as? Resultado.Terminado)?.historial as? Historial.Reciente)?.let { programarCopia(contexto, it.falta) }
        registrar { it.alTerminar(r, copiado, marca(almacen), empezo, Instant.now()) }
        anotar(r)
        return r
    }

    @Synchronized
    fun recuperar(contexto: Context, almacen: AlmacenNotas): Resultado {
        anotar("Trayendo tus notas…")
        val empezo = Instant.now()
        val r = sincronizador(contexto, almacen, remoto(contexto)) { true }.recuperar()
        registrar { it.alTerminar(r, null, marca(almacen), empezo, Instant.now()) }
        anotar(r)
        return r
    }

    /** Hubo cambios a menos de una hora de la última copia con fecha: la siguiente se hace al cumplirse. */
    private fun programarCopia(contexto: Context, falta: Duration) {
        val tarea = OneTimeWorkRequest.Builder(TareaDrive::class.java)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(if (soloWifi) NetworkType.UNMETERED else NetworkType.CONNECTED).build())
            .setInitialDelay(falta.seconds + 60, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(contexto).enqueueUniqueWork(HISTORIAL, ExistingWorkPolicy.KEEP, tarea)
    }

    private fun remoto(contexto: Context) = RemotoDrive(RedHttp, LlaveGoogle(contexto, correo))
    private fun indice(contexto: Context) = File(contexto.noBackupFilesDir, "copias.json")

    /** [remoto] es el mismo para las dos cosas: recuerda lo que ya hay en Drive. */
    private fun sincronizador(contexto: Context, almacen: AlmacenNotas, remoto: AlmacenRemoto, puedeSeguir: () -> Boolean) = Sincronizador(
        almacen,
        remoto,
        File(contexto.noBackupFilesDir, "sincronizacion.json"),
        ContornoTinta,
        puedeSeguir = puedeSeguir,
        pdf = { crearPdf(it, ContornoTinta) },
        letras = LetrasAndroid,
        reducidas = { imagen -> almacen.imagen(imagen.archivo)?.let { reducirImagen(it, recorte = imagen.recorte) } },
        retenidos = { retenidos },
        copias = Copias(almacen, remoto, indice(contexto), puedeSeguir = puedeSeguir),
    )

    private fun anotar(r: Resultado) {
        pideRecuperar = r == Resultado.RequiereRecuperar
        preferencias.edit().putBoolean("pideRecuperar", pideRecuperar).apply()
        anotar(mensaje(r))
    }

    fun anotar(texto: String) {
        estado = texto
        preferencias.edit().putString("estado", texto).apply()
    }

    fun mensaje(r: Resultado): String = when (r) {
        is Resultado.Terminado ->
            if (r.avisos.isEmpty()) "Al día. Última copia: ${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date())}"
            else "Faltaron ${r.avisos.size} archivos; se reintentarán. ${r.avisos.first()}"
        is Resultado.Pausado -> "En pausa. Seguirá sola."
        is Resultado.NoDisponible -> r.motivo.mensaje
        Resultado.RequiereRecuperar -> "En tu Drive hay notas que no están en esta tablet. No se ha cambiado nada."
        Resultado.OtraCuenta -> "Estas notas ya se copian en otra cuenta de Google. Conecta esa misma cuenta."
        Resultado.ActualizarApp -> "Las notas de Drive son de una versión más nueva. Actualiza la app."
        is Resultado.Recuperado ->
            "Se revisaron ${r.paginas} páginas de Drive." +
                (if (r.conflictos > 0) " ${r.conflictos} eran distintas; se conservaron ambas versiones." else "") +
                r.avisos.joinToString("") { "\n$it" }
    }

    fun solicitud(correo: String?): AuthorizationRequest = AuthorizationRequest.builder()
        .setRequestedScopes(listOf(Scope(PERMISO_DRIVE)))
        .setOptOutIncludingGrantedScopes(true) // sin los permisos que tenga MI lector
        .apply { if (correo != null) setAccount(Account(correo, "com.google")) }
        .build()

    fun motivo(e: Throwable?): Motivo {
        val codigo = (e as? ApiException)?.statusCode
        val texto = e?.message.orEmpty()
        return when {
            codigo == CommonStatusCodes.NETWORK_ERROR || codigo == CommonStatusCodes.TIMEOUT -> Motivo.SIN_CONEXION
            codigo == CommonStatusCodes.DEVELOPER_ERROR || "28444" in texto || "UNREGISTERED" in texto -> Motivo.CONFIGURACION
            else -> Motivo.SESION
        }
    }

    private const val TAREA = "drive"
    const val DIARIA = "drive-diaria"
    private const val HISTORIAL = "drive-historial"
    private const val RETENIDOS = "retenidos"
}

/** Pide a Google un permiso de una hora. No muestra nada: si hace falta el usuario, avisa. */
private class LlaveGoogle(contexto: Context, private val correo: String?) : Llave {
    private val cliente = Identity.getAuthorizationClient(contexto)
    private var token: String? = null

    override fun obtener(): String = token ?: try {
        val r = Tasks.await(cliente.authorize(Drive.solicitud(correo)), 30, TimeUnit.SECONDS)
        r.accessToken.takeIf { !r.hasResolution() } ?: throw RemotoNoDisponible(Motivo.SESION)
    } catch (e: ExecutionException) {
        Log.w("Drive", "Google no dio permiso", e)
        throw RemotoNoDisponible(Drive.motivo(e.cause))
    } catch (_: TimeoutException) {
        throw RemotoNoDisponible(Motivo.SIN_CONEXION)
    }.also { token = it }

    override fun descartar(token: String) {
        this.token = null
        try {
            Tasks.await(cliente.clearToken(ClearTokenRequest.builder().setToken(token).build()), 30, TimeUnit.SECONDS)
        } catch (e: ExecutionException) {
            Log.w("Drive", "No se pudo descartar el permiso", e)
        } catch (_: TimeoutException) {
            throw RemotoNoDisponible(Motivo.SIN_CONEXION)
        }
    }
}

class TareaDrive(contexto: Context, parametros: WorkerParameters) : Worker(contexto, parametros) {
    override fun doWork(): Result {
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
        Drive.iniciar(applicationContext)
        if (Drive.correo == null) return Result.success()
        return try {
            val almacen = Disco.abrir(applicationContext)
            if (inputData.getBoolean(Drive.DIARIA, false) && Drive.recienCopiado(almacen)) return Result.success()
            when (val r = Drive.sincronizar(applicationContext, almacen) { !isStopped && Escritura.quieta }) {
                // Un archivo suelto suele fallar por algo pasajero. Si no, queda para mañana y para el aviso.
                is Resultado.Terminado -> {
                    val h = r.historial
                    val aMedias = h is Historial.Pausada || h is Historial.NoDisponible && (h.motivo == Motivo.SIN_CONEXION || h.motivo == Motivo.OCUPADO)
                    if (aMedias || r.avisos.isNotEmpty() && runAttemptCount < 3) Result.retry() else Result.success()
                }
                is Resultado.Pausado -> Result.retry()
                is Resultado.NoDisponible ->
                    if (r.motivo == Motivo.SIN_CONEXION || r.motivo == Motivo.OCUPADO) Result.retry() else Result.failure()
                else -> Result.success()
            }
        } catch (e: Exception) {
            if (isStopped) return Result.retry()
            Log.e("Drive", "Sincronización fallida", e)
            Drive.anotarFallo()
            Drive.anotar("No se pudo sincronizar: ${e.message}. Tus notas siguen en la tablet.")
            Result.failure()
        }
    }
}
