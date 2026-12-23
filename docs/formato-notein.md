# El formato de copia de Notein

Qué hay dentro de una copia de Notein (comprobado con la versión 2.1.80) y cómo se corresponde con Las notas. Sirve para que Juan pueda traer sus propias notas. Se describe el formato de los datos; no contiene código ni recursos de Notein, ni nada de ninguna nota.

La conversión se hace en el PC, con un programa que no está en este repositorio. La app importa el resultado sin saber nada de Notein: [importar-notas.md](importar-notas.md).

## La copia

Un ZIP sin contraseña con:

| Entrada | Contenido |
|---|---|
| `n_{uuid}/{nombre}.in` | Una nota |
| `folder_tree/folder.tree` | Las carpetas |
| `template_{uuid}/….template` | Plantillas de hoja propias |

Los tres tipos son, a su vez, ZIP. Los nombres pueden traer cualquier carácter y la extensión del PDF, mayúsculas: no usarlos nunca como ruta.

**Carpetas.** `folder_tree.json` es una lista plana: `id`, `title`, `parentId` (ausente en la raíz), `sortKey` (a veces), `creationTime`, `lastModificationTime`, `inTrashBin`, `favorite`, `coverColor`. Las fechas son milisegundos desde 1970.

## Una nota (`.in`)

| Entrada | Contenido |
|---|---|
| `note_meta.json` | `id`, `title`, `parentId` (su carpeta), fechas, `inTrashBin`, `totalPagesCount`, `unboundedNote` |
| `note_database_note_{id}_db` | Base SQLite, versión 25. **Puede traer `-wal`: hay que extraerlo junto a ella** o se pierde lo último |
| `note_image_{uuid}.png` | Imágenes de la hoja |
| `note_pdf_…`, `note_local_uri_theme_…` | PDF e imágenes de fondo |
| `note_audio_{uuid}.m4a` | Grabaciones |

No hay miniaturas ni una imagen de cómo se veía la nota.

### Páginas

- **El orden y cuáles existen los da `page_list`**, en la fila de `NoteContentEntity` cuyo `id` es el de la nota; puede haber otras filas. En `PageEntity` quedan además la hoja modelo (`default_page_id`) y las de la papelera (`is_in_trash_bin`).
- `paper_spec` trae `width` y `height`. Con `page_orientation` = `HORIZONTAL` se intercambian. Un A4 mide 1240 × 1754.
- `paper_padding` es el espacio añadido alrededor. **`paper_spec` ya lo incluye:** la hoja original es el total menos el margen.
- **El 0,0 es la esquina de la hoja original**, no la del margen: a la izquierda y arriba hay coordenadas negativas.
- `paper_theme` es el fondo: `PdfPaperTheme` (archivo y `pageNum`, desde 0), `LambdaPaperTheme` (color, y guías en `paperStyle`: cuadrícula, puntos o blanca, con `requiredItemSpace` y `foregroundAlpha`) o `LocalUriPaperTheme` (una imagen).
- `unbounded` = 1 es una hoja sin límites.
- El mismo `id` de página o de trazo aparece en varias notas cuando se duplicó una.

### Trazos (`StrokeEntity`)

Un trazo está en una sola de estas tres columnas. `left`, `top`, `right` y `bottom` son su recuadro, útil para comprobar la lectura.

1. **`record_json`**, casi todos: `type`, `color` (ARGB con signo), `width` y `points` con `x`, `y`, `p` (presión) y `action`. No guarda tiempo ni inclinación.
2. **`ink_stroke_json`**: entradas de `androidx.ink` con tiempo, presión, inclinación y orientación, el pincel, `strokeToWorldTransform` y `worldToViewTransform`.
3. **`ink_stroke_blob`**: lo mismo en protobuf. Campos: 1 id, 2 capa, 3 fecha, 4 grosor, 5 color, 7 pincel, 9 centímetros por unidad, 10 pares `x, y` (float32), 11 grupos de cinco float32 (tiempo, presión, inclinación, orientación, cm por unidad), 12 y 13 las dos matrices de 3 × 3 por filas, 14 parámetros del pincel (`pressure_correct`, un exponente).

En 2 y 3 el color son 64 bits y el ARGB está en los 32 altos. La posición en la página es **aplicar las dos matrices seguidas**, primero `strokeToWorld` y luego `worldToView`, pese a su nombre.

| `type` | Pincel | En Las notas |
|---|---|---|
| 0 | Pluma: diámetro = `width` × presión | `BOLIGRAFO` con presión 1 |
| 1 | Grosor fijo | `BOLIGRAFO` sin presión |
| 2 y 9 | Resaltador, al 50 % | `RESALTADOR` sin aplanar |
| 5 | Línea recta de dos puntos | `BOLIGRAFO` sin presión |
| 10 | Lápiz | `GRAFITO`, parecido |
| 11 | Cinta para tapar | Trazo opaco; ya no se destapa |

### Formas, imágenes y lo demás

- `ShapeEntity`: puntos y `type`. 7 recta; 1, 2, 3, 4 y 5 polígonos; 6 círculo; 8 elipse; 0 curva que pasa por el segundo punto; 23, ejes. `blend_mode` distinto de -1: resaltado. Se convierten en trazos.
- `ImageEntity`: `uri` (solo cuenta el nombre del archivo), `bounds`, `rotation` en grados y `fixed`, que pasa a `bloqueado`.
- `TextBoxEntity`, `HyperLinkEntity`, `OutlineEntity` (índice), `CommentEntity`, `QuoteEntity`, `AudioFileEntity` y `AudioSyncRecordEntity` (a qué segundo se hizo cada trazo).

## Conversión

Factor: 1000 / lado corto de la hoja original.

- **Identificadores propios y fijos**, calculados a partir del de la nota, la página y el trazo. Resuelven los repetidos y hacen que importar dos veces no duplique.
- **Lo que no guarda tiempo** recibe 5 ms por punto: `androidx.ink` lo necesita para suavizar.
- **La letra** queda por debajo del grosor mínimo de la barra, en unas 0,35 unidades. Lleva la marca `fino` ([pinceles.md](pinceles.md#letra-más-fina-que-la-de-la-barra)).
- **Las formas** llevan puntos intermedios: con solo las esquinas, el suavizado las redondearía.

## Qué se comprobó

Con un lector de prueba en el PC, sobre una copia real:

- Cada punto convertido coincide con el original (diferencia menor de 0,001 unidades).
- Los trazos de una muestra repartida por todas las notas coinciden con el recuadro que guardó Notein.
- `Formato.leerPagina` abre todas las páginas convertidas y las vuelve a guardar. También las que llevan margen.

**Falta:** verlo dibujado por `androidx.ink`, compararlo con la pantalla de Notein y medir en la tablet la importación, la apertura y la subida a Drive.
