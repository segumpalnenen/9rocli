#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
CC="${CROSS_CC:-aarch64-linux-gnu-gcc}"
mkdir -p app/src/main/jniLibs/arm64-v8a
"$CC" -O2 -static -Wall -Wextra -o app/src/main/jniLibs/arm64-v8a/libptyhelper.so native/ptyhelper.c
aarch64-linux-gnu-strip app/src/main/jniLibs/arm64-v8a/libptyhelper.so 2>/dev/null || true
ls -l app/src/main/jniLibs/arm64-v8a/libptyhelper.so
