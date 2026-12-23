# Importar un paquete de notas

«Importar notas», en el inicio, mete en la app cuadernos preparados fuera de ella, en un solo archivo ZIP. La app no sabe de dónde vienen. El primer uso es traer las notas de Notein: su formato y cómo se convierte, en [formato-notein.md](formato-notein.md).

## Cómo se comporta

1. Se elige el archivo con el selector de Android. No se copia: se lee de corrido.
2. Se comprueba la lista del paquete y que haya sitio para lo que falta, y 100 MB más.
3. Los cuadernos van apareciendo, ya completos, en la carpeta que trae el paquete. Se puede seguir usando la app.
4. Al final se cuenta lo que de verdad hay en la tablet frente a la lista: cuadernos, hojas y trazos, y qué no entró.

| Situación | Qué pasa |
|---|---|
| Se cancela, se cierra la app o el archivo está cortado | Quedan los cuadernos que ya entraron, enteros. El inicio ofrece «Seguir», que salta lo que ya está |
| Se importa otra vez, o un paquete mayor con los mismos cuadernos | No se duplica nada |
| El paquete trae una versión más nueva de una hoja que aquí no se tocó | Se cambia. La anterior queda en `importadas/anteriores/` |
| Esa hoja se cambió aquí, aunque solo sea su papel o su lugar | No se toca, y se dice |
| El cuaderno, o su carpeta, está en la papelera | No vuelve, y se dice |
| Una hoja, una imagen o un PDF está dañado, o es demasiado grande para la tablet | Ese cuaderno no entra; los demás sí |
| Trae una hoja más nueva de un cuaderno que está abierto | No se cambia mientras se mira, y se dice |

Solo hay una importación a la vez en toda la app, aunque Android cierre la pantalla y la vuelva a crear: la nueva se engancha a la que está en marcha.

Mientras se escribe, espera (`Escritura.quieta`) antes de cada archivo y de cada guardado, y trabaja en un hilo propio de prioridad mínima. La pantalla no se apaga con el inicio a la vista. No hay servicio en segundo plano: si Android cierra la app, se sigue después.

## El paquete

```
paquete.json                 la lista; siempre el primero
documentos/{sha256}.pdf      como en la tablet, y antes que las hojas que los usan
imagenes/{sha256}.png
paginas/{id}.json.gz
```

```json
{ "tipo": "paquete", "formato": 1, "nombre": "Notein",
  "biblioteca": { "…": "igual que biblioteca.json" },
  "cuadernos": [{ "id": "importado-…", "trazos": 120, "objetos": 3, "archivos": ["documentos/…", "paginas/…"] }],
  "archivos": { "paginas/….json.gz": 20480 } }
```

- `cuadernos` va en el orden en que se completan. `archivos` de cada uno incluye los originales que comparte con otros; en el ZIP están una vez.
- **Todo cuaderno y carpeta empieza por `importado-`**, y todo cuaderno está en una carpeta. Un paquete no puede hacerse pasar por algo creado aquí.
- **Las fichas llevan `version` 1.** Aquí, cualquier cambio la sube: así se sabe qué sigue intacto.
- **Cada hoja empieza por `"importada": true`.** Al volver a escribir el archivo, la app no lo conserva: es la señal de que su contenido se cambió.
- **Los id deben ser siempre los mismos** para la misma nota, y el mismo contenido debe dar el mismo archivo, byte a byte.
- Los archivos ya comprimidos van sin comprimir en el ZIP (`STORED`), con su tamaño en la cabecera.

## Cómo no se pierde nada

Las hojas esperan en `importacion/`, no con las demás: tras un corte, no parecen hojas perdidas. Los cuadernos completos se guardan por tandas: hasta 20 cuadernos, unas 400 hojas o unos 40 MB, siempre con cuadernos enteros. En cada tanda, con el almacén detenido un instante:

1. Se vuelve a comparar cada hoja que ya existía, por si se escribió en ella mientras tanto.
2. Se anota qué hojas se van a poner (`importacion/en-curso`) y se colocan.
3. **Se guarda la biblioteca, una vez. Este paso confirma la tanda.**

Si se corta entre 2 y 3, al abrir se quitan las hojas anotadas que la biblioteca no menciona. Siguen en el paquete. Una prueba copia el disco después de cada paso, abre esa copia y repite la importación.

Cada hoja se abre con `Formato.leerPagina` antes de aceptarla, y sus trazos se cuentan. Si aquí ya está igual, byte a byte, no se abre otra vez: por eso seguir o repetir tarda poco. Cada original se comprueba con su huella.

## La copia automática de Android

Admite 25 MB en total, y pasarse deja sin copia también las notas propias. Por eso las hojas importadas viven aparte:

- **`importadas/`** guarda las que siguen igual que en el paquete. No va en la copia, como tampoco los PDF, las imágenes y `importacion/`.
- **Al escribir en una, su archivo pasa antes a `paginas/`,** con un solo cambio de nombre. Nunca hay dos, ni un momento sin ninguna; si las hubiera, manda la de `paginas/`. Lo mismo al moverla a otro cuaderno.
- Todo lo que lee una hoja pregunta a `AlmacenNotas`, que mira en las dos carpetas.

**Al restaurar en otra tablet** vuelve la lista de cuadernos, con lo cambiado, pero no el contenido de las importadas intactas. No se muestran vacías: al abrir la app se dice cuántos cuadernos están incompletos, y abrir, exportar o mover una de esas hojas explica qué hacer (`SinContenido`). Tampoco se puede escribir en ella. Importar otra vez el paquete repone lo que falta, sin duplicar y sin tocar nombres, papel ni hojas cambiadas.

**Si se pierde la biblioteca**, las hojas importadas vuelven a su mismo cuaderno, aunque sin su nombre. El paquete les devuelve el nombre, la carpeta y el orden.

## Drive

Un paquete puede pasar de un giga. Lo importado **no se sube hasta tocar «Subir los importados»** en Drive, que dice cuánto ocupa. Mientras tanto, para Drive esos cuadernos no existen: tampoco los menciona la biblioteca que se sube. En cuanto se cambia algo en uno, o se le añade una hoja, ese cuaderno se copia entero.

## Lo que queda por resolver

- **La copia de Android, con el tiempo:** cada hoja importada que se cambia pasa a contar en ella. Son pocas a la vez, pero no hay aviso si se llega a 25 MB.
- **Drive en otra tablet:** lo que siga sin subir no se recupera desde allí. El paquete debe conservarse.

## Probar en la tablet

- [ ] El paquete de prueba: letra, resaltador, PDF con margen, imágenes, hoja sin límites.
- [ ] Escribir en otro cuaderno mientras importa: sin tirones.
- [ ] «Dejarlo por ahora» y «Seguir». Cerrar la app a mitad y «Seguir».
- [ ] Importarlo dos veces. Cambiar algo en una nota importada e importar otra vez.
- [ ] En el registro (`adb logcat -s Paquete Disco`), cuánto tarda cada tanda, y abrir las notas antes y después de importar.
- [ ] Con el paquete completo: cuánto tarda, abrir el inicio y guardar una hoja con la biblioteca grande.
- [ ] Una hoja de más de 8.000 trazos: cuánto tarda en abrir y si el lápiz sigue igual.
