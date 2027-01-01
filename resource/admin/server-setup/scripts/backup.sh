#!/bin/bash
# colibri backups on the host, see resource/doc/deployment.md §9. Into /opt/colibri/db-dumps/<date>/:
#   backup.sh db    daily (colibri-backup-db.timer): pg_dump -Fc of colibri, then the rotation (the 14 newest days and the
#                   8 newest Sundays). colibristore is ETL working space and colibridrill too large: not dumped.
#   backup.sh olap  when the nightly OLAP backup job has written /opt/colibri/backup/.nightly-done
#                   (colibri-backup-olap.path): the zips written since the previous run into olap/ (with dirtyOnly only
#                   the databases that changed). /opt/colibri/backup keeps the newest zip of every database; restoring
#                   "as of day X" takes the newest zip up to X from the dated folders, else that one.
# COLIBRI_DIR: the installation's directory (default /opt/colibri), for a second installation beside another on one
# host (resource/doc/server-setup.md §5); the database container is the one of that directory's compose project.
set -euo pipefail
COLIBRI_DIR="${COLIBRI_DIR:-/opt/colibri}"
BASE=$COLIBRI_DIR/db-dumps
SRC=$COLIBRI_DIR/backup
STAMP=$BASE/.olap-last
DIR="$BASE/$(date +%F)"
mkdir -p "$DIR"
chmod 700 "$BASE"

case "${1:-}" in
db)
  db=(docker compose --project-directory "$COLIBRI_DIR" -f "$COLIBRI_DIR/docker-compose.yml" exec -T db)
  "${db[@]}" pg_dump -U postgres -Fc colibri > "$DIR/colibri.dump.part"
  "${db[@]}" pg_restore -l > /dev/null < "$DIR/colibri.dump.part"   # readable as a whole
  mv "$DIR/colibri.dump.part" "$DIR/colibri.dump"
  echo "colibri.dump $(du -h "$DIR/colibri.dump" | cut -f1) in $DIR"
  mapfile -t days < <(ls -1 "$BASE" | grep -E '^[0-9]{4}-[0-9]{2}-[0-9]{2}$' | sort -r)
  keep=("${days[@]:0:14}")
  sundays=0
  for d in "${days[@]}"; do
    if [[ $(date -d "$d" +%u) == 7 ]] && (( sundays < 8 )); then keep+=("$d"); sundays=$((sundays+1)); fi
  done
  for d in "${days[@]}"; do
    if ! printf '%s\n' "${keep[@]}" | grep -qx "$d"; then rm -rf "${BASE:?}/$d"; echo "removed $d"; fi
  done
  ;;
olap)
  mkdir -p "$DIR/olap"
  next=$(mktemp "$BASE/.olap-next.XXXX")      # taken before copying: a zip written meanwhile goes next time
  n=0
  while IFS= read -r -d '' f; do
    cp -p "$f" "$DIR/olap/"; n=$((n+1))
  done < <(if [[ -e $STAMP ]]; then find "$SRC" -maxdepth 1 -name '*.zip' -newer "$STAMP" -print0; else find "$SRC" -maxdepth 1 -name '*.zip' -print0; fi)
  mv "$next" "$STAMP"
  echo "$n OLAP zip(s) copied to $DIR/olap"
  ;;
*) echo "usage: backup.sh db|olap" >&2; exit 2 ;;
esac
