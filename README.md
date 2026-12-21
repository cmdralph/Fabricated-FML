# Fabricated-FML

A lightweight mod & translation layer enabling Forge & NeoForge mods and libraries to run on Fabric. The inverse of [Fabricated](https://github.com/cmdralph/Fabricated).

### ⚠️ Status
In early development and not yet usable. There is no release.

| | Minecraft | Mods |
|---|---|---|
| Modern | 26.1.2, 26.2, 26.3, 26.4.1 (beta) | NeoForge |
| Legacy | 1.20.1 | Forge 47 (not started) |

### Building
Needs macOS or Linux, Python 3.9 and Java 17 and 25. `scripts/build.sh 26.3` builds the jar for one version into
`neoforge/26.3/build/libs/`. The first build downloads Minecraft and NeoForge from their own servers.

How it works: [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md). License: [GPL-3.0](LICENSE), third-party code in [`NOTICE`](NOTICE).
