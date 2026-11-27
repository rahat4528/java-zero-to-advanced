#!/usr/bin/env bash
set -euo pipefail

URL="https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip"
EXPECTED_SHA256="30f26242c4eb449f948e42cb302dd7a686cb29a3423a8367f99ff41780942498"
DEST_DIR="${1:-models}"
ARCHIVE="${DEST_DIR}/vosk-model-small-en-us-0.15.zip"

mkdir -p "${DEST_DIR}"
echo "Downloading ${URL}..."
curl -fL "${URL}" -o "${ARCHIVE}"

ACTUAL_SHA256=$(sha256sum "${ARCHIVE}" | awk '{print $1}')
if [[ "${ACTUAL_SHA256}" != "${EXPECTED_SHA256}" ]]; then
  echo "SHA-256 mismatch! Expected ${EXPECTED_SHA256}, got ${ACTUAL_SHA256}" >&2
  rm -f "${ARCHIVE}"
  exit 1
fi

echo "SHA-256 verified cleanly. Extracting to ${DEST_DIR}..."
unzip -oq "${ARCHIVE}" -d "${DEST_DIR}"
rm -f "${ARCHIVE}"
echo "Model ready at ${DEST_DIR}/vosk-model-small-en-us-0.15"
