#!/usr/bin/env bash
# Fails on a high or critical known vulnerability in what the backend ships, as `npm audit --audit-level=high` does.
# Fails too when nothing could be checked. Decision 32 of docs/decisions.md says why it is not the plugin of family-hub.
# To accept a finding for a time: backend/osv-scanner.toml, https://google.github.io/osv-scanner/configuration/
set -euo pipefail
cd "$(dirname "$0")/.."

version=2.8.1
sha256=57f5f728d1d2e5fe74c38e9e900d3ce707316b206360cfc3a798eb997d183b1f
minimum=7.0

[[ "$(uname -s)-$(uname -m)" == Linux-x86_64 ]] || { echo "audit-java: no pinned scanner for this system" >&2; exit 1; }
scanner="${XDG_CACHE_HOME:-$HOME/.cache}/task-tracker/osv-scanner-${version}"
if ! sha256sum --check --status <<<"${sha256}  ${scanner}" 2>/dev/null; then
  mkdir -p "$(dirname "${scanner}")"
  curl -fsSL --retry 3 -o "${scanner}.part" \
    "https://github.com/google/osv-scanner/releases/download/v${version}/osv-scanner_linux_amd64"
  sha256sum --check --quiet <<<"${sha256}  ${scanner}.part"
  chmod +x "${scanner}.part"
  mv "${scanner}.part" "${scanner}"
fi

backend/mvnw -q -B -ntp -f backend/pom.xml cyclonedx:makeBom
folder=backend/target/audit
config=()
[[ ! -f backend/osv-scanner.toml ]] || config=(--config backend/osv-scanner.toml)

# 0: nothing found. 1: findings of any severity, sorted below. Anything else: nothing was checked.
status=0
"${scanner}" scan source --format json "${config[@]}" --sbom "${folder}/dependencies.cdx.json" \
  >"${folder}/report.json" 2>"${folder}/scanner.log" || status=$?
if ((status > 1)); then
  cat "${folder}/scanner.log" >&2
  echo "audit-java: the scanner failed (${status}), nothing was checked" >&2
  exit 1
fi

node - "${folder}/report.json" "${minimum}" <<'JS'
const [, , file, minimum] = process.argv;
const { results } = JSON.parse(require('node:fs').readFileSync(file, 'utf8'));
let refused = 0;
for (const { package: { name, version }, groups } of (results ?? []).flatMap((result) => result.packages)) {
  for (const { ids, max_severity: severity } of groups) {
    // Without a score, the severity is unknown: somebody has to look at it.
    const high = !severity || Number(severity) >= Number(minimum);
    if (high) refused += 1;
    console.log(`${high ? 'REFUSED ' : 'accepted'} ${severity || 'no score'} ${name} ${version} ${ids.join(' ')}`);
  }
}
console.log(`audit-java: ${refused} high or critical vulnerabilities`);
process.exitCode = refused ? 1 : 0;
JS
