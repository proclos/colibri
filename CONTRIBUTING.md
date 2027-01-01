# Contributing to colibri

Thanks for your interest. Bug reports, questions and pull requests are welcome.

## How this repository is made

This repository is published from a private one. Each release is one commit here, written from that repository's
state at the release, so the history here holds releases, not individual changes. A pull request accepted here goes
into the private repository and reaches this one with the next release. It is credited in the release notes and in
[CONTRIBUTORS.md](CONTRIBUTORS.md).

## Reporting a bug

Open an issue with:

- the version (the System page shows it, or `GET /api/etl/status`: `build` and `buildTime`);
- what you did, what you expected, and what happened;
- the relevant lines of the log (`docker logs <container>`), without passwords or personal data.

Security problems: please don't open a public issue. Report them privately as [SECURITY.md](SECURITY.md) describes.

## Building and testing

[Building and running locally](resource/doc/development.md) describes the tools and the dev setup. In short:

```sh
git submodule update --init --recursive
mvn -B verify            # build and all tests
```

GitHub Actions runs the same on every pull request (`.github/workflows/ci.yml`).

## Pull requests

- **Keep a change focused:** one fix or one feature.
- **Add or update the tests** for what you change.
- **Update the documentation in the same pull request:**
  - the help in `resource/doc/kjub-help` or `resource/doc/etl-components` when a panel or a component changes;
  - the architecture document of the module when its structure changes (`resource/doc/README.md` lists them).
- **Write in plain English:** short sentences, and the words the user interface uses.
- **Licence:** your contribution is made under the licence of the file you change. That is the GPL v2 for colibri
  and the LGPL 2.1 or later or MIT/Apache-2.0 for the JOC modules (see [NOTICE](NOTICE)).

## Code style

Java 25, formatted with `eclipse-formatter.xml` (tabs, lines up to 240 columns). Keep `etlcore` and `etlcomponents` free of
Quarkus: they are plain Java. New features don't depend on a particular business domain: examples and tests use the
Hummingsun sample data (resource/samples/hummingsun) or made-up names.
