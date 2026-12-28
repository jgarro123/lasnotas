# Reglas de la pantalla de escritura

Cómo están hechas la barra, la nube y sus paneles, y qué respetar al añadir algo. La muestra aprobada es [escritura.html](escritura.html).

## Las partes

| Parte | Qué es | Archivo |
|---|---|---|
| Barra | Una línea de 48 dp, fija arriba, con todas las herramientas. Es donde se configura todo | `Interfaz.kt` |
| Panel | Lo que se despliega bajo el botón tocado. Uno a la vez | `Paneles.kt`, `VistaPanel` |
| Nube | Los favoritos, flotando. Solo se usan: aquí no se configura nada | `Nube.kt`, `VistaFavoritos.kt` |
| Opciones | Lo que se puede hacer con lo elegido con el lazo, o con una imagen o un texto, a su lado | `Opciones.kt`, `VistaOpciones` |
| Avisos | La franja de MI lector y lo que no se pudo guardar | `AvisosHoja` |

`Mando.kt` decide qué hace cada botón, esté en la barra o en la nube.

## Cómo se comporta

- El primer toque elige; el segundo, sobre un pincel o el borrador, abre sus ajustes. En imagen y texto, el segundo añade.
- La cadena activa el [pincel de enlaces](../enlaces-entre-notas.md). Otro toque configura el tipo, el color y las medidas. Una zona se traza entre esquinas y admite retroceder, ajustar los lados y moverla. Solo «Listo» abre la elección de cuaderno. El destino usa un segundo lienzo con desplazamiento y zoom, sin escribir tinta. El segundo «Listo» guarda los dos extremos y «Listo e ir» abre el destino.
- Escribir en la hoja cierra el panel. El toque del lápiz solo lo esconde; lo demás se hace al levantarlo.
- La nube admite pinceles (con su color y grosor; se puede repetir el tipo), colores y herramientas. En un borde lateral queda de pie y en medio, acostada. Tocar el asa la pliega.
- El fondo (blanca, líneas, cuadrícula o puntos) se cambia de un toque en su panel, en la barra o en «Más opciones». El color y las medidas siguen en su ventana. En una página de PDF el panel explica por qué no cambia.
- Ampliar la página se hace en el esquema de su panel (`PanelAmpliar.kt`), no sobre la hoja: ahí la página llena el ancho y no hay sitio para tirar del borde. Un toque pone media, entera o nada; arrastrar o − y + dan otra medida. La hoja cambia una vez, al soltar. Achicar nunca esconde lo escrito. La muestra aprobada es [ampliar-pagina.html](ampliar-pagina.html).
- Un color se aplica al tocarlo, sin «Aceptar». Al mezclar, al levantar el dedo.
- Con menos de 600 dp de ancho, las páginas y «Mi nube» pasan al menú.

## Añadir una herramienta

1. Su línea en `Util` (`Utiles.kt`), en el grupo que le toque. El nombre en mayúsculas se guarda: no se cambia después.
2. Su icono en `Util.icono` (`BarraEditor.kt`).
3. Qué hace, en `Mando.usar`.

Con eso sale en la barra, en «Mi nube» y se puede marcar como favorita.

## Colores y medidas

`Tema.kt` tiene todos los de las barras: blanco o casi negro, y esmeralda `#048464` para lo elegido dentro de los paneles, nunca en la barra ni en la nube: al lado de una tinta parece otra tinta. El vino `#4C042C` es solo para MI lector. Alrededor de la hoja va un gris neutro (`#222222` en oscuro, `#ECECEC` en claro): Juan rechazó el verde.

- Botones de 48 dp. Lo elegido se nota sin color: el pincel y el borrador asoman 8 dp más; las demás herramientas llevan un aro del color de los iconos, como el color elegido en la paleta. Juan rechazó la raya verde.
- En la nube, cada pincel lleva abajo su grosor (`Medida`), igual que en el panel y sobre el color de su tinta. Plegada lleva el actual. Si se escribe con uno que no está en la nube, el número sale en el asa. Juan lo prefirió en todos y no solo en el elegido: distingue dos del mismo tipo.
- Paneles con esquinas de 22 dp y seis colores por fila.
- Iconos propios de línea fina en `Iconos.kt`, sobre una cuadrícula de 24.
- Todo botón tiene nombre para el lector de pantalla.

