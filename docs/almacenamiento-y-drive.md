# Carpetas, guardado y Google Drive

Diseño del guardado de Las notas (21-12-2026). El guardado local y la lógica de sincronización ya están construidos y probados, pero **todavía no están conectados al lienzo ni a Google**: ver [§9](#9-qué-falta).

## 1. Decisiones principales

1. **La tablet manda.** Todo se guarda primero en su disco. Drive es una copia; sin internet no cambia nada.
2. **El lápiz va primero.** Guardar y sincronizar ocurre en hilos de fondo. Guardar un trazo cuesta lo mismo en una página vacía que en una llena.
3. **Nada se pierde.** La app no borra notas: van a la papelera. Un archivo dañado se aparta, no se elimina, y uno de una versión más nueva no se toca.
4. **Las notas no dependen de `androidx.ink`.** Se guardan los puntos originales y el pincel como datos propios, más un dibujo SVG que abre cualquier navegador.
5. **Solo la tablet escribe en Drive.** Los demás dispositivos leen.

## 2. Modelo

```
Carpeta ─┬─ Carpeta…
         └─ Cuaderno ── Página ── Trazo (puntos + pincel)
```

- Una carpeta puede contener carpetas y cuadernos. Un cuaderno también puede estar en la raíz.
- **Identificador:** un UUID que nunca cambia, aunque se renombre o se mueva.
- **Fichas** (carpeta, cuaderno, página): `id`, `creadoEn` (inmutable), `actualizadoEn`, `version` (sube con cada edición) y `borradoEn`. Las fechas son ISO 8601 en UTC. Son los nombres y reglas del lector EPUB, salvo que allí el borrado es un sí/no; aquí se guarda la fecha para mostrarla en la papelera.
- **Página:** además tiene `versionContenido`, que sube solo cuando cambian sus trazos. Mover una página no obliga a subirla otra vez.
- **Papelera:** borrar una carpeta solo la marca a ella; su contenido se oculta y vuelve con ella. Si al restaurar algo su carpeta sigue en la papelera, va a la raíz. **Todavía no existe «vaciar papelera».**
- **Trazo:** `orden` decide cuál queda encima. Al deshacer un borrado, el trazo vuelve a su lugar exacto.

## 3. Formato en disco

```
notas/
  biblioteca.json            todas las fichas
  biblioteca.anterior.json   el guardado previo, por si el actual se daña
  paginas/{id}.json.gz       los trazos de una página
  paginas/{id}.diario        cambios recientes, aún sin pasar al archivo anterior
  conflictos/                versiones que perdieron al combinar dos copias
```

- **Escritura atómica:** se escribe un archivo al lado y se reemplaza de un golpe. Un apagón deja el archivo anterior o el nuevo, nunca uno a medias.
- **Diario:** cada cambio se añade al final, con una suma de comprobación por línea. Un apagón solo puede estropear la última línea. Al salir de la página o en una pausa, el diario se une al archivo (`consolidar`). Si algo se corta, se repite al abrir la app sin duplicar.
- **Rescate:** si falta la biblioteca, las páginas sueltas aparecen en un cuaderno «Recuperadas».

### Una página

JSON comprimido con gzip, que los navegadores saben descomprimir (`DecompressionStream`):

```json
{
  "formato": 1, "tipo": "pagina",
  "paginaId": "…", "cuadernoId": "…", "version": 3, "escritoEn": "2026-12-21T10:00:00Z",
  "ancho": 1000, "alto": 1414,
  "trazos": [{
    "id": "…", "orden": 12, "creadoEn": "…", "entrada": "lapiz", "semilla": 0,
    "pincel": { "tipo": "PLUMA", "color": "#FF1B2440", "grosor": 3.5 },
    "x": "100000 1250 1750", "y": "50000 1500 -2375", "t": "0 4 5",
    "presion": "1000 4000 4000", "inclinacion": "…", "orientacion": "…"
  }]
}
```

- Cada canal es una lista de enteros: el primero completo y los demás como diferencia con el anterior. `x` e `y` van en milésimas de unidad de página; `presion` (0 a 1), `inclinacion` y `orientacion` (radianes), en diezmilésimas; `t`, en milisegundos. Es más fino de lo que se distingue con la ampliación máxima.
- Los canales que el lápiz no entrega se omiten. `cmPorUnidad` es opcional.
- `cuadernoId` sirve para reconstruir la biblioteca. Si no coincide con ella, manda la biblioteca.

### El pincel

Va completo dentro de cada trazo, con el mismo JSON que usa la app para el estuche (`AjustePincel.aJson`). Cambiar un pincel no altera lo ya escrito.

- **Nunca se pierde un trazo por su pincel.** Se guarda el JSON original y se devuelve sin cambios, incluidos los campos o valores que esta versión no entienda. Un tipo desconocido se dibuja como una pluma de ese color y grosor, y al actualizar la app se verá bien.
- **`color` es `#AARRGGBB`**, como en Android. No sirve tal cual en una página web, donde el alfa va al final.
- **Resaltador:** el color guardado es opaco. Se dibuja **debajo** de toda la tinta y con opacidad 0,45 (`0x73`), sin importar su `orden`. El SVG ya cumple ambas cosas, así que un visor que lo use no tiene que hacer nada; uno que dibuje desde los puntos debe repetirlo.
- Si cambia el comportamiento de un tipo, conviene crear otro tipo o añadir un campo, para que los trazos viejos no cambien de aspecto.

### Cambiar el formato

`formato` sube solo con cambios incompatibles. Una app antigua que encuentra un número mayor se detiene y pide actualizar, sin sobrescribir. Los campos nuevos opcionales no suben el número, pero una app antigua los descarta si vuelve a guardar esa página.

## 4. Representación portable

| Opción | A favor | En contra |
|---|---|---|
| Solo puntos | Compacto y editable | Cada visor debe imitar los pinceles; no se verían igual |
| **Puntos + SVG por página** | Se ve igual en todas partes, nítido al ampliar, y los puntos siguen siendo el original | Ocupa más |
| PDF por cuaderno | Se abre en la app de Drive, sin visor | No es editable; hay que rehacerlo entero al cambiar una página |

**Recomendación:** puntos y SVG siempre, y PDF por cuaderno como añadido para ver las notas desde el primer día.

El SVG contiene el contorno relleno de cada trazo. Hoy se calcula de forma aproximada (`ContornoSimple`); al conectar el lienzo, el contorno saldrá de la forma que ya calcula `androidx.ink` (`Contornos`). Hasta entonces, la discontinua sale como línea continua. Las texturas que no sean un relleno liso se verán simplificadas.

## 5. Google Drive

### Cómo lo hace el lector EPUB

| | MI lector | Las notas |
|---|---|---|
| Permisos | `drive.file` y `drive.appdata` | Solo `drive.file` |
| Datos | JSON en la carpeta oculta; EPUB en `MI lector/Libros` | Todo en la carpeta visible `Las notas` |
| Inicio de sesión | Navegador, PKCE y retorno a `127.0.0.1`, con cliente «de escritorio» también en Android | `AuthorizationClient` de Google Play Services |
| Quién escribe | Cada dispositivo, solo sus archivos | Solo la tablet |
| Conflictos | Gana la `version` más alta; un empate conserva ambas | Igual, al recuperar |
| Borrados | Marca `borrado`, que también se sincroniza | Marca `borradoEn` |
| Sin conexión | Copia local y cola de pendientes | Copia local y comparación de versiones |
| Otra cuenta | Se niega a mezclar | Igual |

**Por qué la carpeta visible.** Google elimina la carpeta oculta si se quita la app desde los ajustes de Drive, no permite usar su papelera ni compartir sus archivos, y no se puede ver. Para notas irremplazables es mejor una carpeta propia. El riesgo es borrarla por accidente: la tablet lo detecta y vuelve a subir lo que falte.

**Por qué otro inicio de sesión.** Google recomienda `AuthorizationClient` en Android y [declara obsoleto](https://developers.google.com/identity/protocols/oauth2/native-app) el retorno local para clientes de Android. Además, no hay secreto que guardar ni token duradero en la tablet: la app pide uno de una hora cada vez que lo necesita, sin molestar mientras el permiso siga vigente. Necesita Google Play Services.

`drive.file` solo da acceso a lo que crea o abre la app, y es un permiso «no sensible».

### Archivos en Drive

```
Las notas/
  datos/     biblioteca.json.gz · {paginaId}.json.gz · {paginaId}.svg
  PDF/       Nombre del cuaderno.pdf        (cuando exista esa función)
```

La app reconoce cada archivo por su id de Drive y por `appProperties.ruta` (por ejemplo, `paginas/{id}.json.gz`), no por el nombre visible: moverlo o renombrarlo en Drive no rompe nada.

### Un ciclo de sincronización

1. Comprueba que la cuenta sea la de siempre.
2. Pide la lista de archivos con su huella (`sha256Checksum`).
3. Comprueba que Drive no tenga notas desconocidas ni escriba otra tablet. En ese caso no toca nada y pide **recuperar**.
4. Sube las páginas nuevas o cambiadas, sus dibujos y, al final, la biblioteca. Así la biblioteca no anuncia una página que aún no está, salvo que esa página haya fallado: el visor debe tolerarlo.

- Se detiene entre un archivo y otro si el usuario se pone a escribir, y sigue donde quedó.
- Los identificadores de Drive se reservan y anotan antes de subir: si se corta la red, repetir no crea duplicados.
- Nunca borra en Drive. La interfaz `AlmacenRemoto` ni siquiera ofrece esa operación.

**Cuándo:** al salir de una página, al ir la app a segundo plano y cada pocos minutos de inactividad.

### Recuperar (tablet nueva o reinstalación)

Une Drive y la tablet por identificador. En cada elemento gana la `version` más alta y, si empatan, la fecha más reciente. Si una página tenía trazos distintos en ambos lados, la que no gana se guarda en `conflictos/`. Después, esta tablet pasa a ser la que escribe y la anterior se detiene hasta que se decida recuperar en ella. Requiere confirmación del usuario y ninguna página abierta.

## 6. Ver las notas en otros dispositivos

| Opción | Esfuerzo | Resultado |
|---|---|---|
| A. PDF en Drive | Poco | Windows, teléfono y web con la app de Drive. Sin carpetas propias ni aspecto de Las notas |
| **B. Visor en TypeScript** | Medio | Mismas carpetas y cuadernos. Página web para todo, y luego dentro de MI lector |
| C. La app Android en el teléfono, en modo lectura | Medio | Igual a la tablet, pero no sirve en Windows |

**Recomendación: A primero y B después.** El visor sería un módulo TypeScript sin dependencias de pantalla ajenas: lee `biblioteca.json.gz`, muestra las carpetas y carga el SVG de cada página. Debe mostrar los SVG como imagen (`<img>`), nunca insertarlos en la página, y guardar una copia para leer sin conexión.

Una página web puede publicarse gratis en GitHub Pages; las notas irían de Drive al navegador sin pasar por ningún servidor. Usaría otro cliente OAuth, de tipo «Aplicación web», en el **mismo proyecto** de Google Cloud.

> **Comprobar antes de construir el visor:** que un segundo cliente del mismo proyecto pueda leer con `drive.file` los archivos que creó la tablet. Es lo esperado, pero la documentación consultada no lo afirma. Si no se puede, el usuario tendría que elegir la carpeta con el selector de Google, o el visor pediría un permiso de lectura más amplio.

## 7. Puerta abierta al lector EPUB

Solo planteado; no hay nada construido.

- **Mismo vocabulario:** ids, fechas, versión y borrado se parecen a los del lector.
- **Mismo módulo visor:** el de la opción B podría ser una pantalla de MI lector.
- **Enlaces:** una página podría llevar un campo opcional `ancla` con `libroId` y `cfi`, y una nota del lector podría apuntar a `lasnotas:pagina/{id}`. El `libroId` ya es la huella SHA-256 del EPUB, igual en todos los dispositivos.
- **Cada app escribe solo lo suyo.** El lector leería las notas manuscritas, nunca las editaría.

## 8. Google Cloud: lo que tienes que hacer tú

Usa tu cuenta personal, la del Drive donde quieres las notas. Es gratis.

**1. Elige el proyecto.** En <https://console.cloud.google.com/>, usa `MI lector` o crea `Las notas` ([decisión 1](#10-decisiones-para-ti)). En `MI lector`, los pasos 2 a 4 ya deberían estar hechos.

**2. Activa Drive.** ☰ → APIs y servicios → Biblioteca → **Google Drive API** → Habilitar.

**3. Pantalla de consentimiento.** ☰ → Google Auth Platform → Comenzar. Público **Externo** y tu Gmail como contacto. No subas logotipo. En **Acceso a los datos**, agrega `https://www.googleapis.com/auth/drive.file`.

**4. Publica la app.** Público → **Publicar app**, hasta ver «En producción». En modo de prueba, el permiso caduca cada 7 días.

**5. Obtén la huella SHA-1** de la clave de firma. No es secreta: viaja en cada APK. La forma más sencilla no pide contraseña. Descarga el APK de la [última versión](https://github.com/jgarro123/lasnotas/releases/latest) y, cambiando la ruta del archivo, ejecuta:

```powershell
& "C:\Android\Sdk\build-tools\37.0.0\apksigner.bat" verify --print-certs "$HOME\Downloads\lasnotas-0.2.0.apk"
```

Copia el valor de «certificate SHA-1 digest». La consola lo pide en mayúsculas y separado por dos puntos (`AB:CD:…`). Con la clave a mano, esta otra orden lo muestra ya con ese formato, y pide la contraseña:

```powershell
keytool -list -v -keystore "$HOME\.lasnotas\lasnotas-release.jks"
```

**6. Crea el cliente.** Google Auth Platform → Clientes → Crear cliente:

- Tipo: **Android**
- Nombre: `Las notas (tablet)`
- Paquete: `io.github.jgarro123.lasnotas`
- Huella SHA-1: la del paso 5

No genera secreto ni hay que copiar nada en el código: Google reconoce la app por su paquete y su firma.

**7. Opcional, para la versión de pruebas.** Otro cliente Android con el paquete `io.github.jgarro123.lasnotas.pruebas` y la huella de la clave de depuración:

```powershell
keytool -list -v -keystore "$HOME\.android\debug.keystore" -storepass android
```

Si algún día cambia la clave de firma, hay que crear otro cliente con la huella nueva.

## 9. Qué falta

### Conectar el lienzo

Paquetes nuevos: `almacen` (modelo, formato, disco) y `sincronizacion` (lógica contra Drive). Ningún archivo del lápiz se ha modificado.

| Archivo | Cambio |
|---|---|
| `Trazo` (`Pagina.kt`) | Ya lleva su `AjustePincel`. Añadir `id`, `orden` creciente y `creadoEn`, asignados una sola vez al terminar el trazo. Los que vienen del disco conservan su `TrazoGuardado` y se vuelven a guardar con él, nunca con el pincel aproximado |
| `Pagina.kt` | Recibir una `SesionPagina`. Lo que aparece va a `agregar { … }` y lo que desaparece a `quitar(ids)`, también en deshacer y rehacer. `trazosDePrueba` no se guarda |
| `Historial.kt` | Informar qué elementos entraron y salieron en cada paso |
| `LienzoView.kt` | Solo avisar cuándo hay un trazo en curso, para `puedeSeguir` |
| `MainActivity.kt` | Crear `AlmacenNotas` fuera del hilo principal; `sesion.consolidar()` en `onStop` |
| `Interfaz.kt` | Carpetas, cuadernos, papelera y avisos. `almacen.biblioteca` está en memoria; las operaciones que la cambian van en el hilo de fondo |

```kotlin
// Una sola vez, en segundo plano
val almacen = AlmacenNotas(File(filesDir, "notas"), leerOCrearDispositivoId(File(noBackupFilesDir, "dispositivo")))
val hilo = hiloDeGuardado()

// Al abrir una página
val sesion = SesionPagina(almacen, paginaId, hilo) { error -> /* mostrar «sin guardar» */ }
sesion.agregar { nuevos.map(::aTrazoGuardado) } // la conversión también ocurre en el hilo de fondo
```

- **Adaptador de tinta**, por escribir: de `Stroke.inputs` a `Puntos`; de `Puntos` y `PincelGuardado.ajuste.aBrush()` a `Stroke`; y de `Stroke.shape` a `Contornos`. Los canales ausentes van como `null`, no como −1.
- `SesionPagina` conserva en memoria lo que no se pudo guardar y lo reintenta con el siguiente cambio. La interfaz debe mostrar ese error.
- `AlmacenNotas` puede lanzar `VersionMasNueva` al abrir: hay que mostrar el aviso de actualizar, no crear otro almacén.
- **Copia automática de Android:** `allowBackup` está activo. El estado de sincronización y el identificador van en `noBackupFilesDir` para que otra tablet no se haga pasar por esta.

### Conectar Drive

1. `RemotoDrive`, la implementación real de `AlmacenRemoto`. `guardar` crea con el id reservado y, si Drive responde 409, actualiza. Hasta 5 MB sirve una subida simple; por encima, por partes.
2. Inicio de sesión con `com.google.android.gms:play-services-auth`.
3. Lanzar los ciclos y mostrar un estado pequeño: al día, sincronizando, sin conexión o revisar.
4. PDF por cuaderno.

Falta además medir en la tablet que guardar no altera el retraso del lápiz, con una página llena.

## 10. Decisiones para ti

1. **¿Proyecto de Google propio o el de MI lector?** Recomiendo **el de MI lector**: facilita que el lector vea estas notas. A cambio, la pantalla de permiso dirá «MI lector» y desconectar una app puede desconectar la otra. Cambiar después exige volver a subir todo desde la tablet, sin perder nada.
2. **¿Carpeta visible u oculta en Drive?** Recomiendo la visible.
3. **¿Cómo quieres ver las notas al principio?** Recomiendo PDF en Drive y luego el visor.
4. **¿Cuánto dura la papelera?** Recomiendo que no se vacíe sola: solo cuando tú lo pidas.
5. **¿Sincronizar solo con wifi?** Recomiendo que sí, con opción de permitir datos móviles.

## Fuentes

[Autorización en Android](https://developer.android.com/identity/authorization) · [Permisos de Drive](https://developers.google.com/workspace/drive/api/guides/api-specific-auth) · [Carpeta oculta](https://developers.google.com/workspace/drive/api/guides/appdata) · [Subidas](https://developers.google.com/workspace/drive/api/guides/manage-uploads) · [OAuth en apps instaladas](https://developers.google.com/identity/protocols/oauth2/native-app) · [Estado de publicación](https://support.google.com/cloud/answer/15549945)
