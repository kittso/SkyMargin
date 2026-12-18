# SkyMargin sources and notices

SkyMargin is a community-made client mod. Hypixel, Mojang and Microsoft have no affiliation with this project and have not endorsed it.

## Data providers

| Provider | Data used |
| --- | --- |
| [Hypixel Public API](https://api.hypixel.net/) | Bazaar order books, active auctions, ended auction samples, item definitions, elections, announcements and Fire Sales. The mod uses public endpoints. [API policy](https://developer.hypixel.net/policies) |
| [Data by SkyAH](https://skyah.net/) | Auction and Bazaar reference prices, history and available archive files. [API](https://skyah.net/api) |
| [Skytrack](https://skytrack.twango.dev/docs) | Bazaar price history by item. |

The mod loads market data on demand. The repository contains screenshots and test fixtures. It does not redistribute daily market archives or player profiles.

## Bundled data and libraries

| Component | Use and license |
| --- | --- |
| [NotEnoughUpdates item repository](https://github.com/NotEnoughUpdates/NotEnoughUpdates-REPO/tree/c004fd64c70529e87e2fd8d2a1724fe4f765f2be) | Selected item and recipe relationships in the offline guide. [MIT notice](src/main/resources/META-INF/licenses/neu-repo.txt). |
| [zstd-jni 1.6.0-2](https://repo.maven.apache.org/maven2/com/github/luben/zstd-jni/1.6.0-2/) | Native decompression of compressed market history files. The build verifies the upstream JAR before adding Fabric metadata to the nested copy. [BSD 2-Clause notice](src/main/resources/META-INF/licenses/zstd-jni.txt). |
| [Zstandard](https://github.com/facebook/zstd) | Compression library included in zstd-jni. [BSD notice](src/main/resources/META-INF/licenses/zstd.txt). |

The JAR carries these notices under `META-INF/licenses/`. The vendored zstd-jni binary has SHA-256 `871954b8a6e9382a7163f2c54ea1d05996942440b3899a3cbb6c972506d7c570`.

Players install [Minecraft Java Edition](https://www.minecraft.net/), [Fabric Loader](https://fabricmc.net/) and [Fabric API](https://modrinth.com/mod/fabric-api) separately. SkyMargin uses original artwork for its icon, header and sharing preview. The screenshots show SkyMargin running inside the game.