## Inicio y carpetas

- Las carpetas son las protagonistas: grandes y con dibujo (`Obras.kt`). Los cuadernos van después, más pequeños.
- El fondo es blanco o negro. El color lo ponen los dibujos: esmeralda, verde profundo y gris; el vino, solo en lo de MI lector.
- El dibujo lo asigna la app por orden de creación. No cambia al renombrar, mover o borrar carpetas.
- La carpeta de un libro de MI lector muestra su portada entera, centrada al 86 % sobre el vino, igual en la lista y en su cabecera. Un filo claro la separa del fondo si es oscura. Sin portada queda el dibujo.
- La imagen que se elige para una carpeta o un cuaderno gana a todo lo anterior: [imagenes-propias.md](imagenes-propias.md).
- Las piezas se mueven arrastrándolas o eligiendo varias: [mover-notas.md](../mover-notas.md). Lo elegido lleva un círculo sin color y la carpeta que recibe, un marco.
- Dentro de una carpeta no hay franja de color: su dibujo en un recuadro, su nombre y los cuadernos con la imagen de su primera página.
- Esas imágenes (`Portadas.kt`) se hacen de una en una, con prioridad baja, y se guardan en la caché. Al abrir una hoja se abandona la que esté a medias: nada trabaja mientras se escribe.

### Las animaciones del inicio

- `Entrada.kt` pone la franja de arriba, con la pieza de `secuencias/`. Al abrir la app, la que toque se ve en el centro y sube a la franja sin empezar de nuevo: es la misma, vista desde dos sitios. Sube a los 2,5 segundos como tarde, y arranca en la imagen donde ya se ve algo.
- La entrada sale solo si la app arranca desde cero y desde su icono. No sale al girar, al volver de una hoja ni desde MI lector, y se quita con un toque o si hay un aviso, un error o una versión nueva.
- Con una hoja abierta no queda ninguna: ni temporizador ni imágenes.
- Sin los PNG en `app/src/main/assets/secuencias`, el inicio muestra la frase grande de siempre. Un dibujo nuevo no se añade hasta saber que se puede publicar.
- Qué animación sale en cada sitio, a qué velocidad y con qué descanso está en `secuencias/apps/las-notas.json`; los dibujos, en `secuencias/biblioteca`. No se tocan a mano los de `assets`: se ejecuta `node secuencias/montar.mjs`.
- En la franja salen al azar, también la primera, sin repetir la última que se vio aunque se haya cerrado la app. Para sumar una, se mete en la biblioteca, se añade su nombre a `animaciones` y se ejecuta `montar.mjs`.
- La franja mide siempre lo mismo. La animación que no cabe en 400 × 80 se ve entera y apoyada abajo, llenando el alto: con una escala entera, las orcas que soplan quedaban en la mitad en una pantalla de 2560 × 1600. El salto queda a la izquierda del centro (`lugar` 0,25), porque Juan lo pidió.
- Las orcas que soplan (`orcas-isla`) y el salto con espuma (`orca-salto`) se hicieron con herramientas a partir de fotogramas de dos videos de orcas. Juan decidió publicarlas el 24-12-2026; no consta un permiso de quienes grabaron los videos.
- La orca que salta la hizo Juan con Codex (OpenAI), como los pinceles, y valen las mismas condiciones. Aquí solo se redujo a su tamaño original y se igualó la altura del agua.
- El descanso entre saltos son imágenes vacías al principio de cada una. La entrada se lo salta.

## Los pinceles

Cada uno son dos imágenes en `res/drawable-nodpi`: `pincel_x_tinta`, que toma el color, y encima `pincel_x`, el cuerpo. Los originales están en [pinceles/](pinceles/). Son imágenes creadas con Codex, de OpenAI. Sus [condiciones](https://openai.com/policies/row-terms-of-use/), consultadas el 22-12-2026, dejan lo generado en manos de quien lo pide; no se pueden presentar como hechas por una persona.

## Lo que no se puede romper

- Nada se recompone ni se anima mientras el lápiz escribe.
- Lo que flota son vistas de Android al lado del lienzo, no encima: rechazan la mano apoyada y le pasan el toque.
- Lo guardado por versiones anteriores se sigue leyendo; lo que no se entiende se omite sin perder lo demás.
