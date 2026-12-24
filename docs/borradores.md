# Borradores

Cómo borra Las notas (21-12-2026). El código está en `Borrador.kt` (el toque), `Corte.kt` (la geometría, sin Android) y `Pedazos.kt` (el paso a `androidx.ink`).

## Qué hay

| Opción | Qué hace |
|---|---|
| Pequeño, Mediano, Grande | Radio de 5, 10 y 24 dp. Mide lo mismo en pantalla con cualquier ampliación: al ampliar, borra más fino |
| Trazo entero / Solo lo que toca | Quita el trazo completo o lo parte |
| Solo resaltador | No toca lo escrito |
| Volver al pincel al levantar | Regresa al último pincel usado |
| Vaciar página | Quita todos los trazos, con confirmación. Se deshace de una vez |

El botón y la punta de borrador del lápiz usan las mismas opciones, si se les cree: ver [abajo](#que-el-lápiz-no-borre-sin-querer). Se guardan en cuanto se cambian.

**Rodear.** Se encierra una zona y, al levantar, se borran los trazos con al menos la mitad dentro, con la misma regla del lazo (`Cerco`). Respeta «solo el resaltador», no toca imágenes ni textos y se deshace en un paso. Mientras el lápiz se mueve solo se dibuja la línea.

## Que el lápiz no borre sin querer

Se borra por tres caminos: el borrador elegido en la barra o la nube, el botón y la punta. Hasta la 0.15.0, los dos últimos se decidían con **el primer aviso del toque**: un falso contacto de un instante bastaba para borrar. La regla está en `FiltroLapiz.kt`, sin Android, y debe cumplir dos cosas: **con cualquier pincel elegido, hundir el botón borra; sin hundirlo, nunca**.

| Qué dice el lápiz | Qué se hace |
|---|---|
| Botón o punta ya en el aire, al menos 30 ms antes de tocar | Se le cree |
| Aparece justo al tocar, o parpadea | Se escribe |
| Suele avisar en el aire, pero esta vez no (o hace más de 200 ms que se fue) | Se escribe |
| Nunca avisa en el aire | Se le cree: exigirlo dejaría el botón sin uso |
| Vuelve a tocar sin soltar el botón | Se le cree sin esperar otra vez |
| Se suelta el botón a mitad | Se deja de borrar ahí. Rodeando, se anula, salvo que se suelte en los últimos 150 ms |

- **Por qué 30 ms:** es más que un rebote del contacto y menos que pulsar y tocar deprisa. La 0.16.0 pedía 120 y Juan se quedó sin poder borrar con el botón. Sin medir con su lápiz.
- **El segundo botón sigue la misma regla** si se elige para borrar. Con los dos pulsados, si alguno borra, se borra. De fábrica no hace nada.
- **La punta sigue la misma regla.** Hay lápices que avisan de su botón como si fuera la punta: no se distinguen, y no hace falta.
- **El círculo del borrador** aparece en el aire solo cuando ya se le cree: si se ve, va a borrar. Rodeando no hay círculo.
- **Si la punta no convence y se escribe,** la tinta recibe una copia de cada aviso que dice «lápiz», para no perder la presión. Un lápiz normal no pasa por ahí.
- **Último recurso:** «Apagar el borrado con el botón», en la configuración (la tuerca). Con eso, ni los botones ni la punta borran. Viene apagado. En la 0.16.0 se llamaba «El lápiz nunca borra solo» y se entendía al revés: al actualizar vuelve a apagado.
- **Deshacer:** lo borrado en un toque vuelve con un solo paso.

**Límite.** Si el botón se pulsa de verdad al agarrar el lápiz, la app recibe lo mismo que cuando se pulsa a propósito. Eso solo lo evita el último recurso.

**Diagnóstico.** «Ver los últimos toques del lápiz», en el mismo sitio, dice de los últimos 40 qué avisó el lápiz en el aire, al tocar y al soltar, qué se hizo y por qué camino. Está solo en memoria y no guarda nada de lo escrito.

## Cómo se corta

1. El recorrido del borrador es un círculo que se arrastra en línea recta: un movimiento rápido no se salta nada.
2. La punta del pincel se trata como una línea con borde redondo: un punto en la pluma, una línea inclinada en el resaltador.
3. El grosor real se mide en el borde que dibuja `androidx.ink`, porque la presión, la dirección y la velocidad lo cambian. Solo se mide donde pasa el borrador.
4. Con eso se busca el punto exacto del corte, también entre dos puntos muy separados. Ahí se interpolan posición, tiempo, presión, inclinación y orientación.
5. Cada pedazo es un trazo normal con id nuevo. Conserva el pincel tal como se guardó, el color, la entrada y la semilla; su tiempo empieza en cero.

No se usan `Stroke.subtract` ni `split`: son experimentales y obligarían a guardar geometría que otros dispositivos no entienden.

**Casos especiales**

- **Cruces:** si el círculo toca las dos ramas, se cortan las dos.
- **Puntos sueltos:** se borran enteros o no se tocan.
- **Restos muy cortos** (menos de 2 unidades de página): desaparecen, porque se verían como motas.
- **Línea discontinua:** cada guion se quita entero. El pedazo siguiente empieza justo en un guion, para que los demás no se muevan.
- **Resaltador:** un roce muy leve se perdona. Cortarlo solo dejaría una mancha, al solaparse los dos extremos.
- **Si `androidx.ink` no acepta un pedazo,** el trazo se deja como estaba: nunca se pierde tinta por un fallo.

## Lo que no se puede igualar

- El corte sale con la forma de la punta: redondo en la pluma, inclinado en el resaltador. Por eso se va algo de tinta junto al círculo.
- La pluma se afina un 25 % en los últimos tres grosores de cada trazo, así que también lo hace en cada corte. El resaltador redondea y oscurece un poco sus extremos.
- `androidx.ink` suaviza el camino y calcula la velocidad desde el principio del trazo: cerca del corte la línea puede variar décimas de unidad.
- En rizos cerrados de línea discontinua, algún guion puede moverse un poco.
- En rizos muy cerrados de resaltador, donde el trazo se monta sobre sí mismo, pueden quedar 1 a 3 unidades de tinta en el borde del círculo.

## Rendimiento

- Lo que no toca la caja del trazo se descarta sin mirar sus puntos.
- El lápiz avisa varias veces por fotograma, pero los pedazos se crean una vez, al dibujar. Los que no cambiaron se aprovechan.
- Un pedazo largo se muestra en bloques de unos 100 puntos y solo se rehace el del corte. Al levantar se crea entero. El resaltador y la discontinua no se dividen, porque se vería la unión.

Medido en un PC; en la tablet falta medirlo:

| Qué | Costo |
|---|---|
| Geometría de un movimiento, con 35.000 puntos en 1001 trazos y sin descartar ninguno | 0,7 a 1,4 ms |
| Preparar un trazo de 60 puntos, una vez por toque | 0,1 ms |
| Rehacer un pedazo de 60 puntos | menos de 1 ms |
| Rehacer uno de 2000 puntos entero, al levantar | 8 a 40 ms |

## Pruebas con el motor real

`CorteConMotorTest` corta tinta de verdad y compara el resultado con el círculo. En Windows se omite, porque la parte nativa de `androidx.ink` para PC solo existe en Linux de 64 bits: necesita `libink.so` (dentro de `androidx.ink:ink-nativeloader-jvm:1.0.0`) en `java.library.path`. Conviene pasarla al cambiar los pinceles o la versión de la biblioteca.

## Pendiente: tachar para borrar

No está hecho. Propuesta:

- **Reconocerlo al levantar el lápiz**, nunca mientras escribe, y solo si es una opción activada.
- **Qué cuenta como tachón:** cinco o más cambios de sentido casi opuestos, en un trazo rápido cuya caja queda llena.
- **Qué borra:** los trazos con la mayor parte de su longitud dentro del tachón, usando `Recorrido`. Si no hay ninguno, el tachón se queda como tinta.
- **Deshacer:** un solo paso que devuelva lo tachado.
- **El riesgo:** confundirlo con una «m», un sombreado o un subrayado repetido. Hay que ajustarlo con letra real antes de activarlo.
