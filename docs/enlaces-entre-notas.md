# Enlazar páginas con un icono o una zona

Imagina que en la página 4 de **Álgebra** tienes una fórmula y en la 12 de **Ejercicios** está el ejemplo resuelto. Puedes tocar la fórmula para ver el ejemplo y, otro día, abrir Ejercicios desde su carpeta y tocar el ejemplo para ver la fórmula.

Puedes [probar el recorrido con cuadernos de ejemplo](diseno/enlaces-internos.html) en un navegador. La muestra empieza con la cadena activa, permite arrastrar las marcas directamente y se reinicia al recargar.

## El primer enlace

1. Elige la **cadena** junto al botón Texto. Vuelve a tocarla o pulsa **Ajustes** para configurar el pincel. También lo encuentras en **Más opciones → Enlazar páginas**.
2. En **Icono**, toca al lado de la fórmula o desliza el lápiz hasta dejar la flecha donde quieras. **Mini** elige el tamaño más pequeño. En **Zona**, rodea la fórmula o dibuja una diagonal entre dos esquinas. Puedes ajustar el grosor del borde.
3. Al levantar el lápiz se abre la carpeta de Álgebra. Elige **Ejercicios**. También puedes elegir Álgebra si tiene otra página, subir a la carpeta superior, ir a **Inicio** o buscar en todas las notas por nombre de cuaderno o carpeta.
4. Elige la página 12. Los números se deslizan de lado. Con más de diez páginas, puedes escribir el número en **Ir a pág.** y pulsar la flecha. La página desde la que empezaste está desactivada.
5. Ya aparece una flecha de vuelta en la vista previa. Puedes tocar otro punto, arrastrarla, cambiar su tamaño o elegir **Zona** y rodear el ejemplo. Si la flecha es muy pequeña se ve un aro de ayuda solo en la vista previa. La flecha de deshacer recupera la propuesta.
6. Pulsa **Enlazar** para seguir en Álgebra o **Enlazar e ir** para ver el ejemplo en Ejercicios. **Cancelar** cierra la selección sin guardar nada.

Al enlazar sin salir, el pincel queda listo para crear otro enlace. **Listo** devuelve el lápiz a la escritura. El pincel recuerda la modalidad, el tamaño de icono y el grosor de zona al cerrar la aplicación.

El tamaño del icono va de 4 a 256 unidades de hoja. En una página A4 de 1000 unidades de ancho, **Mini** ocupa unos 0,84 mm a escala real. El dedo puede tocarlo dentro de un cuadrado de al menos 44 dp aunque el dibujo sea diminuto. Con la cadena y el lápiz se pueden colocar marcas más juntas.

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

Para mover el regreso desde la página de destino, mantén el dedo en la marca y pulsa **Mover**. Toca o arrastra en la vista previa y pulsa **Guardar**. También puedes hacerlo desde **Más opciones → Enlaces de esta página**. El cambio queda en el objeto de la página de origen. Si esa hoja sigue cargada puedes deshacerlo allí.

## Qué se guarda

El objeto de la hoja de origen lleva `tipo = enlace`, el identificador estable de la página en `destino` y el rectángulo de la otra punta en `vuelta`. Cada rectángulo usa las coordenadas de su propia hoja. Los campos `icono` e `iconoVuelta` indican la forma de cada extremo. Las zonas antiguas conservan su borde de `grosor` 2. La ficha de la página resume los enlaces en `enlaces` para dibujar las vueltas y ordenar sugerencias sin abrir la tinta de otros cuadernos. El diario contiene el cambio completo y se consolida al abrir la app si quedó pendiente.

Las dos marcas dependen del mismo objeto. Cambiarlo o deshacerlo actualiza ambas. La vuelta localiza el objeto por su identificador para seguirlo al moverlo en la hoja. Si se restaura una copia con identificadores nuevos, los destinos incluidos en esa copia se reasignan a sus páginas nuevas. La ruta de navegación dura hasta cerrar el cuaderno.

No se envía ninguna petición a MI lector. El puente sigue buscando solo las citas de los libros. Una versión anterior que desconozca este destino conserva el objeto, pero puede omitir las vueltas al reescribir la biblioteca. La navegación funciona dentro de Las notas. Los PDF y SVG pueden mostrar la marca de origen como dibujo.

## Comprobación en la tablet

- Probar una marca puntual y otra alrededor de escritura, sobre una imagen, sobre un PDF y en el margen ampliado. Hacerlo también con zoom fijo.
- Crear varios enlaces desde el mismo cuaderno y comprobar que el último destino se ofrece sin navegar por carpetas. Cambiar de cuaderno para comprobar la independencia de las sugerencias.
- Abrir la página de destino por el enlace y desde la biblioteca tras reiniciar. Verificar la diferencia entre la franja de regreso y la marca permanente.
- Escribir con la mano apoyada sobre una zona, desplazar la página, mantener pulsado y comprobar que solo un toque deliberado navega.
- Probar dos zonas superpuestas, la lista de enlaces, el giro de pantalla durante la elección y el regreso después de dos saltos. Comparar la respuesta del lápiz con la versión anterior según [rendimiento](rendimiento.md).
