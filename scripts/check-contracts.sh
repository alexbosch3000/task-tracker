#!/usr/bin/env bash
# Checks both OpenAPI contracts and the examples inside them.
set -euo pipefail
cd "$(dirname "$0")/.."

export REDOCLY_TELEMETRY=off
REDOCLY_VERSION="2.99.0"

npx --yes "@redocly/cli@${REDOCLY_VERSION}" lint --config api/redocly.yaml api/openapi.yaml api/openapi-admin.yaml
