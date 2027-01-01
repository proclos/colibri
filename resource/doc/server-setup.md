# Setting up a colibri server

**Living document.** How to set up a new colibri installation on a server of its own. Allow an hour or two. The reasons
behind the settings are in [`deployment.md`](deployment.md). The templates are in the repository under
`resource/admin/server-setup/`.

The result is one VM dedicated to one installation: everything under `/opt/colibri`, Docker running PostgreSQL 18,
colibri, its OLAP engine (a fluxolap server, container `olap`) and the login (Keycloak, container `keycloak`, at
`https://DOMAIN/auth`), nginx in front with a Let's Encrypt certificate (dehydrated), and a firewall that lets in 22,
80 and 443 only.

To try colibri on your own computer first, without a server, see the [quick start](quickstart.md).

## 1. Before you start

- **VM:** Ubuntu LTS. A Proxmox VM rather than an LXC container, if the VPN of §12 is needed: it requires `NET_ADMIN` and
  `/dev/net/tun`. CPU type `host` (the default `kvm64` hides AVX2 from Java and fluxolap). Disk on VirtIO SCSI single with
  IO thread, discard and SSD emulation. Size it for your OLAP databases: the OLAP server keeps their cells in memory,
  beside colibri's Java heap and PostgreSQL. The templates assume 64 GB of memory.
- **DNS:** an A record for the host name, pointing at the VM. Port 80 must be reachable from outside for the certificate.
- **Login:** a user with an SSH key and sudo.
- **Installed:** Docker CE with the compose plugin (2.20 or newer) from Docker's apt repository (`docs.docker.com/engine/install/ubuntu`),
  not Ubuntu's `docker.io` package; nginx; dehydrated. Check with `docker version`, `docker compose version`, `nginx -v`,
  `dpkg -l dehydrated`.
- **Keycloak:** nothing to prepare: the installation brings its own, with a realm `colibri` and a first user `admin`.
  To use a Keycloak you already run instead, see §10.2.

Commands below run as root on the new server unless marked otherwise. These placeholders stand for your values:

| Placeholder | Meaning | Example |
|---|---|---|
| `DOMAIN` | the host name | `bi.example.com` |
| `HOSTNAME` | the container's host name. It appears in the System page and in monitoring. | `bi-1` |
| `IMAGE` | colibri's image ([`deployment.md` §1](deployment.md#1-overview)) | `<registry>/colibri` |
| `CORS_ORIGIN` | the one web origin allowed to call the application from a browser | `https://portal.example.com` |

## 2. Files to the server

From a checkout of the repository, on your machine:

```sh
T=$(mktemp -d) && cp -r resource/admin/server-setup/. $T/
grep -rlE '__(DOMAIN|HOSTNAME|IMAGE|CORS_ORIGIN)__' $T | xargs sed -i \
  -e 's#__DOMAIN__#DOMAIN#g' -e 's#__HOSTNAME__#HOSTNAME#g' -e 's#__IMAGE__#IMAGE#g' -e 's#__CORS_ORIGIN__#CORS_ORIGIN#g'
tar -C $T -cf - . | ssh <user>@DOMAIN 'mkdir -p ~/setup && tar -xf - -C ~/setup'
```

## 3. Certificate

Certificates go to `/etc/dehydrated/certs/DOMAIN/`, and challenges are served from `/var/www/dehydrated`. The Ubuntu
package ships no timer, hence the files.

**A host that already renews certificates with dehydrated** (for an earlier installation or another site) keeps its
setup: add DOMAIN to its `domains.txt` if it isn't there, and point the nginx site of §8 at its certificate directory,
for example `/var/lib/dehydrated/certs/DOMAIN/` when its `BASEDIR` is `/var/lib/dehydrated`. Skip the rest of this
section.

```sh
mkdir -p /var/www/dehydrated
install -m 644 ~/setup/dehydrated/colibri.sh /etc/dehydrated/conf.d/colibri.sh
install -m 755 ~/setup/dehydrated/hook.sh /etc/dehydrated/hook.sh      # reloads nginx after a new certificate
echo DOMAIN > /etc/dehydrated/domains.txt
```

nginx must answer the challenge before the certificate exists, so add this to the default site first
(`/etc/nginx/sites-available/default`, after `server_name _;`):

