![SkyMargin for Hypixel SkyBlock — Bazaar and Auction House tracker](docs/skymargin.png)

<p align="center">
  <a href="https://github.com/kittso/SkyMargin/releases/latest"><img src="https://img.shields.io/github/v/release/kittso/SkyMargin?label=release&amp;labelColor=142338&amp;color=60f4c6" alt="Latest SkyMargin release"></a>
  <a href="https://github.com/kittso/SkyMargin/releases"><img src="https://img.shields.io/github/downloads/kittso/SkyMargin/total?label=asset%20downloads&amp;labelColor=142338&amp;color=9ad0ff" alt="Total downloads of all release assets"></a>
  <a href="https://github.com/kittso/SkyMargin/stargazers"><img src="https://img.shields.io/github/stars/kittso/SkyMargin?style=flat&amp;label=stars&amp;labelColor=142338&amp;color=ffda72" alt="GitHub stars"></a>
</p>

<p align="center">
  <a href="https://github.com/kittso/SkyMargin/releases/download/v1.5.0/skymargin-1.5.0-mc26.2.jar"><img src="docs/download.png" width="204" height="42" alt="Download SkyMargin 1.5.0 JAR"></a>
</p>
<p align="center">
  Minecraft Java 26.2 &nbsp; · &nbsp; Fabric &nbsp; · &nbsp; Client only<br>
  <a href="#install">Install</a> &nbsp; · &nbsp; <a href="README.zh-HK.md">繁體中文（廣東話）</a> &nbsp; · &nbsp; <a href="https://github.com/kittso/SkyMargin/releases/latest">Releases &amp; checksums</a> &nbsp; · &nbsp; <a href="https://github.com/kittso/SkyMargin/issues">Report an issue</a>
</p>

**Would you risk 2.81M coins on six Figstones?** SkyMargin shows what you could earn if both orders fill and what you could lose if you sell immediately. Press **J** in Hypixel SkyBlock to compare Bazaar flips, Auction House sales and price history.

[![Watch the 24-second SkyMargin demo. The same Figstone flip could gain 482,337 coins or lose 35,099. Also shows price history and Fishing Festival drops.](docs/skymargin-demo.gif)](docs/demo.md)

<details>
<summary><strong>▶ Watch here · 24 seconds</strong></summary>

https://github.com/user-attachments/assets/d8a26574-ee5e-4ae9-98ad-51902a52c529

</details>

**No API key required. You make every trade yourself.** SkyMargin reads public market data. It never clicks Bazaar menus, enters prices, or sends trading commands.

<details>
<summary>See the full Bazaar screenshot and the math behind the demo</summary>

![Bazaar results sorted by estimated coins per hour, with a six-item Figstone trade selected](docs/bazaar-en.png)

The **Figstone** trade shown here required about **2.81M** coins for six units. The estimated profit was **482,337** coins if both orders filled. Selling straight back into the visible bids would have lost **35,099** coins. Check **Exit now** before trusting a large spread.

</details>

## Install

