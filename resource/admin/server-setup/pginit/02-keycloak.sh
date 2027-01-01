#!/bin/sh
# The bundled Keycloak's database and user (resource/doc/server-setup.md), on an empty pgdata only, as every pginit file.
# Skipped when KEYCLOAK_DB_PASSWORD is empty: an installation with a Keycloak of its own.
set -eu
if [ -z "${KEYCLOAK_DB_PASSWORD:-}" ]; then
    echo "02-keycloak.sh: KEYCLOAK_DB_PASSWORD not set, no database for Keycloak"
    exit 0
fi
psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname postgres -v pw="$KEYCLOAK_DB_PASSWORD" <<'EOSQL'
create role keycloak login password :'pw';
create database keycloak owner keycloak;
EOSQL
