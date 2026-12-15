#!/bin/sh
# Pasa las pruebas de la base de datos contra el proyecto de Supabase SIN dejar nada en él:
# aplica todas las migraciones y supabase/tests/*.sql dentro de una transacción y la deshace.
# Aplica sólo las migraciones que aún no están en el proyecto: así sirve para probar una nueva
# antes de subirla con `supabase db push --remote`.
# Credenciales en ~/.config/monteria/supabase.env (fuera del repositorio).
set -eu
cd "$(dirname "$0")/.."
. ~/.config/monteria/supabase.env
host=$(cat supabase/.temp/pooler-url 2>/dev/null | sed -n 's|.*@\([^:/]*\).*|\1|p')
host=${host:-aws-1-eu-west-1.pooler.supabase.com}

conexion="host=$host port=5432 user=postgres.$SUPABASE_PROJECT_REF dbname=postgres sslmode=require"
psql() { docker run --rm -i -v "$PWD:/repo:ro" -e PGPASSWORD="$SUPABASE_DB_PASSWORD" postgres:17-alpine psql -X "$conexion" "$@"; }
aplicadas=$(psql -tAc "select version from supabase_migrations.schema_migrations")
[ -n "${RESET_PREVIO:-}" ] && aplicadas=""

{
    echo '\set ON_ERROR_STOP on'
    echo 'begin;'
    # Una sola vez: borrar el esquema antiguo («cacería») antes de la migración que lo sustituye.
    [ -n "${RESET_PREVIO:-}" ] && echo "\\i /repo/supabase/reset-previo.sql"
    for f in supabase/migrations/*.sql; do
        v=$(basename "$f" | cut -d_ -f1)
        echo "$aplicadas" | grep -qx "$v" || echo "\\i /repo/$f"
    done
    for f in supabase/tests/*.sql; do echo "\\i /repo/$f"; done
    echo 'rollback;'
} > supabase/.temp/probar.sql

grep '\\i /repo/supabase/migrations' supabase/.temp/probar.sql | sed 's|.*/|migración sin aplicar, a prueba: |'
psql -q -f /repo/supabase/.temp/probar.sql 2>&1 | sed 's/^psql:[^ ]* NOTICE:  //' | grep -v WarnSendingBroadcastMessage
