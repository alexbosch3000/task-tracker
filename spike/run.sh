#!/usr/bin/env bash
# Runs the whole proof of decision 31. Needs Java 25, Maven and Node.js. Generated files stay in target/ and build/.
set -euo pipefail
cd "$(dirname "$0")"
logs=$(mktemp -d)
trap 'rm -rf "$logs"' EXIT

typescript() { (cd typescript && npm ci --no-fund --no-audit && npm test) >"$logs/typescript" 2>&1; }
java_types() { (cd java && mvn -B test) >"$logs/java" 2>&1; }

# The generated code must still fail to compile, and still lose the fields of create-task.
generator() {
  (cd generator && ! mvn -B compile) >"$logs/generator" 2>&1 &&
    grep -q 'getType() in generated.model.PauseTask cannot implement getType() in generated.model.Command' "$logs/generator" &&
    ! grep -q '"text"' generator/target/generated-sources/openapi/src/main/java/generated/model/CreateTask.java
}

# Without the case of remove-session, the switch must not compile.
exhaustive() {
  cp -r java "$logs/incomplete" && rm -rf "$logs/incomplete/target" &&
    sed -i '/case Command.RemoveSession c/d' "$logs/incomplete/src/test/java/spike/ContractTest.java" &&
    (cd "$logs/incomplete" && ! mvn -B test-compile) >"$logs/exhaustive" 2>&1 &&
    grep -q 'the switch expression does not cover all possible input values' "$logs/exhaustive"
}

status=0
for proof in typescript java_types generator exhaustive; do $proof & pids+=("$proof:$!"); done
for entry in "${pids[@]}"; do
  if wait "${entry#*:}"; then echo "ok      ${entry%%:*}"; else echo "FAILED  ${entry%%:*}"; status=1; fi
done
grep -hE 'Tests run:.*(in spike|[0-9]$)' "$logs/java" || true
[ "$status" = 0 ] || tail -n 60 "$logs"/{typescript,java,generator,exhaustive}
exit $status
