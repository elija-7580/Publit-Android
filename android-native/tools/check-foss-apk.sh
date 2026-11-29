#!/bin/bash
# SPDX-License-Identifier: AGPL-3.0-only
# SPDX-FileCopyrightText: 2026 Elija Samuel Friedrich-Ulrich
#
# Fails when a foss APK contains Google Play Services, Firebase, ML Kit, Play Core or Play Billing.
# Checks the dex class descriptors and the manifest. R8 may rename library classes, so the
# release workflow also checks the foss runtime dependencies (the authoritative check).
# Usage: tools/check-foss-apk.sh <apk>   (needs unzip; aapt2 from ANDROID_HOME build-tools for the manifest)
set -euo pipefail

APK=${1:?usage: check-foss-apk.sh <apk>}
[ -f "$APK" ] || { echo "check-foss-apk: no such file: $APK" >&2; exit 2; }

GOOGLE_CLASSES='L(com/google/(android/gms|firebase|mlkit|android/play|android/datatransport)|com/android/(billingclient|vending))/'
GOOGLE_MANIFEST='com\.google\.(android\.gms|firebase|mlkit|android\.play)|com\.android\.(billingclient|vending)'

DEX_HITS=$(unzip -p "$APK" 'classes*.dex' | LC_ALL=C grep -a -o -E "$GOOGLE_CLASSES" | sort | uniq -c || true)
DEX_COUNT=$(unzip -l "$APK" 'classes*.dex' | grep -c 'classes.*\.dex' || true)
echo "dex files: $DEX_COUNT"
[ "$DEX_COUNT" -gt 0 ] || { echo "check-foss-apk: no dex files in $APK" >&2; exit 2; }

SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}"
AAPT2=$(find "$SDK/build-tools" -maxdepth 2 -name aapt2 2>/dev/null | sort -V | tail -1 || true)
MANIFEST_HITS=""
if [ -n "$AAPT2" ]; then
  MANIFEST_HITS=$("$AAPT2" dump xmltree --file AndroidManifest.xml "$APK" | grep -E "$GOOGLE_MANIFEST" || true)
else
  echo "warning: aapt2 not found, manifest not checked"
fi

if [ -n "$DEX_HITS" ] || [ -n "$MANIFEST_HITS" ]; then
  echo "FAIL: Google classes or manifest entries in $APK"
  [ -z "$DEX_HITS" ] || echo "$DEX_HITS"
  [ -z "$MANIFEST_HITS" ] || echo "$MANIFEST_HITS"
  exit 1
fi
echo "OK: no Google Play Services, Firebase, ML Kit, Play Core or Play Billing in $APK"
