# Mapa de la experiencia de escribir

Qué funciones puede tener Las notas al escribir, qué cuesta cada una y en qué orden conviene hacerlas (21-12-2026). Es una propuesta: solo está construido lo que se marca como hecho.

**Esfuerzo:** pequeño (un ajuste), medio (una función completa), grande (cambia cómo se guarda o cómo funciona el lienzo).
**Prioridad:** 1 = primero, 2 = después, 3 = más adelante, — = no lo recomiendo por ahora.

## Lo que ya existe

- Pluma, marcador, resaltador y línea discontinua, con color, grosor y favoritos.
- Borrador de trazos enteros, de tamaño fijo. También se activa con el botón del lápiz o con su punta de borrador.
- Deshacer y rehacer, ampliar con dos dedos, escribir con el dedo.
- Mover la hoja con un dedo, deshacer con un toque de dos dedos y rehacer con tres, hojas seguidas hacia abajo con una nueva al final, botón del lápiz a elegir, barra fija arriba con todas las herramientas, pantalla completa, zoom bloqueado y un círculo con el tamaño del borrador al acercar el lápiz (ver sección 4).
- Lazo: mover, cambiar tamaño y color, girar, duplicar, borrar, y copiar o cortar para pegar en otra página o cuaderno. Enderezar al sostener. Ver la sección 2.
- Pinceles propios con editor, importar PDF y exportar a PDF.
- **Organizar páginas** aparece al final de las herramientas de escritura y en **Más opciones**. Permite mover y eliminar hojas del cuaderno abierto.
- Nube de favoritos: pinceles ilustrados, colores y herramientas (ver sección 4).

### Cambiar el orden de las páginas

1. Abre **Organizar páginas**. La miniatura de la hoja donde escribías lleva la marca **Actual**.
2. Mantén pulsada una miniatura y arrástrala hasta ver **Soltar en** con el número que buscas. Para recorrer varias filas, acerca el dedo o el lápiz al borde superior o inferior.
3. También puedes tocar una miniatura y usar **Al inicio**, **Al final**, las flechas o **Mover a…** para escribir el número que debe tener al terminar.
4. **Eliminar** aparta la página elegida. Puedes seguir moviendo o quitando hojas y usar **Deshacer** para recuperar cada paso antes de guardar.
5. Pulsa **Guardar** para aplicar el conjunto de cambios. Si quitaste hojas, confirma el envío a la papelera. Usa **×** para salir y descartar el borrador.

## 1. Borradores

| Función | Qué hace | Esfuerzo | Prioridad |
|---|---|---|---|
| Tamaño del borrador | Pequeño, mediano o grande; el círculo muestra lo que tocará | Pequeño | 1 |
| **Borrador parcial** | Quita solo la parte del trazo que toca | Medio | 1 |
| Solo resaltador | Borra lo resaltado sin tocar lo escrito | Pequeño | 1 |
| Volver solo al pincel | Al levantar el borrador, regresa a lo que usabas | Pequeño | 1 |
| Vaciar la página | Quita todo, y se puede deshacer | Pequeño | 1 |
| Borrar lo encerrado | Rodea una zona con el borrador y se borra lo escrito dentro | Pequeño | Hecho |
| Tachar para borrar | Garabatear encima de algo lo elimina | Medio | 3 |

**Cómo hacer el parcial.** Partir el trazo por sus puntos y guardar los pedazos como trazos normales. Sirve con la versión estable de `androidx.ink`, no cambia el formato y se ve igual en el PDF. La biblioteca tiene un recorte exacto (`Stroke.subtract` y `split`), pero sigue siendo experimental y solo está en las versiones alfa de la 1.1; además, obligaría a guardar geometría que otros dispositivos no entenderían. A cambio, con nuestro método el corte sale redondeado y no recto.

## 2. Herramientas

| Función | Qué hace | Esfuerzo | Prioridad |
|---|---|---|---|
| **Lazo** | Rodea algo para moverlo, copiarlo, cambiarle el tamaño o el color, o borrarlo | Hecho | 1 |
| Copiar y pegar entre páginas | Lo seleccionado se lleva a otra página o cuaderno | Hecho | 1 |
| **Formas rectas al sostener** | Dibuja y mantén quieto: se endereza en línea, círculo, rectángulo o triángulo | Hecho; falta la vista previa | 2 |
| Resaltador recto | El resaltador sale recto siempre que quieras | Pequeño | 2 |
| Regla | Una regla en pantalla para apoyar el lápiz | Medio | 3 |
| Puntero láser | Marca que se desvanece y no se guarda, para explicar algo | Medio | 3 |
| Cinta para estudiar | Tapa una respuesta y la muestra al tocarla | Medio | 3 |
| Cuentagotas | Toma un color de la página o de una imagen | Pequeño | 3 |
| Convertir letra en texto | Pasa lo escrito a texto y permite buscarlo | Grande | 3 |
| Capas | Separa dibujo y texto en niveles | Grande | — |

