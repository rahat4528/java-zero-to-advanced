#!/usr/bin/env bash
set -euo pipefail

DEST_DIR="${1:-models}"
mkdir -p "${DEST_DIR}"

HAAR_URL="https://raw.githubusercontent.com/opencv/opencv/4.9.0/data/haarcascades/haarcascade_frontalface_default.xml"
HAAR_SHA256="0f7d4527844eb514d4a4948e822da90fbb16a34a0bbbbc6adc6498747a5aafb0"
HAAR_OUT="${DEST_DIR}/haarcascade_frontalface_default.xml"

YUNET_URL="https://github.com/opencv/opencv_zoo/raw/main/models/face_detection_yunet/face_detection_yunet_2023mar.onnx"
YUNET_SHA256="8f2383e4dd3cfbb4553ea8718107fc0423210dc964f9f4280604804ed2552fa4"
YUNET_OUT="${DEST_DIR}/face_detection_yunet_2023mar.onnx"

fetch_verified() {
  local url="$1"
  local expected="$2"
  local out="$3"
  echo "Downloading $(basename "${out}")..."
  curl -fL "${url}" -o "${out}.part"
  local actual
  actual=$(sha256sum "${out}.part" | awk '{print $1}')
  if [[ "${actual}" != "${expected}" ]]; then
    echo "SHA-256 mismatch for ${out}! Expected ${expected}, got ${actual}" >&2
    rm -f "${out}.part"
    exit 1
  fi
  mv -f "${out}.part" "${out}"
  echo "Verified $(basename "${out}") (SHA-256 ${actual})"
}

fetch_verified "${HAAR_URL}" "${HAAR_SHA256}" "${HAAR_OUT}"
fetch_verified "${YUNET_URL}" "${YUNET_SHA256}" "${YUNET_OUT}"
echo "All models ready in ${DEST_DIR}/"
