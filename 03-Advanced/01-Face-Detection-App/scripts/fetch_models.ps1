param(
    [string]$DestDir = "models"
)

$ErrorActionPreference = "Stop"
New-Item -ItemType Directory -Force -Path $DestDir | Out-Null

function Fetch-Verified {
    param([string]$Url, [string]$ExpectedSha, [string]$TargetFile)
    $part = "$TargetFile.part"
    Write-Host "Downloading $(Split-Path -Leaf $TargetFile)..."
    Invoke-WebRequest -Uri $Url -OutFile $part
    $actual = (Get-FileHash -Path $part -Algorithm SHA256).Hash.ToLowerInvariant()
    if ($actual -ne $ExpectedSha) {
        Remove-Item -Force $part
        throw "SHA-256 mismatch for ${TargetFile}! Expected $ExpectedSha, got $actual"
    }
    Move-Item -Force $part $TargetFile
    Write-Host "Verified $(Split-Path -Leaf $TargetFile) (SHA-256 $actual)"
}

Fetch-Verified `
    -Url "https://raw.githubusercontent.com/opencv/opencv/4.9.0/data/haarcascades/haarcascade_frontalface_default.xml" `
    -ExpectedSha "0f7d4527844eb514d4a4948e822da90fbb16a34a0bbbbc6adc6498747a5aafb0" `
    -TargetFile (Join-Path $DestDir "haarcascade_frontalface_default.xml")

Fetch-Verified `
    -Url "https://github.com/opencv/opencv_zoo/raw/main/models/face_detection_yunet/face_detection_yunet_2023mar.onnx" `
    -ExpectedSha "8f2383e4dd3cfbb4553ea8718107fc0423210dc964f9f4280604804ed2552fa4" `
    -TargetFile (Join-Path $DestDir "face_detection_yunet_2023mar.onnx")

Write-Host "All models ready in $DestDir/"
