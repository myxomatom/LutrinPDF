#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later
#
# Builds MuPDF's JNI library for the build machine (Linux), for JVM unit tests only.
# Never packaged in the app. Requires a C compiler, make, pkg-config, and the development
# files of freetype2, libcrypto (OpenSSL) and zlib.
#
# The fonts are those of the Android build (ADR 0025): TOFU_NOTO, TOFU_CJK and TOFU_SIL, like
# Artifex's Android.mk. The desktop library has no system font loader (Android's one reads
# /system/fonts), so the JVM tests see a device without any CJK font.
#
# The store (MuPDF's cache of decoded images, fonts and glyphs) has the size of the Android build
# (ADR 0034), given by Gradle as the third argument.
#
# Usage: build-host-jni.sh <output directory> [jobs] [store size in bytes]
set -eu
OUT=$1
JOBS=${2:-4}
STORE_SIZE=${3:-67108864}
MUPDF=$(cd "$(dirname "$0")/libmupdf" && pwd)
: "${JAVA_HOME:?JAVA_HOME must point to a JDK}"
FONT_FLAGS="-DTOFU_NOTO -DTOFU_CJK -DTOFU_SIL"
# No hyphenation, as in the Android build (ADR 0030): the patterns are neither generated nor linked.
HYPHEN_FLAGS="-DFZ_ENABLE_HYPHEN=0"

mkdir -p "$OUT"
make -s -C "$MUPDF" -j"$JOBS" OUT="$OUT" build=release XCFLAGS="-fPIC $FONT_FLAGS $HYPHEN_FLAGS" \
    USE_SYSTEM_FREETYPE=yes USE_SYSTEM_ZLIB=yes libs
cc -c "$MUPDF/platform/java/mupdf_native.c" -o "$OUT/mupdf_native.o" -fPIC -O2 -DNDEBUG -w \
    -DFZ_JAVA_STORE_SIZE="$STORE_SIZE" \
    -I "$MUPDF/include" -I "$JAVA_HOME/include" -I "$JAVA_HOME/include/linux" \
    $(pkg-config --cflags freetype2 libcrypto)
cc -shared -z noexecstack -o "$OUT/libmupdf_java64.so" "$OUT/mupdf_native.o" \
    "$OUT/libmupdf.a" "$OUT/libmupdf-third.a" $(pkg-config --libs freetype2 libcrypto) -lz
