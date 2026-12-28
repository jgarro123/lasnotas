# Enlazar páginas con un icono o una zona

Imagina que en la página 4 de **Álgebra** tienes una fórmula y en la 12 de **Ejercicios** está el ejemplo resuelto. Puedes tocar la fórmula para ver el ejemplo y, otro día, abrir Ejercicios desde su carpeta y tocar el ejemplo para ver la fórmula.

Puedes [probar el recorrido con cuadernos de ejemplo](diseno/enlaces-internos.html) en un navegador. La muestra empieza con la cadena activa, permite arrastrar las marcas directamente y se reinicia al recargar.

## El primer enlace

1. Elige la **cadena** junto al botón Texto. Vuelve a tocarla o pulsa **Ajustes** para configurar el pincel. También lo encuentras en **Más opciones → Enlazar páginas**.
2. En **Icono**, toca al lado de la fórmula o desliza el lápiz hasta dejar la flecha donde quieras. **Mini** elige el tamaño más pequeño. En **Zona**, arrastra entre dos esquinas. Puedes retroceder con el lápiz sin levantarlo para reducir la zona.
3. Levanta el lápiz. Si hace falta, arrastra una esquina o un lateral. Para mover la zona completa, arrástrala desde dentro. Pulsa **Listo** junto a la marca para elegir el cuaderno o **×** para descartarla.
4. La primera vez se abre la carpeta de Álgebra. Elige **Ejercicios**. También puedes elegir Álgebra si tiene otra página, subir una carpeta, ir a **Inicio** o buscar entre todas las notas.
5. Desliza las páginas con el dedo como al leer y amplía con dos dedos. Marca con el lápiz el punto de regreso. El botón de ajustes permite seleccionar una zona o cambiar el tamaño del icono. El botón del dedo permite marcar sin lápiz.
6. Pulsa **Listo** junto a la marca para seguir en Álgebra o **Listo e ir** para abrir el ejemplo. Hasta ese segundo paso no se escribe ningún enlace. Si cancelas puedes corregir la marca de origen o descartarla con **×**.

La próxima vez que enlaces desde Álgebra a Ejercicios se abrirá la última hoja que enlazaste allí. Desplazarte por otras hojas sin confirmar no cambia esa referencia.

## Apariencia

Elige el color y el tamaño de la flecha. La zona tiene una línea **Punteada** fina de fábrica. También puedes elegir **Continua** o **Invisible**. La última deja solo la flecha y conserva toda la zona táctil. Los puntos de ajuste aparecen únicamente mientras colocas la zona. Para cambiar un enlace existente, mantén el dedo en el origen y elige **Estilo**.

El tamaño del icono va de 2 a 256 unidades de hoja. En una página A4 de 1000 unidades de ancho, **Mini** ocupa unos 0,42 mm a escala real. El dedo conserva un área de al menos 44 dp. La flecha de una zona se ajusta de 2 a 36 unidades. El pincel recuerda tus preferencias.

## Cuando ya hay enlaces

**Historial de enlaces** se abre primero cuando ya has enlazado páginas desde este cuaderno. El cuaderno más enlazado aparece arriba. En caso de empate, gana el enlace más reciente. Al elegir uno se muestra la última página enlazada allí, si es distinta de la actual. **Explorar carpetas** empieza en la carpeta del cuaderno donde estás escribiendo.

Cada cuaderno tiene sus propias sugerencias. Un cuaderno nuevo empieza sin ellas. Se cuentan enlaces que siguen presentes y cuyos extremos están disponibles. Deshacer, cambiar el destino, mover una hoja a otro cuaderno o enviarla a la papelera cambia las recomendaciones. No hace falta volver a recorrer las carpetas.

## Ir y volver

