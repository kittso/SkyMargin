![SkyMargin 市集、拍賣同價格走勢](docs/skymargin.png)

# SkyMargin 1.5.0 廣東話指南

<p align="center">
  <a href="https://github.com/kittso/SkyMargin/releases/latest"><img src="https://img.shields.io/github/v/release/kittso/SkyMargin?label=release&amp;labelColor=142338&amp;color=60f4c6" alt="SkyMargin 最新版本"></a>
  <a href="https://github.com/kittso/SkyMargin/releases"><img src="https://img.shields.io/github/downloads/kittso/SkyMargin/total?label=asset%20downloads&amp;labelColor=142338&amp;color=9ad0ff" alt="所有發佈檔案嘅下載總次數"></a>
  <a href="https://github.com/kittso/SkyMargin/stargazers"><img src="https://img.shields.io/github/stars/kittso/SkyMargin?style=flat&amp;label=stars&amp;labelColor=142338&amp;color=ffda72" alt="GitHub 星數"></a>
</p>

<p align="center">
  <a href="https://github.com/kittso/SkyMargin/releases/download/v1.5.0/skymargin-1.5.0-mc26.2.jar"><img src="docs/download.png" width="204" height="42" alt="下載 SkyMargin 1.5.0 JAR"></a>
</p>
<p align="center">
  Minecraft Java 26.2 &nbsp; · &nbsp; Fabric &nbsp; · &nbsp; 客戶端模組<br>
  <a href="https://github.com/kittso/SkyMargin/releases/latest">安裝步驟同分享包</a> &nbsp; · &nbsp; <a href="README.md">English</a> &nbsp; · &nbsp; <a href="https://github.com/kittso/SkyMargin/issues">回報問題</a>
</p>

**你會唔會用 281 萬買 6 粒 Figstone？** 片中嘅報價，買單同賣單都成交就估計賺 **482,337**，買完即刻賣就會蝕 **35,099**。撳 **J** 開 SkyMargin，落單前睇清楚兩個數。

[![睇 24 秒示範，對比掛單同即賣嘅損益，再睇七日價格走勢同釣魚節掉落物品](docs/skymargin-demo.gif)](docs/demo.md)

<details>
<summary><strong>▶ 喺呢度睇 24 秒示範（英文旁白同字幕）</strong></summary>

https://github.com/user-attachments/assets/d8a26574-ee5e-4ae9-98ad-51902a52c529

</details>

**1.5.0 所有買賣由你手動完成。** 更新前先退出遊戲，將舊版 SkyMargin JAR 移出 `mods`，再放入新檔。理財頁嘅「記買入」只會記低已完成嘅交易，唔會開啟 Bazaar 或者動用遊戲幣。你原有嘅設定同帳簿可以繼續用。

Minecraft Java **26.2** 用嘅 Fabric 客戶端 mod。入到世界按 **J**，就可以比較 Bazaar 掛單同 Auction House 一口價（BIN）嘅扣費後回報、研究其他人轉售過咩、睇價格走勢、查活動物品同配方，再用本機帳簿分配本金。首次啟動會跟 Minecraft 語言，中文客戶端用繁體中文，其他用英文。右上角撳「繁」或「EN」可以切換。物品名保留英文。全程免 API key，落單同買賣由你自己操作。

## 先揀玩法

| 想做咩 | 入去邊度 | 最值得先睇 |
| --- | --- | --- |
| 用現有本金搵幾樣貨同時做 | **投資理財 → 分配** | 成本上限、售價跌 2% 後嘅利潤、即賣會蝕幾多 |
| 搵活動物品 | **活動日曆 → 物品圖鑑** | 來源、活動用途、材料、成品同市場 |
| 想整嘢賣 | **製作工坊** | 即賣淨利、所需解鎖、材料貴 2% 時會點 |
| 已經買咗貨 | **投資理財 → 持倉** | 扣費後回本價、目標價、賣出 / 估值 |
| 想知道自己炒邊樣最賺 | **投資理財 → 實績** | 每件貨嘅淨利、回報率、勝率同平均持貨時間 |
| 搵最近升得快嘅物品 | **價格走勢** | 升幅、成交量、買賣差價、同期活動同公告 |
| 睇其他人轉售過咩 | **玩家轉售** | 配對可信程度、已售定重新放盤 |

## 活動物品圖鑑

喺活動日曆打開 **物品圖鑑** 或者活動詳情嘅 **圖鑑**。撳上面活動名，就算該活動暫時冇開放都可以睇返物品。左上可搜尋物品、ID、來源同相關名稱，旁邊可切換產出、活動用品、兌換、製成品、材料同其他關聯。左邊「所有市場」可按 Bazaar、AH 或其他篩選。細畫面撳一行睇詳情。

