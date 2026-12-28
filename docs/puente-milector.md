# Puente con MI lector

Desde un libro de MI lector se abre una hoja de Las notas, se escribe y se vuelve al mismo sitio. MI lector muestra una imagen de la hoja; la tinta nunca sale de aquí. Todo ocurre en la tableta, sin internet.

El acuerdo completo, versión 1, está en el proyecto MI lector: `docs/nota-escrita.md`, §4. Aquí va lo que hace Las notas.

## Abrir o crear

- `MainActivity` recibe `io.github.jgarro123.lasnotas.ABRIR_NOTA`. `PeticionNota.leer` valida todo antes de hacer nada, porque cualquier app podría enviarla.
- `AlmacenNotas.abrirNota` abre la hoja o crea de una sola vez las carpetas que falten, el cuaderno y su página. Si ya existe no cambia su nombre ni su carpeta.
- Se abre por la última página o, si tiene páginas de un PDF, por donde se dejó.
- Pregunta antes de seguir si MI lector ya la había mostrado y aquí no está, o si algo está en la papelera. Nunca crea otra en lugar de una borrada.
- Si la app está ocupada o hay un texto a medio teclear, la petición espera (`Libreta.pedir`). Se atiende una sola vez, aunque gire la pantalla.
- Si se pierde la biblioteca, las hojas de MI lector vuelven a su cuaderno con el mismo id.

## La portada del libro

La petición puede traer `portada`, y con ella se ilustra la carpeta `milector-libro-{libroId}`. Un MI lector anterior no la manda y no pasa nada.

- Solo vale `content://io.github.jgarro123.milector.fileprovider/portadas/{libroId}`, con el `libroId` de esa petición, y si quien ofrece esa dirección es MI lector, por su certificado. Con cualquier otra, la nota se abre sin portada.
- `PortadasLector.recibir` la copia en cuanto llega la petición, en un hilo propio: la hoja no la espera. Llega con cada petición, así que también la reciben las carpetas que ya existían, aunque se hayan renombrado o movido. Si es la misma, no se escribe.
- `PortadasLibro.guardar` deja de leer al pasar de 1 MB, mira los primeros bytes (JPEG, PNG o WebP, diga lo que diga la otra app), las medidas (hasta 6000 por lado y 24 millones de píxeles) y que se pueda abrir entera. Si algo falla se conserva la anterior y, si no había, el dibujo.
- Está en `noBackupFilesDir/portadas-lector`: Android no la borra al limpiar la caché, y no va en las notas, ni en Drive, ni en las copias de Android. Tras cambiar de tableta vuelve con la siguiente petición de cada libro.
- Con una hoja abierta no se lee ni se dibuja ninguna. Solo puede coincidir con la hoja la copia de la que acaba de llegar, una vez y con prioridad baja.

## Enlaces al libro

Un cuaderno del libro o de un capítulo reúne notas de muchos pasajes. Cada una puede llevar una etiqueta con la cita, «↗ adarga antigua», que vuelve a ese pasaje. El acuerdo está en MI lector: `docs/cuadernos-enlazados.md`, §5, y `docs/espina-y-cuadernos.md`, §5. El `contrato` sigue en 1.

**Pedirlo.** `ABRIR_NOTA` admite `enlaceId` y `enlaceTexto`: van juntos, y solo con `general` o `capitulo`. Si no, se rechaza la petición. El texto admite 2000 caracteres; se anuncia con `cita-completa` en `funciones`, y sin eso MI lector manda 300.

`enlaceLetra` es opcional y se anuncia con `letra-cita`: el id de la letra con que se lee el libro, como en el catálogo de MI lector (`newsreader`, `literata`…). MI lector lo manda siempre que lee ese anuncio. Si no cumple `[a-z0-9-]{1,40}` se ignora ese dato, y si es de una letra que aquí no está se usa la de siempre: la nota se abre igual.

