# Insertar un PDF en el cuaderno abierto

Un botón de la barra, que también se puede poner en la nube, mete un PDF entero o algunas de sus páginas en el cuaderno que se está usando. El guardado es el de siempre: [almacenamiento, §11](almacenamiento-y-drive.md#11-pdf-importados).

## Cómo se comporta

1. «Insertar PDF» abre el selector de archivos de Android.
2. Se ven las páginas en miniatura. «Insertar todo» mete el PDF entero; tocar páginas, o escribir `5, 8-12`, elige algunas. Un PDF de una sola página se inserta directamente.
3. Entran después de la hoja actual, en el orden del PDF, y se abre la primera.

**Si la hoja actual está vacía, el PDF ocupa su sitio y la vacía queda detrás.** Es lo que ya pasa con la hoja nueva del final, así que las dos se comportan igual, y evita una hoja en blanco suelta delante del PDF. No se borra ninguna hoja. «Vacía» es sin tinta, sin objetos y sin PDF, tenga el tipo de hoja que tenga; si no se puede leer, no se considera vacía.

Lo escrito no cambia: insertar solo toca las fichas (el orden), nunca el contenido de otra página.

## Si algo falla o se cancela

Hasta el último paso solo hay un archivo `{uuid}.tmp` aparte. **Una única escritura de la biblioteca confirma todas las páginas a la vez**, con el nuevo orden de las demás. Antes de ella el cuaderno está exacto; después, completo. Si la app se cierra con el selector abierto, el `.tmp` se borra al volver a abrirla.

## Estrategia de optimización

| Riesgo | Qué se hace |
|---|---|
| Dibujar miniaturas que nadie mira | Solo las que están a la vista. Al pasar de largo, las que esperaban se descartan |
| Llenar la memoria | 240 píxeles de ancho y un máximo de 16 MB en total; al cerrar se suelta todo |
| Frenar la interfaz | Un solo hilo de prioridad baja dibuja, una por una |
| 2000 páginas | Al abrir solo se cuentan. Se miden únicamente las elegidas, así que insertar una página de un libro cuesta lo mismo que de un folleto |
| Guardar muchas páginas | Una escritura y un solo reordenado para todas, no uno por página |
| Perder el «Deshacer» | El cuaderno no se vuelve a abrir: las hojas cargadas siguen, y solo se lee la primera insertada |
| Un cuaderno enorme | Como mucho 2000 páginas en total, contando las que tenía. Se avisa antes de insertar |
| El mismo PDF en varios cuadernos | El original se guarda una vez: su nombre es su huella |
| Un archivo en la nube que tarda | Se copia en un hilo propio, no en el de guardado, y se puede cancelar |
| Estorbar al lápiz | Nada nuevo en el camino del lápiz. El selector ocupa la pantalla: no se puede escribir con él abierto, y al cerrarlo su hilo queda parado y el PDF, cerrado |

El sitio se fija por el id de la hoja, no por su número. Los límites se acordaron con la sesión de optimización; salen de leer el código y de cuentas, no de medir en la tablet.

Lo que sigue costando: medir y colocar las 2000 si se insertan todas (se ve el avance y se puede cancelar), y una biblioteca más grande, que se escribe completa al guardar una hoja. Eso ocurre en el hilo de guardado, no en el del lápiz.

### Lista de `rendimiento.md`

- **Toques del lienzo, vistas nuevas encima, `invalidate()`, recorrer trazos:** no.
- **`pagina.revision`:** no la lee nadie nuevo. El botón no tiene estado.
- **Animaciones o bucles con la hoja abierta:** solo la barra de avance, dentro del diálogo.
- **`onStrokesFinished` y guardado:** sin cambios.
- **Bibliotecas y `build.gradle.kts`:** sin cambios.

**Por medir:** el lienzo recuerda un solo PDF abierto. Donde se juntan dos distintos lo reabre en cada cambio de hoja, en su hilo; si el fondo tarda en verse, convendría recordar dos.

## Notas de MI lector

Funciona igual en los cuadernos `milector-…`: no cambian su id, su nombre ni su carpeta, y «Volver al libro» sigue. MI lector solo muestra las páginas en las que se ha escrito, así que un PDF insertado no llena el libro: cada página aparece allí, con su PDF debajo, cuando se escribe en ella.

Una nota con páginas de PDF se abre por donde se dejó, como los demás cuadernos con PDF. Antes se abría siempre por la última página, que ahora podría ser el final de un documento largo.

Si llega una petición de MI lector con el selector abierto, espera a que se termine o se cancele.

## Si se pierde la biblioteca

Las páginas escritas vuelven a su sitio, como siempre. De un PDF del que solo se insertaron algunas páginas pueden aparecer también las demás en «PDF recuperado»: sin la biblioteca no se sabe cuáles se eligieron, y es mejor que sobren.

## Probar en la tablet

1. En un cuaderno con la página 1 escrita, inserta un PDF completo: queda detrás, se abre su primera página y la 1 sigue igual.
2. En medio de un cuaderno, inserta las páginas 2 y 5 de un PDF: van seguidas y después continúa lo que había.
3. En una hoja vacía y en la hoja nueva del final: el PDF ocupa su sitio.
4. Cancela mientras copia y con las miniaturas a la vista: el cuaderno no cambia.
5. Con un PDF muy largo, baja deprisa por las miniaturas y escribe un número de página alto.
6. Desde una nota de MI lector: inserta, escribe encima, vuelve al libro y abre la nota otra vez.
7. Pon el botón en la nube y úsalo desde ahí.
8. Con el medidor, compara el lápiz antes y después de insertar un PDF largo.