1. **活動關係** 列明邊隻怪掉落、邊個 NPC 兌換、活動用途或者用嚟做咩。一件貨可以有幾個角色。物品可能仲有其他來源，活動用品亦可能要特定稀有度、裝備套裝、技能或市長加成先有效。
2. **點樣取得** 列出有收錄嘅合成、鍛造、商店或 Kat 升級資料。材料齊價先會顯示即買總成本。Kat 另外需要原有寵物。**用嚟製作** 顯示用量、產量同下游成品。撳有 `>` 嘅一行逐層追落去，Esc 返回上一件。
3. 可交易物品可以開 **價格走勢** 或 **記買入**。**查工坊** 會搵有完整 Bazaar 報價嘅相關配方。有對應日程嘅物品可撳 **活動分析** 睇前後價格，會優先保留你原本揀嘅場次。資料不足時唔會自行推算下一場。
4. Bazaar 參考價用目前最低即買價。AH 用 [SkyAH](https://skyah.net/api) 最近 24 小時成交中位數，可能混合不同強化、寵物稀有度同等級。缺價顯示 `--`。綁定物品同活動點數唔當可賣出嘅資產。

例如打開 [Fishing Festival](https://hypixelskyblock.minecraft.wiki/w/Fishing_Festival) 再揀 **Great White Shark Tooth**，可以由 Great White Shark 掉落資料追到 Great White Tooth Meal，再睇要幾多牙同 Enchanted Bone。Shark Bait、Shark Scale 裝備同 Megalodon Pet 亦有列出用途。

![釣魚節物品圖鑑](docs/fishing-guide.png)

![追查 Great White Tooth Meal 材料同成本](docs/recipe.png)

圖鑑內置 **17 類活動、860 組活動與物品關聯、2,980 筆製作或兌換關係**。釣魚節收錄 44 件。活動之間有共用物品，另外可由 Fire Sale 場次查當期物品。資料來自 [Hypixel 物品資料](https://api.hypixel.net/v2/resources/skyblock/items)、[NEU 物品庫固定版本](https://github.com/NotEnoughUpdates/NotEnoughUpdates-REPO/tree/c004fd64c70529e87e2fd8d2a1724fe4f765f2be) 同逐項整理嘅活動規則。圖鑑涵蓋已核對嘅來源同用途，未必包括所有條件掉落、通用工具、特殊配方或新改動。市場報價會更新，內置關係跟 mod 版本更新。

| 圖鑑分類 | 物品數 | 圖鑑分類 | 物品數 |
| --- | ---: | --- | ---: |
| Fishing Festival | 44 | Spooky Festival | 70 |
| Spooky Fishing | 49 | Season of Jerry | 53 |
| Winter Island | 89 | New Year Celebration | 2 |
| Traveling Zoo | 17 | Hoppity's Hunt | 12 |
| Harvest Feast | 100 | Grand Feast | 111 |
| Mining Fiesta | 47 | Mythological Ritual | 105 |
| Stock Exchange | 11 | Carnival | 12 |
| A Time for Giving | 6 | Jacob's Farming Contest | 97 |
| Dark Auction | 35 | Fire Sale | 按當期場次 |

![可切換活動分類，右邊數字係收錄物品數量](docs/event-index.png)

## 製作工坊

- **合成** 可試 1、10、64 份。按整批列出材料成本、出售總額、稅、淨利同回報率。點材料可開圖表。**鍛造** 用一個爐位一次配方，按每爐位每小時估算排序，已計基本鍛造時間同操作時間，未計個人加速。
- 配方要求材料同成品都有可用 Bazaar 盤口。材料按最低可買入價逐層買夠數，明列嘅 coins 成本亦計入。即賣按最高買盤逐層賣出，掛賣單用最低即買價減 0.1。只用最佳價 2% 範圍內嘅已見盤量，材料缺價、買唔夠或超出可用本金就略過。[Bazaar 交易方式](https://hypixelskyblock.minecraft.wiki/w/Bazaar)
- **NPC** 比較由 Bazaar 即買或掛買單後交畀 NPC 嘅差價。掛買單按最高買單加 0.1。NPC 單價讀自官方物品資料嘅 `npc_sell_price`，向下取至 0.1，不計 Bazaar 賣出稅。每批 NPC 收入最多按 5 億作篩選上限，無法知道你今日仲有幾多限額。實際價錢、交易資格同上限以遊戲為準。[Bazaar 轉售 NPC 說明](https://hypixelskyblock.minecraft.wiki/w/Tutorial:NPC_Flipping)
- 預設只顯示正回報且 ROI 不超過 200% 嘅結果。掛單亦會按設定嘅時間上限篩選，鍛造時間額外計算。NPC 掛買單會排除賣盤高過買盤 45% 以上嘅項目。切去「全部」會包括慢單、異常回報或虧損，仍然要求可用報價同足夠本金。
- **成本 +2% / 售價 -2%** 係一次壓力測試，NPC 收購價保持不變。估值按快照計算，成交、解鎖條件、實際費用同製作完嘅行情都要再核對。**記入成本** 用整批成品總成本開倉，已入帳嘅材料唔好重複計入。

![工坊即買材料及即賣淨利](docs/workshop.png)

![鍛造每爐位回報](docs/forge.png)

## 投資理財

**第一次用** 可先去「分配」試算。未有任何流水時會按設定本金模擬，錢包實際餘額唔會自動匯入。開始記帳先用 **入金** 記低你真係撥出嚟做買賣嘅 coins。入金、出金、買入、賣出、估值全部只改本機數字。

### 分配本金

預設保留 20% 現金，同一物品成本最多佔本金 20%，一輪最多 5 種貨。總覽下面可以按掣改比例、數量、目標回報同虧損提示線。設定頁嘅「本金」亦係每輪最高開支。

- 帳面本金 = 現金 + 未賣出嘅成本。現金儲備按帳面本金計。可用額取「扣除儲備嘅現金」同「設定本金」較低者，最低為 0。同一物品嘅現有持倉成本會扣減可加倉空間。工坊用相同可用額，每個配方獨立試算。
- 分配頁只比較 Bazaar 買單再掛賣單。兩邊近價至少各 3 張單、近七日買賣流量各至少 7,000 件，最佳賣價不高於最佳買價 25% 以上。套用時間、成交份額、稅、盤量同金額限制。
- **穩健** 要求賣價再跌 2% 仍有淨利，按此情境每分鐘淨利排序。**一般** 按原價嘅每分鐘估計淨利排序。逐件扣本金，剩餘不足一批就縮細數量。呢個係一組可以同時負擔嘅候選方案，唔代表所有訂單都排得到、已預留資金或者一定係最佳組合。未成交嘅委託、其他用途嘅現金同遊戲剩餘訂單位要自己扣起。
- 落單前一定睇埋「即賣盈虧」。即使試算有賺，即刻套現都有可能蝕。價格被操控或市場突變時，損失可以超過顯示嘅壓力情境。

![資金分配示例，實際盤口配合模擬帳簿](docs/allocation.png)

### 買入、出貨同對帳

1. 市場機會、工坊、圖鑑同分配頁可預填資料，亦可直接用 **記買入** 輸入物品 ID。物品要對返實際市場，支援 `k`、`m`、`b`、`t` 同最細 0.1 coin。核對數量、單價或整批總額、額外費用，再按「核對記錄」同「確認記帳」。按 Esc 可以退出核對。
2. **持倉** 逐批計。Bazaar 可分批賣，按數量分攤買入成本同費用，餘數留畀未賣嘅部分。賣出費用留空會按設定估算。已知實際費用就填返總額，賣畀免稅 NPC 請填 `0`。BIN 只記整批，輸入整數總價。BIN 費用包括上架、時間預留同領取稅，要按遊戲實際數字修正。
3. **回本價 / 目標價** 係以現有成本同稅費計嘅最低售價。Bazaar 係每件，BIN 係整批。Bazaar 估值會先合併同一 ID 全部批次，按可見買盤逐層試算，再分攤到各批。合計超過 71,680 件、報價過期或買盤不足都會暫停估值。BIN 因屬性差別大，用 **手動估值** 輸入整批參考賣價，有效 24 小時。
4. **總覽** 嘅浮動盈虧只計有估值嘅批次，有任何缺價就唔顯示完整估計總資產。帳面已實現盈虧只計已記錄賣出嘅扣費結果，唔包括入金、出金或手動估值。24 小時、7 日、30 日同累計曲線按本機記帳時間計。賺錢交易比例按每一筆賣出計，包括分批出貨。
5. **BZ 提示** 預設關閉。喺持倉開啟後，按收到嘅有效新報價檢查目標回報或虧損線，預設 +10% 同 -5%。自動稅率未確認、手動 BIN 估值或整批欠盤量都唔會觸發。連續處於同區間唔會重複提示，同一批同一方向有 30 分鐘冷卻。離開世界會清除提示狀態。關面板後想繼續收報價，要另行開啟設定中嘅背景更新。提示唔會落單或止蝕。
6. **流水** 顯示逐筆現金變動、實際盈虧同結餘。只可以連按兩次撤銷最新一筆。帳簿上限為 20,000 筆，金額上限 5 萬億 coins。設定檔內所有遊戲角色共用一份手動帳簿，避免混合唔同島或角色嘅資金。

### 查看自己嘅實績

揀 **實績**，可切換近 7 日、30 日或全部交易，按淨利或回報率排序。只按賣出時間計，早過篩選時段買入嘅貨一樣會帶返原本成本。Bazaar 同 BIN 各自按物品 ID 合計，BIN 同 ID 會混合不同稀有度同升級。回報率用總淨利除以已賣部分總成本。勝率指有淨利嘅賣出筆數比例，平均持貨時間按每次賣出嘅手動記帳時間計。分批賣出會有多筆。報表只反映你輸入嘅數字。

![按自己已經賣出嘅物品比較淨利同持貨時間](docs/results.png)

![本機帳簿範例，所有記錄均為 Demo 模擬交易](docs/portfolio.png)

![持倉成本、扣費回本價同目標價](docs/positions.png)

**對帳例子** 喺獨立 Demo 記錄入金 20m，用 37,000 買入 64 件 Enchanted Shark Fin，再以 41,000 賣出其中 24 件。按 1.25% 稅率，收入 984,000，扣稅 12,300 同成本 888,000，已實現淨利 83,700。剩低 40 件成本 1,480,000，現金 18,603,700。呢啲係測試輸入，唔代表遊戲實際成交。

帳簿只會寫去當前 profile 嘅 `config/skymargin-capital.json`，每次更改會保留上一版 `.bak`。帳簿內容唔會上傳。若原檔損壞，會嘗試唯讀開啟備份，拒絕直接覆蓋。還原前先退出遊戲並另外備份兩個檔案，核對後先用有效版本取代原檔。若另一個遊戲實例改過帳簿，要重新開遊戲載入。

## 活動日曆

開 **J → 活動日曆**，撳一場活動，例如 **Fishing Festival**。時間跟電腦時區，香港用戶睇到香港時間。左邊可以用活動名、英文物品名或 ID 搜尋，右邊用箭嘴或者滾輪轉物品。細畫面按活動先入詳情。

- **未來 7 日** 包括進行中嘅活動，按下一個開始或結束時間排。已確認有釣魚節時會優先揀中最近一場。**每小時** 列出未來 24 小時嘅 Jacob 比賽同 Dark Auction。**回顧** 顯示最近 30 日，搜尋 Jacob 或 Dark 可睇埋每小時活動。
- **比較** 會逐款載入同場相關 Bazaar 物品，按你揀嘅時段同稅率比較，最多七款。按扣稅後回報中位數排序，保留蝕錢樣本。撳一行睇返確切時間、現價入貨成本同打和賣價。物品清單按活動掉落、用途同相關裝備揀選，唔代表一定會受影響。
- **提醒 10m** 只適用於所選場次，開場同完場前 10 分鐘各有一次遊戲內提示。時間點類活動只提示開始。買入、賣出時間右邊嘅 **提醒** 會分開記低嗰款物品，喺該段時間開始前 10 分鐘提示你核價。再撳一次就取消。預設全部關閉，唔需要開啟背景掃描。只喺遊戲世界內顯示，唔會喚醒已關閉嘅遊戲，錯過咗嘅時間唔會補發。
- **走勢** 會打開該物品價格圖。圖頂金色條係相關活動，紫色條係 [Hypixel 更新公告](https://api.hypixel.net/v2/skyblock/news) 嘅日期。移到色條可見詳情，撳一下可以對照該物品。每小時活動只喺 24h 圖顯示。AH 只比較開場前後各 6 小時嘅每小時成交中位價，唔會將不同強化嘅貨當成可以同價轉售。
- **公告** 有更新原文連結同 [Fire Sales](https://api.hypixel.net/v2/skyblock/firesales)。更新只有日期，會略過本地公告當日，比較之前同之後各 24 小時嘅中位價。預設對照物品可切換，亦可以喺任何物品圖上撳紫色條。較舊公告或未完結嘅時段可能冇資料。同期升跌可能有其他原因，未公佈嘅更新無法預測。

![釣魚節時間、稅後試算同打和價](docs/events.png)

### 揀買賣時段

| 時段 | 觀察買入價 | 觀察賣出價 |
| --- | --- | --- |
| 開場前 | 開場前 90 至 60 分鐘 | 開場前最後 30 分鐘 |
| 開場時 | 開場前 60 至 30 分鐘 | 開場後頭 30 分鐘 |
| 完場後 | 完場後頭 30 分鐘 | 完場後 120 至 150 分鐘 |
| 到下場前 | 完場後頭 30 分鐘 | 下一場之前 60 至 30 分鐘，兩場相隔要有 2 小時至 7 日，亦要已確認下場時間 |

Jacob 比賽每小時一次，只比較開場前 30 至 10 分鐘同場內 20 分鐘。其他有指定場次嘅活動按上表。各時段開始時計入，結束嗰刻唔計。

1. 試算只用過去 30 日內最多 30 次同類活動，唔會偷睇所選入貨時間之後嘅報價。每段至少要有預期抽樣數一半，頭尾相距至少覆蓋該段三分一。兩段齊料先計一次，少過 3 次唔會標示正面結果。
2. **即買即賣** 用買入時段即買價中位數入貨，賣出時段即賣價中位數出貨。**掛單試算** 用當時最高買單加 0.1 同最低賣單減 0.1，假設兩張單都排到。兩者都按目前設定嘅賣出稅率重算每件回報。唔包括滑價、排隊、部分成交或者實際持貨成本。
3. 「即買升跌」比較兩段即買中位價，未扣費。「淨回報」計每次扣稅後盈虧除以買價，再取中位數。即使即買價升咗，出貨時嘅買盤都可能令你蝕錢。打和價按而家入貨價同稅率計到最接近嘅上方 0.1 coin，持貨時要用自己實際成本覆核。
4. 至少六成觀察有淨利、六成即買價上升，兩者中位數都正數，先會再檢查報價、成交量、價差、本金同稅率。買入期之前或期間，現價要低過歷史賣價中位數扣稅後嘅金額。呢啲條件係篩選參考，並無保證賺錢。AH、公告同未確認場次唔會出買賣訊號。

![釣魚節同場物品回報比較](docs/event-comparison.png)

### 實測例子

2026 年 12 月 14 日香港時間 18 時半左右，[官方市長資料](https://api.hypixel.net/v2/resources/skyblock/election) 顯示 Marina 有 Fishing Festival 技能。當時下一場係 12 月 15 日 03:35 至 04:35。下表用 [Great White Shark Tooth 歷史報價](https://skytrack.twango.dev/data/items/great-white-shark-tooth.json) 比較過往已完成嘅場次，按即買即賣、稅率 1.25% 試算。呢組數字只係當時嘅例子。

| 觀察時段 | 有賺次數 | 即買價變化中位數 | 扣稅後回報中位數 |
| --- | ---: | ---: | ---: |
| 開場前 | 0 / 8 | +0.65% | −10.22% |
| 開場時 | 0 / 8 | −0.09% | −9.67% |
| 完場後 | 0 / 7 | +1.66% | −3.18% |
| 到下場前 | 2 / 7 | +10.90% | −2.44% |

例如揀「到下場前」，觀察入貨嘅時間係 04:35–05:05，出貨係同日 12:55–13:25。即買價升咗，賣貨時真正可以即刻接到嘅買單仍然可能好低。呢個例子會顯示「觀望」。最後一場完結冇幾耐，部分出貨時段仲未完，所以後兩行只計到七次。所有截圖只反映測試當刻嘅市場。

![同一款貨嘅活動同更新日期標記](docs/event-chart.png)

![用指定物品對照更新公告前後價格](docs/event-news.png)

### 時間同資料範圍

固定活動按 [SkyBlock 時間](https://hypixelskyblock.minecraft.wiki/w/Time_Systems) 同 [活動日程](https://hypixelskyblock.minecraft.wiki/w/Events) 推算，包括 Spooky Festival、Season of Jerry、冬季島、新年、動物園、Hoppity's Hunt、Harvest Feast 同市長投票。每個遊戲日 20 分鐘，一個月 31 日，一年現實時間 124 小時。

市長活動用 [官方當選市長同部長技能](https://api.hypixel.net/v2/resources/skyblock/election) 核對。Marina 有對應技能先列出每月頭一小時嘅 [Fishing Festival](https://hypixelskyblock.minecraft.wiki/w/Fishing_Festival)。Cole 嘅 [Mining Fiesta](https://hypixelskyblock.minecraft.wiki/w/Mining_Fiesta) 按整個任期計。其他技能包括 Mythological Ritual、Grand Feast、Carnival、Stock Exchange 任期同 Derpy 四倍稅。Stock Exchange 只標示技能生效期，冇列個別拍賣截標。歷史市長活動只採用 SkyAH 日檔索引中有明確技能記錄嘅任期。唔會假設候選人當選或者連任。Foxy、Jerry 嘅臨時場次、Jacob 作物同伺服器臨時改動可能未能反映，操作前請核對遊戲內日曆。

## 玩家轉售

想知其他玩家靠邊啲貨賺錢，開 **J → 玩家轉售 → 日結**。預設按「常見」排列，次數代表有幾多宗符合篩選、估計有賺嘅買入再賣出。同一個人可以做好多宗，所以次數唔代表玩家人數。列表每款只顯示最近一宗，右邊可見買價、賣價、估計費用、持貨時間同回報。

| 分頁 | 睇到啲咩 |
| --- | --- |
| 日結 | 最近一個已發佈嘅 UTC 交易日，只計同日內先買後賣嘅 BIN。香港時間早上 8 點分日，通常日結後約四小時先有檔。底部標明資料日期，詳情用電腦本地時間。 |
| 已轉售 | 最近 30 分鐘內，兩次成交都俾 mod 抽樣到嘅轉售。啱啱開遊戲可能未有紀錄。開住設定嘅「背景更新」可以累積樣本。 |
| 再放盤 | 買家買完同一件貨，再以 BIN 掛牌。要等整輪拍賣頁掃完。只係叫價，成交狀態會有延遲。「若賣出」唔代表賺咗。 |

- 按「排序」切換常見、淨賺、最快同最新。最快按實際相隔時間由短到長排，再放盤就計由買入到重新掛牌嘅時間。「不限本金」可切換至只睇你嘅預算買得起嘅貨。「一般」會略過入貨少過 10k 或轉售高過入貨三倍嘅極端樣本。
- **同名有賺 / 樣本** 係同 ID 同名嘅樣本之中，扣費後估計有賺嘅宗數同總宗數。盈虧同持貨時間中位數計埋蝕錢個案，按目前篩選計算。同名物品可以有不同強化，樣本少時要小心。按「走勢」睇同 ID 歷史價，按「睇 BIN」只會搵出符合原有條件嘅機會。
- 逐宗核對同一物品 UUID、數量、物品資料，要求上次買家等於下次賣家。日結再核對 SkyBlock 檔案 ID 同完整物品 NBT。退回原賣家、缺乏獨立編號、轉手期間強化過嘅貨會略過。即時樣本亦會跳過寵物等難以比對嘅物品。抽樣、跨日同資料缺漏會令部分交易配對唔到。配對只能證明公開記錄有呢兩筆成交，無法證明交易動機或核實賣家實收。
- 估計盈虧扣除賣出一邊嘅上架費、時間費預留同領款稅。自動稅率會參考日結當時或近期抽樣嘅市長資料，取唔到時按普通稅估算。手動稅率可覆蓋。未計中途重掛、其他私下交易或實際領款時間差。
- Bazaar 公開盤口只提供彙總數字，唔包含每張單嘅主人，無法藉此查某個玩家嘅私人買賣。轉售榜只展示匿名拍賣樣本。

![玩家轉售日結同扣費計算](docs/resales.png)

## 價格走勢

開 **J → 價格走勢**，或者喺 Bazaar、BIN、轉售詳情按「走勢」。左邊按升幅百分比排，按「升幅榜」可以反轉睇跌幅。搜尋英文品名或 ID 會同時顯示有升有跌同較冷門嘅貨。撳一行更新右邊，細畫面會開獨立詳情。

| 市場 | 升跌榜嘅基準 | 圖表 |
| --- | --- | --- |
| Bazaar | 可切換即買或即賣。現價對 24 小時前、7 日前同一時間附近嘅抽樣價，或者對最近 24 小時中位價。歷史檔未齊時會明示暫時對「日中位」。 | 顯示所選一邊嘅未扣稅價。比較時段相同時會對齊榜單同圖表嘅首尾報價，基準容許最多 5 分鐘偏差。 |
| AH | 比較兩段時間嘅成交中位價，例如「24h / 7d」係最近 24 小時中位價對最近 7 日中位價，另外可揀「24h / 30d」同「1h / 24h」。 | 每點係一小時嘅成交中位價，涵蓋同 ID 不同強化。圖內首尾變幅同兩段中位價嘅比較算法唔同。 |

- 「活躍」預設要求 Bazaar 兩邊一週各至少 7,000 件、即賣價至少 1 coin、即買比即賣最多高 35%。AH 要一日內至少 20 宗成交，比較最近一小時時仲要嗰小時有至少 3 宗。按「全部」可睇埋薄盤，留意價格容易俾人推高。
- 圖上 **24h、7d、30d** 控制顯示範圍。按「折線」切去 K 線。移動滑鼠查時間同價格。K 線嘅 O、H、L、C 分別係該時段第一個、最高、最低同最後一個採樣價，唔代表全部成交。缺樣唔會補成零。右下方件數係 Bazaar 七日雙邊較低成交量，AH 就係一日成交宗數。
- 升幅量度過去價格變化。做 flip 前請再睇即買即賣差距、收費同盤量。買賣雙方排隊速度同實際成交價都會變。

![Bazaar 升幅榜及歷史折線](docs/trends.png)

![七日抽樣 K 線](docs/candles.png)

## 點用

1. 用 Modrinth 開啟已安裝 SkyMargin 嘅 26.2 profile。入到世界後按 **J**，或者喺聊天欄輸入 **`/skymargin`**。如有按鍵衝突，可喺 Minecraft 按鍵設定搜尋 SkyMargin 改鍵。
2. 按「本金」輸入願意用嘅 coins，例如 `500k`、`2.5m` 或 `10m`。預設上限係 1,000 萬。個 mod 唔會讀你個錢包。市場頁各行獨立試算。要比較同時落幾張 Bazaar 單嘅情況，可以用「投資理財 → 分配」。
3. **想快啲周轉，先睇 Bazaar 嘅「估算 /h」**。揀一行睇入貨量、買單單價、賣單單價、預計時間同打和價。要先掛 Buy Order 等人賣畀你，成交後再掛 Sell Offer。「即賣情境」顯示按現有買盤即刻出貨可能賺蝕幾多。
4. **拍賣 BIN** 會順序讀取各頁。首次掃描通常要等一陣。先睇有近期成交樣本嘅項目，或者去設定揀「只顯示有成交」。標示「只看叫價」即係未抽樣到同款成交。買之前要再睇實際最低價、數量、屬性同上架費。
5. 點「☆ 收藏」保留心水項目。上面嘅星號只顯示當下仍然符合條件嘅收藏。搜尋支援英文名同物品 ID。按「複製名」或者拍賣詳情嘅「ID」只會複製文字，唔會發送指令。

| 操作 | 功能 |
| --- | --- |
| J 或 Esc | 關閉面板。Esc 亦可退出輸入或返回上一頁 |
| 左右方向鍵 | 切換分頁，活動細畫面詳情可切換物品 |
| 上下方向鍵、滾輪 | 揀項目、捲動清單 |
| Enter | 睇詳情或套用設定 |
| 按排序掣 | 切換每小時估算／成交樣本、每轉淨賺、回報率 |

![Bazaar 面板實測，圖中報價只代表截圖當刻](docs/bazaar.png)

## 點解要睇埋成交速度

**Bazaar** 會搵出最高買單加 0.1 同最低賣單減 0.1，按每轉總售價扣稅。即賣盤會填你嘅買單，即買盤會消耗你嘅賣單。API 嘅 `sell_summary` 同 `buy_summary` 分別對應呢兩邊。`quick_status` 嘅平均價未必等於當刻最優價。[Hypixel API 文件](https://api.hypixel.net/)

- 每邊成交速度按最近七日成交件數除以 168 小時，再乘你設定嘅假設佔比。預設各佔 5%，可改做 1%、2% 或 10%。如果經常俾人壓價，建議用 1% 試算。
- 每轉用時等於等買單成交嘅時間，加等賣單成交嘅時間，再加 45 秒手動操作。數量會受本金、預設 15 分鐘時限、最優價 2% 以內可見盤量同單筆上限限制。
- 每小時估算等於「每轉淨賺 × 60 ÷ 每轉分鐘」。假設同一差價可以不斷重做。實際搶單、價格變動、部分成交同排隊都會影響結果。
- 略過兩邊任何一邊欠成交量、近價少於兩張單、毛差價高過 45% 或稅後無利潤嘅貨。寬螢幕詳情亦會顯示跌價 2% 後嘅整轉淨賺。即賣情境會逐層計可見買盤同稅。
- 一般稅率 1.25%。按自己嘅 Bazaar Flipper 等級揀 1.125% 或 1%。市長預設自動辨識 Derpy，未確認時顯示問號並暫用一般稅率，亦可手動揀四倍稅。[Bazaar 稅率同落單限制](https://hypixelskyblock.minecraft.wiki/w/Bazaar) · [Derpy 稅率](https://hypixelskyblock.minecraft.wiki/w/Derpy)

**Auction House** 只比較未結束嘅一口價整組放盤。以物品 NBT 核對 ID、數量、顯示資料、附魔同強化等，忽略實例 UUID 同建立時間。會跳過寵物同部分特殊物品。比對偏嚴格，可能漏咗部分相似放盤。

- 至少要有四個唔同賣家，而且除咗最低價嗰個，仲要有三個賣家喺第二低叫價以上 15% 範圍內。如果有同款成交，會將成交價由低到高排好，取下四分位數做參考。再同第二低叫價比較，揀較低嗰個減 1% 做估計轉售價。冇成交參考時只用叫價。少過三筆成交時會跳過高過 65% 嘅毛差價。
- 淨賺會減去入貨價、上架費、時間費預留同領款稅。上架費按估計轉售價收 1%、2%（1,000 萬至 1 億）或 2.5%（超過 1 億）。領款稅一般最多 1%，保留 100 萬底線。Derpy 會增加領款稅。時間費預留預設 1,200 coins，可喺設定調整。實際費用以遊戲為準，重掛會增加成本。[Auction House 收費](https://hypixelskyblock.minecraft.wiki/w/Auction_House)
- [最近成交接口](https://api.hypixel.net/v2/skyblock/auctions_ended) 每份資料只涵蓋最近約 60 秒。面板會合併最近 30 分鐘內實際收到嘅樣本，按拍賣 ID 去重。官方快取可能令樣本重複或跳過部分時段。成交筆數用嚟比較活躍程度，BIN 唔會推算每小時收入。

![一口價拍賣面板實測，圖中放盤可能已經售出](docs/auctions.png)

## 網絡、私隱同風險

- **唔使 API key、Microsoft 密碼或登入憑證。** 原有掃描器只用 HTTPS GET 讀取 [Bazaar](https://api.hypixel.net/v2/skyblock/bazaar)、[拍賣分頁](https://api.hypixel.net/v2/skyblock/auctions?page=0)、[已完結拍賣](https://api.hypixel.net/v2/skyblock/auctions_ended)、[物品名](https://api.hypixel.net/v2/resources/skyblock/items) 同 [市長](https://api.hypixel.net/v2/resources/skyblock/election)。Hypixel 容許只用免 key 接口嘅項目略過註冊，亦要求避免喺 mod 分享或內嵌金鑰。[官方 API 政策](https://developer.hypixel.net/policies/)
- **[Data by SkyAH](https://skyah.net/)** 提供 [每日拍賣成交、Bazaar 報價、全市場價表及 AH 小時歷史](https://skyah.net/api)。[Skytrack](https://skytrack.twango.dev/docs) 提供 Bazaar 逐項歷史價。只有用到日結、走勢、物品圖鑑或活動詳情時先會向對應服務讀公開數據。服務可以見到 IP、請求時間、所需物品 ID 或交易日期。唔會發送玩家名、UUID、搜尋字句、伺服器位址、設定或錢包數據。
- 走勢及活動日曆會每 15 分鐘查一次官方公告，每 5 分鐘查一次 Fire Sales。活動比較會按需逐項讀取歷史圖，離開比較頁會停止安排其餘項目。提醒時間同物品 ID 只存喺本機設定檔，提醒本身唔會連線。
- 日結、Bazaar 24h 同 7d 基準分別會用到一份壓縮日檔，實測每份約 13–19 MB，實際視乎當日市場。檔案經 SHA-256 核對，逐行解壓，只快取匿名配對結果同每 5 分鐘一個參考價。三個快取槽合計實測約 5 MB，喺 `config/skymargin-history/`，日期或校驗值有變就會重建。可退出遊戲後刪除呢個資料夾。日檔屬上游 Beta 服務，未發佈或故障時會標示狀態或改用 24h 中位價。
- 走勢頁嘅 Bazaar 同 AH 價表分別約每 65 秒同 5 分鐘檢查一次。圖表按畫面揀中嘅物品載入，最多記住 10 個走勢。單項 Bazaar 及 AH 走勢分別最少隔 5 分鐘同 30 分鐘先再讀。當頁離開後唔再排新請求，已開始嘅下載可能會完成。
- 開面板先會開始連線。開 Bazaar、工坊、圖鑑或理財頁時每約 65 秒查一次 Bazaar。BIN 頁會每約 65 秒查成交樣本，完成整輪分頁後最少等 5 分鐘先再掃。拍賣資料量較大，轉走或關閉頁面會暫停後續分頁請求。市長資料每 5 分鐘檢查一次，物品表最多每 12 小時查一次。
- 背景更新預設關閉。喺「設定」開啟並套用後，離開面板會繼續更新 Bazaar 同成交樣本，離開世界就停。唔會代你交易、㩒掣、發訊息或自動執行遊戲指令。
- 分頁可能有幾分鐘時差，面板顯示最舊一頁嘅年齡。遇到限流或連線問題會等候再試。未掃完嘅批次唔會取代完整結果。Bazaar 機會超過 8 分鐘、拍賣最舊頁超過 10 分鐘會隱藏。官方即時價格同近期成交樣本只放記憶體，設定同收藏存喺 profile 內嘅 `config/skymargin.json`。
- **SkyMargin 屬非官方工具，與 Hypixel 無隸屬關係，亦未獲官方認可。** 使用第三方 mod 有風險。請自行核對伺服器規則、成交條件同最終價格。所有回報只屬估算。[允許嘅修改指引](https://support.hypixel.net/hc/en-us/articles/6472550754962-Hypixel-Allowed-Modifications) · [SkyBlock 規則](https://support.hypixel.net/hc/en-us/articles/4508088842898-Hypixel-SkyBlock-Rules)

## 安裝、移除同自行編譯

- 適用於 Minecraft Java 26.2、Fabric Loader 0.19.5、Fabric API 0.161.0+26.2 同 Java 25。將一份 `skymargin-1.5.0-mc26.2.jar` 放入對應 profile 嘅 `mods`，只保留一個啟用版本，再開遊戲。唔好放入 1.21.11 個 profile。要停用可以喺 Modrinth 關閉呢個 mod，或者退出遊戲後移走該 JAR。
- 需要 Python 3.9 或以上、JDK 25 同已經喺 Modrinth 啟動過嘅相應 26.2 版本。編譯腳本直接讀本機 Minecraft 同 Fabric 程式庫，成品唔會包含遊戲、其他模組、測試程式或登入資料。
- 原始碼包嘅 `vendor/` 含 [zstd-jni 1.6.0-2](https://repo.maven.apache.org/maven2/com/github/luben/zstd-jni/1.6.0-2/) 多平台解壓庫，編譯時驗證 SHA-256，再加 Fabric 元資料作內嵌依賴，唔使另裝。呢個庫包含原生程式碼，只用嚟解壓日檔。上游授權見 `src/main/resources/META-INF/licenses/` 嘅 [zstd-jni](https://github.com/luben/zstd-jni) 同 [Zstandard](https://github.com/facebook/zstd) 條款。
- 如有需要可設定 `JAVA_HOME`、`MODRINTH_HOME` 或 `FABRIC_API_JAR`。由專案根目錄執行以下命令。

```sh
python3 tools/build.py test
python3 tools/build.py build
python3 tools/build.py preview capital
```

最後一個指令可離線覆核 100,000 組目標價邊界同 1,000 份分批賣出帳簿。若有已儲存嘅官方 `bazaar.json` 同 `items.json`，可喺指令末尾加該資料夾路徑，再跑 960 組分配情境同工坊核對。歷史試算會用快照上嘅報價時間同預設稅率，唔會改遊戲帳簿。

JAR 同 SHA-256 檔案輸出喺 `build/libs/`。離線測試會故意模擬損壞設定、HTTP 429 同斷線，預期會見到相關警告。另可用 `python3 tools/build.py live` 查一次真實 Bazaar，加入 `ah` 參數會順序讀取全套拍賣頁。`python3 tools/build.py live history week` 驗證兩個歷史來源、日結同 24h / 7d 升幅。`python3 tools/build.py live calendar` 會查市長、公告、限時發售同最近活動嘅歷史價。要用獨立 Demo 測試完整畫面，可執行 `python3 tools/smoke.py pack world auctions research calendar portfolio`。測試程式同模擬資料只會用於測試。

離線圖鑑資料喺 `src/main/resources/skymargin/guide.json`，一般編譯唔需要下載 NEU。更新資料嘅匯入程式喺 `tools/catalog.py`，輸入格式同指定版本寫喺檔案開頭。原始資料授權見 `src/main/resources/META-INF/licenses/neu-repo.txt`。

## 支持 SkyMargin

如果 SkyMargin 幫你避過一單會蝕錢嘅買賣，可以去 [GitHub 專案首頁](https://github.com/kittso/SkyMargin) 撳 **⭐ Star**。見到估算有出入，歡迎[話我知物品名同查價時間](https://github.com/kittso/SkyMargin/issues)。

<details>
<summary>GitHub 星數走勢</summary>

[![SkyMargin 嘅 GitHub 星數走勢](https://api.star-history.com/svg?repos=kittso/SkyMargin&type=Date)](https://www.star-history.com/#kittso/SkyMargin&Date)

</details>
