# Pinceles

Diseño de los pinceles de Las notas (21-12-2026). Cómo se guardan está en [almacenamiento-y-drive.md](almacenamiento-y-drive.md#el-pincel).

## Qué hay

| Tipo | Origen | Comportamiento |
|---|---|---|
| Pluma, Marcador, Resaltador, Discontinua | Los de `androidx.ink`, sin cambios | Los de siempre |
| Caligráfica | Propio | Punta plana a 45°: el grosor cambia con la dirección |
| Bolígrafo | Propio | Línea fina, casi uniforme, con un poco de presión |
| Grafito | Propio | Grano; la presión oscurece; con el lápiz tumbado es el doble de ancho y más claro |

El usuario crea los suyos a partir de cualquiera: nombre, color, grosor, sensibilidad a la presión, forma y ángulo de la punta, opacidad, suavizado y textura. No todos admiten todo:

- **Discontinua:** sin forma ni ángulo, porque los guiones giran con el trazo.
- **Textura:** solo Marcador, Caligráfica y Grafito.

Los cuatro primeros, sin personalizar, usan el pincel original de la biblioteca. Al personalizarlos se parte de él y se cambia solo lo pedido.

En la barra, retocar el color o el grosor de un pincel propio no lo modifica: al tocarlo otra vez vuelve como se guardó. Para cambiarlo está «Presión, forma y textura».

## Los dibujos

Cada tipo se ve como un instrumento ilustrado que toma el color de la tinta: ver [diseno/reglas-escritura.md](diseno/reglas-escritura.md#los-pinceles). Las figuritas dibujadas en código que había antes se quitaron; [su lámina](muestras/figuritas.html) queda como recuerdo.

## Versión de `androidx.ink`: 1.0.0

Comprobado el 21-12-2026 en las [notas de versión](https://developer.android.com/jetpack/androidx/releases/ink) y en el código fuente publicado de ambas versiones.

| | 1.0.0 (elegida) | 1.1.0-alpha14 |
|---|---|---|
| Estado | Estable | Alfa; no hay beta de la 1.1 |
| Pinceles propios | Completos, pero marcados como API restringida (solo es un aviso de lint) | Públicos |
| Camino de baja latencia | El que ya se usa en la tablet | Reescrito en gran parte (`CanvasInProgressStrokesRenderHelperV33`) |
| Otros | | Corrige una fuga de memoria de `InProgressStrokesView`; cambia nombres de la API casi en cada alfa |

**Por qué 1.0.0.** Subir cambiaría justo la parte que más importa, la del retraso del lápiz, por una versión sin terminar y sin poder medirla antes. Quedarse no quita ninguna función: la restricción no existe al ejecutar.

**El riesgo que se acepta:** la API cambia en la 1.1. Todo lo que la usa está en `FamiliasPincel.kt`, y los trazos guardan datos nuestros, así que solo habrá que adaptar ese archivo: los nodos pasan de `BrushBehavior.*` a `androidx.ink.brush.behavior.*`, `TextureLayer` a `TilingTexture` y `SlidingWindowModel` a `InputModel.SlidingWindowModel`.

**Cuándo revisarlo:** al salir la 1.1 beta, o si el medidor muestra que el lápiz empeora durante la sesión, por la fuga corregida.

## Rendimiento

- **Cambiar de pincel:** cada familia (forma y comportamiento) se crea una vez, en segundo plano al elegir el pincel, y la comparten todos los trazos. El color, el grosor y la opacidad no crean otra. Se recuerdan las últimas 64.
- **Escribir:** medido con el motor real en Linux, en un PC. Sirve para comparar entre pinceles, no como tiempo de la tablet.

| Pincel | Costo por punto (mediana) | Triángulos del mismo trazo |
|---|---|---|
| Pluma | 39 µs | 422 |
| Bolígrafo | 27 µs | 410 |
| Grafito | 30 µs | 421 |
| Caligráfica | 97 µs | 436 |
| Resaltador | 185 µs | 439 |

- **Página llena de grafito:** la textura no añade triángulos ni llamadas de dibujo. Lo que añade es leer la imagen del grano en cada píxel cubierto, y una sola imagen de 256 KB por nivel (10 niveles, 2,5 MB como mucho) para todos los trazos. Los trazos terminados siguen en bloques ya grabados, así que escribir encima no los vuelve a grabar. Al ampliar se redibujan todos los píxeles y ahí es donde podría notarse: falta medirlo en la tablet.
- **Suavizado:** no retrasa la punta, pero recalcula más puntos del final del trazo. Al máximo (60 ms) redondea la letra rápida.

## El grano

Se calcula en `Grano.kt`: ruido suave en dos tamaños más ruido fino, siempre igual. Está fijo a la página, como el de un papel. Cambiar la fórmula cambiaría los trazos ya escritos; una prueba lo impide. Para otro grano, hay que añadir otra textura.

La presión y la inclinación del grafito cambian la opacidad punto a punto solo en Android 14 o posterior. En versiones anteriores, `androidx.ink` lo dibuja con opacidad uniforme; el grano sí se ve.

## Letra fina

Se puede elegir desde 0,5 (una décima de milímetro en un A4) en pluma, marcador, discontinua, bolígrafo y grafito. La caligráfica baja hasta 1, porque su perfil más delgado mide solo el 15 % del grosor. El resaltador sigue en 8.

**La marca `fino`.** Hasta la 0.19.0 el mínimo era 1 (2 en la caligráfica), y lo que el lazo achicaba más se seguía dibujando de 1. Para que eso no cambie de aspecto, el mínimo antiguo sigue mandando (`minimoSinMarca`) salvo si junto al grosor va `"fino": true`:

- La llevan los trazos escritos con un grosor menor que ese mínimo y los traídos de otra app, que se aceptan desde 0,05.
- Va dentro del pincel guardado: copiar, cambiar de color o de tamaño la conservan.
- La 0.19.0 ya la entiende y dibuja el 0,5 igual. **Una versión anterior lo dibuja de 1** (la caligráfica, de 2), sin perder nada: al actualizar se ve bien.

**Elegirla.** El deslizador avanza por proporción, no por milímetros: de 0,5 a 1 recorre lo mismo que de 5 a 10. Los botones − y + cambian una décima. Es el mismo control (`ElegirGrosor`) en los paneles y en el editor.

**Cómo se ve:**

- Por debajo de 1, la tinta se calcula con más detalle (`detalle`): 1/20 del grosor en lugar de 0,05. Con el motor real en un PC, un trazo de 0,5 sale entero, tiene la mitad más de triángulos que uno de 1 y cuesta lo mismo por punto. En la discontinua son el doble, porque los guiones son más cortos.
- Al alejar no desaparece: cuando mide menos de un píxel, `androidx.ink` lo dibuja de un píxel y más claro.
- En las portadas, y en cualquier imagen donde mida menos de 0,48 píxeles, se ensancha hasta ahí (`refuerzo`). Lo traído de otra app con menos de 0,5 no se toca. El PDF y el SVG llevan la forma exacta.

**Falta verlo en la tablet** y medir una hoja llena de letra de 0,5.

## SVG y PDF

El contorno es el exacto; el relleno es liso:

- **Opacidad:** se conserva.
- **Grano y sombreado:** se sustituyen por la opacidad media que producen (`AjustePincel.colorVisible`). El grafito sale como un gris uniforme.
- **Cruces:** en Android 14 o posterior, un trazo translúcido se oscurece donde se cruza consigo mismo. En SVG y PDF no.

No se incrusta la textura porque multiplicaría el tamaño y dejaría de verse nítido al ampliar. El original son los puntos: se puede rehacer.

## Pruebas con el motor real

En Windows no existe la parte nativa de `androidx.ink`, y `FamiliasPincelTest` se omite. Se ejecuta en Linux de 64 bits con `libink.so` en `java.library.path`; ese archivo está dentro de `androidx.ink:ink-nativeloader-jvm:1.0.0`. Conviene pasarla al cambiar `FamiliasPincel.kt` o los rangos: `androidx.ink` rechaza valores imposibles con una excepción que cerraría la app.