1. Close the game. Choose a **Minecraft Java 26.2** profile with [Fabric Loader](https://fabricmc.net/use/installer/) **0.19.5 or newer** and Java **25**.
2. Install [Fabric API](https://modrinth.com/mod/fabric-api) for **26.2** in that profile. SkyMargin requires **0.161.0** or newer.
3. [Download the SkyMargin JAR](https://github.com/kittso/SkyMargin/releases/download/v1.5.0/skymargin-1.5.0-mc26.2.jar). Move any older SkyMargin JAR out of the profile’s `mods` folder, then place this JAR there. Keep one copy enabled.
4. Launch Minecraft, join a world and press **J** or type `/skymargin`. If J is already in use, search for **SkyMargin** in Controls.

The first launch follows your Minecraft language. Chinese clients start in Traditional Chinese. Other clients start in English. Use **繁** or **EN** in the top bar to switch. Existing preferences stay in place.

## Find a trade

| Open | What to check |
| --- | --- |
| **Bazaar** | Set a budget such as `2.5m`. Sort by projected coins per hour, profit per batch or ROI. Check the tax, order depth and effect of a 2% price drop. |
| **Auction BIN** | Compare like-for-like Buy It Now listings with sampled sales and relisting fees. **Ask only** flags a listing with no matching sale in the sample. |
| **Flips** | Look for repeated purchases and resales of the same identifiable item. An active relist is still an asking price. |
| **Charts** | See gainers and losers, switch between lines and candles, and inspect 24-hour, 7-day or 30-day price history where available. |
| **Events** | Check local start times, set reminders and explore related drops, ingredients and uses. Compare prices around past events. |
| **Craft** | Compare crafting, forging and NPC resale costs with current quotes. Check unlocks and material prices before starting. |
| **Funds** | Split a budget across items, reserve coins, record purchases and sales, and review realized profit. The ledger stays on your computer. |

## Does an event really help?

Search **Purple Candy** under **Events**. Choose a Spooky Festival and compare the time windows. In the example below, buying before the event and selling at the opening produced **no gains in five comparisons**. The median return after tax was **−11.6%**. Select a marker on the chart to inspect the event.

| Price history | Spooky Festival |
| :---: | :---: |
| [![Purple Candy with event markers and the gainers list](docs/price-history-en.png)](docs/price-history-en.png) | [![Historical returns for Purple Candy around Spooky Festival](docs/events-en.png)](docs/events-en.png) |

<details>
<summary><strong>More screenshots</strong> — Auction House, Fishing Festival, crafting and funds</summary>

| Auction House | Fishing Festival |
| :---: | :---: |
| ![Comparable BIN listings](docs/auction-en.png) | ![Fishing Festival drops and uses](docs/fishing-en.png) |
| **Crafting** | **Budget allocation** |
| ![Crafting costs and net profit](docs/crafting-en.png) | ![Budget allocation and downside estimates](docs/funds-en.png) |

</details>

## Reading the estimates

- Bazaar calculations start one tick above the best bid and one tick below the best ask. The time estimate assumes a share of weekly market volume. Competition, partial fills and changes in price can make an order much slower.
- Auction scans read pages in sequence. Check the age of the oldest page. A listing may already have sold, and item upgrades can affect value.
- The event view compares past windows. A marker shows timing alone. A price change may have several causes. Screenshots show past quotes and example balances.
- **Funds → Log buy** records a purchase you already made. The ledger uses the trades you log. It does not read your purse or sync your game account.

## Data and privacy

Market quotes, items and events come from the [Hypixel Public API](https://api.hypixel.net/). History and sale samples use [Data by SkyAH](https://skyah.net/api) and [Skytrack](https://skytrack.twango.dev/docs). For the offline item guide and bundled libraries, see [sources and notices](THIRD_PARTY.md).

The mod starts requesting data when you open its screens. Background refresh is off by default. Data providers see normal request information such as your IP address and requested item IDs or dates. SkyMargin never sends your ledger, Minecraft session token or player name to these providers.

<details>
<summary>Local files and troubleshooting</summary>

- `config/skymargin.json` stores settings, favorites and reminders.
- `config/skymargin-capital.json` stores the manual ledger. Back it up before changing profiles.
- `config/skymargin-history/` caches market history. Close the game before clearing it.
- Empty results can mean quotes are stale, a provider is unavailable, or your budget and filters exclude every item. Check the status bar and allow time for the first auction scan.
- To uninstall, close Minecraft and remove the SkyMargin JAR. Your settings and ledger are separate files.

</details>

## Support SkyMargin

If SkyMargin helped you spot a risky flip, click **⭐ Star** at the top of this page. If a number looks wrong, [report the item and the time you checked it](https://github.com/kittso/SkyMargin/issues).

<details>
<summary>GitHub star history</summary>

[![GitHub stars over time for SkyMargin](https://api.star-history.com/svg?repos=kittso/SkyMargin&type=Date)](https://www.star-history.com/#kittso/SkyMargin&Date)

</details>

[Build and test from source](CONTRIBUTING.md) · [Fabric installation guide](https://docs.fabricmc.net/players/installing-mods) · [Hypixel modification rules](https://support.hypixel.net/hc/en-us/articles/6472550754962-Hypixel-Allowed-Modifications)

**SkyMargin is an unofficial fan project.** Hypixel has no affiliation with SkyMargin and has not endorsed it. This is an unofficial Minecraft mod, unaffiliated with Mojang or Microsoft. Use third-party mods at your own risk.
