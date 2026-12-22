# Puente con MI lector

Desde un libro de MI lector se abre una hoja de Las notas, se escribe y se vuelve al mismo sitio. MI lector muestra una imagen de la hoja; la tinta nunca sale de aquí. Todo ocurre en la tableta, sin internet.

El acuerdo completo, versión 1, está en el proyecto MI lector: `docs/nota-escrita.md`, §4. Aquí va lo que hace Las notas.

## Abrir o crear

- `MainActivity` recibe `io.github.jgarro123.lasnotas.ABRIR_NOTA`. `PeticionNota.leer` valida todo antes de hacer nada, porque cualquier app podría enviarla.
- `AlmacenNotas.abrirNota` abre la hoja o crea de una sola vez las carpetas que falten, el cuaderno y su página. Si ya existe no cambia su nombre ni su carpeta.
- Pregunta antes de seguir si MI lector ya la había mostrado y aquí no está, o si algo está en la papelera. Nunca crea otra en lugar de una borrada.
- Si la app está ocupada o hay un texto a medio teclear, la petición espera (`Libreta.pedir`). Se atiende una sola vez, aunque gire la pantalla.
- Si se pierde la biblioteca, las hojas de MI lector vuelven a su cuaderno con el mismo id.

## Volver

La franja sobre la hoja muestra la cita y «Volver al libro». El gesto de atrás hace lo mismo si la hoja se abrió desde MI lector. Antes de salir se guarda y, si falla, se pregunta.

## Leer (`ProveedorLector`)

| Consulta a `io.github.jgarro123.lasnotas.milector` | Columnas |
|---|---|
| `/notas` | `cuadernoId`, `estado`, `marca`. En los extras: `contrato`, `instalacionId` |
| `/notas/{cuadernoId}` | `paginaId`, `marca`, `escrita`, `estado`. Primero las activas, en orden |
| `/paginas/{paginaId}?ancho=1600` | La imagen WebP, o `FileNotFoundException("ocupada")` |

- Mientras se escribe, o si el disco tarda, todo responde «ocupada» y hay que reintentar. En las dos primeras llega como `IllegalStateException("ocupada")`.
- `estado` es `activa` o `papelera`. Que algo no aparezca no significa que se borró.
- En cada consulta se comprueban el paquete y el certificado de quien llama. Solo ve los cuadernos `milector-…`.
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
