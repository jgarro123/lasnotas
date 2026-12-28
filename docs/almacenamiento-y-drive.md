# Carpetas, guardado y Google Drive

Diseño del guardado de Las notas (21-12-2026). El guardado local ya está conectado al lienzo. La copia en Google Drive está construida y probada contra un Drive simulado. **Solo funciona después de crear el cliente de [§8](#8-google-cloud-lo-que-tienes-que-hacer-tú).**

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
- **Fondo:** una página puede apoyarse en una página de un PDF importado ([§11](#11-pdf-importados)). El tamaño va con cada página: el lado corto mide 1000 y puede ser horizontal.
- **Tipo de hoja:** blanca, líneas, cuadrícula o puntos. Lo tiene el cuaderno, y una página puede llevar otro ([§12](#12-tipo-de-hoja)).
- Un **objeto** puede ser una imagen, un cuadro de texto, una cita de MI lector o un [enlace entre zonas de dos páginas](enlaces-entre-notas.md#qué-se-guarda).
- **Trazo:** `orden` decide cuál queda encima. Al deshacer un borrado, el trazo vuelve a su lugar exacto.

## 3. Formato en disco

```
notas/
  biblioteca.json            todas las fichas
  biblioteca.anterior.json   el guardado previo, por si el actual se daña
  paginas/{id}.json.gz       los trazos de una página
  paginas/{id}.diario        cambios recientes, aún sin pasar al archivo anterior
  documentos/{sha256}.pdf    los PDF importados, tal como llegaron
  imagenes/{sha256}.jpg      las imágenes insertadas, tal como llegaron (o .png, .webp, .heic…)
  conflictos/                versiones que perdieron al combinar dos copias
  restauracion/              solo mientras se trae una copia con fecha
  importadas/{id}.json.gz    hojas de un paquete que nadie ha cambiado: importar-notas.md
  importacion/               hojas de un paquete aún sin cuaderno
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
  "fondo": { "documentoId": "sha256 del PDF", "pagina": 0 },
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
- `fondo` solo aparece en páginas de un PDF, y entonces `formato` es 2. `pagina` se cuenta desde 0.
- `cuadernoId` sirve para reconstruir la biblioteca. Si no coincide con ella, manda la biblioteca.

### El pincel

Va completo dentro de cada trazo, con el mismo JSON que usa la app para el estuche (`AjustePincel.aJson`). Cambiar un pincel no altera lo ya escrito.

- **Nunca se pierde un trazo por su pincel.** Se guarda el JSON original y se devuelve sin cambios, incluidos los campos o valores que esta versión no entienda. Un tipo desconocido se dibuja como una pluma de ese color y grosor, y al actualizar la app se verá bien.
- **`color` es `#AARRGGBB`**, como en Android. No sirve tal cual en una página web, donde el alfa va al final.
- **`"fino": true`** acompaña a un grosor menor que el mínimo antiguo del pincel. Sin esa marca, el trazo se dibuja con ese mínimo ([por qué](pinceles.md#letra-fina)).
- **Rasgos:** los pinceles nuevos o personalizados añaden todos sus parámetros. Si faltan en `PLUMA`, `MARCADOR`, `RESALTADOR` o `DISCONTINUA`, es el pincel original. Al leer, un valor fuera de rango se corrige y uno ausente toma el habitual del tipo; el JSON guardado no se toca.

  ```json
  { "tipo": "GRAFITO", "color": "#FF3A3A3C", "grosor": 4,
    "rasgos": { "presion": 0.6, "aplanado": 0, "redondez": 1, "angulo": 0, "opacidad": 0.9, "suavizado": 0.33, "textura": 0.6 } }
  ```

  Una versión anterior de la app dibuja `CALIGRAFICA`, `BOLIGRAFO` y `GRAFITO` como pluma, y los clásicos personalizados sin sus rasgos, pero no pierde ninguno. Cómo se dibujan: [pinceles.md](pinceles.md).
- **Resaltador:** el color guardado es opaco. Se dibuja **debajo** de toda la tinta y con opacidad 0,45 (`0x73`) si no lleva rasgos, sin importar su `orden`. El SVG ya cumple ambas cosas, así que un visor que lo use no tiene que hacer nada; uno que dibuje desde los puntos debe repetirlo.
- Si cambia el comportamiento de un tipo, conviene crear otro tipo o añadir un campo, para que los trazos viejos no cambien de aspecto.

### Cambiar el formato

`formato` sube solo con cambios incompatibles. Una app antigua que encuentra un número mayor se detiene y pide actualizar, sin sobrescribir. Los campos nuevos opcionales no suben el número, pero una app antigua los descarta si vuelve a guardar esa página.

**El formato 2 (fondo de página).** `fondo` es opcional, pero perderlo sí sería grave: la versión 0.5.0 lo descartaría al guardar cualquier cosa, y todas las páginas del PDF quedarían en blanco. Por eso sube el número, pero **solo en los archivos que llevan fondo**:

| Archivo | `formato` |
|---|---|
| Página sin fondo, o biblioteca sin ninguna página con fondo | 1, idéntico a antes |
| Página con fondo, o biblioteca con alguna | 2 |

**El formato 3 (tipo de hoja y objetos)** sigue la misma regla: una versión anterior los borraría al guardar.

| Archivo | `formato` |
|---|---|
| Página con objetos o con un tipo de hoja que no sea blanca | 3 |
| Biblioteca con algún cuaderno o página así | 3 |
| Lo demás | 1 o 2, igual que antes |

**El formato 4 (tamaño de la hoja).** Lleva el `margen` de las páginas ampliadas, y el `ancho` y el `alto` de una hoja sin PDF que no sea la de siempre, de 1000 x 1414. Sin eso, lo escrito quedaría fuera de la hoja. Solo sube en una página así y en la biblioteca mientras tenga alguna. **Con una sola, una versión anterior no abre ninguna nota:** pide actualizar y no toca nada.

Si se quita lo nuevo, el archivo vuelve a su número anterior la próxima vez que se guarda.

Quien no importe PDF ni use lo nuevo puede volver a una versión anterior. Quien sí lo haga verá en la 0.5.0 «Actualiza la app», sin que se toque nada. Lo ya guardado se abre igual y no se reescribe.

## 4. Representación portable

| Opción | A favor | En contra |
|---|---|---|
| Solo puntos | Compacto y editable | Cada visor debe imitar los pinceles; no se verían igual |
| **Puntos + SVG por página** | Se ve igual en todas partes, nítido al ampliar, y los puntos siguen siendo el original | Ocupa más |
| PDF por cuaderno | Se abre en la app de Drive, sin visor | No es editable; hay que rehacerlo entero al cambiar una página |

**Recomendación:** puntos y SVG siempre, y PDF por cuaderno como añadido para ver las notas desde el primer día.

En una página de PDF, el SVG no lleva el rectángulo blanco: es transparente, para que el visor lo ponga encima de la página original. **Si la página está ampliada, el SVG es más grande que ella** ([§14](#14-páginas-ampliadas)): lo ampliado lleva papel y el hueco del original sigue transparente. El visor no puede estirar uno sobre otro; debe poner el original en 0,0 con sus medidas, dentro del `viewBox`. Hoy nadie los usa así: el visor aún no existe.

El SVG contiene el contorno relleno de cada trazo. Hoy se calcula de forma aproximada (`ContornoSimple`); al conectar el lienzo, el contorno saldrá de la forma que ya calcula `androidx.ink` (`Contornos`). Hasta entonces, la discontinua sale como línea continua. Las texturas se ven como un relleno liso con su opacidad media ([detalles](pinceles.md#svg-y-pdf)).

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
  datos/     biblioteca.json.gz · {paginaId}.json.gz · {paginaId}.svg · {cuaderno} (original).pdf
  PDF/       Nombre del cuaderno.pdf
  copias/    una lista por cada copia con fecha
    contenido/   lo que mencionan, una vez cada cosa
```

La app reconoce cada archivo por su id de Drive y por `appProperties.ruta` (por ejemplo, `paginas/{id}.json.gz`), no por el nombre visible: moverlo o renombrarlo en Drive no rompe nada.

### Un ciclo de sincronización

1. Comprueba que la cuenta sea la de siempre.
2. Pide la lista de archivos con su huella (`sha256Checksum`).
3. Comprueba que Drive no tenga notas desconocidas ni escriba otra tablet. En ese caso no toca nada y pide **recuperar**.
4. Sube las páginas nuevas o cambiadas, sus dibujos y, al final, la biblioteca. Así la biblioteca no anuncia una página que aún no está, salvo que esa página haya fallado: el visor debe tolerarlo.
5. Sube los PDF originales que falten. Van después de la biblioteca porque son lo más pesado: una red mala no debe retrasar lo escrito a mano.

- Se detiene entre un archivo y otro si el usuario se pone a escribir, y sigue donde quedó.
- Los identificadores de Drive se reservan y anotan antes de subir: si se corta la red, repetir no crea duplicados.
- Nunca borra en Drive. La interfaz `AlmacenRemoto` ni siquiera ofrece esa operación.

**Cuándo:** al cerrar un cuaderno, al ir la app a segundo plano y con «Sincronizar ahora». La ejecuta WorkManager, que espera a que haya wifi y sigue aunque la app no esté a la vista. Además hay una revisión diaria, que respeta «solo con wifi» y corre aunque no se abra la app. Tiene su propio nombre en WorkManager, así que no cancela a las otras ni ellas a ella, y nunca corren dos a la vez. Al final rehace el PDF de los cuadernos que cambiaron. Los PDF de cuadernos en la papelera se quedan en Drive.

### Si la copia se detiene

`EstadoCopia` guarda en datos, aparte de la frase del diálogo, tres cosas: cuándo terminó la última copia **completa**, desde cuándo hay algo sin copiar y qué lo impide. Va en `noBackupFilesDir`: en otra tablet, decir que esta ya copió sería mentira.

- **Completa** significa que no faltó ningún archivo ni quedó ninguna página sin pasar a su archivo.
- **Qué falta** se sabe comparando `marcaDe` (cuántas fichas hay y la suma de sus versiones) con la de la última copia completa. Lo importado que espera permiso no cuenta.
- **Desde cuándo:** el primer cambio sin copiar. Seguir escribiendo no lo hace más reciente. Se anota al salir de la hoja o de la app, sin esperar a la red.

La tarjeta de los cuadernos sale de ahí y de la hora, sin preguntar a Drive: aparece también tras días sin wifi.

| Qué pasa | Cuándo se avisa |
|---|---|
| Drive sin conectar | Siempre que haya algo en la biblioteca |
| Permiso vencido, sin espacio, otra cuenta, versión más nueva o error | En el siguiente intento, si hay cambios sin copiar |
| Faltaron archivos | Al terminar el intento. Se repite tres veces y después cada día |
| Sin conexión o sin wifi | Cuando un cambio lleva más de un día sin copiar |
| En Drive hay notas que no están aquí | Siempre, hasta que se decida |

Los importados que esperan permiso se dicen abajo, en una línea. Nada de esto se calcula mientras hay una hoja abierta.

### Copias con fecha

`datos/` tiene solo lo último: si un fallo vacía una hoja, la copia de esa hoja también queda vacía. Las copias con fecha guardan cómo era todo en un momento, y **nada posterior las cambia**.

```
copias/contenido/{sha256}.json.gz                              una página, o la lista de páginas de un cuaderno
copias/lista/{fecha UTC}_{resumen}_{cuadernos}_{páginas}.json.gz   qué contenidos forman la copia
```

Son nombres lógicos (`appProperties.ruta`), como los demás.

- **El nombre de un contenido es su huella.** Lo que no cambió ya está y no se vuelve a subir. Cada subida usa un id nuevo: ningún archivo de `copias/` se reemplaza nunca, y `AlmacenRemoto` sigue sin poder borrar.
- **La lista sube al final.** Si se corta antes, no hay copia; lo ya subido se aprovecha en la siguiente.
- **Una por hora como mucho, y solo si algo cambió.** Si se escribe antes de que pase la hora, se programa otra pasada para cuando se cumpla.
- **La lista apunta a los cuadernos y cada cuaderno a sus páginas.** Así, tocar una hoja sube tres archivos y no la biblioteca entera.
- **Los PDF importados y las imágenes no se repiten:** ya se guardan por su huella en `datos/`. Aquí solo se mencionan.
- **Se copian los bytes tal como están**, sin interpretarlos: una hoja dañada no impide copiar las demás. Si a una le falta su contenido, se dice al traerla.
- También van los archivos de `conflictos/`, y los cuadernos y páginas de la papelera. No va lo importado que espera permiso.
- La fecha, los cuadernos y las páginas van en el nombre: para elegir una copia no hay que bajar nada.

**Lo que no cubre:** lo escrito y perdido dentro de la misma hora, si no llegó a entrar en ninguna copia.

**Versiones anteriores.** Hasta la 0.20.0 solo miran rutas que son exactamente `biblioteca.json.gz`, `paginas/…`, `documentos/…` o que empiezan por `dibujos/`, `pdf/` e `imagenes/`. Las de aquí empiezan todas por `copias/`, así que las ignoran: no piden recuperar por ellas, ni las recuperan, ni las cambian. Lo comprueba `CopiasTest`.

**Si de golpe falta algo.** Cada copia se compara con la anterior (`IndiceCopias`, en la tablet). Se avisa si una hoja con 20 trazos o más pierde el 90 % o no se puede leer, si una hoja desaparece sin pasar por la papelera, o si se ven 10 hojas menos y son al menos la cuarta parte. La copia nueva se hace igual, porque la anterior nunca se toca.

**Volver a una fecha.** Se elige la copia y qué cuadernos traer; los que están igual no se ofrecen.

- Entran en una carpeta nueva, «Copia del…», con sus subcarpetas. **No cambia ninguna ficha de las que hay.**
- Un cuaderno del que aún existe algo entra como uno nuevo, con otros ids. Uno del que no queda nada vuelve con los suyos: así las notas de MI lector lo encuentran.
- Todo se baja y se prepara en `restauracion/`, y entra con una sola escritura de la biblioteca. Un corte lo deja como estaba.
- Si una página que vuelve con su id tiene en `datos/` otro contenido que no está en ninguna copia, ese contenido se guarda antes en `conflictos/`.

**Cuánto crece.** Es un cálculo, no una medida: con trazos simulados de 40 puntos, una hoja de 300 trazos ocupa unos 100 KB, una de 800, 260 KB, y una de 1500, 480 KB.

| Uso | Al año |
|---|---|
| 3 hojas al día, cada una en 2 copias | unos 0,4 GB |
| 5 hojas al día, cada una en 3 copias | unos 1 GB |
| 10 hojas llenas al día, cada una en 4 copias | unos 5 GB |

Las dos primeras filas suponen 175 KB por versión de una hoja, y la última, 350 KB. Las listas suman poco: 28 KB cada una con 400 cuadernos, unos 80 MB al año con 8 copias diarias. La primera copia ocupa otra vez lo que ocupen las páginas, sin sus PDF ni imágenes.

Con los 15 GB gratuitos alcanza para años con un uso normal. Si algún día falta espacio, lo propuesto, **sin construir**, es conservar todas las del último mes y luego una por semana, y que el usuario borre las sobrantes a mano o con una confirmación clara.

**Para MI lector.** Sirve la misma idea: contenido con nombre de su huella, una lista fechada que sube al final, nada se reemplaza, y al volver a una fecha lo antiguo entra aparte. Tres cosas a cuidar allí: su carpeta oculta (`appDataFolder`) se borra si se quita la app de Drive, así que las copias deberían ir en la carpeta visible; escriben varios dispositivos, y cada uno debe hacer sus propias copias; y las versiones publicadas no deben confundir las rutas nuevas con las suyas.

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

**1. Elige el proyecto.** En <https://console.cloud.google.com/>, usa `MI lector` o crea `Las notas` ([decisión tomada](#10-decisiones-tomadas): `MI lector`). En `MI lector`, los pasos 2 a 4 ya deberían estar hechos.

**2. Activa Drive.** ☰ → APIs y servicios → Biblioteca → **Google Drive API** → Habilitar.

**3. Pantalla de consentimiento.** ☰ → Google Auth Platform → Comenzar. Público **Externo** y tu Gmail como contacto. No subas logotipo. En **Acceso a los datos**, agrega `https://www.googleapis.com/auth/drive.file`.

**4. Publica la app.** Público → **Publicar app**, hasta ver «En producción». En modo de prueba, el permiso caduca cada 7 días.

**5. La huella SHA-1** de la app publicada es esta. No es secreta: viaja en cada APK.

```
71:C8:06:09:8C:6A:32:85:29:51:F5:2E:A9:2B:2B:6A:01:EB:47:F7
```

Para comprobarla con cualquier APK publicado:

```powershell
& "C:\Android\Sdk\build-tools\37.0.0\apksigner.bat" verify --print-certs "$HOME\Downloads\lasnotas-0.4.0.apk"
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

### Cómo está conectado el lienzo

- `Libreta` abre un único `AlmacenNotas` por proceso y hace todo el trabajo de disco en el hilo de guardado.
- `Hoja` es la página abierta: cada trazo, borrado, deshacer o rehacer pasa a `SesionPagina`. Un trazo leído del disco se vuelve a guardar con su `TrazoGuardado` original.
- `Tinta.kt` convierte entre `androidx.ink` y `Puntos`. Al leer corrige lo que el redondeo pudo sacar de rango, porque la biblioteca rechazaría el trazo entero.
- Se consolida al cambiar de página y al salir de la app. Si algo no se pudo guardar, la barra lo muestra y la app pregunta antes de salir de la página.

### Organizar páginas

Al abrir el organizador, `Libreta` termina de guardar la escritura y carga el orden de las páginas activas. La hoja nueva del final no ocupa un puesto hasta que se usa. Las miniaturas visibles se preparan con la misma caché que las portadas.

`OrdenPaginas` conserva el borrador y los pasos de deshacer. Al confirmar, `AlmacenNotas.organizarPaginas` comprueba que ninguna página haya aparecido, desaparecido o cambiado de lugar mientras se editaba. Cada id debe aparecer una sola vez, en el orden nuevo o entre las hojas que van a la papelera.

Se actualizan las fichas que cambiaron en una sola escritura de la biblioteca. Cada página mantiene su id, su archivo, sus enlaces y su versión de contenido. Si la página en pantalla sigue en el cuaderno se conserva su posición de lectura. Si se elimina se abre la siguiente o, al llegar al final, la anterior. Si se eliminan todas, el cuaderno queda vacío y las hojas se pueden restaurar desde la papelera.

### Cómo está conectado Drive

- `RemotoDrive` es el `AlmacenRemoto` real. Crea con un id reservado; si Drive responde 409, actualiza. Reconoce sus archivos por la propiedad `lasnotas` e ignora los de otras apps.
- `Drive.kt` pide el permiso a Google Play Services, programa la tarea y guarda el estado. La llave dura una hora y no se escribe en disco.
- `ContornoTinta` da al SVG y al PDF la misma forma que dibuja el lienzo.
- «Desconectar» solo olvida la cuenta en la tablet. No retira el permiso en Google, porque podría desconectar también MI lector.

Falta comprobar en la tablet: el permiso real, la primera copia, el aspecto del PDF y que sincronizar no altere el retraso del lápiz. Después, el visor.

## 10. Decisiones tomadas

El 21-12-2026 se eligió: el mismo proyecto de Google de MI lector, una carpeta visible, PDF primero y visor después, papelera que solo se vacía a petición y sincronizar solo con wifi, con opción de usar datos móviles.

Cambiar de proyecto después exige volver a subir todo desde la tablet, sin perder nada.

## 11. PDF importados

Meter un PDF en un cuaderno que ya existe usa este mismo guardado: [insertar-pdf.md](insertar-pdf.md).

### Guardado

- **El original se guarda una vez y no se modifica.** Su nombre es su SHA-256: importar dos veces el mismo PDF no ocupa el doble, y siempre se puede comprobar que está intacto.
- **La referencia va en la ficha y en el archivo de la página.** En la ficha, porque la página existe antes de escribir en ella. En el archivo, para reconstruir el cuaderno si se pierde la biblioteca; por eso se crea con el primer trazo.
- **La papelera no borra originales.** Cuando exista «vaciar papelera», un original solo podrá borrarse si ninguna ficha lo menciona, contando la papelera (`documentosEnUso`).

### Una importación que se corta

1. Se copia a `{uuid}.tmp` mientras se calcula la huella, y se miden las páginas.
2. La copia pasa a `{sha256}.importando`.
3. **Se guarda la biblioteca. Este paso confirma la importación.**
4. El archivo pasa a `{sha256}.pdf`.

Al abrir la app se borran los `.tmp`. Un `.importando` se termina si la biblioteca lo menciona y se borra si no, salvo que la biblioteca estuviera dañada. Un `.pdf` que nadie menciona significa que se perdió la biblioteca: sus páginas vuelven en un cuaderno «PDF recuperado», con lo escrito en su sitio.

Copiar y medir ocurre en un hilo propio, porque un archivo en la nube puede tardar minutos.

**Límites:** 200 MB y 2000 páginas. Además, siempre se dejan 100 MB libres para las notas.

### Dibujo

Se usa `PdfRenderer`, incluido en Android: no aumenta el tamaño de la app, Android lo actualiza y respeta el giro y el recorte de cada página. A cambio, solo produce mapas de bits.

- `FondoLienzo` trabaja en un único hilo de prioridad baja. El de la interfaz encarga y muestra imágenes terminadas; nunca espera.
- Guarda como mucho dos imágenes: la página entera (hasta 6 millones de píxeles, 24 MB) y la zona visible con la nitidez exacta de la pantalla. La segunda se rehace al terminar de mover o ampliar; mientras tanto se ve la primera.
- Las imágenes pasan a la memoria gráfica en ese mismo hilo, para que mostrarlas no retrase un fotograma.
- Si el original falta o no se puede dibujar, la página lo dice y se puede seguir escribiendo. Volver a importar el mismo PDF lo repone en todas sus páginas.

### Copias

- **Drive:** los originales se suben y bajan sin cargarlos en la memoria. Al bajar se comprueba la huella. Solo está probado contra un Drive simulado.
- **PDF por cuaderno en Drive:** los cuadernos con fondo se omiten hasta que ese PDF sepa dibujarlo (`Sincronizador.pdfDe`).
- **Copia automática de Android:** admite 25 MB en total, y pasarse dejaría sin copia también las notas. Por eso excluye `notas/documentos`, `notas/imagenes` y las [hojas importadas sin cambios](importar-notas.md#la-copia-automática-de-android). Al pasar los datos directamente de una tablet a otra con Android 12 o posterior sí van.

## 12. Tipo de hoja

```json
"papel": { "tipo": "cuadricula", "separacion": 34, "color": "#80C5CBD3", "grosor": 2, "colorHoja": "#FFFFFAEE" }
```

- `tipo` es `blanca`, `lineas`, `cuadricula` o `puntos`. `separacion` va en unidades de página: 34 son unos 7 mm.
- `color` es el de las guías, y su alfa la opacidad. `grosor` es el ancho de las líneas; un punto mide cuatro veces más de lado a lado. `colorHoja` es el fondo, siempre opaco.
- `grosor` y `colorHoja` son opcionales: si faltan valen 1 y blanco, y solo se escriben si son otros. Lo guardado antes se ve igual.
- **Un valor extraño se corrige al usarlo:** la separación queda entre 10 y 300 unidades, el grosor entre 0,4 y 5, y una línea o un punto nunca pasa de la mitad de la separación.
- **Una hoja sin guías pero de color no es una hoja blanca:** se guarda, y el archivo lleva el formato 3. En una hoja sin guías solo cuenta su color.
- **El cuaderno guarda el suyo y la página solo si es distinta.** Así una página nueva lo hereda sin copiar nada. «Todo el cuaderno» cambia una ficha y quita las excepciones de sus páginas.
- La ausencia significa blanca. Una página blanca en un cuaderno con líneas lo dice: `"tipo": "blanca"`.
- **Manda la biblioteca.** El archivo de la página lleva una copia de lo que tenía al guardarse, para rescatarla si se pierde la biblioteca.
- Un tipo que esta versión no conozca se ve como hoja blanca y se conserva. Un `papel` ilegible se toma como ausente: nunca impide abrir la biblioteca.
- En una página de PDF no se dibuja: el fondo es el PDF.
- No entra en «Deshacer»: es un ajuste de la hoja, no algo escrito en ella.

**Un solo aspecto.** `Papel.colorGuias` mezcla la opacidad de las guías con el color de la hoja y da un color opaco. Lo usan el lienzo, el PDF, el SVG y la imagen para MI lector: así los cruces de la cuadrícula no se oscurecen y todo sale igual. El fondo es `ContenidoPagina.colorHoja`, blanco bajo un PDF. En el PDF exportado, lo transparente de una imagen toma ese color.

**Hojas oscuras.** `colorHoja` puede ser cualquiera, también negro, con las guías blancas o grises. Los trazos y los textos salen siempre con su color guardado, en la pantalla y en todas las copias: la tinta negra en una hoja negra no se ve, y reaparece al poner la hoja clara. Juan lo pidió así: hasta la 0.17.0 se aclaraba sola, y confundía. El panel de la hoja lo avisa con una frase, y un texto nuevo empieza en blanco en una hoja oscura.

La hoja con que empiezan los cuadernos nuevos es un ajuste de la tablet (`Ajustes.hojaNueva`): no va en la biblioteca ni en Drive.

**Dibujo.** `Papel.lineas` y `Papel.puntos` calculan las posiciones una vez; el lienzo las dibuja como líneas, no como imagen, y por eso son nítidas con cualquier ampliación. El trazo en curso va en otra capa: mientras el lápiz se mueve, la hoja no se vuelve a dibujar.

## 13. Objetos: imágenes y texto

### En el archivo de la página

```json
"objetos": [
  { "id": "…", "orden": 0, "creadoEn": "…", "tipo": "imagen",
    "x": 500, "y": 700, "ancho": 600, "alto": 450, "giro": 0,
    "imagen": "{sha256}.jpg" },
  { "id": "…", "orden": 1, "creadoEn": "…", "tipo": "texto",
    "x": 300, "y": 120, "ancho": 400, "alto": 38, "giro": 0,
    "texto": "Hola", "tamano": 28, "color": "#FF1B2440" }
]
```

- `x` e `y` son el **centro**, en unidades de página; `giro`, en grados y en el sentido del reloj. Vale igual para cualquier tipo futuro.
- `imagen` es el nombre del archivo en `imagenes/`: su SHA-256 y el formato que indican sus primeros bytes. Es el mismo nombre en Drive.
- Una imagen puede llevar `recorte` (`izquierda`, `arriba`, `derecha`, `abajo`, de 0 a 1). El marco guardado es siempre el de la foto entera: una versión sin recorte la ve completa y sin deformar, así que no sube el formato.
- `bloqueado: true` impide moverlo, cambiarlo o borrarlo. Más en [imagenes-en-la-hoja.md](imagenes-en-la-hoja.md).
- **Se conserva el JSON original de cada objeto.** Moverlo solo cambia esos campos. Uno desconocido o dañado no se dibuja o se ve como un recuadro, vuelve a guardarse tal cual y no afecta al resto de la página.
- La ficha de la página lleva `objetos` (cuántos) e `imagenes` (cuáles). Así se sabe qué originales hacen falta sin abrir todas las páginas.
- La ficha de una carpeta o de un cuaderno puede llevar `imagen`, la que se eligió para mostrarla. Es un recorte reducido, va en la misma carpeta y no sube el formato: ver [imagenes-propias.md](diseno/imagenes-propias.md).

### Orden de dibujo

1. Hoja (color y cuadrícula) o página del PDF
2. Objetos, según su `orden`
3. Resaltador
4. Tinta

Los objetos van siempre debajo de lo escrito, sin importar cuándo se pongan: insertar una imagen nunca tapa una nota.

### En el diario

Una línea `{"op": "objetos", "objetos": […]}` pone o reemplaza por `id`; quitar usa la misma operación que los trazos. Mover un objeto es una sola línea y conserva su `id`. Antes del primer objeto se marca el archivo de la página con el formato 3: una versión antigua que encontrara ese diario se detiene en vez de saltarse la línea.

### En el historial

Trazos y objetos comparten «Deshacer» en el orden en que se hicieron. `Hoja` lleva un historial de cada clase y una lista que recuerda a cuál pertenece cada paso.

### Una inserción que se corta

1. La foto se copia a `{uuid}.tmp` mientras se calcula su huella, y se comprueba que se pueda dibujar.
2. Pasa a `{sha256}.jpg.importando`.
3. **Se anota el objeto en el diario. Este paso confirma la inserción.**
4. Pasa a `{sha256}.jpg`.

Al abrir la app se terminan primero los diarios. Después, un `.importando` que ninguna página mencione se borra, salvo que algo esté dañado o pendiente. Un original definitivo no se borra aunque se quite el objeto: puede necesitarlo «Deshacer», una versión en `conflictos/` o la papelera.

**Límites:** 50 MB por imagen, y los mismos 100 MB libres que se reservan para las notas.

### En la pantalla

- `ImagenesLienzo` lee cada foto en un hilo de prioridad baja, ya reducida a lo que ocupa en la pantalla y girada según su orientación. El original nunca se carga entero.
- Todas las imágenes de una hoja comparten 32 MB. Si no caben, pierden nitidez por igual.
- Se vuelven a leer al terminar de ampliar, no durante el gesto. Mientras el lápiz escribe no se dibujan ni se leen.
- Si falta un original se ve un recuadro que lo dice. Volver a insertar la misma foto lo repone en todas las páginas.

### En Drive y en las copias

- Los originales van a `datos/`, después de la biblioteca y una sola vez. Al bajar se comprueba su huella.
- El SVG lleva dentro una copia reducida de cada foto (1600 píxeles): un SVG mostrado como imagen no puede cargar otros archivos, y ningún navegador común abre HEIC.
- Los textos van como formas, igual que la tinta: se ven igual sin tener el mismo tipo de letra. No se pueden buscar en el SVG; para eso está el JSON. Los emojis no salen en las copias.
- La copia automática de Android no incluye `imagenes/`, por lo mismo que los PDF ([§11](#11-pdf-importados)).
- El PDF por cuaderno en Drive se omite si hay objetos, hasta que ese PDF sepa dibujarlos (`Sincronizador.pdfDe`).

### Llevarlo al PDF exportado

`piezasDe(pagina, LetrasAndroid)` describe la hoja y los objetos con cuatro piezas, de abajo arriba y en unidades de página. El SVG ya sale de ahí. Van después del blanco o del fondo y antes del resaltador.

| Pieza | En un PDF |
|---|---|
| `Lineas` | color `RG`, grosor `w`, y `m … l S` por segmento |
| `Puntos` | lo mismo, con `1 J` (puntas redondas) y segmentos de largo cero |
| `Formas` | la misma función que ya dibuja los trazos |
| `Foto` | un XObject JPEG de `reducirImagen(archivo, sobre = colorHoja, recorte)`, colocado con la matriz del marco |

El contenido debe leerse con `AlmacenNotas.leerPagina`, que da el tipo de hoja vigente. El archivo de la página puede tener uno anterior.

### Lo que puede venir

Cada objeto conserva lo que no se entiende, así que añadir un tipo o un campo no pierde nada. El número solo sube si una versión anterior mostraría algo engañoso:

- **Otros enlaces.** Los [enlaces internos](enlaces-entre-notas.md#qué-se-guarda) llevan `destino` y `vuelta`. Los [pasajes de MI lector](puente-milector.md#enlaces-al-libro) llevan `enlaceId` y `libroId`. Si se añaden enlaces web, necesitarán una forma de distinguirlos de los identificadores de página.
- **Mis recortes:** un archivo aparte con trazos y objetos en este mismo formato. Usar uno los copia con otro `id`.

## Fuentes

[Autorización en Android](https://developer.android.com/identity/authorization) · [Permisos de Drive](https://developers.google.com/workspace/drive/api/guides/api-specific-auth) · [Carpeta oculta](https://developers.google.com/workspace/drive/api/guides/appdata) · [Subidas](https://developers.google.com/workspace/drive/api/guides/manage-uploads) · [OAuth en apps instaladas](https://developers.google.com/identity/protocols/oauth2/native-app) · [Estado de publicación](https://support.google.com/cloud/answer/15549945)

## 14. Páginas ampliadas

```json
"margen": { "izquierda": 500, "derecha": 1000 }
```

- Es el espacio añadido a cada lado, en unidades de página. Un lado que falta vale 0; sin `margen`, la página no está ampliada.
- **El original no se mueve.** `ancho` y `alto` siguen siendo los suyos y su esquina es 0,0. Lo escrito a la izquierda o encima tiene coordenadas negativas. Ampliar y achicar no cambian ningún trazo.
- Está en la ficha de la página: cambiar un cuaderno entero es una sola escritura y no abre sus páginas. Manda la biblioteca.
- El archivo de la página lleva una copia. Se pone al día **antes de anotar lo primero** que se escribe tras ampliar: si se pierde la biblioteca, lo escrito en la extensión sigue dentro de la hoja.
- Tope **al elegir**: cada lado, una vez el original; en total, 6.000.000 de unidades cuadradas (unas 4,2 hojas A4). **Al leer** se respeta lo que pase de ahí, hasta dos veces por lado: se ve entero, se puede achicar y nunca se recorta solo. Más que eso solo puede ser un archivo dañado, y lo guardado no se toca.
- **Las guías tienen un tope de 60.000 por hoja.** En una enorme se dibuja una de cada dos, de cada tres… siempre sobre las de verdad. Es solo cómo se ve: `separacion` no cambia. En un A4 y en lo más grande que se puede elegir salen todas.
- Al exportar a PDF, una hoja de más de 14.400 puntos de largo (unas 24.200 unidades) sale entera pero reducida: muchos lectores no abren páginas mayores.
- La app aún no crea hojas sin PDF de otro tamaño, pero las lee, las guarda y las rescata. Un tamaño ilegible, o de más de 141.400 unidades, se toma como el de siempre.
- **Achicar nunca esconde nada:** cada página se queda, como poco, con lo que haga falta para lo escrito. En un cuaderno entero se abren antes solo las que pueden tener algo; una que no se puede leer no cambia.
- Cambiar el tamaño de una página entra en su «Deshacer». El de todo el cuaderno se deshace desde su panel, mientras siga abierto.
- Un visor debe poner la página del PDF en 0,0 con su tamaño original, y la hoja desde `-izquierda, -arriba`.
