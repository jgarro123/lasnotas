# Que el lápiz siga rápido

Qué ocurre desde que el lápiz toca la pantalla, qué reglas no se rompen y cómo se comprueba. Se revisa con **cada rama** que toque el lienzo, la barra, el guardado o las bibliotecas (22-12-2026).

Dos reglas por encima de todas: **nada añade trabajo mientras el lápiz se mueve**, y **las notas nunca se pierden**. No se gana velocidad debilitando el guardado.

## El camino del lápiz

| Momento | Qué se hace | Dónde |
|---|---|---|
| Flota sobre la hoja | Comprobar los botones sin crear objetos. Si el segundo botón deshace, hacerlo una vez por pulsación. Con el borrador, mover su círculo. Cerca del borde izquierdo, avisar a Android solo cuando cambia la franja reservada | `onHoverEvent`, `CursorLapiz`, `BordeLapiz` |
| Se apoya | Detener lo que se movía, hacer activa la hoja que hay debajo (solo cuentas), elegir pincel (ya preparado), anotar el toque en un sitio ya reservado (`RegistroLapiz`) y empezar el trazo | `alBajar` |
| Cada punto | Anotarlo en el medidor, predecir el siguiente y entregarlo a `androidx.ink`. **Nada más** | `alMover` |
| Se levanta | Cerrar el trazo | `alLevantar`, `soltar` |
| Pasa a la hoja | Ink entrega juntos los trazos seguidos. Se añaden, se anotan en el historial, se encarga el guardado y se redibuja la hoja una vez | `onStrokesFinished`, `Pagina.agregar` |
| Se guarda | En otro hilo, con la prioridad mínima | `SesionPagina` |

La tinta reciente la dibuja ink por una vía directa a la pantalla, sin esperar al resto de la app. Pero la prepara el mismo hilo de Android que dibuja todo lo demás: **si algo hace redibujar la hoja o la barra, la tinta puede esperar su turno**. Esto es conocimiento general de Android, no una medida nuestra. Redibujar la hoja cuesta más cuanto más llena está, porque la tarjeta gráfica repite todos los trazos que se ven.

## Reglas

Las marcadas con ✔ las vigila una prueba en el PC.

1. ✔ Por cada punto solo se hace lo de la tabla: `ReglasLapizTest`.
2. ✔ Anotar en el medidor no crea objetos: `MedidorLapizTest`.
3. ✔ Añadir un trazo cuesta lo mismo con la hoja vacía que llena: `RepartoTest`.
4. ✔ Lo que lee `pagina.revision` se rehace con cada trazo. Nada que esté a la vista al escribir puede leerla: `ReglasLapizTest`.
5. ✔ Una vista que se mueve o cambia de transparencia mide lo que se ve. Android redibuja **todo lo que hay debajo de ella**, no solo su dibujo: `ReglasLapizTest`, para el cursor.
6. Nada redibuja la hoja mientras se escribe ni mientras el lápiz flota. Si lo pide otro (carga de fondo o de imágenes), espera a la pausa.
7. Lo que tarde (preparar un pincel, leer, calcular una textura) se hace antes de apoyar el lápiz y en otro hilo.
8. Guardar, sincronizar y buscar actualizaciones, en otro hilo y con poca prioridad. `Escritura.quieta` dice si hay pausa.
9. No se cambia de versión ninguna biblioteca del lápiz sin comparar antes y después en la tablet.

