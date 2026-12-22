# Cómo publicar una versión de Las notas

## Cómo llega a la tablet

1. Cada versión se publica en GitHub Releases con su APK.
2. La app consulta la última versión al abrirse y al volver a los cuadernos después de 4 horas. Si es más nueva, muestra **«Hay una versión nueva»** con lo que cambia. Mientras se escribe no aparece nada.
3. **Actualizar** la descarga dentro de la app, la comprueba y abre el instalador de Android. Se instala encima y conserva las notas.
4. **Ahora no** oculta esa versión durante un día. **Buscar actualizaciones**, abajo en los cuadernos, la vuelve a mostrar.

La primera vez, Android pide permiso para que Las notas instale aplicaciones: la app lleva al ajuste y sigue sola al volver. Android siempre pide confirmar cada instalación.

El actualizador llega con la primera versión que lo incluye, que se instala como antes, desde el navegador. Se ve funcionar a partir de la siguiente.

### Qué comprueba antes de instalar

- El archivo viene por HTTPS, de este repositorio y del almacén de GitHub.
- Tiene el tamaño y el `sha256` que da GitHub.
- Es la misma app, con la misma firma y un número de versión mayor.

Si algo no coincide, borra el archivo, lo explica y no instala nada. La descarga va a la caché y se borra la próxima vez que se abre la app.

A GitHub no se envía ningún dato de la persona, de sus notas ni de la tableta. Sin cuenta, GitHub admite 60 consultas por hora: si se agotan, la app espera lo que GitHub indique.

La versión de pruebas (`.pruebas`) avisa, pero no se actualiza: es otra app, con otra firma.

## Publicar

El archivo debe llamarse `lasnotas-X.Y.Z.apk` y la etiqueta `vX.Y.Z`, como los pone el script: la app no acepta otros. El texto de `-Notas` es lo que se lee en el aviso; se muestran unos 600 caracteres.

Con todos los cambios ya en un commit, en la rama `main`:

```powershell
.\scripts\publicar.ps1 -Version 0.1.1 -Notas "Qué cambia en esta versión"
```

El script revisa secretos, pasa las pruebas, compila, comprueba la firma, sube el código y publica el APK. Si algo falla antes de subir, no publica nada.

## La clave de firma

Está en `%USERPROFILE%\.lasnotas\`, fuera del repositorio:

- `lasnotas-release.jks`: la clave.
- `keystore.properties`: su contraseña.

**Guarda una copia de los dos en un lugar seguro.** Si se pierden, Android no aceptará versiones nuevas encima de la instalada: habría que desinstalar la app y se perderían sus datos.

## Verificación de desarrolladores de Google

Google está empezando a exigir que quien publica una app para Android esté registrado, también fuera de Play. Empezó en cuatro países en 2026 y anuncia el resto para 2027. Si la tableta llega a rechazar las versiones nuevas por eso, hay que registrar la app: consulta <https://developer.android.com/developer-verification>.

## Primera instalación

1. En la tablet, abre <https://github.com/jgarro123/lasnotas/releases/latest> y descarga el APK.
2. Ábrelo y permite «instalar apps desconocidas» solo para ese navegador.
