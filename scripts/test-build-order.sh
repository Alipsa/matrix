#!/usr/bin/env bash
set -euo pipefail

BUILD_ORDER_TEST_ROOT=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd -P)
BUILD_ORDER_TEST_DIR=$(mktemp -d "${TMPDIR:-/tmp}/matrix-build-order-test.XXXXXX")
trap 'rm -rf "$BUILD_ORDER_TEST_DIR"' EXIT
mkdir -p "$BUILD_ORDER_TEST_DIR"/{matrix-independent,matrix-free,matrix-base,matrix-alpha,matrix-beta,matrix-leaf,matrix-examples/demo}

cat > "$BUILD_ORDER_TEST_DIR/settings.gradle" <<'EOF'
rootProject.name = 'build-order-fixture'
include 'matrix-independent', 'matrix-free', 'matrix-base', 'matrix-alpha', 'matrix-beta', 'matrix-leaf'
include 'matrix-examples:demo'
EOF

cat > "$BUILD_ORDER_TEST_DIR/build.gradle" <<'EOF'
subprojects { apply plugin: 'java-library' }
project(':matrix-base') {
  dependencies {
    compileOnly project(':matrix-free')
    testImplementation project(':matrix-leaf')
    // The reporter must inspect declarations without trying to resolve this artifact.
    implementation 'example:unavailable:1.0'
  }
}
project(':matrix-alpha') {
  dependencies {
    api project(':matrix-base')
    implementation project(':matrix-free')
  }
}
project(':matrix-beta') { dependencies { runtimeOnly project(':matrix-base') } }
project(':matrix-leaf') {
  dependencies {
    implementation project(':matrix-alpha')
    compileOnly project(':matrix-beta')
  }
}
project(':matrix-examples:demo') { dependencies { implementation project(':matrix-leaf') } }
EOF

run_report() {
  "$BUILD_ORDER_TEST_ROOT/gradlew" --project-dir "$BUILD_ORDER_TEST_DIR" \
    --init-script "$BUILD_ORDER_TEST_ROOT/gradle/build-order.init.gradle" \
    --no-configuration-cache --offline --console=plain --quiet :printApiBuildOrder \
    > "$BUILD_ORDER_TEST_DIR/report.log" 2>&1
}

check_rows() {
  if ! run_report; then
    cat "$BUILD_ORDER_TEST_DIR/report.log" >&2
    exit 1
  fi
  awk '/^\| [0-9]+ \|/' "$BUILD_ORDER_TEST_DIR/report.log" > "$BUILD_ORDER_TEST_DIR/actual.txt"
  diff -u "$BUILD_ORDER_TEST_DIR/expected.txt" "$BUILD_ORDER_TEST_DIR/actual.txt"
}

cat > "$BUILD_ORDER_TEST_DIR/expected.txt" <<'EOF'
| 1 | matrix-free, matrix-independent |
| 2 | matrix-base |
| 3 | matrix-alpha, matrix-beta |
| 4 | matrix-leaf |
EOF
check_rows

mkdir "$BUILD_ORDER_TEST_DIR/matrix-new"
cat >> "$BUILD_ORDER_TEST_DIR/settings.gradle" <<'EOF'
include 'matrix-new'
EOF
cat >> "$BUILD_ORDER_TEST_DIR/build.gradle" <<'EOF'
project(':matrix-new') { dependencies { implementation project(':matrix-leaf') } }
EOF
echo '| 5 | matrix-new |' >> "$BUILD_ORDER_TEST_DIR/expected.txt"
check_rows

cat >> "$BUILD_ORDER_TEST_DIR/build.gradle" <<'EOF'
project(':matrix-free') { dependencies { implementation project(':matrix-leaf') } }
EOF
if run_report; then
  echo 'Expected a production dependency cycle to fail' >&2
  exit 1
fi
if ! grep -Fq 'Production dependency cycle prevents ordering' "$BUILD_ORDER_TEST_DIR/report.log"; then
  cat "$BUILD_ORDER_TEST_DIR/report.log" >&2
  exit 1
fi
if grep -Eq '^\| [0-9]+ \|' "$BUILD_ORDER_TEST_DIR/report.log"; then
  echo 'A cycle must not produce a partial order table' >&2
  exit 1
fi

echo 'Build-order fixtures passed.'