**Una excepción a la regla 1:** si el lápiz dice ser la punta de borrador y no se le cree, se copia cada aviso para que la tinta lo trate como un lápiz ([por qué](borradores.md#que-el-lápiz-no-borre-sin-querer)). Con la punta normal solo se comprueba un sí o no.

## Escribir desde el borde izquierdo

Al detectar la punta o el borrador cerca del borde, el lienzo pide a Android una [exclusión del gesto Atrás](https://developer.android.com/develop/ui/views/touch-and-input/gestures/gesturenav) de hasta 196 dp de alto junto a la punta. La conserva entre el fin de la proximidad y el contacto. Al apartar el lápiz la libera y, si se pierde ese aviso, caduca sola. La franja se reutiliza mientras la punta se mantenga cerca del centro. Durante el trazo no se recalcula.

Si la punta entra desde fuera sin aviso previo, Android puede haber empezado el gesto y cancelar la tinta. Cuando el lienzo recibe ese contacto y su cancelación, descarta un único Atrás durante los 900 ms siguientes. Un contacto nuevo, incluso de dedo, cancela esa espera. La reserva de Android afecta a cualquier contacto dentro de esa franja mientras está activa. El borde derecho sigue libre.

`BordeLapizTest` comprueba los tiempos, los límites y el comportamiento de Atrás. `ReglasLapizTest` vigila el recorrido de los eventos. En la tablet, con navegación por gestos, probar trazos desde la izquierda arriba, en el centro y abajo, tanto acercando la punta primero como entrando directamente. Probar también en pantalla completa y volver con el dedo al apartar la punta.

## Las hojas seguidas

Las hojas van una debajo de otra (`Tira`), y cada una tiene su capa (`CapaHoja`). Para que eso no lo pague el lápiz:

- **Solo hay cargadas unas pocas:** las que se ven y una a cada lado, y nunca más de 8 aunque se aleje mucho. `CargaHojas` lee de una en una y suelta las lejanas, primero guardadas. Si una no se pudo guardar, no se suelta.
- **Nada llega con el lápiz apoyado.** Hojas, fondos, imágenes y cambios de la barra esperan en `Pagina.alLevantar`.
- **Las hojas donde no se escribe son una foto** (`CapaHoja.congelar`) mientras están quietas, 4 como mucho: volver a pintarlas no depende de lo llenas que estén.
- **Apoyar el lápiz en otra hoja** solo cambia desde cuál se cuentan las posiciones: `ReglasLapizTest` vigila que no lea, no redibuje y no avise a la interfaz.

**Sin medir en la tablet.** Hay que comparar con la 0.11.0: retraso con dos hojas llenas a la vista, primer trazo al pasar de una a otra y memoria en un PDF largo. Al bajar deprisa hacia una hoja muy llena puede haber un tirón la primera vez que aparece.

- **Al arrastrar algo con el lazo hasta el borde**, las hojas se mueven en cada fotograma, como con el dedo. Solo ocurre si la herramienta lleva algo (`Utensilio.lleva`): con la tinta no se mira ni una vez.
- **Una hoja con la otra mitad de un traslado** sigue cargada mientras se pueda deshacer, sin capa ni imágenes: solo ocupan memoria sus trazos.

### Las hojas muy llenas

- **Lo que queda fuera de la pantalla se salta por bloques** de 100 trazos: cada uno lleva su caja (`cajaDe`), y Android descarta el que no la tiene a la vista. La app los entrega siempre todos, así que no puede faltar tinta por ir atrasada al arrastrar o ampliar. Si de un trazo no se sabe dónde acaba, su bloque se dibuja siempre.
- La caja también recorta: tiene que caber el trazo entero, con 32 píxeles de holgura. Lo comprueba `RepartoTest`.
- **Con la hoja entera a la vista no se gana nada.** La primera vez que aparece, además, hay que grabar todos sus bloques.
- **Las páginas de un cuaderno** se reparten una vez por cada biblioteca, en el hilo del disco (`Biblioteca.preparada`).

**Sin medir en la tablet:** en una hoja de 8.655 trazos, retraso, «Al apoyar» y arrastre, acercada y entera; cuánto tarda en aparecer; y un guardado con 5.500 páginas (en el PC, 63 ms).

### Las hojas ampliadas

`Colocacion` dice dónde cae cada hoja. Cuenta desde el 0,0 del **original**, no desde el borde de la hoja: si se confunden, el trazo cae desplazado (`ColocacionTest`).

- **El PDF no gasta más:** su imagen cubre solo el original. Entre todas las hojas cargadas, 24 millones de píxeles (96 MB).
- **Las guías se graban una vez** si son muchas (`PapelLienzo`), y Android descarta las bandas que no se ven.
- **Tope de 6.000.000 de unidades cuadradas por hoja**, unas 4,2 hojas A4: vista entera, se dibuja todo lo que tenga.
- **El tope lateral es el mismo en todo el cuaderno:** si dependiera de la hoja que se ve, al bajar saltaría de lado.
- **En la mesa no empieza un trazo.** Es una comparación al apoyar; por punto no se mira nada.

- **Android puede vaciar un `RenderNode` que no se ve.** Dibujarlo así no da error: falta lo que había. Se comprueba `hasDisplayList()` antes de cada uso (`ReglasLapizTest`).

**Antes de publicar, en la tablet:** puntos cada 10 y cada 24 unidades en una hoja al tope, a hoja completa y arrastrando: grabarlos no abarata pintarlos todos, y si va a tirones hay que pasar a un mosaico. Ir y volver entre tres hojas escritas sin cambiar el aumento, y ver que no falta tinta ni guías.

**Sin medir en la tablet:** retraso y «Al apoyar» con 5000 trazos en una hoja A4 y en una ampliada al tope (menos de 1 ms de diferencia en lo normal y de 2 en los peores); memoria al alejar en un PDF de 50 páginas; nitidez a 1, 3 y 8 aumentos; un trazo que cruce toda la hoja a 8 aumentos.

## Lista para revisar una rama

- [ ] ¿Toca `onTouchEvent`, `alBajar`, `alMover`, `alLevantar` u `onHoverEvent`? Leer cada línea nueva: ¿crea objetos, recorre listas, lee el disco, espera a otro hilo?
- [ ] ¿Hay vistas nuevas sobre el lienzo? ¿Cuánto miden? ¿Se mueven o parpadean solas?
- [ ] ¿Alguien nuevo lee `pagina.revision`, o un estado que cambia al escribir?
- [ ] ¿Hay `invalidate()` nuevos? ¿Pueden ocurrir mientras se escribe?
- [ ] ¿Algo recorre `pagina.trazos`? ¿Cuándo?
- [ ] ¿Hay animaciones, temporizadores o bucles activos con la hoja abierta?
- [ ] ¿Añade trabajo a `onStrokesFinished` o al guardado?
- [ ] ¿Cambian las bibliotecas o `app/build.gradle.kts`? Si hay código nuevo en el camino del lápiz, ¿está en `app/src/main/baseline-prof.txt`?
- [ ] Pruebas y lint pasados. Si algo de lo anterior es «sí», comparar en la tablet.

## Qué cambió entre versiones

Revisado en el código, de la 0.7.0 a la 0.9.0. **Visto en el código** significa que el trabajo de más existe; cuánto se nota solo lo dice la tablet.

| Versión | Hallazgo | Estado |
|---|---|---|
| Todas | El trabajo por cada punto no ha cambiado desde la 0.7.0 | Visto en el código |
| 0.8.0 | El cursor nuevo ocupaba todo el lienzo: se redibujaba la hoja entera en cada paso del lápiz en el aire, y justo al apoyarlo. **Principal sospechoso** | Corregido; además, al escribir ya no hay círculo |
| 0.8.0 y 0.9.0 | Deshacer y rehacer se rehacían con cada trazo. Ya pasaba antes, pero la barra creció y ahora comparte capa con muchas herramientas | Corregido |
| Todas | Al levantar el lápiz se redibujaba el lienzo sin necesidad | Corregido |
| Todas | Al pasar la tinta a la hoja se recorrían todos los trazos | Corregido |
| 0.8.0 | Con un pincel con grano, el color del cursor se calculaba al acercar el lápiz por primera vez | Ya no se calcula |
| Todas | El medidor creaba objetos por cada punto, y su panel hacía cuentas mientras se escribía | Corregido |
| Todas | Tras instalar o actualizar, el código del lápiz va sin compilar hasta que Android ve qué se usa. **Sospecha:** actualizar a menudo puede notarse como una bajada | Se añade la lista `baseline-prof.txt`. Comprobado que entra en la app; falta ver su efecto en la tablet |

Queda como está: con un trazo de más de medio segundo, enderezar copia sus puntos al terminar. Es poco, y ocurre con el lápiz levantado.

### Ideas que necesitan permiso

- **Guardar como imagen los trazos terminados** en hojas muy llenas: redibujarlas costaría casi nada. A cambio usa más memoria y puede verse un instante borroso al ampliar.
- **Compactar la app al publicar** (R8): menos código y algo más rápido. Puede romper cosas que solo se ven al usarla: necesita una revisión completa.
- **Subir `androidx.ink`**, cuando haya una versión estable nueva.

## Mediciones en la tablet

Hasta la 0.9.0 el medidor **no podía mostrar el retraso**: leía un dato que ink 1.0.0 nunca rellena. No hay, por tanto, medidas antiguas con las que comparar.

- **Retraso:** desde que Android detecta el punto hasta que ink entrega su dibujo a la pantalla. No incluye lo que tarda después la pantalla, igual para todas las versiones.
- **Al apoyar:** lo mismo para el primer punto de cada trazo. Es donde más debería notarse el cursor.
- **Al pasar a la hoja:** lo que ocupa a la app añadir lo escrito. No incluye redibujar.
- El primer número es lo normal; «peores», lo que solo superan 5 de cada 100.

| Fecha | Versión | Hoja | Retraso (normal / peores) | Al apoyar (normal / peores) | Al pasar a la hoja | Hz |
|---|---|---|---|---|---|---|
| 22-12-2026 | 0.9.0 (`antes`) | casi vacía (91 trazos) | 3,9 / 11,4 ms | 10,1 / 15,4 ms | 0,6 / 0,9 ms | 120 |
| — | 0.9.0 (`antes`) | llena | sin medir | sin medir | sin medir | |
| 22-12-2026 | `despues` (`49aae4a`) | casi vacía (175 trazos) | 3,9 / 8,1 ms | 10,4 / 12,6 ms | 0,6 / 1,1 ms | 120 |
| — | `despues` | llena | sin medir | sin medir | sin medir | |

La primera medida, con Android 14 y una sola pasada de un minuto por app: lo normal queda igual y los peores momentos bajan unos 3 ms. Falta repetirla y medir la hoja llena.

### Preparar las dos apps

Se compilan como la publicada, se instalan aparte («Notas antes» y «Notas despues») y no ven ni tocan las notas de verdad. No necesitan la clave de firma. No se compara nunca con la versión de depuración, que es más lenta.

```powershell
.\gradlew.bat "-Pmedicion=despues" assembleMedicion
```

El APK queda en `app/build/outputs/apk/medicion/`. Para «antes» se compila igual el código anterior; desde la 0.9.0 hacia atrás hay que añadirle primero el medidor nuevo (commit `3a47235`). «Antes» va sin la lista `baseline-prof.txt`, así que la comparación junta los dos arreglos: por eso se escribe un rato antes de medir.

### La prueba (unos 15 minutos)

Batería por encima del 30 %, sin ahorro de energía, sin cargar y con las demás apps cerradas.

1. Instala las dos apps. En cada una crea un cuaderno, escribe un minuto cualquier cosa y ciérrala. Es para que entren en calor; no se mide.
2. Abre **Notas antes**, en una página vacía. Elige la pluma, sin ampliar. En **Más opciones** activa el medidor.
3. Toca **Reiniciar** y escribe texto normal durante **un minuto**, con letra pequeña y levantando el lápiz como siempre.
4. Levanta el lápiz y espera **cinco segundos**. Toca **Copiar** y pega el resultado en un mensaje, con la palabra «vacía».
5. En otra página, toca **+1000 trazos** cinco veces, esperando entre una y otra. Repite los pasos 3 y 4, con la palabra «llena».
6. Haz lo mismo, del 2 al 5, en **Notas despues**.
7. Si puedes, repite todo empezando por **Notas despues**: así no cuenta el calor de la tablet.

Además de los números, di en cuál de las dos se siente mejor el lápiz, sobre todo **al empezar cada letra** en la hoja llena.

**Cómo leerlo:** una diferencia menor de 1 ms, o que cambia de signo al repetir, no significa nada. Si «Hz» no coincide entre las dos, la prueba no vale: la pantalla iba a otra velocidad.
