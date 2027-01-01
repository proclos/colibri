#!/usr/bin/env bash
# Builds colibri-quickstart.zip: the quick start without a checkout (resource/doc/quickstart.md §2). The release
# workflow (image.yml) attaches it to the GitHub release of each tag, so that
#   https://github.com/<owner>/colibri/releases/latest/download/colibri-quickstart.zip
# is the latest release's. The bundle holds this folder (without this script), the realm and database scripts of
# ../server-setup and the samples, with the compose file's paths changed to match, and the image of the release as
# default: the bundle and the image always belong to the same version.
#
#   resource/admin/quickstart/make-bundle.sh <image> <out.zip>
#   e.g. make-bundle.sh ghcr.io/proclos/colibri:42.0.0 colibri-quickstart.zip
set -euo pipefail
image="${1:?usage: make-bundle.sh <image> <out.zip>}"
out="$(realpath -m "${2:?usage: make-bundle.sh <image> <out.zip>}")"
here="$(cd "$(dirname "$0")" && pwd)"
resource="$(cd "$here/../.." && pwd)"

tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
dir="$tmp/colibri-quickstart"
mkdir -p "$dir/server-setup" "$dir/samples"
cp "$here/load-samples.sh" "$dir/"
cp -r "$resource/admin/server-setup/pginit" "$resource/admin/server-setup/keycloak" "$dir/server-setup/"
cp -r "$resource/samples/climate" "$resource/samples/hummingsun" "$dir/samples/"

# the compose file: paths inside the bundle, the release's image as default
sed -e 's|\.\./server-setup/|./server-setup/|g' \
    -e 's|\.\./\.\./samples/|./samples/|g' \
    -e "s|\${COLIBRI_IMAGE:-[^}]*}|\${COLIBRI_IMAGE:-$image}|g" \
    "$here/docker-compose.yml" > "$dir/docker-compose.yml"
if grep -v '^ *#' "$dir/docker-compose.yml" | grep -q '\.\./'; then
  echo "make-bundle.sh: the compose file still points outside the bundle:" >&2
  grep -v '^ *#' "$dir/docker-compose.yml" | grep '\.\./' >&2
  exit 1
fi
grep -q "COLIBRI_IMAGE:-$image}" "$dir/docker-compose.yml" || { echo "make-bundle.sh: image default not set" >&2; exit 1; }

cat > "$dir/README.txt" <<EOF
colibri quick start: colibri on your own computer, to try it out. Not for a server.

You need Docker with the compose plugin (Docker Desktop on Windows and macOS, Docker Engine on Linux) and about 4 GB
of free memory. In this folder:

  docker compose up -d

then open http://localhost:8000 and sign in as admin with the password admin (you choose a new one at once).
The sample projects take a minute or two more: docker compose logs -f samples

Image: $image
The full guide: https://github.com/proclos/colibri/blob/main/resource/doc/quickstart.md
EOF

rm -f "$out"
(cd "$tmp" && zip -qr "$out" colibri-quickstart)
echo "$out"
