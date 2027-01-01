#!/bin/bash
# Switches a colibri installation of the server template (resource/doc/server-setup.md) between its two editions,
# resource/doc/deployment.md §10:
#
#   upgrade-to-subscription.sh [--key CLB-…] [--yes] [--no-backup]
#       to the subscription: the embedded OLAP engine in colibri, with the installation's licence key
#   upgrade-to-subscription.sh --back [--yes] [--no-backup] [--force]
#       back to the free edition: the fluxolap server `olap` again
#
# Before it changes anything it checks what it can: the template has both editions, the licence server has a driver for
# the image's version, the key is valid (upgrade); no OLAP copies and no open planning sessions (back, with
# COLIBRI_API_TOKEN: a bearer token of an OLAP admin; without, it asks). Then: the colibri database dumped
# (scripts/backup.sh db), the engine stopped so it saves (always, also with --no-backup), flux-data copied to db-dumps/<date>/, .env changed (its old
# version kept beside it), `docker compose up -d --remove-orphans`, and the start watched.
#
# Environment: COLIBRI_DIR (/opt/colibri), COLIBRI_URL (http://127.0.0.1:9997), COLIBRI_API_TOKEN (optional),
# LICENCE_SERVER (https://licence.proclos.com). Run as root, on the host.
set -euo pipefail

dir="${COLIBRI_DIR:-/opt/colibri}"
url="${COLIBRI_URL:-http://127.0.0.1:9997}"
server="${LICENCE_SERVER:-https://licence.proclos.com}"
server="${server%/}"
back=false yes=false backup=true force=false key=""
while [[ $# -gt 0 ]]; do
    case "$1" in
        --back) back=true ;;
        --yes) yes=true ;;
        --no-backup) backup=false ;;
        --force) force=true ;;
        --key) key="${2:?--key needs the key}"; shift ;;
        -h|--help) sed -n '2,17p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
        *) echo "unknown argument: $1 (see --help)" >&2; exit 2 ;;
    esac
    shift
done

say() { printf '== %s\n' "$*"; }
fail() { printf 'ERROR: %s\n' "$*" >&2; exit 1; }
confirm() {
    $yes && return 0
    read -r -p "$1 [y/N] " answer
    [[ "$answer" =~ ^[yYjJ] ]] || { echo "Stopped, nothing changed."; exit 1; }
}

[[ $EUID -eq 0 ]] || fail "run as root"
cd "$dir" || fail "no $dir"
[[ -f docker-compose.yml && -f .env ]] || fail "$dir has no docker-compose.yml and .env"
grep -q 'profiles: \["public"\]' docker-compose.yml \
    || fail "docker-compose.yml has no editions (service olap with profiles: [\"public\"]): take the current template, resource/admin/server-setup/docker-compose.yml"
compose_version="$(docker compose version --short 2>/dev/null)" || fail "docker compose is missing"
if ! printf '2.20.0\n%s\n' "${compose_version#v}" | sort -V -C; then
    fail "Docker Compose $compose_version is too old: 2.20 or newer"
fi

# A variable of the calling shell wins over .env in docker compose: after `set -a; . .env` there the old edition would just
# start again. So everything .env names is dropped here, and the three of the edition.
unset COMPOSE_PROFILES COLIBRI_EDITION COLIBRI_LICENCE_KEY
while IFS= read -r name; do unset "$name"; done < <(sed -nE 's/^(export +)?([A-Za-z_][A-Za-z0-9_]*)=.*/\2/p' .env)

env_get() { sed -n "s/^$1=//p" .env | tail -1; }
env_backup=""
env_set() {
    if [[ -z "$env_backup" ]]; then
        env_backup=".env.before-edition-$(date +%Y%m%d-%H%M%S)"
        cp -p .env "$env_backup"
    fi
    local tmp
    tmp="$(mktemp)"
    grep -v "^$1=" .env > "$tmp" || true
    printf '%s=%s\n' "$1" "$2" >> "$tmp"
    install -m 600 "$tmp" .env
    rm -f "$tmp"
}

edition="$(env_get COLIBRI_EDITION)"
edition="${edition:-public}"
day_dir="$dir/db-dumps/$(date +%F)"

stop_engine() {   # $1: the service holding flux-data. Stopped explicitly: `up -d` leaves a service whose profile was
    # switched off running, and starts the other engine before it recreates colibri (two engines on the same files).
    say "stopping $1, so it saves its OLAP databases (up to 120 s)"
    docker compose stop "$1"
    docker compose rm -f "$1" > /dev/null
}