- Si el enlace ya está en el cuaderno, se abre su hoja y se señala un momento. No cambia nada, tampoco su texto. Vale igual si se ve como cuadrito: no se añade otra cita.
- **Con copias de un enlace** se va a la primera cita de todo el cuaderno, en orden de lectura, y si no hay ninguna, al primer cuadrito. Las hojas activas van antes que la papelera: un cuadrito a la vista gana a una cita borrada. `laQueVale` lo decide en `abrirConEnlace` y en la hoja abierta, y MI lector sigue la misma regla.
- Si no está, se pone debajo de lo último escrito, en la última hoja que no sea de un PDF, con unos 5 cm libres debajo. Si no caben, va en la hoja en blanco del final. Se decide con la hoja ya abierta y el lápiz levantado: nunca tapa nada.
- Queda el lápiz elegido y la hoja colocada en ese sitio. «Deshacer» lo quita.
- Si se borró aquí, pedirlo otra vez lo crea de nuevo. Si su hoja está en la papelera, se pregunta si restaurarla.
- **No es una sola escritura:** el cuaderno está en la biblioteca y el enlace, en su hoja. Si se corta entre medias queda el cuaderno sin el enlace, y la siguiente petición lo pone. Nunca se duplica.

**Tocarlo.** Un toque quieto con el dedo guarda y lanza `VER_NOTA` con `enlaceId`; la hoja se queda abierta. Con el dedo sostenido se elige, para moverlo, agrandarlo, borrarlo o cambiar su forma. **El lápiz siempre escribe encima**, y en el segundo siguiente a usarlo ningún toque sale de la hoja: pudo ser la mano. Con «Escribir con el dedo», se elige con el botón Imagen y se toca «Ir al libro».

**Guardarlo.** Es un objeto más de la página: `"tipo": "enlace"`, con `enlaceId`, `libroId`, `texto` y `tamano`. Lleva su `libroId` para seguir sirviendo en un cuaderno que no sea de MI lector; entonces se envía como cuaderno el general de ese libro. Una versión sin enlaces (0.16 o anterior) lo conserva sin entenderlo y dibuja un recuadro en su lugar.

**Tres generaciones de etiquetas.** Cada una guarda lo que la distingue y conserva para siempre su tamaño, su letra y sus renglones: si crecieran, taparían lo escrito debajo. El color es el mismo en todas y no se guarda.

| | Se reconoce por | Se ve |
|---|---|---|
| Hasta la 0.20 | no tiene `cita` | 22 unidades, cortada a dos renglones, sin raya |
| 0.21 y 0.22 | `cita`, sin `letra` | la cita entera a 17 unidades, en la cursiva de Android, con raya |
| Desde ahora | `cita` y, si llegó, `letra` | la cita entera a 13 unidades, en la cursiva del libro, con raya |

- `cita` lleva el texto completo y `texto` solo los primeros 300 caracteres. Ocupa hasta el ancho de la hoja menos sus márgenes. Si en otra tableta la letra ocupa más, se encoge lo justo para no salirse de su recuadro.
- Si no caben la cita y 5 cm libres, va en la hoja del final. Si ni ahí cupiera, se pone con la letra más pequeña.
- **Los colores** ([muestra](diseno/enlace-cuadrito.html)): fondo blanco, texto y flecha en gris oscuro, y un borde gris de 1 unidad para reconocerla en una hoja blanca. El señalado usa los mismos.
- **La raya** cruza la hoja entera por encima de la etiqueta y va a su altura. No se guarda: se dibuja a partir de ella, así que se mueve y se borra con ella. No cuenta en `arriba` ni en `alto`.
- La franja de arriba guarda solo los primeros 1000 caracteres (ver «Volver»).

**Las letras** son las once de MI lector, solo en cursiva: `assets/letras/{id}.ttf`, con sus licencias OFL al lado. Las prepara `scripts/letras-cita.py` con lo que ya hay instalado en MI lector. Traen el alfabeto latino básico; otro carácter sale con la letra de Android. Por los nombres reservados de la licencia, el archivo lleva otro nombre por dentro. Un id que no esté en `LetrasCita.IDS` se guarda igual, y la cita se ve con la cursiva de Android. **Al añadir una letra en MI lector hay que añadirla aquí.**

