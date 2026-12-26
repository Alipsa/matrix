#!/usr/bin/env bash

set -euo pipefail

if ! command -v gcloud >/dev/null; then
  echo 'gcloud is required to run the external BigQuery tests.' >&2
  exit 1
fi

if [[ "${GOOGLE_CLOUD_PROJECT+x}" == x ]]; then
  project_id="$GOOGLE_CLOUD_PROJECT"
else
  project_id="$(gcloud config get-value project 2>/dev/null || true)"
fi
if [[ -z "${project_id//[[:space:]]/}" || "$project_id" == '(unset)' ]]; then
  echo 'Set a nonblank GOOGLE_CLOUD_PROJECT or configure an active gcloud project.' >&2
  exit 1
fi

if ! gcloud auth application-default print-access-token >/dev/null 2>&1; then
  echo 'Usable Application Default Credentials are required. Run: gcloud auth application-default login' >&2
  exit 1
fi

echo 'Running non-flaky matrix-bigquery release integration tests...'
GOOGLE_CLOUD_PROJECT="$project_id" ./gradlew :matrix-bigquery:releaseExternalTest --rerun-tasks
