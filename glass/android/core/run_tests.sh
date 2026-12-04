#!/usr/bin/env bash
# Çekirdek testleri: Android SDK gerekmez.
set -euo pipefail
cd "$(dirname "$0")/.."
GLASS_CORE_ONLY=1 ./gradlew --no-daemon :core:test "$@"
