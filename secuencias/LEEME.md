# Animaciones con PNG numerados

Una pieza suelta para poner una animación en cualquier hueco de cualquier app. No sabe nada de Las notas.

```
PNG numerados ──> preparar.mjs ──> carpeta lista ──┬──> android/  Las notas (Kotlin y Compose)
                  (los revisa)     (igual en todas) └──> web/      MI lector (TypeScript)
```

## Para Juan: qué entregar

Por cada animación, una carpeta con sus imágenes:

- **PNG numerados desde el 1, sin saltarse ninguno:** `1.png`, `2.png`, `3.png`… El nombre puede llevar texto (`gato_1.png`).
- **Todas de la misma medida**, la del hueco donde va.
- **En su tamaño original pequeño, sin ampliar.** La app la agranda sin emborronarla.
- **Lo importante, en la mitad central.** Al llenar un hueco se puede recortar por los lados.
- **Si se repite:** que la última empalme con la primera, sin ser igual.
- **Fondo:** pintado, o transparente si se ve bien sobre claro y sobre oscuro.

Y tres datos: cuántas imágenes por segundo (8 a 12 va bien), si se repite o se ve una vez, y cuál imagen queda cuando la tablet tiene apagadas las animaciones (si no dices nada, la primera).

El repositorio es público: antes de incluir un dibujo hay que saber que se puede usar ahí.

## La biblioteca

`biblioteca/<nombre>/` guarda cada animación en su tamaño original, con `animacion.json`: título, de dónde salió, imágenes por segundo, cuál es la quieta y, si empieza casi vacía, en cuál ya se ve algo (`entrada`). Se ven todas en `docs/diseno/biblioteca.html`, que las lee de esa carpeta: se abre en el navegador y desde el repositorio, no suelta.

**Meter una nueva.** Las imágenes van en el orden en que se ven, aunque vengan ampliadas y con márgenes:

```
node secuencias/traer.mjs gato 1.png 2.png 3.png
```

Las reduce, iguala la altura del suelo y se salta las vacías. Si ya vienen alineadas, como un video, `--fija` las deja en su sitio y conserva las vacías, que son parte del ritmo. Después se completa su `animacion.json`.

**Decidir dónde sale.** `apps/las-notas.json` dice qué animación va en cada sitio, con `medida`, `unaVez`, `descanso` en segundos y, si hace falta, `fondo` (`"#dbe7ee"`) y otra velocidad (`porSegundo`). Se cambia ahí y se ejecuta:

```
node secuencias/montar.mjs
```

**Varias que se turnan.** Con `animaciones` en vez de `animacion`, salen al azar sin repetir la misma dos veces seguidas, tampoco entre una apertura de la app y la siguiente:

```json
"inicio": { "animaciones": ["orca", "gato"], "medida": [400, 80], "descanso": 1.5 }
```

El sitio mide siempre `medida`. La que no quepa conserva su tamaño y se ve entera dentro, apoyada abajo y centrada. Para moverla a lo ancho se escribe así, de `0` (izquierda) a `1` (derecha): `{ "animacion": "gato", "lugar": 0.25 }`. Quedan una carpeta por animación (`inicio-orca`) y la lista en `inicio.json`. Las que se quitan de la lista se borran de la app.

Otra app lleva su propio archivo en `apps/`. No es un ajuste para quien usa la app. Si algún día lo es, la app ya elige la animación por su nombre: bastaría con incluir varias y guardar cuál se prefiere.

## Preparar a mano

Lo que hace `montar.mjs` por dentro, para imágenes que no pasan por la biblioteca:

```
node secuencias/preparar.mjs <carpeta con los PNG> <destino> --fps 12 --medida 400x80
```

| App | Destino |
|---|---|
| Las notas | `app/src/main/assets/secuencias/<nombre>` |
| MI lector | `app/public/secuencias/<nombre>` |

Con `--una-vez` no se repite; con `--quieta 5` la imagen quieta es la 5. Si algo falla (falta un número, otra medida, un archivo dañado) lo dice todo junto y no toca lo que había. Para cambiar el arte se vuelve a ejecutar.

Deja `0001.png`, `0002.png`… y `secuencia.json`, con la medida, la cantidad y la velocidad. Los dos reproductores leen lo mismo.

## Ponerla en MI lector, o en otra app web

1. Copiar `web/secuencia.ts` a `app/src/` e importarlo una vez: `import "./secuencia";`
2. Poner la etiqueta donde haga falta:

```html
<secuencia-png src="/secuencias/franja"></secuencia-png>             <!-- ocupa el ancho; el alto sale solo -->
<secuencia-png src="/secuencias/franja" alto-fijo></secuencia-png>   <!-- el alto lo pone el CSS -->
<secuencia-png src="/secuencias/gato" entera style="width:96px"></secuencia-png>  <!-- completa, sin recortar -->
```

`quieta` la detiene. Con `aria-label` la anuncia el lector de pantalla; sin él es un adorno. Una que no se repite avisa con el evento `terminada`.

## Ponerla en Las notas, o en otra app con Compose

1. Copiar `secuencias/android` y añadirla en `settings.gradle.kts` como aquí. En la app: `implementation(project(":secuencias"))`.
2. Donde haga falta:

```kotlin
Secuencia("franja", Modifier.fillMaxWidth())
Secuencia("entrada", Modifier.fillMaxSize(), alTerminar = { entrada = false })
```

Las que se turnan en un sitio:

```kotlin
val franja = recordarSecuencias("inicio") // null si no hay ninguna
if (franja != null) Secuencias(franja, Modifier.fillMaxWidth())
```

Dos `Secuencias` del mismo estado muestran la misma imagen: así una entrada en el centro pasa a su sitio sin cortes. Solo está en Android: en la web se consigue cambiando `src` cuando llega `terminada`.

`activa = false` la detiene, `Ajuste.ENTERA` no recorta, `Ajuste.CABER` tampoco y la hace lo más grande posible, y `enfoque` dice qué parte se conserva.

## Qué garantiza

- **Memoria fija en Android:** tres imágenes a la vez, tenga 10 o 1000. Si se turnan varias, nunca hay dos cargadas: solo la última imagen de una mientras se prepara la primera de la otra. En la web se prepara solo la siguiente.
- **Se detiene sola** si no está a la vista o la app pasa al fondo. Al quitarla no queda ningún temporizador.
- **Respeta el ajuste que quita las animaciones.** En Android, también el ahorro de batería; en la web el navegador no lo dice.
- **Nunca bloquea la app:** si falta o está dañada no ocupa sitio, y una de entrada avisa igual de que terminó.
- **Píxel nítido:** cada píxel del dibujo ocupa un número entero de píxeles de la pantalla. La excepción es `Ajuste.CABER` con dibujos muy finos, de menos de tres píxeles de pantalla por cada uno: se suaviza.

Lo que decide cada app: cuándo sale una animación y que ningún aviso importante quede tapado. Al escribir o leer, lo seguro es quitarla, no solo pararla.

## Comprobar

`gradlew :secuencias:testDebugUnitTest` y `node --test secuencias/pruebas/preparar.test.mjs` (Node 24). `node secuencias/pruebas/ejemplo.mjs` rehace `docs/diseno/secuencias.html`.