| Cómo llegaste | Qué verás |
|---|---|
| Tocaste la fórmula en Álgebra | Se señala el ejemplo y arriba aparece **Volver a Álgebra · pág. 4**. El botón y el gesto de atrás también te devuelven a la fórmula |
| Abriste Ejercicios desde su carpeta | En la página 12 está la marca del ejemplo. Tócala para ir a la fórmula. La franja de regreso solo aparece después de seguir un enlace |
| Seguiste varios enlaces | Atrás recorre los saltos en orden inverso. **Más opciones → Volver a los cuadernos** permite salir de una vez |
| Coinciden varias zonas | Al tocar se ofrecen sus destinos para que elijas |
| Estás escribiendo con el dedo | Usa **Más opciones → Enlaces de esta página** para abrir cualquiera de los dos extremos |

Para abrir un enlace directamente, toca con un dedo sin arrastrar. Durante el segundo siguiente al uso del lápiz, la hoja ignora esos toques para evitar saltos al apoyar la mano. El lápiz de escritura sigue dejando tinta. Con el pincel de enlaces puedes tocar una zona existente para consultar su destino.

Para mover el origen, mantén el dedo sobre la marca y arrástrala una vez seleccionada. **Tamaño** permite ajustar un icono ya colocado. **Cambiar destino** permite volver a elegir cuaderno, página y marca. Si falta la página de destino, puedes cambiarla o restaurarla desde la papelera.

Para mover el regreso desde la página de destino, mantén el dedo en la marca y pulsa **Mover**. Toca o arrastra con el lápiz y pulsa **Listo**. También puedes hacerlo desde **Más opciones → Enlaces de esta página**. El cambio queda en el objeto de la página de origen. Si esa hoja sigue cargada puedes deshacerlo allí.

## Qué se guarda

El objeto de la hoja de origen lleva `tipo = enlace`, el identificador estable de la página en `destino` y el rectángulo de la otra punta en `vuelta`. Cada rectángulo usa las coordenadas de su propia hoja. Los campos `icono` e `iconoVuelta` indican la forma de cada extremo. La apariencia se conserva en `colorEnlace`, `grosor`, `borde` y `ladoMarca`. La ficha de la página resume los enlaces en `enlaces` para dibujar las vueltas y ordenar sugerencias sin abrir la tinta de otros cuadernos. El diario contiene el cambio completo y se consolida al abrir la app si quedó pendiente.

Las dos marcas dependen del mismo objeto. Cambiarlo o deshacerlo actualiza ambas. La vuelta localiza el objeto por su identificador para seguirlo al moverlo en la hoja. Si se restaura una copia con identificadores nuevos, los destinos incluidos en esa copia se reasignan a sus páginas nuevas. La ruta de navegación dura hasta cerrar el cuaderno.

No se envía ninguna petición a MI lector. El puente sigue buscando solo las citas de los libros. Una versión anterior que desconozca este destino conserva el objeto, pero puede omitir las vueltas al reescribir la biblioteca. La navegación funciona dentro de Las notas. Los PDF y SVG pueden mostrar la marca de origen como dibujo.

## Comprobación en la tablet

- Expandir la zona y retroceder, corregir cada borde y cancelar en ambas confirmaciones. Repetir en la página 3 de otro cuaderno y comprobar el destino después de reiniciar.
- Probar una marca puntual y otra alrededor de escritura, sobre una imagen, sobre un PDF y en el margen ampliado. Hacerlo también con zoom fijo.
- Crear varios enlaces desde el mismo cuaderno y comprobar que el último destino se ofrece sin navegar por carpetas. Cambiar de cuaderno para comprobar la independencia de las sugerencias.
- Abrir la página de destino por el enlace y desde la biblioteca tras reiniciar. Verificar la diferencia entre la franja de regreso y la marca permanente.
- Escribir con la mano apoyada sobre una zona, desplazar la página, mantener pulsado y comprobar que solo un toque deliberado navega.
- Probar dos zonas superpuestas, la lista de enlaces, el giro de pantalla durante la elección y el regreso después de dos saltos. Comparar la respuesta del lápiz con la versión anterior según [rendimiento](rendimiento.md).
