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
- **Trazo:** `orden` decide cuál queda encima. Al deshacer un borrado, el trazo vuelve a su lugar exacto.

## 3. Formato en disco

```
notas/
  biblioteca.json            todas las fichas
  biblioteca.anterior.json   el guardado previo, por si el actual se daña
  paginas/{id}.json.gz       los trazos de una página
  paginas/{id}.diario        cambios recientes, aún sin pasar al archivo anterior
  documentos/{sha256}.pdf    los PDF importados, tal como llegaron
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

Quien no importe PDF puede volver a una versión anterior. Quien sí lo haga verá en la 0.5.0 «Actualiza la app», sin que se toque nada. Lo ya guardado se abre igual y no se reescribe.

## 4. Representación portable

| Opción | A favor | En contra |
|---|---|---|
| Solo puntos | Compacto y editable | Cada visor debe imitar los pinceles; no se verían igual |
| **Puntos + SVG por página** | Se ve igual en todas partes, nítido al ampliar, y los puntos siguen siendo el original | Ocupa más |
| PDF por cuaderno | Se abre en la app de Drive, sin visor | No es editable; hay que rehacerlo entero al cambiar una página |

**Recomendación:** puntos y SVG siempre, y PDF por cuaderno como añadido para ver las notas desde el primer día.

En una página de PDF, el SVG no lleva el rectángulo blanco: es transparente, para que el visor lo ponga encima de la página original.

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

**Cuándo:** al cerrar un cuaderno, al ir la app a segundo plano y con «Sincronizar ahora». La ejecuta WorkManager, que espera a que haya wifi y sigue aunque la app no esté a la vista. Al final rehace el PDF de los cuadernos que cambiaron. Los PDF de cuadernos en la papelera se quedan en Drive.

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

Falta: reordenar páginas y mostrar miniaturas.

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
- **Copia automática de Android:** admite 25 MB en total, y pasarse dejaría sin copia también las notas. Por eso excluye `notas/documentos`. Al pasar los datos directamente de una tablet a otra con Android 12 o posterior sí van.

## Fuentes

[Autorización en Android](https://developer.android.com/identity/authorization) · [Permisos de Drive](https://developers.google.com/workspace/drive/api/guides/api-specific-auth) · [Carpeta oculta](https://developers.google.com/workspace/drive/api/guides/appdata) · [Subidas](https://developers.google.com/workspace/drive/api/guides/manage-uploads) · [OAuth en apps instaladas](https://developers.google.com/identity/protocols/oauth2/native-app) · [Estado de publicación](https://support.google.com/cloud/answer/15549945)