**El cuadrito de MI lector**

1. Mantén el dedo sobre una cita y toca **Hacer cuadrito**. La cita se oculta mientras eliges sitio. Puedes recorrer las hojas del cuaderno con el dedo. Con **Cancelar** o Atrás recuperas la cita en el sitio original.
2. Toca la hoja con la punta del lápiz. Al levantarlo queda allí el cuadrito, seleccionado. Si lo arrastras por el centro con el lápiz puedes moverlo, incluso con el pincel de escritura activo. Si escribes fuera, la herramienta de escritura sigue funcionando.
3. En la barra de **Ir al libro**, desliza **Tamaño** con el lápiz o el dedo. Ves el cambio en la hoja y se guarda al soltar. **Mini** lo deja en una unidad de página. Un aro señala por dónde coger los cuadritos pequeños mientras están seleccionados. El tamaño se recuerda para la próxima cita que pliegues.
4. **Mostrar cita** recupera el texto y las medidas de la cita. Puedes deshacer por separado la colocación, el movimiento y el cambio de tamaño. Si ya quitaste la selección, mantén el dedo sobre el cuadrito para recuperar la barra.

- Lo dice el campo `cuadro`, con el lado del cuadrito. `x`, `y`, `ancho`, `alto` y `tamano` siguen siendo los de **la cita**, con su esquina de arriba a la izquierda donde está la del cuadrito. Por eso, al volver, la cita recupera sus medidas; solo se corre lo justo para no salirse de la hoja.
- Va siempre por delante de las imágenes y de lo demás que no es tinta, aunque se pusiera antes. Uno diminuto se puede tocar igual.
- No abre un tramo en la espina de MI lector. Si se pliega una cita con algo escrito debajo, allí pasa a la nota anterior; vuelve a su sitio al mostrar la cita.
- `izquierda`, `arriba`, `ancho` y `alto` son los del cuadrito dibujado, recortado a la hoja, y no los del área que se toca. Moverlo, cambiar su tamaño o su forma cambia la `marca` de la página y la del cuaderno.

**Con una versión anterior** no se pierde nada, tampoco si mueve o agranda la etiqueta: reescribe los campos que conoce y no toca `cita`, `letra` ni `cuadro`. Por eso el formato no sube. Mientras tanto ve un cuadrito como su cita entera, en el mismo sitio, y si la mueve se mueve también el cuadrito. De la 0.17 a la 0.20 la cita se ve además sin raya, sin cursiva y a dos renglones.

**Dibujarlo.** `Enlace.kt` da la etiqueta como formas al PDF, al SVG, a las portadas y a la imagen de MI lector; `ImagenesLienzo` la dibuja igual en la pantalla. La flecha es un dibujo, no una letra. El reparto en renglones se calcula una vez y se guarda en memoria: escribir no lo repite.

## Volver

La franja sobre la hoja muestra la cita, o el texto del enlace pedido, y «Volver al libro». En una nota suelta se ven de entrada hasta cinco renglones; en un cuaderno con enlaces, uno, porque la cita ya está en la hoja. Tocarla enseña el resto, que se desliza si es muy largo, o la recoge si ya se veía entera. Admite 1000 caracteres; lo que pase se corta sin rechazar la petición, así que MI lector puede mandar más sin preguntar. Si el cuaderno se abrió con un enlace, volver manda también ese `enlaceId`; se recuerda aunque Android cierre la app. El gesto de atrás hace lo mismo si la hoja se abrió desde MI lector. Antes de salir se guarda y, si falla, se pregunta.

## Leer (`ProveedorLector`)