Para reconocer escritura y formas existe ML Kit de Google: funciona sin internet, incluye español y descarga unos 20 MB por idioma. Las formas básicas se calculan sin él.

### Cómo funciona el lazo

- **Qué selecciona:** un trazo entra si al menos la mitad de su longitud queda dentro (`Cerco.kt`). El lazo se cierra solo. Un toque fuera quita la selección; tocar encima no la mueve.
- **Arrastrar a otra hoja:** lo seleccionado pasa por encima del borde y queda en la hoja donde cae su centro, entero dentro. Cerca del borde de la pantalla las hojas se desplazan, hasta donde hay hojas listas: para ir más lejos se suelta y se vuelve a coger. Si la de destino no está lista, no sale de la suya.
- **Entre dos hojas** hay un paso en cada historial, enlazados (`Traslado.kt`): deshacer o rehacer en una pone de acuerdo a la otra, también con lo cortado y pegado, aunque la de origen sea de un cuaderno ya cerrado. Mientras se pueda deshacer, ninguna de las dos se suelta de la memoria. En el disco primero se escribe la de destino; si falla, la de origen no borra nada.
- **Al arrastrar** se mueve un dibujo grabado una sola vez. Los trazos se rehacen al soltar, desde sus puntos originales y en otro hilo (`Seleccion.kt`). Cualquier otro cambio de la página espera a que estén, así que «Deshacer» siempre revierte lo último.
- **El tamaño** cambia sin deformar, y el grosor con él. Se guarda el grosor exacto, pero cada pincel dibuja dentro de sus límites: algo muy ampliado puede verse más fino de lo esperado.
- **Al girar** no gira la punta de los pinceles con ángulo fijo, como el resaltador: el trazo puede cambiar un poco de ancho.
- **Lo copiado** dura mientras la app siga abierta. Al copiar o cortar se suelta la selección y aparece «Toca donde quieras pegar»: **un** toque, con el lápiz o con un dedo, lo pega ahí, en cualquier hoja. Deja de esperar al pegar, rodear otra cosa, deshacer, cambiar de herramienta o tocar la X.
- **Lo cortado sigue en su hoja**, atenuado, hasta que se pega: si se deja de esperar o se cierra la app, no se ha movido nada. Atenuarlo es un velo encima (`Lazo.dibujarLoCortado`); la hoja no se repinta.
- **El botón «Pegar»** va a la hoja que más se ve: al mismo sitio si está a la vista y, si no, al centro de lo que se ve.
- **Lo pegado** queda entero dentro de la hoja y se ve del mismo tamaño aunque la hoja sea de otro ancho.
- `Recuadro.kt` es solo geometría y sirve también para imágenes y textos.

### Cómo funciona enderezar

Se decide al levantar el lápiz, con los puntos ya escritos: si al final estuvo quieto medio segundo y el trazo se parece a una figura, se reemplaza (`Enderezar.kt`). No añade trabajo mientras el lápiz se mueve. «Deshacer» devuelve lo dibujado.

A cambio, no se ve la figura hasta levantar. Para mostrarla antes haría falta, en `LienzoView`, un aviso programado que se aplace con cada movimiento; al cumplirse, terminar el trazo en curso y dibujar la figura. Conviene hacerlo solo después de probar en la tablet que lo actual reconoce bien.

### Cómo encajarían la regla, el láser y la cinta

- **Regla:** un `Recuadro` girable con dos dedos, dibujado encima de la hoja. Lo difícil es que el trazo se pegue al borde: hay que proyectar cada punto antes de dárselo a `androidx.ink`, en el camino del lápiz. Alternativa sin riesgo: corregirlo al levantar, como al enderezar.
- **Puntero láser:** un `Utensilio` que guarda los últimos puntos con su hora y los dibuja desvaneciéndose en `dibujar`. No toca la página ni el historial. Solo debe pedir fotogramas mientras quede algo por borrar.
- **Cinta para estudiar:** no es tinta, es un objeto de la página: necesita el lugar propio que prepara `hoja-objetos`, con un `Recuadro` y un color. Si está destapada es algo de la pantalla y no se guarda. Se mueve y se cambia de tamaño como lo seleccionado, con `Control.LADOS`.

