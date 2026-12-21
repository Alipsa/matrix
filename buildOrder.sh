#!/usr/bin/env bash
set -euo pipefail

usage() {
  cat <<'EOF'
Usage: buildOrder.sh [--help]

Print the library modules in API update order, grouped by production dependency layer.
Modules in the same row can be updated independently of each other.
Test dependencies, example projects and Maven BOM aggregators are excluded.

With no arguments, print the report using the Gradle wrapper and your configured JDK 21.
Use --help (or -h) to show this help without starting Gradle.
EOF
}

if [[ $# -gt 0 ]]; then
  if [[ $# -eq 1 && ( "$1" == --help || "$1" == -h ) ]]; then
    usage
    exit 0
  fi
  usage >&2
  exit 2
fi

BUILD_ORDER_ROOT=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)
exec "$BUILD_ORDER_ROOT/gradlew" --project-dir "$BUILD_ORDER_ROOT" \
  --init-script "$BUILD_ORDER_ROOT/gradle/build-order.init.gradle" \
  --no-configuration-cache --console=plain --quiet :printApiBuildOrder
