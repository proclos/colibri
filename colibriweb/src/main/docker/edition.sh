#!/usr/bin/env sh
# Sourced by entrypoint.sh, before colibri starts; on its own for a test:
#   COLIBRI_EDITION=subscription COLIBRI_LICENCE_KEY=... sh edition.sh
# The edition (resource/doc/deployment.md "Subscription"). COLIBRI_EDITION=subscription: the embedded OLAP engine,
# a driver delivered into the driver folder, fetched from the licence server for this image's version and made for
# this licence key. public: no driver folder, the OLAP engine is the fluxolap server. Unset: as before (our full
# image has the driver built in).
edition="${COLIBRI_EDITION:-}"
premium="${COLIBRI_PREMIUM_DIR:-/opt/colibri/premium}"
drivers="${premium}/drivers"
case "${edition}" in
    ""|public)
        # never a driver from a folder: two engines must not open the same data files
        if [ "${edition}" = public ]; then
            export JOC_DRIVERS_DIR=""
        fi
        ;;
    subscription)
        if [ -z "${COLIBRI_LICENCE_KEY:-}" ]; then
            echo "COLIBRI_EDITION=subscription needs the licence key: set COLIBRI_LICENCE_KEY in .env." >&2
            exit 1
        fi
        # The start guard: the fluxolap server still running would open the same data files.
        olap_url="http://${COLIBRI_OLAP_GUARD:-olap:7777}/api/v1/stats"
        if curl -s -o /dev/null -m 3 "${olap_url}"; then
            echo "COLIBRI_EDITION=subscription, but the OLAP server answers at ${olap_url}." >&2
            echo "Stop it first: 'docker compose stop olap', with COMPOSE_PROFILES empty in .env (or upgrade-to-subscription.sh)." >&2
            exit 1
        fi
        version="${COLIBRI_DRIVER_VERSION:-$(unzip -p "${APP_HOME:-/opt/colibri/app}/app/colibriweb.jar" META-INF/MANIFEST.MF \
            | sed -n 's/^Implementation-Version: *//p' | tr -d '\r')}"
        server="${COLIBRI_LICENCE_SERVER:-https://licence.proclos.com}"
        server="${server%/}"
        jar="${drivers}/joc-flux-embedded-${version}.jar"
        keysum="$(printf '%s' "${COLIBRI_LICENCE_KEY}" | tr -d ' \t-' | tr 'a-z' 'A-Z' | sha256sum | cut -c1-64)"
        mkdir -p "${drivers}"
        # Asked at every start: the server's ETag is the package's SHA-256 (before stamping), kept in .package; while it
        # names the package installed the server answers 304 and sends nothing, a new upload for this version is fetched.
        have=""
        if [ -f "${jar}" ] && [ "$(cat "${drivers}/.key" 2>/dev/null || true)" = "${keysum}" ]; then
            have="$(cat "${drivers}/.package" 2>/dev/null || true)"
            [ -n "${have}" ] || have="unknown"
        else
            echo "Fetching the OLAP driver for colibri ${version} from ${server}"
        fi
        tmp="${premium}/download.tmp"
        headers="${premium}/download.headers"
        code="$(curl -s -m 120 -o "${tmp}" -D "${headers}" -w '%{http_code}' -H "Authorization: Licence ${COLIBRI_LICENCE_KEY}" \
            -H "If-None-Match: \"${have:-none}\"" "${server}/v1/driver/${version}" || true)"
        code="${code:-000}"
        etag="$(sed -n 's/^[Ee][Tt][Aa][Gg]: *"\{0,1\}\([0-9a-f]*\)"\{0,1\}.*/\1/p' "${headers}" 2>/dev/null | tr -d '\r' | tail -1)"
        if [ "${code}" = 304 ] && [ -n "${have}" ]; then
            echo "OLAP driver ${jar##*/} is current"
            rm -f "${tmp}"
        elif [ "${code}" = 200 ] && unzip -l "${tmp}" 2>/dev/null | grep -q 'META-INF/services/com.proclos.joc.JocDriver'; then
            rm -f "${drivers}"/joc-flux-embedded-*.jar
            mv "${tmp}" "${jar}"
            printf '%s' "${keysum}" > "${drivers}/.key"
            printf '%s' "${etag}" > "${drivers}/.package"
            note=""
            [ -n "${have}" ] && [ "${have}" != unknown ] && note=" (the licence server has a new package for ${version})"
            echo "OLAP driver ${jar##*/} installed${note}"
        else
            answer="HTTP ${code}: $(head -c 300 "${tmp}" 2>/dev/null | tr -d '\n')"
            rm -f "${tmp}"
            if [ -f "${jar}" ]; then
                echo "The licence server could not tell whether the OLAP driver is current (${answer})." >&2
                echo "Keeping the driver already there; it checks its licence itself." >&2
            else
                echo "The OLAP driver could not be fetched (${answer})." >&2
                echo "colibri starts without the embedded engine; the next start tries again." >&2
            fi
        fi
        rm -f "${headers}"
        export JOC_DRIVERS_DIR="${drivers}"
        ;;
    *)
        echo "COLIBRI_EDITION must be public or subscription, not '${edition}'." >&2
        exit 1
        ;;
esac
