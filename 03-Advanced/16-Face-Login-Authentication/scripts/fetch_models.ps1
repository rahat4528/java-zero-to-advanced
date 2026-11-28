param(
  [string]$OutDir = "models"
)
$ErrorActionPreference = "Stop"
New-Item -ItemType Directory -Force -Path $OutDir | Out-Null

function Get-VerifiedModel {
  param([string]$Name, [string]$Url, [string]$ExpectedSha256)
  $dest = Join-Path $OutDir $Name
  Write-Host "Downloading $Name..."
  Invoke-WebRequest -Uri $Url -OutFile $dest -UseBasicParsing
  $actual = (Get-FileHash -Path $dest -Algorithm SHA256).Hash.ToLowerInvariant()
  if ($actual -ne $ExpectedSha256) {
    Remove-Item $dest -Force
    throw "SHA-256 mismatch for $Name! Expected $ExpectedSha256, got $actual"
  }
  Write-Host "Verified $dest ($actual)"
}

Get-VerifiedModel -Name "face_detection_yunet_2023mar.onnx" `
  -Url "https://github.com/opencv/opencv_zoo/raw/main/models/face_detection_yunet/face_detection_yunet_2023mar.onnx" `
  -ExpectedSha256 "8f2383e4dd3cfbb4553ea8718107fc0423210dc964f9f4280604804ed2552fa4"

Get-VerifiedModel -Name "face_recognition_sface_2021dec.onnx" `
  -Url "https://github.com/opencv/opencv_zoo/raw/main/models/face_recognition_sface/face_recognition_sface_2021dec.onnx" `
  -ExpectedSha256 "0ba9fbfa01b5270c96627c4ef784da859931e02f04419c829e83484087c34e79"
