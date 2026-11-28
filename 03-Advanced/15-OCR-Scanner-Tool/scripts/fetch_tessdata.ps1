param(
  [string]$OutDir = "tessdata"
)
$ErrorActionPreference = "Stop"
$url = "https://github.com/tesseract-ocr/tessdata_fast/raw/4.1.0/eng.traineddata"
$expected = "7d4322bd2a7749724879683fc3912cb542f19906c83bcc1a52132556427170b2"

New-Item -ItemType Directory -Force -Path $OutDir | Out-Null
$outFile = Join-Path $OutDir "eng.traineddata"
Write-Host "Downloading eng.traineddata (tessdata_fast 4.1.0)..."
Invoke-WebRequest -Uri $url -OutFile $outFile -UseBasicParsing

$actual = (Get-FileHash -Path $outFile -Algorithm SHA256).Hash.ToLowerInvariant()
if ($actual -ne $expected) {
  Remove-Item $outFile -Force
  throw "SHA-256 mismatch! Expected $expected, got $actual"
}
Write-Host "Verified $outFile (SHA-256 $actual)"