```nginx
	location ^~ /.well-known/acme-challenge/ {
		auth_basic off;
		alias /var/www/dehydrated/;
	}
```

Run `nginx -t && systemctl reload nginx`. Check from outside with a probe file: `echo ok > /var/www/dehydrated/probe`, then
`curl http://DOMAIN/.well-known/acme-challenge/probe`, then delete it. A request in the same second as the reload can
still get a 404: try again.

Use the test CA first because of the rate limits, then the real one:

```sh
dehydrated --ca letsencrypt-test --register --accept-terms && dehydrated --ca letsencrypt-test -c
dehydrated --register --accept-terms && dehydrated -c -x      # -x: replaces the test certificate
dehydrated --cleanup
openssl x509 -in /etc/dehydrated/certs/DOMAIN/fullchain.pem -noout -issuer -dates
install -m 644 ~/setup/systemd/dehydrated.service ~/setup/systemd/dehydrated.timer /etc/systemd/system/
systemctl daemon-reload && systemctl enable --now dehydrated.timer && systemctl start dehydrated.service
journalctl -u dehydrated.service -n 5     # "Skipping renew!" for a fresh certificate
```

## 4. Firewall

Port 80 stays open: Let's Encrypt fetches the renewal challenge there, and everything else is redirected to https. A timer
switches ufw off again after 5 minutes unless you cancel it, in case you lock yourself out:

```sh
systemd-run --unit=ufw-safety-net --on-active=300 /usr/sbin/ufw disable
ufw default deny incoming && ufw default allow outgoing
ufw allow 22/tcp comment ssh
ufw allow 80/tcp comment "http: ACME challenges, redirect to https"
ufw allow 443/tcp comment https
ufw --force enable
# check: a NEW ssh login, http and https from outside, a test listener on another port blocked; then:
systemctl stop ufw-safety-net.timer
```

**Docker's port rules bypass ufw.** Publish every container port on `127.0.0.1` only, as the compose file does.

## 5. The directory

Each mount has the same path on the host as in the container, so a path an ETL project names is the same file on both
sides.

```sh
mkdir -p /opt/colibri/{config,flux-data,premium,vpn,jdbc-drivers,etldata,Ressourcen/Logos,backup,shared,pgdata,pginit,db-dumps,scripts,keycloak}
chmod 750 /opt/colibri && chmod 700 /opt/colibri/{vpn,db-dumps}
chown 999:999 /opt/colibri/pgdata && chmod 700 /opt/colibri/pgdata
chown 10001:10001 /opt/colibri/flux-data
install -m 644 ~/setup/docker-compose.yml /opt/colibri/
install -m 644 ~/setup/pginit/01-colibri-databases.sql /opt/colibri/pginit/
install -m 755 ~/setup/pginit/02-keycloak.sh /opt/colibri/pginit/
install -m 644 ~/setup/keycloak/colibri-realm.json /opt/colibri/keycloak/
install -m 755 ~/setup/scripts/{backup,upgrade-to-subscription,colibri-support}.sh /opt/colibri/scripts/
```

- **`pgdata` must belong to uid 999**, the image's `postgres` user. Otherwise the container keeps restarting with
  "mkdir: cannot create directory '/var/lib/postgresql': Permission denied".
- **`flux-data` must belong to uid 10001**, the user the OLAP server's image and colibri (`COLIBRI_RUN_AS`) run as.
  Otherwise the container `olap` doesn't start.
- **Size PostgreSQL and Java in the compose file** for your machine: `shared_buffers`, `effective_cache_size` and
  `-Xmx` in `JAVA_OPTS`. What they leave is the OLAP server's: its databases are in memory while it runs. On a host
  shared with other services, leave them their memory (a small demo installation runs on 1 GB, 4 GB and `-Xmx4g`).
- **The OLAP server** is the container `olap` from the image `ghcr.io/vherolf/fluxolap`, at the version the compose
  file names. It has no login: it publishes no port and is on a network of its own (`olap`) with colibri only;
  other containers can't reach it, only processes on the host itself, at its container address. colibri finds it as `olap:7777` without a setting. Its databases are in `/opt/colibri/flux-data`.
