#!/bin/sh
# Prueba de punta a punta del tiempo real (Tools/probar-directo/probar-directo.mjs) y limpieza de
# lo que crea: sus monterías y sus usuarios anónimos, por la API de gestión de Supabase.
set -u
cd "$(dirname "$0")/probar-directo"
. ~/.config/monteria/supabase.env
[ -d node_modules ] || npm install --silent --no-audit --no-fund
salida=$(node probar-directo.mjs); estado=$?
echo "$salida" | grep -v '^CREADO '
creado=$(echo "$salida" | sed -n 's/^CREADO //p')
sql=$(python3 -c '
import json, sys
c = json.loads(sys.argv[1])
ids = lambda l: ",".join("\x27%s\x27" % x for x in l) or "null"
print("delete from public.monterias where id in (%s); delete from auth.users where id in (%s);"
      % (ids(c["monterias"]), ids(c["usuarios"])))' "$creado")
curl -s -X POST -H "Authorization: Bearer $SUPABASE_ACCESS_TOKEN" -H "Content-Type: application/json" \
    "https://api.supabase.com/v1/projects/$SUPABASE_PROJECT_REF/database/query" \
    -d "$(python3 -c 'import json,sys; print(json.dumps({"query": sys.argv[1]}))' "$sql")" >/dev/null \
    && echo "limpieza: borradas las monterías y los usuarios de la prueba"
exit $estado
