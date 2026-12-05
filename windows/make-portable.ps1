# Version portable de SoufflyTV pour Windows : un .zip à décompresser n'importe où (clé USB comprise),
# sans installation ni droits administrateur. Java et libVLC sont dedans.
# Les réglages et comptes restent dans le dossier « donnees », à côté de SoufflyTV.exe
# (rien dans le profil Windows). À lancer après :  gradlew :composeApp:createDistributable
#
#   powershell -ExecutionPolicy Bypass -File windows\make-portable.ps1 -Version v0.10.0
param(
    [string]$Version = "dev"
)
$ErrorActionPreference = "Stop"

$root = Split-Path -Parent $PSScriptRoot
$binaries = Join-Path $root "composeApp\build\compose\binaries\main"
# dossier créé par createDistributable : binaries\main\app\SoufflyTV (SoufflyTV.exe, app\, runtime\)
$exe = Get-ChildItem -Path (Join-Path $binaries "app") -Filter "SoufflyTV.exe" -Recurse -ErrorAction SilentlyContinue |
    Select-Object -First 1
if (-not $exe) {
    throw "SoufflyTV.exe introuvable dans $binaries\app : lancer d'abord gradlew :composeApp:createDistributable"
}
$app = $exe.Directory.FullName

# Dossier de données à côté de l'exe : c'est lui qui rend la version portable
$data = Join-Path $app "donnees"
New-Item -ItemType Directory -Force -Path $data | Out-Null
Set-Content -Encoding UTF8 -Path (Join-Path $data "LISEZMOI.txt") -Value @"
SoufflyTV portable : comptes, favoris et réglages sont enregistrés dans ce dossier.
Pour garder vos données en changeant de version, copiez ce dossier « donnees » dans la nouvelle.
Supprimez-le pour que SoufflyTV utilise à la place %APPDATA%\SoufflyTV (comme la version installée).
"@

$name = "SoufflyTV-$($Version.TrimStart('v'))-windows-portable.zip"
$zip = Join-Path $binaries $name
if (Test-Path $zip) { Remove-Item $zip }
Compress-Archive -Path $app -DestinationPath $zip -CompressionLevel Optimal
Write-Host "Version portable : $zip"