| Consulta a `io.github.jgarro123.lasnotas.milector` | Columnas |
|---|---|
| `/notas` | `cuadernoId`, `estado`, `marca`. En los extras: `contrato`, `instalacionId` y `funciones`, con lo añadido después, separado por comas (`enlaces,cita-completa,letra-cita,enlace-cuadro`) |
| `/notas/{cuadernoId}` | `paginaId`, `marca`, `escrita`, `estado`. Primero las activas, en orden |
| `/notas/{cuadernoId}/enlaces` | `enlaceId`, `paginaId`, `izquierda`, `arriba`, `ancho`, `alto`, `estado`, `forma`. La forma es `cita` o `cuadro` y se anuncia con `enlace-cuadro`. Las medidas son las de lo que se ve, de 0 a 1 sobre la imagen completa, con lo ampliado y sin lo que se salga; uno que queda entero fuera no aparece. Primero las hojas activas, en orden de lectura; con copias de un enlace salen todas |
| `/paginas/{paginaId}?ancho=1600` | La imagen WebP, o `FileNotFoundException("ocupada")` |

- Mientras se escribe, o si el disco tarda, todo responde «ocupada» y hay que reintentar. En las consultas llega como `IllegalStateException("ocupada")`.
- `estado` es `activa` o `papelera`. Que algo no aparezca no significa que se borró.
- En cada consulta se comprueban el paquete y el certificado de quien llama. Solo ve los cuadernos `milector-…`.
- Un enlace basta para que la página cuente como `escrita`, y añadirlo, moverlo, quitarlo o cambiar su forma cambia su `marca`.
- La `marca` sale del archivo de la página, su tipo de hoja y la forma de dibujar. **Si cambia cómo se dibuja, hay que subir `DIBUJO` en `EscaparateLector.kt`**, o MI lector seguirá con las imágenes viejas.
- `DibujoPagina.kt` dibuja igual que el PDF exportado: el grafito sale liso. Las copias van en la caché, hasta 40 MB.

## Probar

Una versión de pruebas de Las notas tiene otro paquete (`.pruebas`) y MI lector no la busca: el recorrido completo se prueba con una versión publicada.

En la tableta, en modo avión:

1. Abrir una nota desde un pasaje, escribir y volver con el botón. Repetir con el gesto de atrás.
2. Renombrarla en Las notas y abrirla otra vez desde el libro: es la misma.
3. Mandarla a la papelera y abrirla desde el libro: ofrece restaurarla.
4. Cambiar el tipo de hoja, su color o sus guías y volver: la imagen cambia.
5. Pedirla con Las notas cerrada y con otra hoja abierta.
6. Abrir una nota de un libro con portada y volver a los cuadernos: su carpeta la muestra. Repetir con una carpeta que ya existía, renombrada y movida.
7. Abrir una nota de un libro sin portada: su carpeta conserva el dibujo.
8. Pedir el cuaderno del libro desde un subrayado: aparece la etiqueta con sitio debajo y se escribe sin elegir nada. Pedirlo otra vez: se señala la misma.
9. Tocar la etiqueta con el dedo: va al pasaje. Al volver, la hoja sigue donde estaba.
10. Escribir encima de la etiqueta, poner puntos sobre ella y apoyar la mano: nunca sale de la hoja.
11. Sostener el dedo sobre ella, soltar y arrastrarla. Borrarla y deshacer.
12. Una cita larga: entera y en cursiva, con su raya encima, igual en la hoja, en el PDF y en MI lector. Las etiquetas que ya estaban solo cambian de color.
13. Pedir un enlace desde libros con letras distintas: cada cita sale con la suya.
14. Probar **Hacer cuadrito** y **Cancelar**. Volver a intentarlo, navegar con el dedo y tocar otra hoja con el lápiz. Arrastrar el deslizador con el lápiz hasta **Mini** y mover el cuadrito encima de una foto sin dejar tinta. Comprobar que un toque con el dedo abre el libro y que mantenerlo pulsado selecciona el cuadrito. Volver a **Mostrar cita** junto al borde y deshacer cada paso.
15. Pedir un enlace con Las notas cerrada, con otro cuaderno abierto y con la tableta en horizontal.