## 3. Añadir cosas a la página

| Función | Qué hace | Esfuerzo | Prioridad |
|---|---|---|---|
| **Tipo de hoja** | Blanca, líneas, cuadrícula o puntos; separación, grosor, opacidad y color de las guías, y color de la hoja | Medio | 1 |
| **Imagen o foto** | Desde la galería o la cámara; se mueve, se recorta y se escribe encima | Grande | 2 |
| Cuadro de texto | Texto con teclado, tamaño y color | Grande | 2 |
| Enlace | Entre zonas de dos páginas, en ambos sentidos, o a una cita de MI lector | Medio | Hecho |
| Mis recortes | Guarda dibujos o firmas para volver a usarlos | Medio, después del lazo | 3 |
| Notas adhesivas | Un papelito de color encima de la hoja | Medio | 3 |
| Tabla | Casillas que se ajustan | Grande | — |
| Audio sincronizado | Graba y vuelve a lo que escribías en ese momento | Grande | — |

**Estado:** el tipo de hoja, las imágenes desde la galería y los cuadros de texto están construidos y falta probarlos en la tablet. Faltan la cámara y el recorte de fotos.

**Enlaces y recortes.** El [pincel de enlaces](enlaces-entre-notas.md) conecta páginas con iconos o zonas sin modificar la tinta. Las [citas de MI lector](puente-milector.md#enlaces-al-libro) conservan su propio destino. Quedan pendientes los enlaces web y los recortes de grupos de trazos y objetos.

## 4. Gestos, lápiz y comodidad

| Función | Qué hace | Esfuerzo | Prioridad |
|---|---|---|---|
| **Mover la hoja con un dedo** | Con deslizamiento al soltar | Pequeño | Hecho |
| Deshacer con dos dedos | Toque con dos dedos deshace; con tres, rehace. Cada uno se apaga en la configuración | Pequeño | Hecho |
| Botón del lápiz a tu gusto | Borrador, lazo, último pincel o nada | Pequeño | Hecho |
| Segundo botón del lápiz | Borrador, lazo, último pincel, deshacer o nada. Se puede elegir cuando «Probar los botones» lo detecta ([cómo](botones-lapiz.md)) | Medio | Hecho, falta probarlo |
| Que el lápiz no borre sin querer | Solo si el botón o la punta ya venían en el aire, y se puede impedir del todo ([cómo](borradores.md#que-el-lápiz-no-borre-sin-querer)) | Medio | Hecho, falta probarlo |
| Barra de una línea | Fija arriba y con todas las herramientas; ya no se pone a un lado | Medio | Hecho |
| Barra flotante de favoritos | Los instrumentos guardados a un toque, sobre la hoja | Medio | Hecho |
| Ver dónde caerá el lápiz | Punto con el color y grosor al acercar el lápiz | Pequeño | Hecho |
| Ampliar la página | Espacio en blanco o con guías a cualquier lado, también junto a un PDF, en una página o en todo el cuaderno | Grande | Hecho; falta medirlo en la tablet |
| Hojas seguidas hacia abajo | Se baja de una a otra sin cortes, y al final siempre hay una en blanco que solo se guarda si se escribe en ella. Sustituye a pasar de página deslizando de lado | Grande | Hecho; falta medirlo en la tablet |
| Páginas seguidas u hoja larga | Escribir sin saltar de página | Grande | 2 |
| Bloquear el zoom | Para que la mano no lo cambie | Pequeño | Hecho |
| Configuración | Una tuerca en el inicio y otra fija en la barra abren lo mismo: gestos, botones del lápiz y pantalla (`Configuracion.kt`) | Pequeño | Hecho, falta probarlo |
| Pantalla completa | Oculta las barras y deja solo la hoja | Pequeño | Hecho |
| Mantener la pantalla encendida | Con una hoja abierta no se apaga sola. En el inicio y fuera de la app, lo normal de Android. Se puede quitar en la configuración | Pequeño | Hecho, falta probarlo |
| Ventana de aumento | Escribir grande en un recuadro y que salga pequeño | Grande | 3 |

El «acercar el lápiz» depende de que la tablet lo informe, y cambia según el fabricante.

**Cómo se reconocen los gestos.** `Gestos.kt` decide sin conocer Android y tiene sus pruebas; `LienzoView.kt` solo le pasa los toques. El lápiz siempre gana: mientras escribe, y durante 0,4 s después de alejarse, los dedos no cuentan. Si la mano movió la hoja justo antes de llegar el lápiz, la hoja vuelve a su sitio. Se pasa de página solo si la hoja ya está en ese borde y el movimiento es claramente horizontal.

**Cómo funcionan la barra y la nube.** Está en [diseno/reglas-escritura.md](diseno/reglas-escritura.md).

- `VistaFavoritos.kt` es una vista de Android pequeña, al lado del lienzo: lo que ocurre fuera de ella no pasa por ahí, y mientras se escribe no se recompone.
- `SitioFavoritos.kt` calcula el lugar sin conocer Android y tiene sus pruebas. Guarda la posición como parte del espacio libre: al girar la tablet, lo pegado a un borde sigue pegado. Si la franja de MI lector o el botón de salir de pantalla completa la alcanzan, se aparta y después vuelve.
- La mano no elige nada: se descartan los contactos grandes y los de dedos mientras el lápiz escribe o acaba de estar cerca. Si ya se sabe al bajar, el toque pasa al lienzo como si la barra no existiera.

**Páginas seguidas u hoja larga: qué haría falta.**

1. Hoy el lienzo tiene una sola `Hoja` abierta, y de ella dependen `Pagina`, el historial, el guardado y los utensilios. Habría que tener varias abiertas (la visible y sus vecinas) y saber en cuál cae cada trazo.
2. Decidir qué pasa con un trazo que cruza de una página a otra, y si «Deshacer» es de la página o del cuaderno.
3. Cargar y soltar páginas al desplazarse, sin leer del disco ni grabar trazos mientras el lápiz escribe. El fondo de PDF guarda hoy una sola página: necesitaría una imagen por página visible y un límite de memoria.
4. La hoja larga es otra función: una página que crece. El formato ya guarda el alto de cada página, pero habría que repartirla al exportar a PDF.

Conviene empezar por ver la página vecina sin poder escribir en ella, y medir.

## Tres piezas que hay que construir una sola vez

1. **Reemplazar en un solo paso.** Mover, recolorear y borrar una parte significan quitar unos trazos y poner otros. El historial hoy solo agrega o borra: necesita un paso que haga las dos cosas para que «Deshacer» lo revierta de una vez.
2. **Selección.** El lazo, su recuadro y sus controles sirven también para imágenes, textos y recortes.
3. **Objetos en la página.** Hoy una página solo guarda trazos. Imágenes y textos necesitan un lugar propio en el formato, en Drive y en el PDF. Debe diseñarse sobre lo que deje la importación de PDF, que ya añade el fondo de página.

## Orden recomendado

1. **Comodidad inmediata:** mover con un dedo, deshacer con toques, tamaño del borrador, solo resaltador, volver al pincel, vaciar la página y botón del lápiz.
2. **Corregir sin rehacer:** paso de reemplazo, borrador parcial, lazo y copiar entre páginas.
3. **La hoja y la barra:** tipos de hoja, barra compacta, pantalla completa y pasar de página.
4. **Añadir:** objetos en la página, imágenes y texto.
5. **Precisión y estudio:** formas rectas, regla, láser, cinta y convertir letra en texto.

Las fases 1 y 2 tocan `LienzoView.kt`, `Pagina.kt` e `Historial.kt`; las dos primeras los está cambiando la rama de importar PDF. Conviene unir esa rama antes de empezar.

**Regla para todas:** ninguna puede añadir trabajo mientras el lápiz está en movimiento. Cada fase se compara con el medidor antes de darla por buena. Cómo, y qué revisar en cada rama: [rendimiento.md](rendimiento.md).

## Fuentes

[Versiones de androidx.ink](https://developer.android.com/jetpack/androidx/releases/ink) · [Geometría en Ink](https://developer.android.com/develop/ui/views/touch-and-input/stylus-input/ink-api-geometry-apis) · [Funciones avanzadas del lápiz](https://developer.android.com/develop/ui/compose/touch-input/stylus-input/advanced-stylus-features) · [ML Kit Digital Ink](https://developers.google.com/ml-kit/vision/digital-ink-recognition)
