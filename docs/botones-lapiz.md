# Los botones del lápiz

Por dónde le llega cada botón a Las notas (23-12-2026). El código está en `BotonesLapiz.kt`, `PruebaBotones.kt` y `FiltroLapiz.kt`.

## Lo que entrega Android

Leído en el código de Android 14; los fabricantes pueden cambiarlo.

| Por dónde | Llega a la app | Qué hace Las notas |
|---|---|---|
| `BUTTON_STYLUS_PRIMARY` y `BUTTON_STYLUS_SECONDARY`, tocando y en el aire ([lectura](https://android.googlesource.com/platform/frameworks/native/+/refs/heads/android14-release/services/inputflinger/reader/mapper/accumulator/TouchButtonAccumulator.cpp)) | Sí, si en los ajustes de Android están activos los botones del lápiz | Primer y segundo botón |
| `BUTTON_TERTIARY`, como se llamaba el segundo antes de Android 6 | Solo en algunas tabletas | Segundo botón |
| `BUTTON_SECONDARY`, como se llamaba el primero | Solo en algunas tabletas | La prueba lo dice, pero no se usa: no se sabe a cuál de los dos corresponde |
| Un botón que avisa como si fuera la punta de borrador | Depende del lápiz | Borra, como la punta |
| Teclas `KEYCODE_STYLUS_BUTTON_*` ([código](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android14-release/services/core/java/com/android/server/policy/PhoneWindowManager.java)) | No: se las queda el sistema | La prueba lo diría si alguna tablet las deja pasar |

**No se sabe qué hace la tablet de Juan.** Para eso está «Probar los botones», en la configuración: mira solo mientras está abierta y dice qué llegó.

## Deshacer con el segundo botón

- Ocurre una vez por pulsación, con el lápiz en el aire. Tocando la hoja no hace nada.
- La pulsación tiene que verse empezar y durar 30 ms. Acercar el lápiz con el botón ya hundido no deshace: podría ser la mano al agarrarlo, y se perdería lo último sin querer.
- Lo deshecho vuelve con «Rehacer».
