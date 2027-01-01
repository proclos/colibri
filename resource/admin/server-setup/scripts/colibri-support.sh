#!/bin/bash
# Collects what the support needs to look into a problem of a colibri installation, resource/doc/administration.md §5.1:
#
#   colibri-support.sh bundle [--ticket N] [--since 48h] [--output DIR] [--no-executions]
#       one archive: versions, containers and their logs, the configuration, the executions that failed or warned.
#       It only reads, changes nothing and sends nothing: look into the archive, then send it yourself.
#       --ticket         the support ticket, for the archive's name
#       --since          how far back, in hours or days: 48h (default), 7d
#       --output         where to (default: support/ in the installation's directory)
#       --no-executions  without the executions and their messages
#
# Passwords, keys and tokens are masked: the values of .env and of the configuration wherever they appear, and what looks
# like one. E-mail addresses too. Other personal data, names and figures in log lines are NOT recognised.
#
# Works with colibri or its database down: what can't be read is listed in problems.txt. Environment: COLIBRI_DIR
# (/opt/colibri), COLIBRI_URL (http://127.0.0.1:9997). Run as root, on the host; needs docker compose, perl and curl.
set -euo pipefail
umask 077

usage() { sed -n '2,17p' "$0" | sed 's/^# \{0,1\}//'; }
fail() { printf 'ERROR: %s\n' "$*" >&2; exit 1; }

[[ "${1:-}" == bundle ]] || { usage; [[ "${1:-}" == -h || "${1:-}" == --help ]] && exit 0 || exit 2; }
shift
dir="${COLIBRI_DIR:-/opt/colibri}"
url="${COLIBRI_URL:-http://127.0.0.1:9997}"
ticket="" since=48h output="" executions=true
while [[ $# -gt 0 ]]; do
    case "$1" in
        --ticket) ticket="${2:?--ticket needs a number}"; shift ;;
        --since) since="${2:?--since needs a time, e.g. 48h}"; shift ;;
        --output) output="${2:?--output needs a directory}"; shift ;;
        --no-executions) executions=false ;;
        -h|--help) usage; exit 0 ;;
        *) echo "unknown argument: $1 (see --help)" >&2; exit 2 ;;
    esac
    shift
done
[[ -z "$ticket" || "$ticket" =~ ^[A-Za-z0-9_-]{1,40}$ ]] || fail "--ticket: letters, digits, - and _ only"
[[ "$since" =~ ^([1-9][0-9]{0,3})([hd])$ ]] || fail "--since: hours or days, e.g. 48h or 7d"
hours="${BASH_REMATCH[1]}"
[[ "${BASH_REMATCH[2]}" == h ]] || hours=$((hours * 24))

command -v perl > /dev/null || fail "perl is missing: without it nothing can be masked"
command -v docker > /dev/null || fail "docker is missing"
[[ -f "$dir/docker-compose.yml" ]] || fail "no $dir/docker-compose.yml (another directory: COLIBRI_DIR)"
for f in .env application.properties docker-compose.yml; do
    # unread, its secrets would stay in the logs
    [[ ! -e "$dir/$f" || -r "$dir/$f" ]] || fail "$dir/$f can't be read: run as root"
done
output="${output:-$dir/support}"
mkdir -p "$output" || fail "$output can't be written: run as root"
output="$(cd "$output" && pwd)"
cd "$dir"
dir="$(pwd)"

work="$(mktemp -d "$output/.bundle-XXXXXX")"
trap 'rm -rf "${work:?}"' EXIT
trap 'exit 130' INT TERM
name="colibri-support-${ticket:+$ticket-}$(date +%Y%m%d-%H%M%S)"
b="$work/$name"
mkdir -p "$b/logs" "$b/config"
problems="$b/problems.txt"

# into a file of the bundle; a failure is noted there and doesn't stop the rest
collect() {   # $1: file, $2: seconds at most, then the command
    local file="$1" limit="$2" code=0
    shift 2
    timeout "$limit" "$@" > "$b/$file" 2> "$work/err" < /dev/null || code=$?
    ((code == 0)) && return 0
    ((code != 124)) || echo "no answer within $limit s" >> "$work/err"
    { echo "== $file (exit $code)"; tail -n 5 "$work/err"; } >> "$problems"
    [[ -s "$b/$file" ]] || rm -f "${b:?}/${file:?}"
    return 1
}

