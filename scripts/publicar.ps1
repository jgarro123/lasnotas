<#
  Publica una versión nueva de Las notas en GitHub Releases.

  Uso (desde la carpeta del proyecto):
    .\scripts\publicar.ps1 -Version 0.1.1 -Notas "Qué cambia en esta versión"

  Todo lo que cambiaste debe estar ya en un commit. Pasos:
    1. Revisa secretos, pasa las pruebas y compila el APK firmado. Si algo falla, no publica nada.
    2. Guarda el número de versión, crea la etiqueta vX.Y.Z y la sube a GitHub.
    3. Crea la versión en GitHub Releases con el APK adjunto.
#>
param(
  [Parameter(Mandatory = $true)][string]$Version,
  [string]$Notas = ""
)
$ErrorActionPreference = "Stop"
$repositorio = "jgarro123/lasnotas"
$raiz = Split-Path -Parent $PSScriptRoot
$archivoVersion = Join-Path $raiz "version.properties"
$utf8 = New-Object System.Text.UTF8Encoding($false)

function Assert-Exito([string]$Mensaje) { if ($LASTEXITCODE -ne 0) { throw $Mensaje } }

if ($Version -notmatch '^\d+\.\d{1,3}\.\d{1,3}$') { throw "La versión debe tener la forma 1.2.3" }
if (-not (Test-Path (Join-Path $HOME ".lasnotas\keystore.properties"))) { throw "Falta la clave de firma en $HOME\.lasnotas (ver docs/publicar-version.md)." }
gh api user --jq .login | Out-Null
Assert-Exito "GitHub CLI no tiene sesión: ejecuta 'gh auth login'."

Push-Location $raiz
try {
  if (git status --porcelain) { throw "Hay cambios sin commit: guárdalos antes de publicar." }
  if ((git branch --show-current) -ne "main") { throw "Se publica solo desde la rama main." }
  if (git tag --list "v$Version") { throw "La etiqueta v$Version ya existe." }
  $textoAnterior = [IO.File]::ReadAllText($archivoVersion)
  $anterior = [regex]::Match($textoAnterior, '(?m)^version=([\d.]+)').Groups[1].Value
  if ([version]$Version -le [version]$anterior) { throw "La versión debe ser mayor que $anterior." }

  # Java abre un socket interno en la carpeta temporal y en AppData puede fallar
  # («Unable to establish loopback connection»), así que se usa una del proyecto.
  $temporal = Join-Path $raiz ".gradle\tmp"
  New-Item -ItemType Directory -Force $temporal | Out-Null
  $env:JAVA_TOOL_OPTIONS = "`"-Djdk.net.unixdomain.tmpdir=$temporal`""

  $guardada = $false
  try {
    Write-Host "1/3 Probando y compilando la versión $Version" -ForegroundColor Cyan
    node scripts/revisar-secretos.mjs
    Assert-Exito "El detector de secretos encontró algo: no se publica nada."
    [IO.File]::WriteAllText($archivoVersion, ($textoAnterior -replace '(?m)^version=[\d.]+', "version=$Version"), $utf8)
    .\gradlew.bat --console=plain testDebugUnitTest assembleRelease
    Assert-Exito "Fallaron las pruebas o la compilación: no se publica nada."

    $origen = Join-Path $raiz "app\build\outputs\apk\release\app-release.apk"
    $herramientas = Get-ChildItem (Join-Path $env:ANDROID_HOME "build-tools") | Sort-Object { [version]$_.Name } | Select-Object -Last 1
    & (Join-Path $herramientas.FullName "apksigner.bat") verify $origen
    Assert-Exito "El APK no está bien firmado: no se publica nada."
    $salida = Join-Path $raiz "dist-publicar"
    New-Item -ItemType Directory -Force $salida | Out-Null
    $apk = Join-Path $salida "lasnotas-$Version.apk"
    Copy-Item $origen $apk -Force

    Write-Host "2/3 Guardando la versión y subiéndola a GitHub" -ForegroundColor Cyan
    git commit -m "Versión $Version" -- version.properties
    Assert-Exito "Falló el commit de la versión."
    $guardada = $true
  }
  finally {
    if (-not $guardada) { [IO.File]::WriteAllText($archivoVersion, $textoAnterior, $utf8) }
  }
  git tag "v$Version"
  Assert-Exito "Falló la creación de la etiqueta."
  git push --atomic origin main "v$Version"
  Assert-Exito "Falló la subida a GitHub. El commit y la etiqueta v$Version quedaron en este PC."

  Write-Host "3/3 Creando la versión en GitHub Releases" -ForegroundColor Cyan
  if (-not $Notas) { $Notas = "Las notas v$Version" }
  $archivoNotas = New-TemporaryFile
  try {
    [IO.File]::WriteAllText($archivoNotas.FullName, $Notas, $utf8)
    gh release create "v$Version" $apk --repo $repositorio --verify-tag --title "Las notas v$Version" --notes-file $archivoNotas.FullName
    Assert-Exito "El código se subió, pero falló la creación de la versión en GitHub Releases."
  }
  finally { Remove-Item $archivoNotas.FullName }
}
finally { Pop-Location }
Write-Host "Listo: v$Version publicada." -ForegroundColor Green