backup_now() {   # $1: the service holding flux-data (stopped already)
    $backup || { say "no backup (--no-backup)"; return 0; }
    if [[ -x scripts/backup.sh ]]; then
        say "colibri database"
        COLIBRI_DIR="$dir" scripts/backup.sh db
    else
        echo "scripts/backup.sh missing: no database dump (resource/doc/deployment.md §9)" >&2
        confirm "Go on without a database dump?"
    fi
    local size free
    size="$(du -sk flux-data | cut -f1)"
    free="$(df -Pk "$dir/db-dumps" 2>/dev/null | awk 'NR==2 {print $4}')"
    if [[ -n "$free" && "$size" -gt "$free" ]]; then
        fail "flux-data is $((size / 1024)) MB, $dir/db-dumps has $((free / 1024)) MB free: make room or use --no-backup after a backup of your own"
    fi
    mkdir -p "$day_dir"
    say "copying flux-data ($((size / 1024)) MB) to $day_dir/flux-data-before-$2"
    rm -rf "$day_dir/flux-data-before-$2"
    cp -a flux-data "$day_dir/flux-data-before-$2"
}

log_has() {   # $1: since, $2: extended regex; reads the log first (grep -q in a pipe under pipefail misses matches)
    local log
    log="$(docker compose logs --since "$1" colibri 2>/dev/null || true)"
    grep -qE "$2" <<<"$log"
}
watch_start() {   # $1: since (docker logs time), $2: what success looks like in colibri's log
    say "waiting for colibri (up to 5 minutes)"
    local i
    for i in $(seq 1 60); do
        if curl -sf -m 5 -o /dev/null "$url/api/etl/status"; then
            break
        fi
        if log_has "$1" "needs the licence key|the OLAP server answers|COLIBRI_EDITION must be"; then
            break
        fi
        sleep 5
    done
    # the driver is loaded and its licence checked shortly after the start, on a thread of its own: wait for it
    if [[ -n "$2" ]] && curl -sf -m 5 -o /dev/null "$url/api/etl/status"; then
        for i in $(seq 1 24); do
            log_has "$1" "$2|LicenceCheck.*(WARN|ERROR)|(WARN|ERROR).*LicenceCheck" && break
            sleep 5
        done
    fi
    docker compose logs --since "$1" colibri 2>/dev/null \
        | grep -E "OLAP driver|licence|licensed to|the OLAP server answers|COLIBRI_EDITION|Fetching" | sed 's/^/   /' | tail -15 || true
    curl -sf -m 5 -o /dev/null "$url/api/etl/status" || fail "colibri doesn't answer at $url: docker compose logs colibri"
    if [[ -n "$2" ]] && ! log_has "$1" "$2"; then
        fail "colibri runs, but its log doesn't show \"$2\": the switch is not confirmed. Check the System page (OLAP card) and 'docker compose logs colibri'; back: $0 --back"
    fi
}

image_version() {
    local cmd='unzip -p /opt/colibri/app/app/colibriweb.jar META-INF/MANIFEST.MF'
    if [[ -n "$(docker compose ps -q colibri 2>/dev/null)" ]]; then
        docker compose exec -T colibri sh -c "$cmd" < /dev/null
    else
        docker compose run --rm --no-deps -T --entrypoint sh colibri -c "$cmd" < /dev/null
    fi | tr -d '\r' | sed -n 's/^Implementation-Version: *//p'
}

if ! $back; then
    # ---------------------------------------------------------------- to the subscription
    [[ "$edition" == subscription ]] && fail "COLIBRI_EDITION is subscription already (to go back: --back)"
    if [[ -z "$key" ]]; then
        key="$(env_get COLIBRI_LICENCE_KEY)"
        [[ -n "$key" ]] || read -r -p "Licence key (CLB-XXXXX-XXXXX-XXXXX-XXXXX-XXXXX): " key
    fi
    key="$(printf '%s' "$key" | tr -d '[:space:]' | tr 'a-z' 'A-Z')"
    [[ "$key" =~ ^CLB(-?[0-9A-Z]{5}){5}$ ]] || fail "that is no licence key: CLB-XXXXX-XXXXX-XXXXX-XXXXX-XXXXX"

    version="$(image_version)"
    [[ -n "$version" ]] || fail "the image's colibri version can't be read"
    say "colibri $version; licence server $server"
    versions="$(curl -sf -m 30 "$server/v1/driver-versions")" || fail "$server can't be reached (outgoing HTTPS is needed)"
    grep -q "\"$version\"" <<<"$versions" || fail "no driver for colibri $version yet (there: $versions): stay on the free edition until it is there"

    # the driver now, with the key: checks the key before anything changes; the entrypoint then finds it
    mkdir -p premium/drivers
    tmp="$(mktemp -p premium)"
    code="$(curl -s -m 300 -o "$tmp" -w '%{http_code}' -H "Authorization: Licence $key" "$server/v1/driver/$version" || echo 000)"
    # a jar with the driver's service entry (entry names are plain text in a zip: no unzip needed on the host)
    if [[ "$code" != 200 ]] || [[ "$(head -c 2 "$tmp")" != PK ]] || ! grep -aq 'META-INF/services/com.proclos.joc.JocDriver' "$tmp"; then
        msg="$(head -c 300 "$tmp" 2>/dev/null | tr -cd '[:print:]')"
        rm -f "$tmp"
        fail "the licence server refused the key or the driver (HTTP $code): $msg"
    fi
    rm -f premium/drivers/joc-flux-embedded-*.jar
    mv "$tmp" "premium/drivers/joc-flux-embedded-$version.jar"
    printf '%s' "$key" | tr -d ' \t-' | sha256sum | cut -c1-64 | tr -d '\n' > premium/drivers/.key
    say "driver for colibri $version fetched and made for this key"

    # memory: the OLAP databases move from the olap container into colibri's process (native, beside the heap)
    olap_id="$(docker compose ps -q olap 2>/dev/null || true)"
    olap_mem="$( [[ -n "$olap_id" ]] && docker stats --no-stream --format '{{.MemUsage}}' "$olap_id" | cut -d/ -f1 | tr -d ' ' || echo unknown)"
    xmx="$(docker compose config 2>/dev/null | grep -o -- '-Xmx[0-9]*[gGmMkK]' | head -1 || true)"
    host_mem="$(awk '/MemTotal/ {printf "%.0fGiB", $2 / 1048576}' /proc/meminfo)"
    say "memory: the OLAP server uses ${olap_mem}, colibri's heap is ${xmx:-unknown}, the host has ${host_mem}"
    echo "   With the subscription colibri holds the OLAP databases itself, beside its heap: heap plus ${olap_mem} must fit,"
    echo "   with room for PostgreSQL. Lower -Xmx in docker-compose.yml (JAVA_OPTS) if it doesn't."

    confirm "Switch $dir to the subscription now (colibri and the OLAP server restart)?"
    stop_engine olap
    backup_now olap subscription
    env_set COLIBRI_LICENCE_KEY "$key"
    env_set COLIBRI_EDITION subscription
    env_set COMPOSE_PROFILES ""
    say ".env changed (before: $env_backup)"
    since="$(date -u +%Y-%m-%dT%H:%M:%SZ)"
    docker compose up -d --remove-orphans
    watch_start "$since" "fluxolap embedded: licensed to"
    say "done: the subscription runs. The System page's OLAP card shows it. Back: $0 --back"