- **The edition**: the template starts the free edition, with the OLAP server above. The subscription (the
  embedded engine in colibri's own process) is the same file with other values in `.env`;
  `scripts/upgrade-to-subscription.sh` switches an installation over and back (`deployment.md` §10).
- **The login** is the container `keycloak` (Keycloak, data in the database `keycloak` that `pginit/02-keycloak.sh`
  creates). At its first start it imports `keycloak/colibri-realm.json`: the realm `colibri` with the client `colibri`,
  colibri's roles and the user `admin`. Later starts leave the realm as it is, so changes made in Keycloak stay.
- **On a host with an older installation**, the new one can run beside it: the template's ports (`127.0.0.1:5432`,
  `127.0.0.1:9997`, `127.0.0.1:9180`) and compose project name (`colibri`, which also names the containers and the
  `olap` network) must not be in use, nor the nginx site's name and its `upstream colibri` and `upstream keycloak`
  (rename them in the copy). Switch nginx over (§8), then stop the old
  containers and set their restart policy to `no` (`docker update --restart=no`), or they come back after a reboot.
- **Two installations that both stay on one host** need two directories: the second one in, say, `/opt/colibri-2`,
  whose name is then its compose project name. In its compose file only the host side of each mount changes
  (`/opt/colibri-2/etldata:/opt/colibri/etldata`); the container paths stay, so projects keep naming `/opt/colibri/…`.
  Its scripts take the directory from `COLIBRI_DIR` (`COLIBRI_DIR=/opt/colibri-2 /opt/colibri-2/scripts/backup.sh db`;
  in the backup units an `Environment=COLIBRI_DIR=…` line), and the commands of this guide take
  `--project-directory /opt/colibri-2` and container names starting with `colibri-2-`.
- **Don't create `colibristore` and `colibridrill` yourself.** `pginit/` runs once on an empty `pgdata` and only sets
  `xmloption = document` on `colibri`. colibri creates the other two at its first start, `colibristore` with the
  aggregates it needs, and it skips those for a database that already exists.

## 6. Configuration and secrets

**`/opt/colibri/.env`** (`chmod 600`, owned by root) holds the secrets for the compose file:

