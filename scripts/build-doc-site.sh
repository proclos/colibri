#!/usr/bin/env bash
set -euo pipefail

# Builds the documentation sites from resource/doc into resource/doc-site with Zensical. colibriweb's Maven build
# runs this and ships the result as /docs/.
#
#   help          /docs/               resource/zensical-help.toml   help.md (start page), etl-components/,
#                                                                    kjub-help/: one section per scope
#   architecture  /docs/architecture/  resource/zensical.toml        the documents at the top level of
#                                                                    resource/doc
#   <site>        /docs/<site>/        <private>/sites/<site>.toml   <private>/sites/<site>/, where the tree has
#                                                                    a private part (a public export doesn't)
#
# They are separate sites because a site's navigation and search cover all its pages, and they have different
# readers: application.properties: /docs/* any authenticated user, /docs/architecture/* etladmin; a private
# part's site may belong to a scope that is not enabled on every deployment (HelpSites answers 404 there), so it
# must not appear in the help's navigation or search. Each site's documents are first copied into
# resource/doc-build/<site>, since a site is built from one folder; a private site's configuration is copied
# beside them (its paths are relative to resource/doc-build) and writes resource/doc-build/<site>-site, which is
# then moved to resource/doc-site/<site> (Zensical writes only below its configuration's folder).
#
# Zensical is a Python tool, pinned in resource/doc-site-requirements.txt:
#   python3 -m pip install --user -r resource/doc-site-requirements.txt
# It is looked up as $ZENSICAL, else on the PATH, else in ~/.local/bin.
#
# Without Zensical the build does not fail: a placeholder page is written instead, so that the application
# can be built on a machine that has no Python tooling. DOC_SITE_URL=<address> gives the help its public address, for
# canonical links and the sitemap (the public home page; not needed in the application). Pass --require (Maven: -Ddocsite.require=true) to
# fail instead, for builds that must ship the documentation.

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$ROOT/resource/doc-site"
PRIVATE_DOC="$ROOT/colibriweb/src/ticketing/doc"
# the private part's sites: one configuration <site>.toml and one folder <site>/ each
PRIVATE_SITES=()
if [[ -d "$PRIVATE_DOC/sites" ]]; then
  for conf in "$PRIVATE_DOC"/sites/*.toml; do
    [[ -f "$conf" ]] || continue
    site="$(basename "$conf" .toml)"
    [[ -d "$PRIVATE_DOC/sites/$site" ]] && PRIVATE_SITES+=("$site")
  done
fi
PINNED="$(sed -n 's/^zensical==//p' "$ROOT/resource/doc-site-requirements.txt")"
REQUIRE=false
[[ "${1:-}" == "--require" ]] && REQUIRE=true

ZENSICAL_BIN="${ZENSICAL:-}"
if [[ -z "$ZENSICAL_BIN" ]]; then
  ZENSICAL_BIN="$(command -v zensical || true)"
fi
if [[ -z "$ZENSICAL_BIN" && -x "$HOME/.local/bin/zensical" ]]; then
  ZENSICAL_BIN="$HOME/.local/bin/zensical"
fi

if [[ -z "$ZENSICAL_BIN" ]]; then
  if $REQUIRE; then
    echo "zensical not found (pip install -r resource/doc-site-requirements.txt)" >&2
    exit 1
  fi
  echo "WARNING: zensical not found -- the documentation site is NOT built, /docs/ gets a placeholder page." >&2
  echo "         Install it with: python3 -m pip install --user -r resource/doc-site-requirements.txt" >&2
  rm -rf "$OUT"
  mkdir -p "$OUT/architecture"
  cat > "$OUT/index.html" <<'HTML'
<!DOCTYPE html>
<html lang="en"><head><meta charset="utf-8"><title>Colibri documentation</title></head>
<body style="font-family:sans-serif;max-width:40rem;margin:4rem auto">
<h1>Documentation not built</h1>
<p>This build of colibri was made without the documentation site (Zensical was not installed on the build
machine). The documentation sources are in <code>resource/doc</code> of the repository.</p>
</body></html>
HTML
  cp "$OUT/index.html" "$OUT/architecture/index.html"
  for site in "${PRIVATE_SITES[@]}"; do
    mkdir -p "$OUT/$site"
    cp "$OUT/index.html" "$OUT/$site/index.html"
  done
  exit 0
fi

VERSION="$("$ZENSICAL_BIN" --version 2>/dev/null | tr -d '[:space:]')"
if [[ "$VERSION" != "$PINNED" ]]; then
  echo "WARNING: zensical $VERSION is installed, the project pins $PINNED (resource/doc-site-requirements.txt)" >&2
fi

DOC="$ROOT/resource/doc"
STAGE="$ROOT/resource/doc-build"
rm -rf "$OUT" "$STAGE"
mkdir -p "$STAGE/help" "$STAGE/architecture"

# help: the start page and the scope folders
cp "$DOC/help.md" "$STAGE/help/README.md"
cp -r "$DOC/etl-components" "$DOC/kjub-help" "$DOC/stylesheets" "$STAGE/help/"
# the private part's pages of the ETL component reference, where the tree has it (a public export doesn't): its pages
# beside the public ones, its index rows appended to the index (as mcp/EtlReference does for the MCP server)
PRIVATE_ETL="$PRIVATE_DOC/etl-components"
if [[ -d "$PRIVATE_ETL" ]]; then
  find "$PRIVATE_ETL" -maxdepth 1 -name '*.md' ! -name 'index-extension.md' -exec cp {} "$STAGE/help/etl-components/" \;
  if [[ -f "$PRIVATE_ETL/index-extension.md" ]]; then
    cat "$PRIVATE_ETL/index-extension.md" >> "$STAGE/help/etl-components/README.md"
  fi
fi

# the pages' descriptions for search engines, as front matter of the copies
while IFS=$'\t' read -r page text; do
  [[ -z "$page" || "$page" == \#* ]] && continue
  [[ "$page" == help.md ]] && page=README.md
  file="$STAGE/help/$page"
  [[ -f "$file" ]] || { echo "doc-site-descriptions.tsv: no document $page" >&2; exit 1; }
  { printf -- '---\ndescription: "%s"\n---\n\n' "$text"; cat "$file"; } > "$file.tmp"
  mv "$file.tmp" "$file"
done < "$ROOT/resource/doc-site-descriptions.tsv"

# architecture: the documents at the top level
find "$DOC" -maxdepth 1 -name '*.md' ! -name 'help.md' -exec cp {} "$STAGE/architecture/" \;
cp -r "$DOC/stylesheets" "$DOC/javascripts" "$STAGE/architecture/"
# the private part's architecture document, where the tree has it (a public export doesn't): beside the others,
# reached by search (not in the navigation, which zensical.toml fixes for both trees)
PRIVATE_ARCH="$PRIVATE_DOC/ticketing-architecture.md"
if [[ -f "$PRIVATE_ARCH" ]]; then
  cp "$PRIVATE_ARCH" "$STAGE/architecture/"
fi

# the private part's sites: each built as a site of its own, its configuration beside its documents
for site in "${PRIVATE_SITES[@]}"; do
  mkdir -p "$STAGE/$site"
  cp -r "$PRIVATE_DOC/sites/$site/." "$STAGE/$site/"
  cp -r "$DOC/stylesheets" "$STAGE/$site/"
  cp "$PRIVATE_DOC/sites/$site.toml" "$STAGE/$site.toml"
done

cd "$ROOT/resource"
# --strict: a broken link or anchor fails the build. The help first: the other sites lie inside its output.
HELP_CONFIG=zensical-help.toml
if [[ -n "${DOC_SITE_URL:-}" ]]; then
  # beside the original: the configuration's paths are relative to its folder
  HELP_CONFIG=zensical-help-public.toml
  trap 'rm -f "$ROOT/resource/zensical-help-public.toml"' EXIT
  sed "s|^\[project\]\$|&\nsite_url = \"$DOC_SITE_URL\"|" zensical-help.toml > "$HELP_CONFIG"
fi
"$ZENSICAL_BIN" build --clean --strict --config-file "$HELP_CONFIG"
"$ZENSICAL_BIN" build --clean --strict --config-file zensical.toml
for site in "${PRIVATE_SITES[@]}"; do
  "$ZENSICAL_BIN" build --clean --strict --config-file "doc-build/$site.toml"
  rm -rf "$OUT/$site"
  mv "$STAGE/$site-site" "$OUT/$site"
done
echo "documentation sites written to $OUT (help) and $OUT/architecture; of the private part: ${PRIVATE_SITES[*]:-none}"
