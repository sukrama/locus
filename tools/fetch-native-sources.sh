#!/usr/bin/env bash
#
# Downloads the pinned Capstone and Keystone sources the APK tools' native engine
# (core/native, docs/design/apk-tools.md phase 4) builds from, checks their sha256, and
# unpacks them into core/native/.native-src/{capstone,keystone} (gitignored, never vendored).
#
#   Capstone 5.0.9 (BSD-3-Clause) — disassembly
#   Keystone master at the commit below (GPL-2.0-only) — assembly. No release exists above
#   0.9.2 (2020), so a master commit is pinned instead of a version; see core/native/NOTICE.
#
# Usage: tools/fetch-native-sources.sh [--clean]
# Needs: bash, curl, tar, sha256sum or shasum. Idempotent: trees already unpacked at the
# pinned versions are left alone, which is what makes the CI cache of .native-src useful.

set -euo pipefail

CAPSTONE_VERSION="5.0.9"
CAPSTONE_URL="https://github.com/capstone-engine/capstone/archive/refs/tags/${CAPSTONE_VERSION}.tar.gz"
CAPSTONE_SHA256="0619da31af08152600af95c481527ef6d756c0a8404fca7544a4fdf6dfc2c0f9"
CAPSTONE_DIR="capstone-${CAPSTONE_VERSION}"

KEYSTONE_COMMIT="0d9567f08c0c23e8f604b2cad3d49450c93cfb40"
KEYSTONE_URL="https://github.com/keystone-engine/keystone/archive/${KEYSTONE_COMMIT}.tar.gz"
KEYSTONE_SHA256="0995127fc656680f94b6e29fd28a02b56dd15d83f3f27366bb81155ced594914"
KEYSTONE_DIR="keystone-${KEYSTONE_COMMIT}"

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
DEST="$ROOT/core/native/.native-src"

if [ "${1:-}" = "--clean" ]; then
    rm -rf "$DEST"
fi
mkdir -p "$DEST"

sha256() {
    if command -v sha256sum >/dev/null 2>&1; then
        sha256sum "$1" | cut -d' ' -f1
    else
        shasum -a 256 "$1" | cut -d' ' -f1
    fi
}

fetch() {
    local name="$1" url="$2" expected="$3" unpacked="$4"
    if [ -f "$DEST/$name/.locus-pinned" ] && grep -qx "$expected" "$DEST/$name/.locus-pinned"; then
        echo "$name already unpacked at the pinned source; skipping."
        return
    fi
    local tarball="$DEST/$name.tar.gz"
    echo "Downloading $name from $url"
    curl -fsSL -o "$tarball" "$url"
    local actual
    actual="$(sha256 "$tarball")"
    if [ "$actual" != "$expected" ]; then
        echo "::error::$name sha256 mismatch: got $actual, pinned $expected. Refusing to unpack." >&2
        rm -f "$tarball"
        exit 1
    fi
    rm -rf "$DEST/$name" "$DEST/$unpacked"
    tar -xzf "$tarball" -C "$DEST"
    mv "$DEST/$unpacked" "$DEST/$name"
    echo "$expected" > "$DEST/$name/.locus-pinned"
    rm -f "$tarball"
    echo "$name unpacked to $DEST/$name (sha256 verified)."
}

fetch capstone "$CAPSTONE_URL" "$CAPSTONE_SHA256" "$CAPSTONE_DIR"
fetch keystone "$KEYSTONE_URL" "$KEYSTONE_SHA256" "$KEYSTONE_DIR"
