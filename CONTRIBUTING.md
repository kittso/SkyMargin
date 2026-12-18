# Building and testing SkyMargin

## Set up a development profile

1. Install JDK 25 and Python 3.9 or newer. Set `JAVA_HOME` if JDK 25 is not on your path.
2. In Modrinth App, launch Minecraft Java 26.2 at least once with Fabric Loader 0.19.5 and Fabric API 0.161.0+26.2, then close the game.
3. Run the commands below from the repository root. The build uses the local game libraries and a [pinned decompression library](THIRD_PARTY.md).

```sh
python3 tools/build.py test
python3 tools/build.py build
```

On Windows, use `py` in place of `python3` if needed. To use a different Modrinth data directory or Fabric API JAR, set `MODRINTH_HOME` or `FABRIC_API_JAR`. The Modrinth data directory should contain `meta` and `profiles`.

The compiled client and its SHA-256 file appear in `build/libs/`. The build checks the client metadata and compiled classes for references to game input or packet APIs that market analysis should never need.

## Checks

- `python3 tools/build.py test` runs the offline suites. They deliberately exercise missing preferences, bad data, HTTP 429 and connection failures. Expect warnings from those cases.
- `python3 tools/build.py preview capital` runs additional pricing and ledger checks. An optional directory containing public `items.json` and `bazaar.json` snapshots enables allocation checks against a market snapshot.
- `python3 tools/smoke.py` launches a temporary Minecraft Demo client with Fabric API, SkyMargin and a test-only UI harness. Screenshots and logs go under `.local/smoke-*/`. Use `pack` only with a trusted test profile. That option copies and runs its other mod JARs.
- `python3 tools/build.py live` reads current public Bazaar data. `python3 tools/smoke.py pack world auctions research calendar portfolio` also contacts market history services and can take several minutes. Neither requires a Hypixel login.
- `python3 tools/release.py` runs the offline tests and packages the JAR, bilingual sharing ZIP, source archive and SHA-256 checksums in `release/`. It does not install, publish or upload anything.

The game client code lives in `src/main/`. UI test gestures belong only in `src/smoke/`. Keep trading manual. The mod should never request account credentials, enter data in server menus or send commands to a game server.

## Reporting a problem

[Open an issue](https://github.com/kittso/SkyMargin/issues) with the mod version, Minecraft and Fabric versions, operating system, the screen you were using and steps to reproduce the problem. A cropped screenshot or a short, redacted error message is helpful. Keep account details, tokens, local file paths, private chats and ledger files out of public reports.
