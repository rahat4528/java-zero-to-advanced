param(
    [string]$DestDir = "models"
)

$ErrorActionPreference = "Stop"
$url = "https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip"
$expectedSha256 = "30f26242c4eb449f948e42cb302dd7a686cb29a3423a8367f99ff41780942498"

New-Item -ItemType Directory -Force -Path $DestDir | Out-Null
$archive = Join-Path $DestDir "vosk-model-small-en-us-0.15.zip"

Write-Host "Downloading $url..."
Invoke-WebRequest -Uri $url -OutFile $archive

$actual = (Get-FileHash -Path $archive -Algorithm SHA256).Hash.ToLowerInvariant()
if ($actual -ne $expectedSha256) {
    Remove-Item -Force $archive
    throw "SHA-256 mismatch! Expected $expectedSha256, got $actual"
}

Write-Host "SHA-256 verified cleanly. Extracting to $DestDir..."
Expand-Archive -Path $archive -DestinationPath $DestDir -Force
Remove-Item -Force $archive
Write-Host "Model ready at $(Join-Path $DestDir 'vosk-model-small-en-us-0.15')"