| Variable | Value |
|---|---|
| `COLIBRI_PG_PASSWORD` | a new random password, for this installation only |
| `KEYCLOAK_DB_PASSWORD` | a new random password: Keycloak's database user |
| `KEYCLOAK_ADMIN`, `KEYCLOAK_ADMIN_PASSWORD` | Keycloak's own administrator (its admin console), e.g. `kcadmin` and a new random password |
| `COLIBRI_OIDC_SECRET` | a new random value: the secret of the client `colibri`, which Keycloak and colibri share |
| `COLIBRI_ADMIN_PASSWORD` | the first password of colibri's user `admin`; it must be changed at the first login |
| `COLIBRI_ADMIN_EMAIL` | optional: `admin`'s e-mail address (default `admin@example.invalid`) |
| `QUARKUS_MAILER_PASSWORD` | the mail account's password |
| `COLIBRI_ETL_ENCRYPTION_PASSWORD` | **if projects will come from another installation: that installation's**, or their stored connection passwords can't be decrypted. Otherwise a new, long random one. Keep a copy apart from the backups. |
| `COLIBRI_OLAP_TRANSFER_PASSWORD` | only if this installation takes [copies](olap-copies.md) of OLAP databases: the password of the user at the source |
| `COMPOSE_PROFILES` | `public`: the free edition, with the OLAP server `olap`. Empty with a subscription ([`deployment.md` §10](deployment.md#10-subscription)) |
| `COLIBRI_EDITION` | `public`, or `subscription` |
| `COLIBRI_LICENCE_KEY` | only with a subscription: the installation's licence key |

Random values without characters that the shell or compose would read: `openssl rand -hex 24`. Keycloak reads
`KEYCLOAK_DB_PASSWORD` at every start, the others only at its first, when it imports the realm: later, change the
administrator's and `admin`'s passwords in Keycloak itself. `COLIBRI_OIDC_SECRET` is also what colibri sends, so a new
secret goes into the client's *Credentials* in Keycloak and into `.env` together.

**`/opt/colibri/application.properties`** holds the other settings; the compose file mounts it. For a new installation this is
enough:

```sh
cat > /opt/colibri/application.properties <<'EOF'
colibri.pg.host=db
colibri.scopes.enabled=etl,kjub
# no scheduled job or service until the installation goes live (server-setup.md, section 12)
colibri.etl.cron.enabled=false
# mail, if jobs send any
#quarkus.mailer.host=mail.example.com
#quarkus.mailer.from=colibri@example.com
#quarkus.mailer.username=colibri@example.com
EOF
```

Everything else has a default. [`deployment.md` §3.1](deployment.md#31-the-settings) lists the settings; what to know about them here:

- no Keycloak setting: colibri's built-in defaults are the bundled Keycloak (only with your own, §10.2);
- of the database only the host: port `5432`, the names `colibri`, `colibristore` and `colibridrill`, and the write
  connection (`colibri.pgw.*`) on the same server are built in;
- no OLAP setting (`colibri.olap.shared` is built in as `/opt/colibri/shared:/shared` since 2026-12-29): colibri uses the
  OLAP server `olap:7777` by default;
- **`colibri.etl.cron.enabled=false`** goes away again when the installation goes live (§12).

**Without the file:** every setting can be an environment variable instead ([`deployment.md` §3.4](deployment.md#34-environment-variables)).
Put `COLIBRI_PG_HOST: db` and the others under colibri's `environment:` in the compose file, and remove the mount of
`application.properties` there: Docker doesn't start the container when the file to mount is missing.

A file must be readable for the user colibri runs as ([`deployment.md` §4.6](deployment.md#46-the-user-colibri-runs-as)):
`chown root:10001 /opt/colibri/application.properties && chmod 640 /opt/colibri/application.properties`.

Don't set `colibri.system.migration`: an installation follows the list in the image
([`deployment.md` §5.2](deployment.md#52-migrations)).

Check the result with:

```sh
docker compose --project-directory /opt/colibri -f /opt/colibri/docker-compose.yml config --quiet
```

## 7. Other mounted files

The directories are described in [`deployment.md` §4](deployment.md#4-mounts). Take these from an existing installation
if you have one:

| Directory | Content |
|---|---|
| `config/` | the installation's further files, such as `s3.json`, `svg.properties`, a trust store (`deployment.md` §4.5) |
| `Ressourcen/Logos/` | the logos used by reports |


`etldata`, `backup`, `shared` and `flux-data` hold data: they come with the projects (§11) or a clone
([`deployment.md` §7](deployment.md#7-cloning-an-installation)).

## 8. nginx

The site forwards `/auth/` to Keycloak and everything else to colibri.

```sh
install -m 644 ~/setup/nginx/colibri /etc/nginx/sites-available/colibri
install -m 644 ~/setup/nginx/colibri-security-headers.conf /etc/nginx/snippets/
ln -sf /etc/nginx/sites-available/colibri /etc/nginx/sites-enabled/colibri
nginx -t && systemctl reload nginx
```

**nginx before 1.25.1** (`nginx -v`; Ubuntu 24.04 has 1.24) refuses the site with `unknown directive "http2"`. Change the copy to the
older form before the `install` above:

```sh
sed -i -e '/^[[:space:]]*http2 on;/d' -e 's/^\([[:space:]]*listen .*443 ssl\);/\1 http2;/' ~/setup/nginx/colibri
```

The site's header explains its choices. Check it: `curl -I http://DOMAIN/x` gives 301, `https://DOMAIN/` gives 502 until
colibri runs, and the headers `strict-transport-security`, `x-content-type-options` and `content-security-policy` are present.

**colibri in a frame of another site** is refused, and its session cookie isn't sent there. To allow it for a portal of yours,
change both: in the snippet `frame-ancestors 'self' https://portal.example.com`, and in the site `proxy_cookie_flags ~ secure
samesite=none;`.

**A proxy in front of this nginx** (a load balancer): nginx passes on the address it sees, which is then the proxy's. Set
`set_real_ip_from` and `real_ip_header X-Forwarded-For` for that proxy's address.

Keycloak's admin console is at `https://DOMAIN/auth/admin`. To reach it only from certain addresses, add a
`location ^~ /auth/admin/` with `allow`/`deny` and the same proxy lines as `/auth/`.

## 9. Start

Log in to the registry with the password on stdin, so that it stays out of the shell history:

```sh
docker login <registry> -u <user> --password-stdin
C="docker compose --project-directory /opt/colibri -f /opt/colibri/docker-compose.yml"
$C pull && $C up -d db olap keycloak      # db and olap healthy after a few seconds, keycloak after about a minute
$C up -d colibri
```

Then check:

```sh
docker logs colibri-colibri-1 2>&1 | grep -E "Listening on|ERROR"     # started, no errors
docker logs colibri-olap-1 2>&1 | grep -E "listening|ERROR"     # fluxolap listening on 0.0.0.0:7777, no errors
docker logs colibri-keycloak-1 2>&1 | grep -E "imported|ERROR"     # Realm 'colibri' imported, no errors
docker exec colibri-db-1 psql -U postgres -d colibri -Atc "select count(*) from colibrirole"     # 14 with all scopes, 9 with etl,kjub
docker exec colibri-db-1 psql -U postgres -d colibristore -Atc "select count(*) from pg_proc where proname in ('first','last')"     # 2
docker exec colibri-db-1 psql -U postgres -Atc "select datname, setconfig from pg_db_role_setting join pg_database on oid = setdatabase"     # xmloption=document on colibri
docker exec colibri-colibri-1 hostname     # HOSTNAME
```

These warnings are normal at the first start: Hibernate's "constraint … does not exist, skipping", "VertxTracer delegate
not set", a metrics gauge registered twice, and `colibri.flux.preload` naming databases that don't exist yet; in the
database's log Keycloak's `relation "migration_model" does not exist` and `relation "public.databasechangeloglock" does
not exist` (it looks for its tables before creating them).

## 10. Keycloak

### 10.1 The bundled Keycloak

Open `https://DOMAIN/` and log in as `admin` with `COLIBRI_ADMIN_PASSWORD`. Keycloak asks for a new password at once.
`admin` has `etladmin` and `viewadmin`, the administrator roles of ETL and KJUB; [`administration.md`](administration.md#1-roles)
lists the roles.

**Users** are added in Keycloak's admin console, `https://DOMAIN/auth/admin`, as `KEYCLOAK_ADMIN`, realm `colibri`
([`administration.md` §1.1](administration.md#11-users-in-the-bundled-keycloak)). Keycloak calls the administrator from
`.env` temporary and shows a warning until you create a permanent one: in the realm `master`, *Users*, *Add user*, a
password, and the realm role `admin`; then log in with it and delete the temporary one.

**Settings the realm brings:** the client `colibri` (PKCE S256, redirect URIs `https://DOMAIN/*`), *Revoke Refresh
Token* off ([`deployment.md` §5.1](deployment.md#51-keycloak)), sessions of 4 hours idle and 10 hours at most,
protection against password guessing, no self-registration and no "forgot password" (it needs mail from Keycloak,
which the realm doesn't set up: add it under *Realm settings*, *Email*, if you want it).

**MCP servers for AI clients** (optional, `colibri.mcp.enabled=true` in the configuration) need nothing more: the realm
has the public client `colibri-mcp` (PKCE, redirect URIs `http://localhost:*` and `http://127.0.0.1:*`), its users
have the role `offline_access` that Claude Code asks for, and the compose file tells MCP clients Keycloak's public
address. Check it:

```sh
curl -s https://DOMAIN/.well-known/oauth-protected-resource/mcp     # "authorization_servers":["https://DOMAIN/auth/realms/colibri"]
```

### 10.2 A Keycloak of your own

Leave out the service `keycloak` (and the entry in colibri's `depends_on`), the `KEYCLOAK_*` and `COLIBRI_ADMIN_*`
variables, `pginit/02-keycloak.sh`, and the `/auth/` location and `upstream keycloak` in the nginx site. Your realm
needs a confidential client with the roles of [`administration.md`](administration.md#1-roles) as client roles;
`keycloak/colibri-realm.json` is that realm, to import with the placeholders `${COLIBRI_URL}`, `${COLIBRI_OIDC_SECRET}`
and `${COLIBRI_ADMIN_PASSWORD}` replaced. Then, in colibri's configuration (§6):

- `quarkus.oidc.auth-server-url` and `quarkus.oidc.client-id` for the web login; the API takes the same unless
  `quarkus.oidc.api.auth-server-url` and `quarkus.oidc.api.client-id` say otherwise. Roles are read from the realm and
  from the client of the same id (`resource_access/<client>/roles`); with roles on another client, set
  `quarkus.oidc.roles.role-claim-path` and `quarkus.oidc.api.roles.role-claim-path`;
- the secret stays `COLIBRI_OIDC_SECRET` in `.env` (colibri sends it for both);
- the web login uses PKCE (S256): a client that doesn't require it accepts it as well.

The client must accept `https://DOMAIN/*` as a redirect URI and web origin. Check from outside:

```sh
curl -s -o /dev/null -w "%{redirect_url}" https://DOMAIN/ETL/home/home.xhtml
```

This must redirect to Keycloak with an `https://DOMAIN/…` redirect URI. An `http://` one means the proxy doesn't send
`X-Forwarded-Proto`. Then check that Keycloak accepts that redirect URI: the page at the redirect URL must not say
"Invalid parameter: redirect_uri".

```sh
curl -s "$(curl -s -o /dev/null -w '%{redirect_url}' https://DOMAIN/ETL/home/home.xhtml)" | grep -c "Invalid parameter"     # 0
```

In the realm, *Revoke Refresh Token* off, or *Refresh Token Max Reuse* above 0 ([`deployment.md` §5.1](deployment.md#51-keycloak)).

**MCP servers** with your own Keycloak: a second, public client in the same realm, e.g. `colibri-mcp`, standard flow
only, PKCE S256 required, redirect URIs `http://localhost:*` and `http://127.0.0.1:*`. Every user who logs in from
Claude Code needs the realm role `offline_access` (in a new realm's default roles): Claude Code always asks for the
scope `offline_access`, and without the role Keycloak refuses the token exchange ("Offline tokens not allowed for the
user or client") after the browser has already shown the login as successful, so the client just stays
unauthenticated. Check that the server tells clients where to log in:

```sh
curl -s https://DOMAIN/.well-known/oauth-protected-resource/mcp     # {"resource":"https://DOMAIN/mcp","authorization_servers":[…]}
```

The authorization server named there is `quarkus.oidc.api.auth-server-url`; where clients must reach Keycloak at
another address than colibri does, set `quarkus.oidc.mcp.resource-metadata.authorization-server`.

## 11. Projects and data

Projects move by project file:

- **By API:** `GET /api/etl/projects/<project>/backup` on the source, `PUT /api/etl/projects/<project>/backup` here. The user
  needs `etladmin`. Restore projects that others call through an external job first.
- **A file with several projects**, such as the project module's export of a selection: `PUT /api/etl/backups/projects`
  restores all of them under their own names, in the file's order, and answers with each one's result.
- **Files** that projects read by relative path go to `/opt/colibri/etldata`.
- **Test run:** `POST /api/etl/executions` with `{"project", "scope": "jobs", "name", "start": true, "wait": true,
  "timeout": 900}`, then `GET /api/etl/executions/<id>/log?limit=1000` for the warnings.
- **OLAP databases:** by a load, by backup and restore (`PUT /api/olap/databases/{name}/backup`), or as
  [copies](olap-copies.md) from another installation.
- **The samples** of the [quick start](quickstart.md#4-the-samples) (Climate, Hummingsun), if you want them here too:
  copy `resource/samples/` and `resource/admin/quickstart/load-samples.sh` from the checkout to `~/setup/samples/`,
  then run the loader once in colibri's image, on the installation's network:

  ```sh
  (set -a; . /opt/colibri/.env; set +a
  docker run --rm --network colibri_default -v ~/setup/samples:/opt/samples:ro -e KEYCLOAK_ADMIN -e KEYCLOAK_ADMIN_PASSWORD \
    --entrypoint bash IMAGE /opt/samples/load-samples.sh)     # "loaded" for each, a minute or two
  ```

  The parentheses matter: variables exported in your shell would win over later changes in `.env`.

## 12. Before going live

- **Backups:** install them as in [`deployment.md` §9.2](deployment.md#92-setting-it-up-on-a-new-server). The OLAP
  server's `flux-data` is consistent only after it saved: the VM backup takes it, the nightly OLAP zips are the
  reliable copy.
- **Scheduled jobs:** remove `colibri.etl.cron.enabled=false` and restart colibri.
- **VPN**, if projects reach systems behind one: either OpenVPN configurations in `vpn/`, or at VM level with `vpn/` left
  empty ([`deployment.md` §4.1](deployment.md#41-vpn-sources-in-remote-networks)).

## 13. Pitfalls

| Symptom | Cause, fix |
|---|---|
| ACME probe 404 right after the reload | the request hit the old worker: repeat |
| nginx: `unknown directive "http2"` | nginx older than 1.25.1: the older form of the line, §8 |
| PostgreSQL container restarting, "mkdir: cannot create directory '/var/lib/postgresql'" | `chown 999:999 /opt/colibri/pgdata` |
| health check "healthy" while PostgreSQL still initialises | check over TCP, not the socket, as the template does |
| OLAP actions fail with "Connection refused" or an unknown host `olap` | the `olap` container isn't running or healthy (`docker logs colibri-olap-1`), or colibri isn't on the `olap` network: compare with the template |
| the `olap` container keeps restarting, its log says it can't write to its data directory | `chown -R 10001:10001 /opt/colibri/flux-data`, then `docker compose up -d` |
| OLAP databases gone after the OLAP container was replaced | `FLUXOLAP_DATA_DIR` or the `flux-data` mount missing: without them the server keeps everything in memory only |
| the OLAP container answers 403 `host_not_allowed` | it is called by a name that `FLUXOLAP_ALLOWED_HOSTS` in the compose file doesn't list (the template: `olap`): add it there |
| colibri doesn't start, "waiting for keycloak", Keycloak's log: `password authentication failed for user "keycloak"` | `pginit/` runs only on an empty `pgdata`: on an existing one, create Keycloak's database by hand: `docker exec colibri-db-1 psql -U postgres -v pw="…" -c "create role keycloak login password :'pw'" -c "create database keycloak owner keycloak"`, with `KEYCLOAK_DB_PASSWORD` |
| login page says "Invalid parameter: redirect_uri" | the realm was imported with another `DOMAIN`: fix *Valid redirect URIs* and *Web origins* of the client `colibri` in the admin console (the realm file is read only at the first start) |
| login ends in an error page, colibri's log: "unauthorized_client" or "Invalid client credentials" | `COLIBRI_OIDC_SECRET` differs from the client's secret in Keycloak (changed in `.env` after the first start): set the same value in both |
| login ends in 401, colibri's log: "Missing parameter: code_challenge_method" | the Keycloak client requires PKCE and the configuration sets `quarkus.oidc.authentication.pkce-required=false`: remove it |
| every API call 403 with a valid token | the token's roles are on another client than `quarkus.oidc.api.client-id`: set `quarkus.oidc.api.roles.role-claim-path` (§10.2) |
| an MCP client can't log in: the metadata names `http://keycloak:8080/…` | the compose file's `QUARKUS_OIDC_MCP_RESOURCE_METADATA_AUTHORIZATION_SERVER` is missing (§10.1) |
| `colibristore` without `first` and `last` | it was created before colibri's first start: let colibri create it |
| `cd /opt/colibri/...: Permission denied` | the directory is `750 root`: use `sudo` or `--project-directory` |
| login redirects to `http://` | the proxy doesn't send `X-Forwarded-Proto` ([`deployment.md` §3.2](deployment.md#32-reverse-proxy)) |
| projects restored, connections fail on a password | `COLIBRI_ETL_ENCRYPTION_PASSWORD` differs from the source's |
| "File /opt/colibri/etldata/X.csv not found" with projects from an old (Tomcat) installation | the old installation kept its files in `etldata/files/`; copy them to `etldata/` |
| a query on a drill table fails with `relation "SALES.ORDERS" does not exist` | old installations upper-cased drill table names; they now keep the cube's case (`"Sales"."Orders"`): adjust the query |
| a Groovy function fails with "No signature of static method: plus for class: java.time.Year" | Groovy 5 imports `java.time.*`, so an input named `Year`, `Month`, `Duration` … means the class: rename the input |
