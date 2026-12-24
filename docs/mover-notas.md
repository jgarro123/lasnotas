# Mover cuadernos, carpetas y hojas

## Qué se puede hacer

| Qué | Cómo |
|---|---|
| Llevar una pieza a una carpeta | Mantenerla pulsada, arrastrarla y soltarla encima. La carpeta que la recibirá se marca, y junto al dedo se lee qué se lleva y adónde |
| Sacarla de la carpeta | Al arrastrar aparece arriba «Sacar a», con el inicio y las carpetas de fuera |
| Mover varias | «Elegir varios», o mantener pulsada una y soltarla en el sitio. Se tocan las demás y se arrastra cualquiera, o «Mover a…» |
| Mover sin arrastrar | «Mover» en los tres puntos. Es la vía para el lector de pantalla |
| Pasar una hoja a otro cuaderno | Tocar «Página 2 de 5», «Pasar a otro cuaderno…» |
| Deshacer | «Deshacer» en el aviso, unos 10 segundos o lo que pida Android a quien necesita más tiempo. Con una hoja, en el panel de páginas |

Soltar fuera de una carpeta no cambia nada. De «Elegir varios» se sale con «Cancelar», con el gesto de atrás o al mover. Una carpeta no puede ir dentro de sí misma ni de lo que contiene: esas no se marcan.

## Decisiones

- **Todo o nada.** `AlmacenNotas.mover` recibe todo junto y guarda la biblioteca una vez. Devuelve dónde estaba cada cosa, y deshacer es otro `mover` con eso.
- **Solo cambia la ficha.** Sube su versión, y así Drive y otra tableta lo ven; deshacer también la sube. Los trazos y los dibujos no se vuelven a subir. Sí se rehacen los PDF de los dos cuadernos al pasar una hoja.
- **La hoja va al final** del otro cuaderno, detrás incluso de las que tenga en la papelera. Las demás no se renumeran. Al deshacer recupera su número y, si otra lo ocupa, entra justo antes.
- **Conserva su aspecto.** Si heredaba el tipo de hoja de su cuaderno, se le apunta; al volver, lo hereda otra vez.
- **Es la hoja abierta:** antes se guarda lo escrito. Se queda a la vista la siguiente o, si era la última, la anterior, y el panel sigue abierto para pasar más. No se sigue a la hoja, para no perder el sitio. Como al borrar una página, se vacía el «Deshacer» de los trazos.
- **Es la única:** se vuelve a los cuadernos. El suyo queda vacío, no se borra; al abrirlo hay una hoja en blanco.
- **MI lector:** sus cuadernos y carpetas se mueven sin problema, porque el libro los busca por su id. Sus hojas no salen ni entra ninguna otra: el libro busca los enlaces en ese cuaderno, y ve todo lo que hay en él.
- **Importados que esperan permiso para subir a Drive:** mover una carpeta no los cambia. Mover el cuaderno mismo, o meter o devolver una hoja, cuenta como cambiarlo, y entonces se copia. Ya era así con «Mover».
- **Lo de la papelera** no se mueve suelto, pero va con su carpeta.

## El gesto

`llevaPiezas` mira los toques antes que la lista, sin quedárselos hasta que se cumple el tiempo de mantener pulsado. Si antes se mueve el dedo, se desplaza la lista; si se suelta, se abre la pieza. El botón de los tres puntos queda fuera: mantenerlo pulsado muestra su nombre.

Con una hoja abierta no existe nada de esto, salvo dos líneas en el panel de páginas, que se cierra al escribir.

## Probar en la tablet

1. En el inicio, toca una carpeta y desplaza la lista con el dedo: igual que antes.
2. Mantén pulsado un cuaderno y llévalo a una carpeta. Toca **Deshacer**.
3. Llévalo hasta el borde de abajo y de arriba: la lista avanza sola.
4. Suéltalo en un hueco: no cambia nada.
5. Dentro de una carpeta, arrastra un cuaderno a **Inicio**, en la barra de arriba.
6. **Elegir varios**: toca dos cuadernos y una carpeta, y arrástralos juntos. Repite con **Mover a…**. Deshaz.
7. Lleva una carpeta con cosas dentro a otra. Ábrela: todo sigue ahí.
8. Abre un cuaderno, escribe algo y enseguida toca «Página…», **Pasar a otro cuaderno…**. Comprueba que lo escrito llegó y deshaz.
9. Repite todo con el lápiz, con la tablet acostada y parada.
