#!/usr/bin/env bash
# Verify the real module graph, including the task delegated to the included build.
set -euo pipefail
cd "$(dirname "$0")/.."
BUILD_GRAPH_TMP=$(mktemp -d)
trap 'rm -rf "$BUILD_GRAPH_TMP"' EXIT
./gradlew :matrix-logging:check --dry-run --console=plain | tee "$BUILD_GRAPH_TMP/check-graph.txt"
for task_path in :logging-docs:testLoggingDocumentation \
  :matrix-logging:testLoggingDocumentation :matrix-logging:testMissingLog4jBridge \
  :matrix-logging:checkDocumentedVersion; do
  if ! grep -Fxq "$task_path SKIPPED" "$BUILD_GRAPH_TMP/check-graph.txt"; then
    echo "Missing check prerequisite: $task_path" >&2
    exit 1
  fi
done
