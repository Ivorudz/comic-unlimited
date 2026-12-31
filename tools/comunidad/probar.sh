#!/bin/bash
# Prueba las reglas de privacidad de la Comunidad en un Postgres de verdad (hay que correrlo como root).
# Saca el SQL de CommunitySetup.swift, revisa que Android tenga el mismo y corre privacidad.sql.
set -e
cd "$(dirname "$0")/../.."
B=$(ls -d /usr/lib/postgresql/*/bin | tail -1); D=$(mktemp -d /tmp/pgcu.XXXX); chmod 755 $D
python3 tools/comunidad/sacar_sql.py $D
mkdir $D/pg; chown postgres $D/pg
su postgres -c "$B/initdb -D $D/pg/d -A trust >/dev/null && $B/pg_ctl -D $D/pg/d -o '-p 5499 -k $D/pg -c listen_addresses=' -l $D/pg/log -w start" >/dev/null
trap 'su postgres -c "$B/pg_ctl -D $D/pg/d stop -m fast" >/dev/null' EXIT
P="psql -h $D/pg -p 5499 -U postgres -X"
$P -qc "create database prueba"
cat tools/comunidad/supabase-falso.sql $D/full.sql $D/upd.sql | $P -q -v ON_ERROR_STOP=1 prueba 2>&1 | grep -v NOTICE || true
$P -f tools/comunidad/privacidad.sql prueba > $D/salida.txt 2>&1 || true
echo "$(grep -c '^ok' $D/salida.txt) bien, $(grep -cE '^MAL|ERROR' $D/salida.txt || true) mal"; ! grep -nE '^MAL|ERROR' $D/salida.txt
