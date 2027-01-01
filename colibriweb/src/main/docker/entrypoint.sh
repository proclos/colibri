#!/usr/bin/env sh
set -eu

if [ -d "${COLIBRI_VPN_DIR:-/opt/colibri/vpn}" ]; then
    for f in "${COLIBRI_VPN_DIR:-/opt/colibri/vpn}"/*.conf; do
        [ -e "$f" ] || continue
        echo "Starting OpenVPN using config: $f"
        openvpn --cd "${COLIBRI_VPN_DIR:-/opt/colibri/vpn}" --config "$f" --daemon
    done
fi

# The configuration: a mounted file, or environment variables alone (resource/doc/deployment.md §3). Where both set
# the same setting, the file wins. Without the file COLIBRI_PG_HOST must be set, so that a forgotten mount stops here and not somewhere later.
config_file="${APP_CONFIG_FILE:-/opt/colibri/config/application.properties}"
if [ -f "${config_file}" ]; then
    :
elif [ -e "${config_file}" ]; then
    echo "${config_file} is not a file. Docker creates a directory there when the file to mount doesn't exist on the host." >&2
    exit 1
elif [ -n "${COLIBRI_PG_HOST:-}" ]; then
    echo "No ${config_file}: colibri takes its configuration from the environment."
    # Quarkus doesn't start when a location doesn't exist; one set by the operator stays
    if [ "${QUARKUS_CONFIG_LOCATIONS:-}" = "file:${config_file}" ]; then
        unset QUARKUS_CONFIG_LOCATIONS
    fi
    config_file=""
else
    echo "No configuration: neither the file ${config_file} nor the variable COLIBRI_PG_HOST." >&2
    echo "Mount an application.properties file to this path, or set colibri's settings as environment variables." >&2
    exit 1
fi

# Some deployments inject a custom DocumentBuilderFactory provider that is not
# available (or not accessible) at runtime. Remove it and use the JDK default.
sanitize_jaxp_factory_prop() {
    printf '%s' "$1" | sed -E 's@[[:space:]]*-Djavax\.xml\.parsers\.DocumentBuilderFactory=[^[:space:]]+@@g'
}

JAVA_OPTS_SANITIZED="$(sanitize_jaxp_factory_prop "${JAVA_OPTS:-}")"
JDK_JAVA_OPTIONS_SANITIZED="$(sanitize_jaxp_factory_prop "${JDK_JAVA_OPTIONS:-}")"
JAVA_TOOL_OPTIONS_SANITIZED="$(sanitize_jaxp_factory_prop "${JAVA_TOOL_OPTIONS:-}")"

if [ "${JAVA_OPTS_SANITIZED}" != "${JAVA_OPTS:-}" ] || \
   [ "${JDK_JAVA_OPTIONS_SANITIZED}" != "${JDK_JAVA_OPTIONS:-}" ] || \
   [ "${JAVA_TOOL_OPTIONS_SANITIZED}" != "${JAVA_TOOL_OPTIONS:-}" ]; then
    echo "Removed injected DocumentBuilderFactory JVM property; using JDK default provider."
fi

# The edition: the subscription's driver, or none (edition.sh)
. /edition.sh

export JDK_JAVA_OPTIONS="${JDK_JAVA_OPTIONS_SANITIZED}"
export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS_SANITIZED}"

# COLIBRI_RUN_AS=<uid>:<gid>: colibri itself runs as that user, without any privilege; only the steps above (VPN, driver)
# run as root. The mounted data directories are handed to that user first. Unset: as root, as before.
run_as="${COLIBRI_RUN_AS:-}"
if [ -n "${run_as}" ] && [ "$(id -u)" = 0 ]; then
    uid="${run_as%%:*}"
    gid="${run_as#*:}"
    case "${uid}${gid}" in
        *[!0-9]*)
            echo "COLIBRI_RUN_AS must be <uid>:<gid> in numbers, not '${run_as}'." >&2
            exit 1
            ;;
    esac
    if [ -n "${config_file}" ] && ! setpriv --reuid "${uid}" --regid "${gid}" --clear-groups test -r "${config_file}"; then
        echo "COLIBRI_RUN_AS=${run_as}: that user can't read ${config_file}." >&2
        echo "Give it to the group on the host: chown root:${gid} and chmod 640." >&2
        exit 1
    fi
    flux="${COLIBRI_FLUX_DATA_DIR:-/opt/colibri/flux-data}"
    [ "${COLIBRI_EDITION:-}" != public ] || flux="" # the OLAP server's own then
    for d in ${flux} "${COLIBRI_PREMIUM_DIR:-/opt/colibri/premium}" /opt/colibri/etldata /opt/colibri/backup /opt/colibri/shared; do
        [ -d "${d}" ] || continue
        find "${d}/" -xdev \( ! -uid "${uid}" -o ! -gid "${gid}" \) -exec chown -h "${uid}:${gid}" {} + || \
            echo "${d}: not all files could be given to ${uid}:${gid}; colibri may not be able to write there." >&2
    done
    echo "colibri runs as ${uid}:${gid}"
    export HOME=/tmp
    exec setpriv --reuid "${uid}" --regid "${gid}" --clear-groups --inh-caps=-all --bounding-set=-all --no-new-privs \
        java ${JAVA_OPTS_SANITIZED} -jar /opt/colibri/app/quarkus-run.jar
fi

exec java ${JAVA_OPTS_SANITIZED} -jar /opt/colibri/app/quarkus-run.jar
