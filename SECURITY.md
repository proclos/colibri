# Security policy

## Reporting a vulnerability

Please report security problems privately through GitHub: on this repository's **Security** tab, choose **Report a
vulnerability**. Don't open a public issue or pull request for them.

A useful report has:

- the version (`GET /api/etl/status` shows `build` and `buildTime`);
- what an attacker needs: a login with which role (see the roles below), network access to which port, or nothing;
- the steps or a small proof of concept, and what it gives the attacker.

We answer within a week, agree with you on a date for the fix, and credit you in the release notes and the advisory
unless you would rather not be named.

## Supported versions

Fixes go into the latest release of 42.x (`42.<minor>.<patch>`, see the releases). Older minor releases get no fixes:
update to the latest one.

## What colibri trusts

Some things are colibri's purpose, not a vulnerability. Please read this before reporting.

- **ETL authors are trusted with the server.** The ETL roles `etlmanager` and `etladmin` change and run ETL projects:
  Groovy scripts, SQL, file, FTP and HTTP connections. That is code execution and file access on the server by design,
  as far as the user colibri runs as may. Give these roles only to people you would also give a login on the server, and
  run colibri as a user of its own (`COLIBRI_RUN_AS`, see `resource/doc/deployment.md`). A way to get one of these roles
  without being given it, or to act as `etlmanager` with less, *is* a vulnerability.
- **Users of KJUB and of the dashboards (all KJUB roles up to `viewmanager`) are not trusted this way.** Their formulas, filters and views must not run code,
  read files or reach other users' data beyond their access rules.
- **The OLAP server has no login of its own.** colibri connects to it over a network that only colibri can reach (the
  templates in `resource/admin` publish no port for it). Publishing its port gives full access to the cubes.
- **Administrators** (`etladmin`, `viewadmin`, the admins of the Keycloak realm) are trusted fully.

## Known issues accepted for now

- **PDF.js 3.11** is reported by scanners for CVE-2024-4367. colibri opens documents with `isEvalSupported: false`,
  which closes that hole; the update to a current PDF.js follows in a later release.

## How we check

Every push runs the tests, CodeQL and OSV-Scanner over the Maven dependencies; Dependabot proposes dependency updates.
This repository is published from a private one (see [CONTRIBUTING.md](CONTRIBUTING.md)), so a fix reaches it with the
next release.
