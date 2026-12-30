#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."

find_ndk() {
    if [ -n "${ANDROID_NDK_HOME:-}" ] && [ -d "$ANDROID_NDK_HOME" ]; then
        echo "$ANDROID_NDK_HOME"
        return
    fi
    if [ -n "${ANDROID_NDK_ROOT:-}" ] && [ -d "$ANDROID_NDK_ROOT" ]; then
        echo "$ANDROID_NDK_ROOT"
        return
    fi
    for base in "${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}" "$HOME/Android/Sdk"; do
        if [ -n "$base" ] && [ -d "$base/ndk" ]; then
            ls -d "$base"/ndk/* 2>/dev/null | sort -V | tail -1
            return
        fi
    done
}

NDK="$(find_ndk)"
if [ -z "$NDK" ]; then
    echo "build-ptyhelper: Android NDK tidak ditemukan, pasang ndk;26.3.11579264 lewat sdkmanager" >&2
    exit 1
fi
TOOLCHAIN="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
CC="$TOOLCHAIN/aarch64-linux-android26-clang"
if [ ! -x "$CC" ]; then
    echo "build-ptyhelper: clang Android tidak ditemukan di $CC" >&2
    exit 1
fi
mkdir -p app/src/main/jniLibs/arm64-v8a
"$CC" -O2 -fPIE -pie -Wall -Wextra -o app/src/main/jniLibs/arm64-v8a/libptyhelper.so native/ptyhelper.c
"$TOOLCHAIN/llvm-strip" app/src/main/jniLibs/arm64-v8a/libptyhelper.so 2>/dev/null || true
ls -l app/src/main/jniLibs/arm64-v8a/libptyhelper.so
