# Exportar a PDF

Desde el menú **⋮** de un cuaderno o desde **Más** en una página: página actual, cuaderno entero o intervalo. Se puede guardar con el selector de Android o compartir con otra app. No usa Drive ni pide permisos.

## Cómo funciona

1. Se guarda la página abierta. Si no se puede, se avisa y no se exporta: faltaría lo último escrito.
2. El PDF se crea completo en `cache/exportar/{id}/`, en segundo plano y con menos prioridad que el lápiz.
3. Solo entonces se comparte o se copia al destino. Si se cancela o falla, se borra lo que quedó a medias. Si el destino no permite borrar, se intenta dejar el archivo vacío.

- `PdfCuaderno.kt` escribe el PDF. `Exportacion.kt` lleva el proceso, `ArchivosExportados.kt` los archivos y nombres, `DialogoExportar.kt` la pantalla y `EntregaPdf.kt` el paso a otras apps.
- Las otras apps solo pueden leer el PDF que se les comparte (`ProveedorPdf`, `xml/exportados.xml`), nunca la carpeta de las notas.
- Un PDF compartido se conserva 24 horas, por si la otra app tarda en leerlo, y se borra al abrir la app o al volver a exportar. Uno guardado se borra de la caché enseguida.

## El archivo

- 1000 unidades de página son 210 mm. La hoja normal sale como A4 exacto; las demás, con su propio `ancho` y `alto`.
- Los trazos son formas rellenas, nítidas al ampliar. El orden es fondo, líneas o cuadrícula, imágenes y textos, resaltador y tinta. Los textos van como formas: se ven igual en todas partes, pero sin emojis y sin poder buscarse. De una imagen que falte se ve su marco vacío.
- Solo hay una página en memoria a la vez.
- No se usa `PdfDocument` de Android: guarda todas las páginas hasta el final y no avisa si el disco se llena mientras escribe.

## Páginas con un PDF de fondo

`crearPdf` recibe `fondo`, que por cada página devuelve una imagen JPEG (`FondoPdf`) o null. `Exportacion.kt` la dibuja a unos 240 puntos por pulgada desde el PDF original. Si falta el original o no se puede dibujar, avisa y no exporta: las notas sueltas no se entenderían.

La versión en memoria, que usa Drive, no recibe ni el fondo ni las imágenes: por eso los cuadernos importados todavía no tienen allí su PDF.

Con una imagen se pierde el texto del original: no se puede buscar ni copiar, y se ve menos nítido al ampliar. Para conservarlo:

| Opción | A favor | En contra |
|---|---|---|
| Imagen | Funciona en todas las tablets con lo que ya hay | Sin texto; archivos más grandes |
| Imagen y texto invisible encima | Se puede buscar y copiar | `getTextContents` necesita Android 15 o su módulo actualizado; hay que colocar bien el texto |
| Añadir los trazos al PDF original con Android (`PdfRenderer.Page.addPageObject` y `write`) | Conserva todo, sin bibliotecas | Android 16 QPR2, o 12 y posteriores con el módulo de PDF actualizado; falta probar la transparencia y cómo mezclar páginas de varios archivos |
| Biblioteca como PdfBox-Android | Conserva todo desde Android 10 | Varios MB más, más memoria y PDF dañados o protegidos que tratar |

Hoy se usa la imagen. Si se echa en falta el texto, probar los objetos de Android en la tablet y dejar la imagen como alternativa.
