#!/usr/bin/env bash
# The quick start's sample loader (service `samples` in docker-compose.yml, resource/doc/quickstart.md §4): loads the
# sample projects of resource/samples into a new quick-start installation. For each sample not yet there: its files into
# the ETL data folder (samples/<name>/), the project from its backup, then its job `default`, which builds the OLAP
# database. A sample that exists already is left alone, so a later `docker compose up` changes nothing.
#
# It signs in with a client it creates in the bundled Keycloak for the run (service account with the colibri roles
# etladmin and viewadmin) and deletes again at the end: the first user `admin` cannot sign in without a browser before
# the password change. Runs in colibri's image (bash, curl, gzip); JSON is read with sed.
set -euo pipefail

KC=${KEYCLOAK_URL:-http://keycloak:8080/auth}
REALM=${KEYCLOAK_REALM:-colibri}
APP=${COLIBRI_URL:-http://colibri:8000}
SAMPLES_DIR=${SAMPLES_DIR:-/opt/samples}
SAMPLES=${COLIBRI_SAMPLES-climate hummingsun}
LOADER=colibri-samples-loader

log() { echo "samples: $*"; }
json_field() { grep -o "\"$1\" *: *\"[^\"]*\"" | head -1 | sed 's/.*: *"\(.*\)"/\1/'; } # the first one

if [ -z "${SAMPLES// }" ]; then
    log "COLIBRI_SAMPLES is empty, nothing to load"
    exit 0
fi

# --- Keycloak: an admin token of the master realm, then the loader's client --------------------------------------------
admin_token() {
    curl -sf -d grant_type=password -d client_id=admin-cli -d "username=$KEYCLOAK_ADMIN" \
        --data-urlencode "password=$KEYCLOAK_ADMIN_PASSWORD" "$KC/realms/master/protocol/openid-connect/token" |
        json_field access_token
}
kc() { # METHOD PATH [JSON]
    local method=$1 path=$2
    shift 2
    curl -sS --fail-with-body -X "$method" -H "Authorization: Bearer $KC_TOKEN" -H 'Content-Type: application/json' "$@" \
        "$KC/admin/realms/$REALM$path"
}
client_uuid() { kc GET "/clients?clientId=$1" | json_field id; }

for i in $(seq 1 60); do
    KC_TOKEN=$(admin_token 2>/dev/null || true)
    [ -n "$KC_TOKEN" ] && break
    sleep 5
done
[ -n "${KC_TOKEN:-}" ] || { log "no admin token from Keycloak at $KC"; exit 1; }

remove_loader() {
    local id
    KC_TOKEN=$(admin_token || true) # the admin token lasts a minute: a new one
    id=$(client_uuid "$LOADER" || true)
    if [ -n "$id" ]; then
        kc DELETE "/clients/$id" >/dev/null || log "could not delete the client $LOADER"
    fi
}
remove_loader # left over from a run that was stopped
trap remove_loader EXIT

SECRET=$(head -c 24 /dev/urandom | od -An -tx1 | tr -d ' \n')
kc POST /clients -d "{\"clientId\":\"$LOADER\",\"name\":\"Sample loader of the quick start (removed after its run)\",
  \"publicClient\":false,\"serviceAccountsEnabled\":true,\"standardFlowEnabled\":false,\"directAccessGrantsEnabled\":false,
  \"secret\":\"$SECRET\",\"fullScopeAllowed\":true}" >/dev/null
LOADER_ID=$(client_uuid "$LOADER")
COLIBRI_ID=$(client_uuid colibri)
SA_ID=$(kc GET "/clients/$LOADER_ID/service-account-user" | json_field id)
ROLES="[$(kc GET "/clients/$COLIBRI_ID/roles/etladmin"),$(kc GET "/clients/$COLIBRI_ID/roles/viewadmin")]"
kc POST "/users/$SA_ID/role-mappings/clients/$COLIBRI_ID" -d "$ROLES" >/dev/null

TOKEN=
token() {
    TOKEN=$(curl -sf -d grant_type=client_credentials -d "client_id=$LOADER" -d "client_secret=$SECRET" \
        "$KC/realms/$REALM/protocol/openid-connect/token" | json_field access_token)
}
api() { # METHOD PATH [curl options]: prints the body, fails on an HTTP error
    local method=$1 path=$2
    shift 2
    curl -sS --fail-with-body -X "$method" -H "Authorization: Bearer $TOKEN" "$@" "$APP$path"
}

# --- colibri: wait until its ETL API answers ------------------------------------------------------------------------------
token
for i in $(seq 1 120); do
    code=$(curl -s -o /dev/null -w '%{http_code}' -H "Authorization: Bearer $TOKEN" "$APP/api/etl/projects" || true)
    [ "$code" = 200 ] && break
    sleep 5
done
[ "$code" = 200 ] || { log "colibri does not answer at $APP (last status $code)"; exit 1; }

# --- each sample --------------------------------------------------------------------------------------------------------
failed=0
for sample in $SAMPLES; do
    dir=$SAMPLES_DIR/$sample
    backup=$dir/$sample.xml
    [ -f "$backup" ] || { log "no sample $sample in $SAMPLES_DIR"; failed=1; continue; }
    project=$(head -1 "$backup" | sed -n 's/^<project name="\([^"]*\)".*/\1/p')
    token
    code=$(curl -s -o /dev/null -w '%{http_code}' -H "Authorization: Bearer $TOKEN" "$APP/api/etl/projects/$project")
    if [ "$code" = 200 ]; then
        log "$project is there already, left as it is"
        continue
    fi
    log "$project: files"
    for f in "$dir"/files/*; do
        [ -f "$f" ] || continue
        api PUT "/api/etl/files/samples/$sample/$(basename "$f")" --data-binary "@$f" \
            -H 'Content-Type: application/octet-stream' >/dev/null
    done
    log "$project: project"
    gzip -c "$backup" | api PUT "/api/etl/projects/$project/backup" --data-binary @- \
        -H 'Content-Type: application/octet-stream' >/dev/null
    log "$project: job default (builds the OLAP database, up to a minute)"
    result=$(api POST /api/etl/executions -H 'Content-Type: application/json' \
        -d "{\"project\":\"$project\",\"scope\":\"jobs\",\"name\":\"default\",\"wait\":true,\"timeout\":900}" || true)
    status=$(echo "$result" | json_field status)
    errors=$(echo "$result" | sed -n 's/.*"errors" *: *\([0-9]*\).*/\1/p' | head -1)
    if { [ "$status" = "Completed successfully" ] || [ "$status" = "Completed with Warnings" ]; } && [ "${errors:-0}" = 0 ]; then
        log "$project: loaded"
    else
        log "$project: job default ended with status '${status:-?}', ${errors:-?} errors; its log is in ETL, project $project, Executions"
        failed=1
    fi
done
exit $failed
