#!/usr/bin/env bash
# Checks both OpenAPI contracts and the examples inside them. Needs `make install` once.
set -euo pipefail
cd "$(dirname "$0")/.."

export REDOCLY_TELEMETRY=off

# --no: use the version locked in package-lock.json, never download another one.
npx --no -- @redocly/cli lint --config api/redocly.yaml api/openapi.yaml api/openapi-admin.yaml
