#!/usr/bin/env bash
# Applies every migration, those of later lots too, to a new database, then checks the rules of the model.
# Connection: standard variables of psql (PGHOST, PGPORT, PGUSER, PGPASSWORD). The user must be able to create a database.
set -euo pipefail
cd "$(dirname "$0")/.."

db="task_tracker_test_$$"
psql=(psql -X -q -v ON_ERROR_STOP=1)

"${psql[@]}" -d postgres -c "CREATE DATABASE ${db}"
trap '"${psql[@]}" -d postgres -c "DROP DATABASE IF EXISTS ${db}"' EXIT

# Sorted by version number, whatever the folder.
mapfile -t migrations < <(find backend/src/main/resources/db -name 'V*__*.sql' -printf '%f\t%p\n' | sort -V | cut -f2)
for file in "${migrations[@]}"; do
  echo "apply ${file}"
  "${psql[@]}" -d "${db}" -f "${file}"
done

echo "test  backend/src/test/resources/db/model_test.sql"
"${psql[@]}" -d "${db}" -At -f backend/src/test/resources/db/model_test.sql | grep -v '^$' | tail -n 1
