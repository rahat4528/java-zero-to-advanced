#!/usr/bin/env bash
set -euo pipefail

OUT_DIR="${1:-models}"
mkdir -p "${OUT_DIR}"

fetch_one() {
  local name="$1"
  local url="$2"
  local expected="$3"
  local dest="${OUT_DIR}/${name}"
  echo "Downloading ${name}..."
  curl -fsSL "${url}" -o "${dest}"
  local actual
  actual="$(sha256sum "${dest}" | awk '{print tolower($1)}')"
  if [[ "${actual}" != "${expected}" ]]; then
    rm -f "${dest}"
    echo "SHA-256 mismatch for ${name}: expected ${expected}, got ${actual}" >&2
    exit 1
  fi
  echo "Verified ${dest} (${actual})"
}

fetch_one "face_detection_yunet_2023mar.onnx" \
  "https://github.com/opencv/opencv_zoo/raw/main/models/face_detection_yunet/face_detection_yunet_2023mar.onnx" \
  "8f2383e4dd3cfbb4553ea8718107fc0423210dc964f9f4280604804ed2552fa4"

fetch_one "face_recognition_sface_2021dec.onnx" \
  "https://github.com/opencv/opencv_zoo/raw/main/models/face_recognition_sface/face_recognition_sface_2021dec.onnx" \
  "0ba9fbfa01b5270c96627c4ef784da859931e02f04419c829e83484087c34e79"
