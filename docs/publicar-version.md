# Cómo publicar una versión de Las notas

## Cómo llega a la tablet

1. Cada versión se publica en GitHub Releases con su APK.
2. Al abrirse, la app consulta la última versión. Si es más nueva, muestra **«Hay una versión nueva»**.
3. **Descargar** baja el APK con el navegador. Al abrirlo, se instala encima y conserva los datos.

## Publicar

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

## Primera instalación

1. En la tablet, abre <https://github.com/jgarro123/lasnotas/releases/latest> y descarga el APK.
2. Ábrelo y permite «instalar apps desconocidas» solo para ese navegador.
