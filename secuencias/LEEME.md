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

## Preparar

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

`activa = false` la detiene, `Ajuste.ENTERA` no recorta y `enfoque` dice qué parte se conserva.

## Qué garantiza

- **Memoria fija en Android:** tres imágenes a la vez, tenga 10 o 1000. En la web se prepara solo la siguiente.
- **Se detiene sola** si no está a la vista o la app pasa al fondo. Al quitarla no queda ningún temporizador.
- **Respeta el ajuste que quita las animaciones.** En Android, también el ahorro de batería; en la web el navegador no lo dice.
- **Nunca bloquea la app:** si falta o está dañada no ocupa sitio, y una de entrada avisa igual de que terminó.
- **Píxel nítido:** cada píxel del dibujo ocupa un número entero de píxeles de la pantalla.

Lo que decide cada app: cuándo sale una animación y que ningún aviso importante quede tapado. Al escribir o leer, lo seguro es quitarla, no solo pararla.

## Comprobar

`gradlew :secuencias:testDebugUnitTest` y `node --test secuencias/pruebas/preparar.test.mjs` (Node 24). `node secuencias/pruebas/ejemplo.mjs` rehace `docs/diseno/secuencias.html`.
