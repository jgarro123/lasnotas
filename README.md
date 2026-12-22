# Las notas

App personal de notas manuscritas para tabletas Android. La prioridad es que el lápiz responda siempre con baja latencia.

- Tecnología: Kotlin y Jetpack Compose.
- Descargar: [última versión](https://github.com/jgarro123/lasnotas/releases/latest)
- Publicar una versión: [docs/publicar-version.md](docs/publicar-version.md)

## Estado

Primera base: instala, muestra su versión y avisa cuando hay una nueva. Todavía no permite escribir notas.

## Desarrollo

Requiere JDK 17, Android SDK 37.2 y Node.js.

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug
```

Tras clonar, activa el control de secretos: `git config core.hooksPath scripts/git-hooks`