else
    # ---------------------------------------------------------------- back to the free edition
    [[ "$edition" == subscription ]] || fail "COLIBRI_EDITION is $edition: the free edition already"
    say "what the free edition can't keep: OLAP copies and open planning sessions"
    if [[ -n "${COLIBRI_API_TOKEN:-}" ]]; then
        auth=(-H "Authorization: Bearer $COLIBRI_API_TOKEN")
        copies="$(curl -sf -m 30 "${auth[@]}" "$url/api/olap/transfer/copies")" || fail "GET $url/api/olap/transfer/copies failed: is the token an OLAP admin's?"
        databases="$(curl -sf -m 30 "${auth[@]}" "$url/api/olap/databases")" || fail "GET $url/api/olap/databases failed"
        problems="$(python3 - "$copies" "$databases" "$url" "$COLIBRI_API_TOKEN" <<'PY'
import json, sys, urllib.request
copies, databases, url, token = json.loads(sys.argv[1]), json.loads(sys.argv[2]), sys.argv[3], sys.argv[4]
items = databases.get("items", databases) if isinstance(databases, dict) else databases
for c in copies:
    print("copy: %s (detach it first, olap-copies.md §6)" % (c.get("database") or c.get("name") or c))
for d in items:
    if not d.get("loaded"):
        continue
    req = urllib.request.Request("%s/api/olap/databases/%s/locks" % (url, urllib.parse.quote(d["name"])), headers={"Authorization": "Bearer " + token})
    with urllib.request.urlopen(req, timeout=30) as r:
        for l in json.load(r).get("locks", []):
            print("planning: %s, cube %s, %s since %s (commit or undo it)" % (d["name"], l.get("cube"), l.get("user"), l.get("since")))
PY
)"
        if [[ -n "$problems" ]]; then
            printf '   %s\n' "$problems"
            $force || fail "resolve these first (or --force: copies stay read-only databases the free engine can't refresh, open plan writes are lost)"
        else
            echo "   none"
        fi
    else
        echo "   Not checked (no COLIBRI_API_TOKEN). Check in colibri first:"
        echo "   - OLAP explorer: no database is a copy (detach copies, olap-copies.md §6);"
        echo "   - no open planning session (commit or undo them)."
        confirm "Checked?"
    fi
    confirm "Switch $dir back to the free edition now (colibri restarts, the OLAP server starts)?"
    stop_engine colibri
    backup_now colibri public
    chown -R 10001:10001 flux-data   # the OLAP server's user; root's files if colibri ran without COLIBRI_RUN_AS
    env_set COLIBRI_EDITION public
    env_set COMPOSE_PROFILES public
    say ".env changed (before: $env_backup); the licence key stays in it, unused"
    since="$(date -u +%Y-%m-%dT%H:%M:%SZ)"
    docker compose up -d --remove-orphans
    watch_start "$since" ""
    docker compose ps olap
    say "done: the free edition runs, with the OLAP server olap on the same flux-data"
fi
