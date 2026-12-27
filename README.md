# Las notas

App personal de notas manuscritas para tabletas Android. La prioridad es que el lápiz responda siempre con baja latencia.

- Tecnología: Kotlin, Jetpack Compose y `androidx.ink`.
- Descargar: [última versión](https://github.com/jgarro123/lasnotas/releases/latest)
- Publicar una versión: [docs/publicar-version.md](docs/publicar-version.md)

## Estado

Con el [pincel de enlaces](docs/enlaces-entre-notas.md) puedes unir páginas del mismo cuaderno o de cuadernos distintos. Toca la cadena dos veces para elegir entre un icono de tamaño ajustable y una zona. Cada cuaderno tiene su propio historial de enlaces.

Cuadernos y carpetas guardados en la tablet. Lápiz con siete pinceles, una barra flotante de favoritos y un editor para crear los tuyos ([docs/pinceles.md](docs/pinceles.md)); borrar trazos, deshacer, rehacer, ampliar con dos dedos y mover la hoja con uno. Barra compacta arriba o a un lado, y pantalla completa. Importar un PDF, o meter algunas de sus páginas en el cuaderno abierto ([cómo funciona](docs/insertar-pdf.md)), y escribir encima. Hojas con líneas, cuadrícula o puntos, con su separación, grosor, opacidad y colores a elegir, también en negro, e imágenes y cuadros de texto debajo de lo escrito. Exportar a PDF para guardarlo o compartirlo ([cómo funciona](docs/exportar-pdf.md)). La app avisa cuando hay una versión nueva y la instala sin salir de ella ([cómo funciona](docs/publicar-version.md)). Copia en Google Drive, con un PDF por cuaderno: necesita la configuración descrita en [docs/almacenamiento-y-drive.md](docs/almacenamiento-y-drive.md).

El medidor muestra cuántos puntos por segundo entrega el lápiz y cuánto tarda en dibujarse la tinta, y avisa si empeoran respecto al inicio de la sesión. Qué mantiene rápido el lápiz, y cómo revisarlo en cada cambio: [docs/rendimiento.md](docs/rendimiento.md).

## Desarrollo

Requiere JDK 17, Android SDK 37.2 y Node.js.

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug
```

Tras clonar, activa el control de secretos: `git config core.hooksPath scripts/git-hooks`
