#!/usr/bin/env bash
set -euo pipefail

OUT_DIR="${1:-tessdata}"
OUT_FILE="${OUT_DIR}/eng.traineddata"
URL="https://github.com/tesseract-ocr/tessdata_fast/raw/4.1.0/eng.traineddata"
EXPECTED_SHA256="7d4322bd2a7749724879683fc3912cb542f19906c83bcc1a52132556427170b2"

mkdir -p "${OUT_DIR}"
echo "Downloading eng.traineddata (tessdata_fast 4.1.0)..."
curl -fsSL "${URL}" -o "${OUT_FILE}"

ACTUAL_SHA256="$(sha256sum "${OUT_FILE}" | awk '{print tolower($1)}')"
if [[ "${ACTUAL_SHA256}" != "${EXPECTED_SHA256}" ]]; then
  rm -f "${OUT_FILE}"
  echo "SHA-256 mismatch! Expected ${EXPECTED_SHA256}, got ${ACTUAL_SHA256}" >&2
  exit 1
fi
echo "Verified ${OUT_FILE} (SHA-256 ${ACTUAL_SHA256})"
