# Imágenes que se manejan mientras se escribe

Diseño del 23-12-2026. Muestra: [diseno/imagenes.html](diseno/imagenes.html). **Ya están el guardado, las salidas y elegir y mover con el dedo. El menú, pegar, recortar en pantalla y bloquear esperan el visto bueno de Juan.**

## La regla

**El dedo maneja, el lápiz escribe.** Nada de cambiar de herramienta.

| Gesto | Qué hace |
|---|---|
| Toque quieto con un dedo sobre una imagen o un texto | Lo elige, aunque esté en otra hoja de las que se ven |
| Arrastrarlo a otra hoja, también un enlace al libro | Queda en la hoja donde cae su centro, entero dentro y elegido. Cerca del borde de la pantalla las hojas se desplazan. Un «Deshacer» lo devuelve |
| Arrastrar con el dedo lo elegido, o sus controles | Lo mueve, agranda o gira |
| Arrastrar con el dedo en otro sitio, o algo sin elegir | Mueve la hoja, como siempre. Lo elegido sigue elegido |
| Dos dedos | Amplían la hoja, también encima de la imagen; el toque de dos dedos sigue deshaciendo, si no se apagó en la configuración |
| Lápiz, en cualquier sitio | Escribe con el pincel de siempre y suelta lo elegido |
| Toque quieto fuera | Suelta lo elegido |
| Dedo quieto medio segundo en un sitio vacío, con algo copiado | «Pegar aquí» |

- **Palma:** valen los filtros de hoy: nada elige con el lápiz cerca o con un contacto grande. Si el dedo que arrastra crece como una palma, la imagen vuelve a su sitio.
- **«Escribir con el dedo»:** el dedo deja tinta, así que no elige. Se usa el botón Imagen, como hasta ahora.
- **Frenar la hoja** con el dedo mientras se desliza no elige nada.
- La herramienta Imagen sigue igual, y ahí el lápiz también mueve.

## Recortar

- Se ve la foto entera, con lo que se quita oscurecido. Se arrastran bordes, esquinas o el centro, con dedo o lápiz. Se acepta con «Listo» o tocando fuera; «Foto completa» lo quita.
- Se guarda `recorte` en la imagen: `izquierda`, `arriba`, `derecha` y `abajo`, de 0 a 1. El original no se toca.
- `x`, `y`, `ancho` y `alto` siguen siendo los de la **foto entera**. Por eso **una versión anterior la muestra completa, en su sitio y sin deformar**, y no hace falta subir el formato: nadie se queda sin abrir sus notas. A cambio, allí se vuelve a ver lo recortado y puede tapar otra imagen, nunca la tinta.
- Lienzo, PDF, SVG de Drive, portadas e imagen para MI lector salen de `Piezas.kt`, que lleva el recorte. A las copias llega solo la parte visible.

## Bloquear

- Campo `bloqueado`. Lo hace cumplir `Hoja`, no el menú: ningún camino puede mover, cambiar o borrar lo bloqueado. «Deshacer» sí lo atraviesa.
- Arrastrar encima mueve la hoja. Al tocarla se ve un borde gris con candado y «Desbloquear».
- Una versión anterior no conoce el bloqueo, pero lo conserva.
- «Vaciar la página» solo borra tinta: las imágenes y los textos ya se quedaban.

## Optimización

1. **Con el lápiz, nada nuevo por punto.** Al apoyarlo solo se marca un campo; **no se repinta nada**, porque repintar el lienzo repite todos los trazos justo antes del primer punto. Los controles siguen a la vista hasta levantar el lápiz, y ahí se quitan. Buscar qué hay bajo el dedo ocurre una vez, al levantarlo, y solo mira los objetos, nunca los trazos.
2. **Al recortar, la hoja es una foto** (`CapaHoja.congelar`) y solo cambia el velo. El lápiz no escribe hasta terminar. Se guarda una vez, al aceptar.
3. **Mover usa el mapa ya cargado** y guarda al soltar. Sí repinta la hoja en cada paso, porque la imagen va debajo de la tinta: hay que medirlo con una hoja llena. Si va a tirones, la salida es mostrar la imagen por encima de la tinta mientras se arrastra; se ve distinto, así que se consultaría antes.
4. **Las copias comparten archivo y mapa de bits.** El recorte se aplica al dibujar: cambiarlo no lee el disco. La nitidez se calcula para la foto entera y para la mayor de sus copias.
5. **Memoria:** el límite de 8 millones de píxeles (32 MB) por hoja no cambia. Una foto muy recortada y muy ampliada se ve menos nítida, porque se carga entera.
6. **Al exportar**, recortar lee antes la foto reducida, con 48 MB como máximo, y la suelta.

## Textos

Elegir, mover, copiar, cortar, duplicar, bloquear, orden y borrar son los mismos para los textos, sin código aparte. Recortar es solo de imágenes.

## Comprobar en la tablet

- Medidor, «Al apoyar»: con una imagen elegida y sin ella.
- Arrastrar una imagen en una hoja con 5000 trazos.
- Una foto vertical de la cámara, recortada, en la pantalla y en el PDF.