echo "== the installation in $dir, the last $since"
system_info() {
    echo "bundle made: $(date -Is)"
    sed -n 's/^PRETTY_NAME=/system: /p' /etc/os-release
    echo "kernel: $(uname -rm), $(nproc) processors, up since $(uptime -s 2> /dev/null || echo '?')"
    echo "docker: $(docker version --format '{{.Server.Version}}' 2>&1 | tail -1), compose $(docker compose version --short 2>&1 | tail -1)"
    echo; grep -E '^(MemTotal|MemAvailable|SwapTotal|SwapFree)' /proc/meminfo
    echo; df -h .
    [[ ! -d flux-data ]] || { echo; echo "flux-data:"; du -h --max-depth=1 flux-data; }
}
export -f system_info
collect system.txt 60 bash -c system_info || true
collect status.json 15 curl -sS -f -m 10 "$url/api/etl/status" || true
# the version, also of an image whose status names none
collect version.txt 60 docker compose exec -T colibri unzip -p /opt/colibri/app/app/colibriweb.jar META-INF/MANIFEST.MF || true
collect containers.txt 60 docker compose ps -a || true
mapfile -t ids < <(timeout 60 docker compose ps -a -q 2> /dev/null < /dev/null || true)
if ((${#ids[@]})); then
    # chosen fields only: the whole answer holds the environment with every password
    collect containers-state.txt 60 docker inspect --format '{{.Name}} image={{.Config.Image}} id={{.Image}} status={{.State.Status}} exit={{.State.ExitCode}} oom={{.State.OOMKilled}} restarts={{.RestartCount}} started={{.State.StartedAt}} finished={{.State.FinishedAt}}' "${ids[@]}" || true
    collect containers-memory.txt 60 docker stats --no-stream --format 'table {{.Name}}\t{{.CPUPerc}}\t{{.MemUsage}}' "${ids[@]}" || true
fi

echo "== logs"
mapfile -t services < <(timeout 60 docker compose ps -a --format '{{.Service}}' 2> /dev/null < /dev/null | sort -u || true)
((${#services[@]})) || echo "== logs: docker compose shows no containers" >> "$problems"
for s in "${services[@]}"; do
    collect "logs/$s.log" 180 docker compose logs --no-color --no-log-prefix --timestamps --since "${hours}h" --tail 50000 "$s" || true
done

echo "== configuration"
cp docker-compose.yml "$b/config/"
[[ ! -f application.properties ]] || cp application.properties "$b/config/"
if [[ -f .env ]]; then
    # the names only; the values of those two are the edition
    sed -nE 's/\r$//; /^(COMPOSE_PROFILES|COLIBRI_EDITION)=/{p;d}; s/^([A-Za-z_][A-Za-z0-9_]*)=$/\1 is empty/p; s/^([A-Za-z_][A-Za-z0-9_]*)=.+$/\1 is set/p' .env > "$b/config/env-names.txt"
fi

psql_csv() {   # $1: file, $2: query; a read-only session
    collect "$1" 120 docker compose exec -T -e 'PGOPTIONS=-c default_transaction_read_only=on -c statement_timeout=90s' db \
        psql -X -q -v ON_ERROR_STOP=1 -U postgres -d colibri -c "copy ($2) to stdout with (format csv, header)"
}
echo "== database"
if psql_csv databases.csv "select datname, pg_size_pretty(pg_database_size(datname)) as size from pg_database order by 1"; then
    psql_csv migrations.csv "select * from systemmigration order by 1" || true
    if $executions; then
        recent="from executioninfo e where e.startdate > now() - interval '$hours hours'"
        problem="(e.errors > 0 or e.warnings > 0 or e.status not in ('statusOK', 'statusRunning', 'statusQueued'))"
        level="m.type in ('WARN', 'WARNING', 'ERROR', 'FATAL')"
        psql_csv executions.csv "select e.id, e.parentid, e.project, e.type, e.name, e.executiontype, e.status, e.errors, e.warnings, e.startdate, e.stopdate, e.firsterrormessage $recent order by e.id desc limit 2000" || true
        # per execution with a problem: its last lines, and its first warnings and errors
        psql_csv execution-messages.csv "with p as (select e.id $recent and $problem order by e.id desc limit 200), m as (select m.executioninfo_id as execution, m.id, m.type, m.locator, m.message, $level as problem, row_number() over (partition by m.executioninfo_id order by m.id desc) as from_end, row_number() over (partition by m.executioninfo_id, $level order by m.id) as nth from executionmessage m join p on p.id = m.executioninfo_id) select execution, id, type, locator, message from m where from_end <= 50 or (problem and nth <= 100) order by execution desc, id" || true
    fi
fi

cat > "$b/README.txt" << END
Support bundle of a colibri installation${ticket:+, ticket $ticket}: the last $since.

system.txt, containers*.txt   the host, the containers, their memory and restarts
version.txt, status.json      colibri's version and build
logs/                         the containers' logs, the last 50,000 lines of each at most
config/                       the compose file, application.properties, the names of the variables in .env
databases.csv, migrations.csv sizes, applied migrations
executions.csv                the executions of this time
execution-messages.csv        messages of those that failed or warned
problems.txt                  what could not be read (missing: nothing)
masked.txt                    how much was masked in each file

Passwords, keys, tokens and e-mail addresses are masked. Other personal data, names, addresses of servers and
figures in log lines and messages are not recognised: please look through logs/ and execution-messages.csv.
END

echo "== masking"
cat > "$work/mask.pl" << 'PERL'
# mask.pl <bundle folder> <installation's directory>
use strict; use warnings; use File::Find;
my ($bundle, $dir) = @ARGV;
my $secretName = qr/(?:password|passwd|pwd|passphrase|secret|token|credentials?|(?:api|access|private|licen[cs]e|encryption)[_.-]?key)/i;
my (%secret, %weak);
# A password that is an ordinary word is not replaced everywhere: "com.[masked].etl" would give it away. Ordinary is what
# occurs in these names, or in the configuration's own hosts and names (below).
my $names = 'com.proclos.colibriweb.etl.core.components colibristore colibridrill fluxolap keycloak postgresql quarkus '
    . 'password passwort secret changeme public subscription localhost administrator';

sub remember {
    my ($name, $value) = @_;
    return if $value eq '' || $value =~ /^(?:true|false)$/i;
    if (length($value) < 6 || index(lc $names, lc $value) >= 0) { $weak{$name} = 1; return; }
    $secret{$value} //= $name;
    (my $url = $value) =~ s/([^A-Za-z0-9_.~-])/sprintf '%%%02X', ord $1/ge;
    (my $json = $value) =~ s/(["\\])/\\$1/g;
    $secret{$_} //= $name for $url, $json;
}
sub slurp { my $f = shift; open my $h, '<:raw', $f or die "$f: $!\n"; local $/; my $c = <$h>; close $h; return $c // ''; }

if (-e "$dir/.env") {
    for (split /\r?\n/, slurp("$dir/.env")) {
        next unless /^\s*(?:export\s+)?([A-Za-z_]\w*)\s*=\s*(.*?)\s*$/;
        my ($name, $value) = ($1, $2);
        next if $name =~ /^(?:COMPOSE_\w+|COLIBRI_EDITION|COLIBRI_IMAGE|COLIBRI_SAMPLES|COLIBRI_URL|KEYCLOAK_ADMIN|COLIBRI_ADMIN_EMAIL|TZ)$/;
        if ($value =~ /^(["'])(.*?)\1/) { $value = $2; }
        elsif ($value =~ /^(.*?)\s+#/) { remember($name, $1); }
        remember($name, $value);
    }
}

# in a configuration file: the whole value after such a name. ${NAME} stays, its default doesn't
my $inConfig = qr/^(\s*(?:-\s+)?["']?[\w.%"-]*$secretName["']?\s*[:=][ \t]*)(\S.*?)([ \t]*\r?)$/m;
sub configValue {
    my ($name, $value) = @_;
    (my $key = $name) =~ s/^[\s"'-]+|["'\s:=]+$//g;
    if ($value =~ /^(["']?)\$\{([\w.]+)(?:(:?-?)([^}]*))?\}\1$/) {
        my ($q, $var, $sep, $default) = ($1, $2, $3 // '', $4 // '');
        return $value if $default eq '';
        remember($key, $default);
        return "$q\${$var$sep\[masked]}$q";
    }
    (my $plain = $value) =~ s/^(["'])(.*)\1$/$2/;
    remember($key, $plain);
    return '[masked]';
}

my (@files, %count);
find({ no_chdir => 1, wanted => sub { push @files, $_ if -f } }, $bundle);
my %text = map { $_ => slurp($_) } @files;
for my $f (grep { m{/config/(?:docker-compose\.yml|application\.properties)$} } @files) {
    $text{$f} =~ s/$inConfig/my ($n, $v, $e) = ($1, $2, $3); my $m = configValue($n, $v); $count{$f}++ if $m ne $v; "$n$m$e"/ge;
}

# a word that is also in a host or a name of the configuration (its secrets are masked by now)
for my $f (grep { m{/config/} } @files) {
    for my $s (grep { /^[A-Za-z]+$/ } keys %secret) {
        if (index(lc $text{$f}, lc $s) >= 0) { $weak{$secret{$s}} = 1; delete $secret{$s}; }
    }
}

my $known = join '|', map { quotemeta } sort { length $b <=> length $a || $a cmp $b } keys %secret;
for my $f (@files) {
    next if $f =~ m{/README\.txt$};
    my $n = 0;
    for ($text{$f}) {
        $n += s/($known)/[masked]/g if $known ne '';
        $n += s/-----BEGIN [^-\n]*PRIVATE KEY-----.*?(?:-----END [^-\n]*PRIVATE KEY-----|\z)/[masked:private key]/gs;
        $n += s/\bCLB(?:-?[0-9A-Z]{5}){5}\b/[masked:licence key]/gi;
        $n += s/\beyJ[\w-]{8,}\.[\w-]+(?:\.[\w-]*)*/[masked:token]/g;
        $n += s/\baes1:[A-Za-z0-9+\/=]+/[masked:encrypted value]/g;
        $n += s/\b(Bearer|Basic|Licence)(\s+)(?!\[masked)(?=\S*[0-9+\/=])[A-Za-z0-9+\/=._~-]{12,}/$1$2\[masked]/g;
        $n += s{(://)[^\s/\@:"']*:[^\s/\@"']+\@}{$1\[masked]\@}g;
        # name=value and "name": "value" in log lines
        if ($f !~ m{/config/}) {
            # (quotes may be doubled, in a CSV file, or escaped, in JSON within JSON)
            $n += s/($secretName(?:\\?["']){0,2}\s*=\s*|$secretName(?:\\?["'])+\s*:\s*)(?!(?:\\?["']){0,2}\[masked)(""[^"\n]+""|\\"[^"\n]*\\"|"(?:\\.|[^"\\\n])*"|'[^'\n]*'|[^\s,;&"'<>()\]}\\]+)/$1\[masked]/g;
        }
        $n += s/\b[\w.+-]+\@(?:[\w-]+\.)+[A-Za-z]{2,}\b/[e-mail]/g;
    }
    $count{$f} += $n;
}

# nothing leaves with a known secret in it, in a file's name neither
my @left;
for my $f (@files) { push @left, $f if $known ne '' && ($text{$f} =~ /$known/ || substr($f, length $bundle) =~ /$known/); }
if (@left) { print STDERR "a secret is still in: @left\n"; exit 1; }

for my $f (@files) { open my $h, '>:raw', $f or die "$f: $!\n"; print $h $text{$f}; close $h or die "$f: $!\n"; }
open my $h, '>', "$bundle/masked.txt" or die "masked.txt: $!\n";
for my $f (sort @files) { printf $h "%6d  %s\n", $count{$f}, substr($f, length($bundle) + 1) if $count{$f}; }
close $h;
# on the screen only: the archive must not say which password is a weak one
print "   too short or too ordinary to be searched for, masked only where the name stands beside it:\n   ", join(', ', sort keys %weak), "\n" if %weak;
PERL
perl "$work/mask.pl" "$b" "$dir" || fail "masking failed: no bundle was made"

tar -C "$work" -czf "$work/$name.tar.gz" "$name"
mv "$work/$name.tar.gz" "$output/"

echo
echo "   masked places per file:"
sed 's/^/   /' "$b/masked.txt"
if [[ -s "$problems" ]]; then echo; echo "   not everything could be read:"; sed 's/^/   /' "$problems"; fi
cat << END

$output/$name.tar.gz ($(du -h "$output/$name.tar.gz" | cut -f1)). Nothing was sent.
Look into it first, log lines can hold personal data:
   tar -xzOf $output/$name.tar.gz $name/logs/colibri.log | less
Then attach it to your ticket, and delete it here.
END
