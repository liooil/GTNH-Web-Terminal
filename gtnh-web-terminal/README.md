# GTNH Web Terminal — 玩家背包与工厂

版本 **0.1**（`gtnh-web-terminal/version.txt`；GitHub [Releases](https://github.com/liooil/GTNH-Web-Terminal/releases) 由 main 分支流水线自动构建 `gtnh-web-terminal-0.1.jar`）。

**v1 只安装一个服务端生产 JAR**，网页随包提供，客户端免装。先看[发布与安装指南](../docs/release.md)核对候选包、配置、备份和回滚。下方批次说明保留当时的部署状态，当前验收以本页首节为准。

[项目首页](../README.md) · [仓库与文档导航](../docs/repository.md)

## 当前状态（运行时资源版，已部署 8767）

本版只打包 WT 代码、网页和自有说明。默认使用 Forge 已加载模组的贴图及语言、服务端原版英文。缺图时手采和工坊自绘，槽位显示首字或名称。任务缺译时显示 BQ 原文。按需配置本机 txloader、1.7.10 版本包、对象库或资源包，详见[来源与许可](../docs/release.md#包内与包外)。

改动 3D 后在根目录执行 `npm run build:terminal3d`，再按[源码构建与发布说明](../docs/release.md#从源码构建与发布)运行模块的 `reobfJar`。无须抽取图片或合并译文。本地发布构建用 `VERSION=0.1`（来自 `version.txt`），产物为 `gtnhwebterminal-0.1.jar`。

## 当前部署与实服验收（Release v0.1，2026-12-29）

- 8767 当前运行包是 GitHub Release `v0.1` 的 CI 附件：SHA-256 `0C8A873B659A24EDBB38A15F1363EB75C827BB69D51AB5200D8F9C1D621711E3`（`gtnh-web-terminal-0.1.jar`，595,508 字节 / 163 项：133 类 + 20 自有网页文件 + 元数据/许可；`mcmod.info` 版本 `0.1`）。由 [`.github/workflows/release.yml`](../.github/workflows/release.yml) 在 `main` 推送时构建并发布（首次运行 2m39s 成功），每次构建生成 `.sha256` 随 Release 附件提供。此前本地构建的运行时资源版（`0BFF3CE6…C659E`，595,881 字节，`02df3c5-…-dirty`）已验收并移入运行目录 `inactive/gtnh-web-terminal-0BFF-runtime-assets.jar`；旧包 A49F…988EB 归档于 `gtnh-runtime/v1-verified-A49F9FA2.jar`。部署前完整备份 `v1-window-20261229-220116`。
- **Release v0.1 冒烟**：部署 CI 附件后 `/health` 返回 `version:"0.1"`、默认模式 `indexedTextures:44495, languageKeys:70712`；以 `V1CheckA1` 登录页面无脚本错误，`quest.map` 首章 46/46 仍 `claimed`，任务名按 BQ 原文回退（`And So, It Begins`）。
- **全部第三方资源已移出发布包**：无 art ZIP、i18n JSON、图集或任何第三方贴图/译文/提取清单。
- **默认模式实服验收**（仅服务端模组 + 服务端原版英文 + 自绘兜底）：启动日志 `Local sources: 216 mods, 44495 textures, 70712 labels, 58 conflicts, 16 skipped`，`/health` 返回 `indexedTextures:44495, languageKeys:70712`；页面无脚本错误、3D 工坊正常（平台/机器/箱子自绘兜底）、任务名按 BQ 原文回退、未登录 `/api/v1/artwork/texture` 与 `/api/v1/artwork/meta` 返回 401。
- **显式客户端模式实服验收**（`-Dgtweb.clientDir=…\GTNH-2.9.3\.minecraft -Dgtweb.launcherRoot=…\Prism-Portable`）：`indexedTextures:45061, languageKeys:86406`；物品名与任务/章节名恢复中文（火把、木斧、生猪排、由此开始、你的第一个夜晚等），原版苹果贴图 200。验收后 8767 已恢复默认模式运行。
- **离线复核（Lead）**：标准模块构建成功（27s），`CheckRelease`（SRG baseline new=0/missing=0）；`runtime-assets-offline.cjs` 通过（默认 44495/70712、显式客户端 45061/86406、固定面 42/42、BQ 首章 94/94、全库 7681/7681）；`tsc` 通过；Vitest 13 文件 84/84；quest-offline/first-chapter/chapter-rules/guide/quest-edge/workshop-offline/mining-ui-smoke/quest-edge/guide Edge/verify-terminal-workspace 全部通过（Lead 修正 3 处旧测试断言以匹配新前端动作、自绘图颜色数与手采自绘资源缺图）。详情见本地验收记录（未随仓库发布）。

## 迁移前版本部署与实服验收（A49F…，2026-12-29）

- 迁移前 8767 运行包 SHA-256 `A49F9FA273C4D3B8624CA83ABDA1C091B7A90856A62E10C854719B072EE988EB`（含工作台 CoreMod 配方类热修），启动健康，`/guide.js` 哈希 `ADF2D6D2DDDAFF99F41767E542718C6684A62A8286876AFECE376B9D4EB1BF0E`。部署前目录备份窗口 `v1-window-20261229-175825`、`v1-window-20261229-181347`，46/46 完成后重启备份 `v1-window-20261229-184912`；旧重复 Terminal jar 已移出 `mods`。
- **纯 Terminal 路径（T）实服通过**：新普通身份 `V1CheckA1` 在 8767 上不使用 MC 客户端、不使用赠物/管理员，实际完成并领取「由此开始」**46/46**（46 条 BQ 领取记录，XpLevel 25）。途中发现并修复一处真实环境阻塞：GTNH CoreMod 的网格配方类被制作中心过滤，导致工作台/箱/炉/盾矛计划 404；热修为显式接纳这两种真实配方类并随当前包部署。四木工具、木剑、工作台/箱/炉、四燧石刀/木软锤（真实 NBT/耐久）、盾矛、陶桶取水→淡水→开水/茶、葡萄干、什锦莓、蓝莓冰沙、四色浆果、两色魔法树原木/树苗、64 竹/64 流沙、真实白床配方（三地毯三木板两栅栏加软锤）等均实际完成；16 项确认与全部选择/固定/经验奖励已核对。完成后正常停服重启，重登 `quest.map` 46 节点全部 `claimed`，首地 active/built/requested，背包、设施与 BQ 领取记录保持一致。
- **真实客户端 M/P 实服验收（第 11 批）**：临时在 Prism 添加离线测试身份 `V1CheckMC1`（UUID `9ca39d15-0712-33cd-8467-731614107fde`，非 OP）并启动真实 GTNH 2.9.3 客户端。**M**：客户端未开 Terminal 直接加入 8767，正常进入世界、打开背包，无平台提示/领地/任务干预。**P**：同一身份客户端在线时登录 Terminal，实时读到在线 `hunt` 状态与背包；Terminal 申领首地 `(-11,10)`、采 8 泥土、领取首章 #0 均 200 成功（无在线检测/门禁），MC 背包实时出现泥土 ×8 与苹果 ×1；在 MC 中把泥土从快捷栏移到主背包第 32 槽后 Terminal 立即读到槽位变化，双向同步成立；本身份首章 #0 已领、BQ 记录 `claimedAt` 已核对。测试后客户端/Prism 已关闭、Prism 账号与实例配置已还原、临时脚本与含凭据备份已删除。**边界**：M 仅基础游玩确认（未做完整 46 任务纯客户端对照）；P 未覆盖熔炉/箱子等容器界面、多人团队并发与崩溃恢复。详见本地验收记录（未随仓库发布）。

## v1 第 8 批 · 升级前离线检查（已随当前包部署，历史说明）

- 既有正常配置不再因新增键自动改写。缺少 `performance.I:maxWorkshopChunks` 时取 4，可在 `performance` 节内手动配置 `I:maxWorkshopChunks=4`（1–48）。旧 `keepTickingWhenEmpty` 与 `snapshotIntervalTicks` 不生效。首次生成的新配置默认关闭进度和付费建设。
- 老平台进入「区块」后显示「旧平台待确认」。核对坐标再点「确认旧地并加载」。保留原建筑和已用免费权益，不重新扣料。台账若结构异常则拒绝管理，保留原文件供核查。新格式保存后旧版无法读取，回滚要恢复同一时点的完整备份。
- 在模块目录用本地 Gradle 完成 `--offline reobfJar` 后运行 `python -B scripts/preflight-offline.py <候选包路径>`（Python 3.11+，沿用第 7 批 JDK 与依赖缓存）。它针对本次升级前的具体布局，在隔离副本验证旧配置、两条平台记录和指定测试进度，打印重复包提示。离线检查不启动游戏，也不证明实服可用。详见第 8 批运行手册（未随仓库发布）。

## v1 第 7 批 · 首章离线核验（未部署）

- 制作中心和厨房在搜索、列菜谱和递归规划时剔除索引后已删除的注册配方。同一成品若还有有效做法，会重新核算材料和工位。计划中用到的配方被替换后请刷新再确认。图鉴中的历史索引不保证能执行。
- 模块目录先用 Gradle 离线执行 `reobfJar`，再运行 `node scripts/chapter-rules.cjs` 与 `node scripts/first-chapter-offline.cjs`。前者核对本地配置、字节码与源声明，后者在临时目录载入世界任务定义并用同一空包身份测试制作、判卷、领奖与落盘重读。沿用 `quest-offline.cjs` 的本地包和 JDK 布局，`CHAPTER_DATABASE` 可指向只读任务库文件。
- 输出的 `READBACK` 只代表临时 BQ 记录。注册表、工具、炉、箱、计时等有替身，申领和票据单测独立运行。仍需在获批环境核对最终配方、真实工位和双端存档，不代表纯网页已通关。见本地验收记录（未随仓库发布）。

## v1 第 6 批 · 关掉任务地图，从这里开始（本地实现，未部署）

打开工坊操作区的 **下一步**。没有存档时先在「背包」创建空白背包，也可以直接在「区块」申领首地时一起建档。申领前核对位置，免费平台只发一次。导览只打开面板，采集、放置、进食和制作均需本人操作。

- **建工坊**　探索地表并长按采原木和砂砾，查燧石和工作台计划。做好工作台后去「蓝图」选址放置，接着用镐采圆石、建炉和箱，备好燃料。检查器可以看炉中成品和储物空间。
- **找吃的**　绑定运行中的工坊，带两块泥土开床，田埂找种、浇水、留种。缺水可等集露。餐桌和冒险共用食物与身体。留些作物给牧栏。
- **去冒险**　准备好工具到野采页循迹，或带上武器和食物先侦察。遇到待领战利品、满包或动物追踪，请先处理现场。
- **查物品**　按名称或注册名搜索。合成与厨房缺料行、背包物品详情都能打开玩法来源。原料数量是参考，背包计数不含箱内物品，也不能判定工具材质。实际工位、矿辞、材料与返件以本服重算计划为准。图鉴条目不代表可以直接做。
- **手册**　随时回看共享状态、私有模拟、加载票、断线与恢复说明。关掉任务地图照样可以玩。前置决定何时能完成任务。部分目标允许提前记录，未开启提前记录的击杀不会追补。阅读、确认与领奖请在任务地图操作。

点「收起」可跳过导览，再点「下一步」恢复。跳到操作面板只会暂时折叠。服务器按存档和玩家保存兴趣与展开偏好（世界数据 `gtnhwebterminal_guide`），不保存浏览历史或手动通关标记。断线后先刷新核对。没有工坊运行票时，农牧与区域行程不补产。

在模块下运行 `node scripts/guide-offline.cjs` 检查桌面与 390px 的无任务地图流程。`foundations-offline.cjs` 检查偏好隔离和序列化，`animals-offline.cjs` 检查只读摘要与失票。测试使用夹具，尚待隔离环境的新档连续验收。

## v1 第 4 批 · 野采与工坊（本地构建，未部署）

- **工坊**　从「合成中心」搜中文名或注册名。开局推荐只调整排序。先做木料、燧石、工作台，在自己的工坊放下工作台再尝试三格配方。每批确认前核对材料、工位、替代数量、返件与工具状态。递归会使用背包中可匹配的材料，想保留的材料可先放箱子。找不到路线时分步制作或在图鉴查机器和炉方。
- **野采**　进入「野采 · 农园与厨房」，在有效运行的工坊绑定农牧基地。先结束追踪或收取田埂行程。选古树坡、银叶溪、湿地浅滩或竹林。首次循迹 15 秒，点「勘察后深入」看路线，抵达后选择原版斧或铲。每次收一份或四份，按份磨损工具。林地剩两段以上时可手取幼苗。满包先腾位。每趟上限十六份，返程十秒，采后离开满五分钟可恢复整区储量。切页、重登或迁地不会补货。暂停、失票或卸载停止计时。
- **工具**　木镐采圆石仍须满足真实采掘等级。斧头伐木与收竹，铲子挖流沙。空床用锄翻耕，下一次灌溉多保水 60 秒。冒险持剑按属性出手，可选择木盾或皮盾，实际受到反击时先减 1 或 2 点再算护甲，盾耗一点耐久。木矛须双手，牧场追踪时可隔一步刺击成年动物。
- **配方范围**　仅从当前 CraftingManager 收录可解析的原版、Forge 和 GT 有序或无序格子配方。按真实网格复核实际结果、返件、背包空间与配方对象。特殊动态、机器和自定义 GUI 不开放通用执行。匠魂保留已有的专门接口。所有 `craft.execute` 请求必须带相同身份最近一次可执行 `craft.plan` 的 `planStamp`，只用一次。背包、工位或配方变化时重新规划。
- **核对**　模块下运行 `node scripts/workshop-recipes.cjs` 读取本地包声明。新增的工作台和探索夹具随 `quest-offline.cjs`、`animals-offline.cjs`、`workshop-offline.cjs` 运行。静态声明及样例配方不能证明整合包加载完毕后每条链都可达，铁料、剪刀、铁桶、纸和首章全程仍待实服核对。

## v1 第 3 批 · 农园与厨房（本地源码，未部署）

在「区块」建成并开启工坊运行，打开「农园与厨房」。选一处工坊绑定农牧基地。已经设过牧场可以直接开始，两者共用同一处基地。换地保留作物、采集行程和冷却。只在该申领有效、运行票有效且区块已加载时计时，暂停不补产。设施占用六个专用床位，原版世界里不会额外生成作物、掉落或箱子。

1. **找种**　选胡萝卜、马铃薯、小麦、四色 Natura 莓、茶、葡萄、园艺蓝莓或橡树，寻找 30 秒后领取一份种源。雪坡 60 秒带回四个雪球。一次一趟，同类收取或放弃后休养三分钟。丢种可再找。苹果苗在厨房用橡树苗和苹果查方。
2. **种植**　手采同格两份泥土开一床。选择品种后在空床播种。每分钟集一份露水，至多六份。也可倒入一桶 1000 mB 注册水，返空容器，补 24 份。每份浇灌 120 秒。工坊中心附近的光照需达到 9，暗处和缺水只暂停。成熟不会烂，背包满了先腾位置再收。
3. **留种**　块根可收三清床，或收二留一。小麦和 Pam 作物可留株再长，或舍弃一季收两份种子。多年生可摘果、繁种或移栽。胡萝卜、小麦和麦种可在「牧场与狩猎」投喂，注意别用尽口粮。
4. **厨房**　先核对菜谱、工位、工具和计划。确认一次做一个注册批次，合成中心也会核对计划凭据。配方变更、材料移动或格子不足时重新规划。普通炉需要建在自己的工坊里，点对应原料和燃料各放一件，待炉内烧好再取回。可先试土豆或牧场生肉。茶可查陶桶坯 → 炉烧桶 → 采集取水 → 制淡水 → 炉烧开水 → 配茶叶。葡萄可查炉方，蓝莓、雪球和榨汁工具可查冰沙。菜谱取自服务端可解析的注册项，未出现的配方不会由网页补造。
5. **用餐**　餐桌与冒险共用进食和真实身体。查看预计饱食和饱和增量，数值受上限与重复食物衰减影响。每次一件，间隔 32 tick。普通食物、经适配的 Pam 饮品、Natura 什锦莓和 GT 土豆串可尝试进食，按规则返碗或木棍。特殊药效或未知消费逻辑会拒绝，不扣食物。提交结果未确认时请刷新核对，勿反复点击。

构建需要目标包提供 AppleCore 3.3.13 与 SpiceOfLife 2.2.13-carrot，默认位置见 `dependencies.gradle`，可用 `-PappleCoreJar=...` 和 `-PspiceJar=...` 指定。新增离线检查 `node scripts/garden-recipes.cjs`，园艺及厨房夹具分别接入 `animals-offline.cjs`、`quest-offline.cjs` 和 `workshop-offline.cjs`。未启动整合包核对最终配方、饮食事件链、无真人持续运行及同身份并行，不能据此认定首章已通过。

## v1 第 2 批 · 牧场与狩猎（源码，尚未部署）

在「区块」建成并加载个人工坊，从工坊工具栏打开「牧场与狩猎」，选定一块地驻扎。一个世界中每人保留一片私域，野群和牧栏共享动物编号。换地不会刷新野群。牧栏、食槽、水槽和蛋箱保存在服务器的 Terminal 设施记录内，MC 里不会凭空出现栅栏、动物实体或箱子。消耗和收获都用同一个 GTNH 背包。

### 第一次出门

- **野外**。林缘有猪，水边有牛，草坡有羊，灌丛有鸡。首次循迹发现三只成年和一只幼年动物。每群上限六只。平静时有两只成体可每三分钟添一只幼畜，成体不足则十分钟后有一只迁入。惊扰后警觉逐渐降低。观察可以直接离开。
- **狩猎**。选成年动物，潜行到距离 0 或投喂诱饵。攻击可用空槽空手或有效工具，按物品属性结算伤害和损耗。每次未击倒会让目标退开一步。惊慌达到 6 就会逃跑，及时静候可降 3 点。伏低等待需要 4 秒，普通动作间隔 1 秒。受伤个体回到野外后逐渐恢复。工具不足、满包或槽位冲突不会结算该击。死亡掉落在出生时已确定，不能靠刷新重掷。
- **捕获**。同一格四根原木建十位牧栏。追踪健康动物，投喂甘蔗、小麦、麦种或胡萝卜，成体一次、幼年两次，再引入栏内。没有作物时先用手动探索取得甘蔗。离开追踪再切换到手采或敌对冒险。
- **经营**。一份饲料补 12 点，一桶 1000 mB 水补 24 点并退空容器。可从手采陶桶链准备水。每运行一分钟每只消耗各一点，短缺时停止成长和生产，不饿死。满栏产速减半。隔离动物仍占位耗粮。幼畜需 20 分钟成长，配对另耗同格饲料两份，选定亲本后自动选另一只同种就绪成体。
- **产品**。牛用空铁桶挤奶，挤奶后需要休养，配对也会延迟挤奶。羊用原版剪刀剪毛，工坊地板局部坐标 (7,7) 为草方块才会恢复。鸡蛋最多留 16 个，可全部收走或留蛋孵化，孵化需要两只未隔离的成年鸡和空位。屠宰失去种畜，放归要有野群空间，拆空栏损失剩余供给和材料。只有主动猎取成功才产生猎杀证据。铁桶、剪刀等物品的纯网页制造路径仍待后续补齐。

### 保存和检查

所有时间均按获准运行的服务器 tick 换算。暂停、失票、释放和区块卸载期间停止推进，不按现实时间补产。恢复原地或明确迁入另一座可用工坊后继续。在世界目录的 `gtnhwebterminal-ranches/<UUID>.json` 保存个人记录，备份时与玩家档案和 BQ 数据一起处理。有 `.pending` 文件表示跨存档写入未确认，应核对两边记录，勿直接删除或重试。

动作走现有 `POST /api/v1/actions`。用 `ranch.status` 读本人的版本和状态。修改带 `cx, cz, stamp, revision`，涉及个体带 `id`，耗材与攻击带 `slot, expectedFrom`，循迹带 `region`。客户端不传生命、掉落或完成值。模块内编译后用 `node scripts/animals-offline.cjs`、`node scripts/quest-offline.cjs` 和 `node scripts/workshop-offline.cjs` 检查经营、背包判卷与交互。实机三路径尚待验证。

## v1 第 1 批 · 个人工坊与共享进度（源码，尚未部署）

安装服务端模组后，原版 GTNH 客户端可照常游戏，无需安装组件、登录网页或经过工坊放置检查。网页可单独使用，同一身份也可同时从两端操作。网页按会话 UUID 在主线程取当前状态，操作前复核。页面刷新有延迟，冲突时请重新读取。此批完成的是基础能力，尚不能从零走完首章，文内带日期的实服记录均属于此前版本。

### 从「区块」开始

1. 服主在可信私服开启 `general.allowProgression`。进入「区块」选择主世界候选位置，确认申领并保持加载。首次会先建立空背包。每个 UUID 在同一存档只享受一次免费露天平台。旧平台保留给原主，显示「旧平台待确认」，确认前不加载。
2. 扩建需同时开启 `general.allowPlatformBuild`，先在相邻区块申领位置，再核价并付材料。预留地也占用加载票和额度。默认 `performance.maxWorkshopChunks=4`（1–48），暂停和待确认记录也占名额。暂停保留权益并释放本模组的票，恢复会重新核验。永久释放不拆建筑、不退料、不重发免费平台，原址有建筑时无法按空地重新申领。
3. 工坊仅授予个人网页管理范围，无防拆或领地保护。MC 放拆由原包规则决定。ServerUtilities（SU）原生领地不自动导入，同一身份也不例外。SU 冲突、外部 Forge 票或区域失效会阻止启用，运行中发现冲突则撤本模组票，冲突解除后手动恢复。无票时不可操作设施。没有运行中的申领不会触发全服工厂扫描。
4. 本批使用独立的 Forge NORMAL 票，关页后仍可保持运行。正常关服释放，启动时丢弃历史票，按世界台账重新核验申请。仅显式申领请求会为新候选地尝试加载并检查净空，无法保证每个候选都可用。不会代建 SU 队伍，不占用 SU 申领或加载名额。没有安装 SU 时仅检查本地台账和 Forge 票。实际空服运行与第三方区块加载器兼容仍待验证。

### 写接口变更

`/api/v1/player/inventory/init`、`/api/v1/actions`、`/api/v1/recipes` 使用会话 Cookie 并携带 `X-GTWeb-Player`（当前会话 UUID）。`snapshot` 仅返回本人的工坊、`claims`、`plotOffers`、`starterAvailable` 和可用设备等数据。登录认证模式仍有 Microsoft 与本地用户名之分，不表示玩家的客户端活动。

| 动作 | 请求字段与条件 |
|---|---|
| `plot.claim` / `plot.reserve` | 从 plotOffers 选 cx、cz。分别用于免费首地和预留扩建地 |
| `plot.confirm` / `plot.pause` / `plot.resume` / `plot.release` | cx、cz 和 claims 对应行的 stamp。旧凭证不能代替新授权 |
| `platform.quote` / `platform.build` | 材料、升级与位置参数外，带 platformSites 中的 stamp |
| `inventory.move` | 源槽必须有 expectedFrom，指定目标槽还需 expectedTo。用服务端返回的指纹 |
| `machine.setWorking` | 节点、working 和快照中的 expectedWorking、expectedMachine（metaTileId） |

编译时使用 `-PserverUtilitiesJar=绝对路径` 与 `-PquestJar=绝对路径` 覆盖本地依赖。SU 仅编译引用，不随 jar 分发。先在模块下运行 `gradle --offline reobfJar`，再运行 `node scripts/foundations-offline.cjs`、`node scripts/quest-offline.cjs`、`node --test scripts/sync-offline.cjs`、`node scripts/workshop-offline.cjs` 和 `node scripts/quest-edge.cjs`。离线测试需已有 Gradle 缓存、JDK、Edge 与本地资源。旧演示脚本和实服记录不能充当新版本验收。

## BetterQuesting 任务地图与可选中文

在开启 `allowProgression` 的终端打开「任务地图」。原包 46 个章节按需载入，另有“未编入章节”。滚轮、双指或加减键缩放，拖动画布，按名称在本章定位。选中任务可查看前置、进度和奖励，用前置按钮跨章。普通锁定节点也能预览，HIDDEN 及未开放的 SECRET 保留位置和连线并遮蔽内容。地图每 1.8 秒自动核对当前章与选中详情。

**中文任务和英文对照**。默认 `webLocale=zh_CN` 在有译文时使用本地 GTNH 翻译。配置同版 BQ 中文覆盖后，搜索“你的第一个夜晚”或 `Your First Night` 都能定位开局任务。展开「章节说明」可看当前章介绍，章节和任务详情中的「英文对照」只显示与主文不同的原文。译文未必与当前库同步，涉及配方或条件时可对照英文。缺译时相应字段提示使用英文原文。设为 `en_US` 时直接使用 BQ 原文，界面按钮和状态仍为中文。语言取自终端配置，与浏览器和 MC 客户端的语言选项无关。

2026-12-29 部署后在 8767 用 390px Edge 视口复验：章节栏显示“由此开始 · 46”“第0阶 - 石器时代 · 92”等中文，搜索“你的第一个夜晚”或 `Your First Night` 均定位到中文节点“你的第一个夜晚”；详情正文为中文，可展开“英文对照”查看 `Your First Night` 与英文原文；英文搜索 `Sticks 'n Stones` 定位到中文任务“木棍与石头”。页面无脚本错误，未写任何任务进度。

**玩法**。只要网页账号已有真实背包，就无需登录 MC。开局持有 8 块泥土后，成功采集等操作会触发检测。后继任务的两个目标分别为物品检查和消耗提交。标注“消耗”的目标使用「提交物品」，确认后会扣除可交付部分。手动目标点「确认完成」。领取前选好每一组选项，背包放不下整组会拒绝，不向世界丢物。自动奖励沿用任务定义。不要在超时后盲目重发。看到“待核对”时停止重试，由维护者比对本人背包与 BQ 记录。

**接口与权限**。所有调用走 `POST /api/v1/actions`，使用会话 Cookie 和匹配的 `X-GTWeb-Player`，执行前在主线程再核对会话。玩家只取会话 UUID，无 OP 要求。名字登录仅适合可信环境。任务读写受 `allowProgression` 控制，不要求领取新地块。

|type|参数和结果|
|---|---|
|`quest.lines`|章节标识、名称、说明、节点数及库版本。“未编入章节”为虚拟分组，没有说明|
|`quest.map`、`quest.state`|传 `line`，分别返回布局连线和当前章状态|
|`quest.detail`|传任务 UUID 字符串 `id`，返回目标、前置、奖励及写入用的 `stamp`|
|`quest.check`、`quest.submit`|传 `id`、最新 `stamp`、目标 `index`。仅接受相应的勾选或消耗型目标|
|`quest.claim`|传 `id`、最新 `stamp`，每组选择按 `choice<奖励index>` 传从 0 开始的选项下标|

**显示字段**。章节和详情使用 `name`、`description`，地图、状态和前置只带标题。译文不同时另给 `nameOriginal`、`descriptionOriginal` 中相应的英文原文。简中缺译、空译、查找失败时，相应字段回退当前 BQ 原文并附 `nameFallback:true` 或 `descriptionFallback:true`。库内空说明保持为空。隐藏任务只给占位文本，前置和联动奖励同样遵循可见性规则。语言模板只解析一次 `%n` 与 `%%`，原文不作百分号替换。去除 § 格式码后以纯文本显示，正文中的链接标记不会执行。所有写请求参数和回执语义保持不变。

**任务写入回执**。勾选、提交和领奖成功时，HTTP 200 的 `result` 包含 `committed:true` 和任务详情。若后续检测或详情生成失败，仍返回 200 和 `committed:true`，并提供 `id`、`questWarning`，详情可能缺省。网页保留回执，自动重新读取状态。服务端在交易中途检测到已经发生的变更但无法确认完整保存时，返回 200、`committed:false` 和警告。若 `pending:true`，背包中有未清交易标记，请联系服主核对背包和 BQ 进度。**不要重发交易**。身份不符、旧凭证、选项缺失、满包等写入前拒绝仍按原错误码处理。网络中断或 504 不能证明交易失败。

**矿辞**。目标和奖励显示 BQ 定义的非空矿辞名。检测和合成先比对基础物品，再按矿辞匹配实际物品并使用原有 NBT 规则。专服不展开创造栏子物品。离线夹具特意保留生产环境缺少的 `func_150895_a` 调用，先验证旧路径会失败，再通过内存 HTTP 请求核对领奖、推进与展示。此测试不启动服务器。

任务判卷读取服内 BQ 3.8.96-GTNH 的目标、队伍和进度，按服务端完成的动作核验，借助 BQ 存档接口写回。背包与经验取当前实体或持久档案。领奖先预留结果并保存交易标记，再确认 BQ 保存，最后发放并清标记。消耗提交先扣物并留标记。两个存储没有共同的原子提交，出现 pending 需人工核对。动作已完成但判卷异常时不可重放动作。无法证明的到访、会面等条件不会判过。

手采、探矿、地块、蓝图、建拆、机器、移物、冶炼浇铸和冒险等成功动作触发背包检查。合成按实际步骤，普通炉取出产物按烧炼，冒险按服务端胜利和可证明的敌人类型计数。网页没有玩家实际移动、近距离实体会面、铁砧或任意实体 NBT 证据，相应要求只显示真实进度。过去制作统计不会回填。详细覆盖与风险见实现报告（未随仓库发布）。

**离线检查**。在本模块运行 Gradle `--offline compileJava`，BQ 编译依赖默认从本机既有整合包读取，其他路径可用 `-PquestJar=绝对路径`。再从仓库根运行 `node gtnh-web-terminal/scripts/quest-offline.cjs`、`node gtnh-web-terminal/scripts/quest-edge.cjs`、`node gtnh-web-terminal/scripts/sync-offline.cjs` 和 `node gtnh-web-terminal/scripts/workshop-offline.cjs`。Java 夹具使用本地 JDK 21、Gradle 缓存和临时文件，支持 QUEST_JDK、QUEST_JAR、QUEST_SRG、QUEST_GT_JAR，默认从 BQ 同目录读取 gregtech-5.09.54.279.jar。地图测试使用 Edge、Playwright 和默认库 gzip，可用 QUEST_JSON 覆盖路径。实服已验证离线账号无玩家实体推进、OreDict 消耗提交、领奖与正常重启持久化（见下节）；多人同步、崩溃恢复、全部系统逐项实服及实际 tick 负载尚未验证。

### 历史实服验收（8767，2026-12-29，早于 Foundations）

当时的正式包 SHA-256 `F9876AC8AE99E64064329DDE7FD20C99800ED4CB78F413EA90DC6EADBCB43E35` 部署在唯一长期服 8767（历史记录）（任务系统实服验收所用构建为 `1F84…`，之后依次加入离线用户名记忆与同步残留请求清理、官方中文任务译文接入；此前中间构建 `BA96…` 在真实 OreDict 匹配时暴露生产映射错误，已修复后重新构建）。部署前、后任务/玩家数据备份位于服目录 `backups/quest-before-full-20261229-012515` 与 `backups/quest-after-live-before-fix-20261229-013920`，旧网页包备份 `backups/webterminal-before-sync-name-20261229-075337.jar` 与 `backups/webterminal-before-quest-i18n-20261229-115040.jar`。验收使用普通账号 `CodexCheckyrk4np`，没有 MC 客户端登录、没有构造玩家实体、没有管理员命令或赠物。

- **地图与只读。** 真实页面显示 47 个章节选项（46 条任务线和“未编入章节”），And So, It Begins 为 46 个节点、94 条 SVG 连线；支持搜索定位、缩放、拖动和 390px 手机视口。只读打开地图前后 `GTIdleTrial/betterquesting/QuestProgress` 都不存在，没有因查询建档。
- **无实体任务推进与实时刷新。** 地图保持打开时，在另一标签页用普通采集 UI 收集 8 泥土；背包 0→8 后地图约 0.9 秒内自动把 Your First Night 从“进行中”变成“可领取”，无需手动刷新。领取后苹果 0→1、状态变为“已领取”，`QuestProgress/71f5f4b4-652a-388b-9341-81bd888349a4.json` 建立；正常停服重启后仍为已领取，泥土 8、苹果 1 保持。
- **修复后 OreDict 与消耗提交复验。** 用普通采集 UI 收集 9 砂砾并采 6 根白桦原木，Sticks 'n Stones 的“沙砾 9/9、logWood 5/5”自动完成；点“提交物品”后原木 7→5、消耗目标 logWood 2/2、状态变为“可领取”；网页领取得火把 ×1、幸存者币$5 实际入包，无 500、无 questWarning。旧版 `BigItemStack.hasOreDict()` 在专服触发的 `Item.func_150895_a` 缺失异常已修复；修复后 `mine.heartbeat`、提交与领取日志无该异常。
- **实服覆盖边界。** 本轮实服只逐项验证了手采/探矿系进度触发、OreDict 要求、消耗提交、固定物品领奖和正常重启持久化；合成、击杀、流体、队伍、自动/重复领取、满包、崩溃恢复等由离线 Java/HTTP 与 Edge 测试覆盖，未逐项在实服操作。35 个 location 与 1 个 meeting 目标无法由现有网页动作产生（没有真实角色移动或周围实体），只读取并显示真实条件，不伪造；纯网页仍不能完成全部 3,798 项。在线队友期间暂停网页写入、真实共享领奖和多人同步未在实服验证。
- **独立回归。** `npx tsc --noEmit` 通过；`npx vitest run --dir tests` **273/273** 通过；`node gtnh-web-terminal/scripts/quest-offline.cjs`（含旧版本缺失方法复现、HTTP 200 无 questWarning、OreDict 匹配、提交/领奖/重放保护）通过；`quest-edge.cjs` 1280px 与 390px 通过；`workshop-offline.cjs` 通过；Gradle `reobfJar --offline` 构建成功。证据：[完整任务地图](../docs/assets/gtnh-web-terminal-quests-01-map.png)、[Sticks 'n Stones 已满足目标](../docs/assets/gtnh-web-terminal-quests-02-progress.png)、[可领取](../docs/assets/gtnh-web-terminal-quests-03-ready.png)、[已领取](../docs/assets/gtnh-web-terminal-quests-04-claimed.png)、[手机端](../docs/assets/gtnh-web-terminal-quests-05-mobile.png)。

## 在现有服务器开局

现有服务的网页端按配置绑定受信网络地址的 8767 端口，Minecraft 使用 `127.0.0.1:25577`（`GTIdleTrial`）。不另开服、不新建世界、不用管理员夹具。下文历史记录中的其他端口和存档只用于追溯。部署、配置变更与实服验收由 lead 在该服安排。

网页开局需要 `general` 下的 `B:allowProgression=true`，付费扩建与补顶还需要 `B:allowPlatformBuild=true`。两项默认关闭。关闭开局模式时不会回退到全服工厂视图。离线登录仅凭名字，务必限制在本机或可信网络。网页归属不是 Minecraft 客户端的领地保护。

1. 登录后在「区块」明确选择位置，初始化背包并申领一次免费 16×16 露天平台。只建草方块地板、围栏和火把，不赠工具、原料或机器。候选地位于出生区域 7×7 范围，排除中心。
2. 打开「手动采集」，点「探索 48×48」找原木、甘蔗和黏土。指向方块本身按住左键或触屏长按。键盘聚焦方块后按住空格或回车。松开、移出目标、失焦或切页都会停止。基础资源按服务端时间结算，不后台排单；砂砾合成燧石，原木和燧石做工作台。在「蓝图」用 3D 地面选址，旋转、查看材料，再确认。
3. 在「合成中心」选择目标与数量（1–64），先看递归步骤、工位和缺料。工作台配方要求实际放好的工作台。先查木镐、木斧、木铲和木锄。取得纸和工位后再探索匠魂工具。这里是开局配方规划，不是 AE2 网络，不自动采矿、烧制或代领任务奖励。
4. 用镐采圆石。普通炉可露天放置；输入、燃料和产物是实体炉的三个槽。普通蓝图包括工作台、熔炉、炼药锅、箱子、双箱、三连炉和组合工坊。清空设备再拆，确认时重新校验库存与空间。
5. GTNH 2.9.3 不支持沙子或玻璃粉直接入普通炉。烧圆石取石头，做燧石研钵；挖黏土方块获得黏土球，再磨成小堆黏土粉，四合一，制作陶桶坯并烧制。在「水」方块下选烧制好的空陶桶，再按住水源装满一桶，和沙子、砂砾、黏土粉做砂浆，以木模做焦黑砖坯，再用普通炉烧制。
6. **先在蓝图选匠魂冶炼炉，固定落点核对燃料，再备料。** 即使还缺部件，也可以查看本区块是否有候选岩浆源、背包是否有能加入新炉的燃料。候选源不预留，不能推算桶数或保证够用。无源且无燃料时，建议暂停备料。若仍要放置，须勾选风险提示并再次确认。网页不能拆炉。七块结构含控制器、燃料槽、排液口、两块焦黑砖块、龙头和浇铸盆。实际取岩浆仍逐次检查同块真实源和烧好的陶桶。
7. 研磨沙子和燧石，合成玻璃粉。在「冶炼浇铸」加燃料、投料、等待熔化、浇铸并取回透明玻璃。补顶选择同种材质 256 块，不混用普通玻璃。完整顶棚是 GT 设备准入条件，不代表所有 GT 机器均可网页放置。

### 离线用户名与断线恢复

离线登录成功或恢复有效的离线会话后，网页会把服务端确认的玩家名原样保存在当前浏览器的 `localStorage`，键为 `gtnhwebterminal.player`。仅记最近一个有效离线名，失败登录和 Microsoft 登录不会覆盖它。该项不含密码、Cookie、令牌或 UUID。会话失效或退出后，登录页会预填空的用户名框，仍需自己点「进入终端」。手机输入框关闭自动大写和自动纠正，请核对大小写，离线玩家身份与名字的精确拼写有关。

同一浏览器配置下访问同一来源的人可以看到这个名字。退出或只清 Cookie 不会清除记忆。共用设备请先退出，再清除该站点数据。协议、主机名或端口不同会分开保存，例如主机名和直接 IP 各记各的。浏览器禁止本地存储时仍可手动登录。

工厂快照与背包同轮读取，两项都成功后才一起更新。某项断网、解析失败或整轮超过 7.5 秒时，会清理本轮计时器并取消仍在等待的读取，保留上次数据并显示「未同步」。会话过期收到 401 时返回登录页。自动同步默认开启，前台空闲时每 1.5 秒检查一次。关闭自动同步或切到后台会停止当前自动轮询，切回前台且开启自动同步时会尝试刷新。网络恢复后，下一轮成功即可解除锁定，也可点「立即刷新」。同步重试只读数据，不会重发操作。若先前提交结果不明，请先核对任务和背包。

2026-12-29 在 8767 上用真实 Edge 手机视口验收：离线登录后 localStorage 保存精确用户名 `CodexCheckyrk4np`；清除 Cookie 重载后登录页预填该名字且没有自动登录，点击进入成功；断开浏览器网络后页面显示「同步失败，已暂停操作。Failed to fetch」并保持自动同步，恢复网络后无需刷新自动回到「已连接」，本轮到结束的挂起读取为 0。离线回归 `sync-offline.cjs` 8/8（含移除清理后能复现残留请求的反向对照）；旧版问题与调查、修复与测试见本地验收记录（未随仓库发布）。

从仓库根运行 `node --test gtnh-web-terminal/scripts/sync-offline.cjs`，用本机 Edge 和 `playwright-core` 离线验证。脚本拦截页面和 API 请求，使用模拟身份与响应，不启动服务器。

### 一炉一箱的开局核对

普通炉和单箱均可露天建造。先检查独立的普通炉蓝图，材料区会显示当前注册的圆石、陶桶坯烧制结果，以及背包中普通橡木原木的实际燃烧 tick。合成一台炉需要 6 圆石和 3 燧石，单箱需要 4 原木、4 木板和 1 燧石。按合成中心现有材料重新规划，独立报价不预扣材料。

2026-12-25 在 8767 用普通账号从已有工作台和背包续玩。[自建普通炉和单箱](../docs/assets/gtnh-web-terminal-p0-02-workshop.png)后，第一批用 4 橡木烧 6 圆石，[炉输出 6 石头](../docs/assets/gtnh-web-terminal-p0-04-stone-output.png)。在 3D「转移」将 6 块送入箱子，取回 5 块，两次实际移动量均与请求一致。用 5 石头和 2 燧石做研钵，磨 20 个黏土球得 20 小堆黏土粉，合成 5 黏土粉后做 1 陶桶坯。第二批用 1 橡木[烧出空陶桶](../docs/assets/gtnh-web-terminal-p0-11-fired-bucket.png)，取回后在水源装满。关页重登后[箱内仍有 1 石头](../docs/assets/gtnh-web-terminal-p0-14-relogin-chest.png)，炉三槽全空，背包 41 槽的数量、指纹和可见耐久一致。随后零在线时优雅停止并重启同一 8767 服，重新读取 41 槽（45 件物品）、工具耐久、3 个节点、炉三槽和箱内 1 石头，逐字段与重启前一致；[重启后的页面](../docs/assets/gtnh-web-terminal-p0-16-after-restart.png)也正常显示。

### 采集、造纸和冒险

**手动探矿 v3**　每次主动探索创建一条账号私有的模拟记录。历史选择器可以回访，点「更早」继续翻页。初始显示可采的木种、地表材料和裸露矿的材料与格数。探索本身不入包，也不分配、加载或挖掘实际区块。

- 原木、甘蔗、黏土在当前区域内有限，卡片区分「本区未见」「可采 n」「已采完」。原木分木种保留物品元数据。黏土按 `BlockClay` 每块四个黏土球，甘蔗按 `BlockReed` 每节一件。可以徒手，原木可用斧，黏土可用铲。
- 泥土、沙、砂砾、圆石、水仍可常采，不用探索。圆石需要镐，砂砾直接给砂砾。水用 Forge `FluidContainerRegistry` 转换烧制空陶桶，每次装一桶。
- 选镐，按住唯一的 1×1 中央孔向下挖，松开即停。点「沿层」追当前层，或在下拉框回访已挖开的层。露头下拉框可以直接选择地表矿。若孔口和露头重合，两条路径共用同一份。工具只支持已有的原版与匠魂起步工具。每次入包前复核工具、采掘等级和背包空间。GT 矿石用 `GTOreAdapter` 的普通石质天然矿掉落，时运 0、无精准采集。未注册、等级不足或无有效掉落会停止，不能跳过发物。
- 路径预先固定，沿层相邻的连续围岩压成一次圆石采集。一个面到头、见到石头或孔到底均不代表采尽。最后一份主体矿成功入包才提示采尽，散矿和剩余地表资源仍可采。记录永久保留，只有确认「移除」才销毁未采物与进度，已入包物品不变。页面不显示候选矿脉名称和隐藏储量。

**造纸与空白模具**　请在图鉴查看本服最终注册的纸配方。GT5U 早期注册的三甘蔗配方会被整合包移除，终端不再保留。可查木末和水桶等路线，原料与工位仍须实际具备。缺纸时先走原版木工具路线。模具加工台、部件加工台与工具装配台沿用匠魂接口，工位物品必须能真实取得。

**冒险与回合制战斗（第 5 批，本地版）**

1. 在本人运行中的 Terminal 申领地打开「冒险」。林缘距 2，找僵尸或蜘蛛。废矿距 3，防备蜘蛛和骷髅。断壁遗迹距 4，可能遭遇远射或闪现。按主世界平原实际刷怪表过滤路线并加权抽一只，只接受明确支持的注册类。进入路线不改变角色位置或维度。侦察停止手采，正在追踪动物时先退出追踪。
2. 在武器和盾牌栏选择实物，点「确认装备」。不跟随电脑快捷栏。木矛射程 2，剑和空手射程 1。未带标签的原版弓射程 4，先拉弓再立即攻击，消耗一支普通箭和弓耐久。矛与弓不能配盾。木盾、皮盾在受击时分别抵消 1、2 点并磨损，然后计算防守和甲值。装备损坏可在工坊补做。战斗外可在背包内选择两件无标签、可修理的同类受损装备合修，按原生工作格消耗两件并将结果放回第一格。附魔、改名和特殊工具不走此路径。穿脱甲修改同一套真实装备。
3. 迎战保留距离，伏击需饱食度至少 7，增加 3 点疲劳并贴近抢一拍。进逼、后退各一格。看见近击可后退，防守减半伤害并阻止蜘蛛扑缠，缠身时可攻击或防守。拉弓、蓄火后的下一次敌方行动会射击。换装、穿脱和吃饭也让对方行动，餐桌进食同样如此。普通动作间隔 10 个有效 tick，战中进食间隔 32 tick。等待不会清除敌方意图、触发反击或让敌人回血。第 30 回合结束还未取胜则撤回。
4. 绕行、撤离、战败自动解锁手采与牧场，分别休整 40、80、160 个有效 tick。战败保留至多 1 点生命，不治疗已有低血量，不影响原版死亡规则。胜利按 doMobLoot 与无抢夺的基础掉落结算。满包时整组保留，先腾空间再领取，不重新抽取、不能开始下一次侦察。可用蛛线、皮革和木棍尝试制作木矛。
5. 遭遇和掉落承诺保存在世界目录 gtnhwebterminal-battles 下，按 UUID 隔离。战斗记录按需载入，暂停申领、失票或关服不补时。出现未确认的 .pending 需要核对同一时间的背包、身体和战斗数据，勿自行重放。冒险与牧场使用不同记录。其他库存、合成和工厂操作仍可用。

- **饱食度与回血。** 玩家 health 与 `FoodStats` 的真实 NBT 字段持久化；离线时由原服务器 tick 按 1.7.10 `FoodStats.onUpdate` 推进：受伤且饱食度≥18 时每80 tick恢复1点并增加3 exhaustion；exhaustion>4 先扣饱和度再扣饱食度。只有玩家自然回血，敌人不回。仅能消耗背包里真实 `ItemFood`（验证槽位指纹，每次1件），按真实饥饿/饱和度值和原版可食条件应用。不直接加血，仍需等待自然回血；第 3 批通过 AppleCore 和 Spice of Life 处理普通饮食。暂不处理附带药水或毒素的食物。

### 此前实服验收（8767，lead 验证）

- **此前八卡版采集已验证，以下实服数据不含 v3。** 免费首块为露天草方块平台，初始背包为空。浏览器按住方块本体出现裂纹，原版 Ogg 请求返回 HTTP 200，松开即停。挖 12 块黏土得到 48 个黏土球，甘蔗可采集。`mine.start` 对 `paper`、`string`、`clay_ball` 均返回 HTTP 400。
- **冒险和饱食度已在唯一长期服8767实服验证。** 免费账号用空手与蜘蛛战斗：每次点击只扣一次攻击，立即第二次被 `攻击间隔未到` 拒绝；挨打后 health 从20降至18，等待自然回血后回到20，同时 `saturation` 从5降至4、`exhaustion` 2.9，敌人生命不回升。按住手动采集时开始冒险，旧心跳与新 `mine.start` 都被409拒绝；战斗中 `craft.plan` 仍返回200。`hunt.flee` 后手动采集立即恢复。重复160次开始/逃跑得到骷髅61、僵尸51、蜘蛛44、末影人3、恶魂1，符合刷怪表100/100/130/10/1。空手打败蜘蛛16回合后真实入包线×2，胜利解除采集锁。
- **尚待验证。** 护甲正减伤和穿戴写回按真实1.7.10类和属性做静态契约检查；没有用管理员赠物给测试角色装备或食物，未实服吃真实食物。普通食物与 GT 土豆串走同一套营养及饮食历史接口，若后续要验证一顿饭的完整闭环，应从正常玩法取得食物。

### 手动探矿 v3 实服验收（8767，2026-12-27，lead 验证）

正式包 `8AD1FB8BC0AE11E87FADF8FBECDB37C10C63A3DBACD22E37256526C4A8F922C5` 已部署到唯一长期服 8767；原包备份为 `backups/webterminal-before-manual-v3-20261227-002715.jar`。用普通账号 `CodexCheckyrk4np`（非 OP）在 `GTIdleTrial` 实测，未使用管理员赠物、新账号、新地块或新世界。

- **探索与读取。** 在网页点「探索 48×48」生成记录 #1「白桦林」：`exposed=0`、地表 `log:2=538`，探索前后背包不变；返回字段不含 `remaining/salt/seams/positions/seed/mix`。旧入口 `mine.start resource=log/reeds/clay` 不带区域均被 409 拒绝；过期 `mine.explore latest=0` 也被 409 拒绝。[探索后的页面](../docs/assets/gtnh-web-terminal-manual-v3-01-explore.png)。
- **有限地表与常采。** 原木、黏土在真实页面按住采集：白桦原木库存 538→537，实际入包白桦木 ×1；记录 #3「平原河岸」的黏土库存 94→93，入包黏土 ×4（黏土球总数 32→36）。记录 #1 的沿层挖到「这一面已采完」时 `exhausted=false`，仍可继续向深层；该记录到第 2 层仍可继续。
- **中央孔、沿层与工具。** 选择账号自带的匠魂镐，按住唯一的中央孔向下：深度 0→1，路径 `["石头"]`、第 1 层侧面随之解锁，入包圆石 ×1，镐耐久 90→89。随后松手切到「沿层」并继续手挖，依次得到圆石、GT 贫瘠煤矿石和更多圆石。[沿层采到真实 GT 小矿](../docs/assets/gtnh-web-terminal-manual-v3-05-gt-ore.png)。
- **真实 GT 掉落与采掘等级。** 沿层贫瘠煤经 `GTOreAdapter` 实掉「煤炭 ×1、粉碎的Coal矿石 ×1、含杂石粉 ×1」；露头贫瘠煤实掉「粉碎的Coal矿石 ×1、含杂Coal粉 ×1」，同时露头由 2 格降到 1 格、`exposed` 20→19、镐耐久 87→86。露头贫瘠磁铁矿要求「需要采掘等级 1 的镐，当前等级 0」，被服务端拒绝；背包、镐耐久和该记录均未变化。[工具等级拦截](../docs/assets/gtnh-web-terminal-manual-v3-07-tool-level-gate.png)；[实际露头煤炭掉落](../docs/assets/gtnh-web-terminal-manual-v3-08-outcrop-ore.png)。
- **移除、重开与重启。** 直接刷新并重新登录后，记录 #1/#2 的 revision、进度、背包和工具耐久保留；`mine.explore latest=0` 的过期请求不新增记录。通过页面确认移除记录 #2 后，`mine.read` 返回 404，背包数量不变，历史只剩 #1；再次探索获得 #3 而非复用 #2 的编号。对 8767 做一次控制台 `stop` 后重启，重启前的记录 #1（revision 4、depth 1、白桦原木 537）、记录 #2、实际入包物品和镐耐久 87 全部保持。
- **尚未在实服闭环。** 测试到的浅层只有岩石与贫瘠小矿，且账号这把镐的采掘等级为 0，没有实服碰到可采主体矿；完整挖完一条矿脉并触发「这条矿脉已采尽」由离线 Java 回归（含最后一次主体矿入包、耗尽标志与孔口/露头共用）覆盖，未在实服耗尽一整条矿脉。砂砾、水、甘蔗的既有真实采集方式/容器要求保持原实现；本轮实服取证集中在原木、黏土、圆石和 GT 贫瘠矿。地表四场景等权样本、覆土厚度与露头接触率仍是下文「地表基准待校准」「模拟边界」列出的条件假设，并非本服实测概率。

### 资源和离线验证

- 手采用 Canvas 自绘资源面、白桦、中央孔及 10 个破坏阶段，按当前绘制结果同步命中掩码。原版贴图可用时才替换，缺失不影响按住采集。
- 打击使用 `step`，破坏使用 `dig`，原木、砂砾类、沙、甘蔗、圆石对应 wood、gravel、sand、grass、stone。水没有挖掘裂纹，装满时播放原版 `liquid/splash`。首次按住方块解锁 Web Audio。服务端默认从工作目录相对路径 `../Prism-Portable/assets` 读取 `indexes/1.7.10.json` 和 `objects`，可用 JVM 属性 `gtweb.minecraftAssets` 指定其他本机客户端资源目录。接口只接受指定名称，校验大小、Ogg 标识与索引 SHA-1。音频为 Ogg Vorbis，文件缺失或浏览器不能解码时静音。
- 原版素材归原权利人所有，仓库的代码许可不覆盖这些素材。音频不打包进 jar。向浏览器提供资源前须单独核对其使用范围，参见 [Minecraft EULA](https://www.minecraft.net/en-us/eula) 和[使用指南](https://www.minecraft.net/en-us/usage-guidelines)。
- 在仓库根目录执行 `npx tsc --noEmit`、`npx vitest run tests/terminal`、`npm run build:terminal3d`。运行 `node gtnh-web-terminal/scripts/workshop-offline.cjs` 可用本机 Edge 检查全缺图、静音和操作回退。可显式设置 `GTWEB_MC_ASSETS` 测试本地音频。浏览器请求均由夹具拦截。
- 编译主类后运行 `node gtnh-web-terminal/scripts/runtime-assets-offline.cjs` 检查合成资源。可用 `GTWEB_CLASSES` 指定待测类目录，命令末尾可附本机 GTNH runtime 根路径进行 2.9.3 只读比对，包含首章和全库译文覆盖检查。
- `progression-e2e.cjs` 和 `progression-ui-smoke.cjs` 会实际写玩家数据、占用地块并消耗材料，仅供 lead 在原有服务器明确安排。须显式指定 8767 地址、玩家名和与之匹配的 `GTWEB_LIVE_TEST`。这些脚本不属于离线测试。 旧脚本中的原木等无限采集调用不适用于 v3，不能直接用来验收新版。

## 主世界实体平台

免费首块固定为草方块地板、露天、火把照明，不扣材料。付费扩建时展开「新建区块 / 补顶」，无需先有机器。地板可选草方块、泥土、圆石、橡木板，每块用 256 个地板方块和 60 个木栅栏。扩建默认选草方块、玻璃顶和火把，不要求萤石。付费草地需实际持有 256 个草方块，泥土可另选。原有地板按实际方块识别，草与泥土混合时以多数材质作为补顶键，快照用 `grassCells` 记录草的位置（局部 z × 16 + x），不会重铺。

| 方案 | 玻璃 | 火把（栏上＋地面） | 萤石 | 空平台地面 GT 机位上限 |
|---|---:|---:|---:|---:|
| 露天＋火把 | 0 | 8＋9 | 0 | 0 |
| 玻璃顶＋火把 | 256 | 8＋9 | 0 | 187 |
| 玻璃顶嵌萤石 | 240 | 8＋0 | 16 | 196 |

露天平台可选「补玻璃顶」，只收 256 块玻璃，不动原地板、照明或箱子。相邻区块独立计价，围栏不共用。机位是围栏内 14×14 扣除地面火把后的理论上限，箱子、管道和通道另占空间。3D 根据平台快照绘制，围栏按模板示意，不能代替实际光照检查。

付费建造需同时开启开局和建造。材料仅从当前玩家快捷栏和标准主背包 0–35 槽扣除，限对应原版物品或开局模式指定的匠魂透明玻璃、元数据 0、无自定义 NBT。确认时服务端重新验地、验料；常规失败尝试撤回新增方块，不能保证断电时跨存档原子性。

个人工坊以主世界出生点 X、Z 各加 8 所在区块为中心，向各方向最多 3 个区块。新建要求 Y=199–205 全空；补顶要求 Y=205 全空。地面 Y=199，机器层 Y=200，顶棚 Y=205。玻璃顶必须完整，萤石顶灯使用局部 X、Z 均为 3、6、9、12 的 16 个交点。地面火把使用 3、8、12 的 9 个交点。

网页蓝图在本人平台内检查布局。工作台、熔炉和炼药锅可露天放置，须在围栏内避开火把。完整顶棚用于网页机器准入。原版放拆不受 Terminal 干预，拆顶不会自动撤走已有机器。

### 旧演示平台（非玩家建造入口）

旧 OP 模板仍为泥土地板和萤石玻璃顶，`gtweb platform cost` 只报价这个模板。它不参与免费领取或玩家扩建，也不会自动改建旧地板。

控制台或 OP 命令：`gtweb platform cost` 报价；`gtweb platform check` 检查落点、照明、玻璃顶常规怪物生成面及机器降水暴露；`gtweb platform build` 补齐模板；`gtweb platform restore` 仅供演示区修复，在防雨检查后补回缺失的演示研磨机并核对原箱内容，不扣玩家物品。不要用 `gtweb fixture` 修补，它会重置机器和箱子。检查不改变全服规则，也不阻止模组特殊生成或外来生物。

## GTIdle 存档第一阶段导入

**本机唯一服务器已经导入，不要重复 apply。** 网页使用服务端配置的受信地址和 8767 端口，游戏连接 `127.0.0.1:25577`，世界 `GTIdleTrial`。主世界 `/tp -122 200 202`（需权限），脚下泥土、两格净空已检查。

### 2026-12-15 存档试迁移验收

- 共 306 个设备和容器，写入 51 个单方块设备、8 个单箱和 14 个双箱。另 172 个属于其他维度；主世界跳过未部署 18、缺位置 10、结构成员 6、类型不支持 27。按画布相对位置重排，非原坐标复刻。
- 这 22 个箱子的原库存为 17,250 件。服务端写入后 `save-all` 成功；网页快照读回 367 叠、16,947 件，无容量溢出。再运行 `check` 显示 73 个目标均被占用。
- 303 件差额：按白名单和数量推算，c71 的 `mod_IndustrialCraft2_itemBarrel_0`、`forestry_colony` 各 1，c91 的 `searedCasing` 1、`carpenterBlock` 7，c264 的 `cokeBrick` 22，c199 的 `graphiteGem` 271。原始 JSON 未改。
- 快照显示 34 台基础机器、37 个箱子方块，包含平台自带的研磨机和空箱。双箱按两半显示；非基础机器及原版设备不一定出现在网页。自带研磨机占用一处内部火把位置，建成时实测 16 根火把，最低方块光照 9。未复测密集布置设备后的全平台光照。
- 未还原玩家背包、机器缓存与加工进度、流体、多方块、花园和下界。426 条连接与 80 条网络记录未接入实体管线，产线不会按原档自动运转。

### 旧迁移流程记录（本机勿重复执行）

仓库根目录执行 `node gtnh-web-terminal/scripts/gtnh-import-plan.mjs "输入存档路径"`，输出到模块内的 `build/import-plan.json` 和 `docs/gtnh-import-plan.md`。脚本只按名称估计类型，不校验注册表，不是导入器输入；最终以服务端预检为准。

使用 `reobfJar` 的正式包，不能部署 `-dev.jar`。准备好主世界出生点偏移 (+8,+8) 所在的已加载演示平台、地面 Y=199 和玻璃顶 Y=205，先停服备份。此次离线备份为 `terminal-import-8767/GTIdleTrial-offline-1215`。命令本身不限制世界名称。本机不另建测试世界，也不重复导入。

将原始 UTF-8 存档（最多 4 MiB）复制为服务端工作目录下的 `gtweb-imports/trial.json`，避免终端中文文件名编码问题。由 OP 先预检，确认 `blocked=0` 并接受跳过项及容量限制后才执行写入：

```text
/gtweb import trial.json check
/gtweb import trial.json apply
/save-all
```

预检不写入。写入前发现任一目标受阻，整批拒绝；执行中失败可能留下部分方块，需停服从备份恢复。导入后不要使用 `fixture` 重置现场，`platform check` 仅适合空演示平台，会把新增设备判为障碍。

## 物品手册

在背包、装备和容器上悬停查看属性，按 **R** 查来源、**U** 查用途，或右键打开手册。手机上选中背包物品后点「详情与配方」，也可点装备、箱子、机器中的物品图标。Esc 关闭。手册只读。要消耗材料合成物品，请在「合成中心」预览并确认执行。

![从箱子查橡木的用途](../docs/assets/gtnh-web-terminal-recipes.png)

索引来自当前服务器的 GT 研磨机、熔炉和可解析的 Minecraft/Forge 有序及无序合成表。每页 8 条，替代材料显示示例与候选数，独立标注概率产物。修改注册配方后需重启。未覆盖全部 GT 机器、特殊动态配方或完整客户端工具提示。能查到来源不代表现有库存满足配方。

`POST /api/v1/recipes` 使用登录会话和 JSON：`from` 为 `player` 或节点 ID，`fromSlot` 是槽号，`expectedFrom` 是槽位的 `stamp`，`uses` 为布尔值（true 查用途），`offset` 从 0 开始。过期槽位返回 409；结果位于 `result.recipes`，按 `more` 和 `nextOffset` 翻页。

### 工厂主工作区

桌面左侧常驻 3D 工厂，右侧独立滚动。手机上下分屏，点「放大工厂」或「放大工具」可单独操作，再点返回。切换手动采集、冒险、合成、背包、检查器、蓝图、冶炼浇铸和区块时沿用同一个相机。工坊功能按服务器开局设置和领地状态显示。

| 操作 | 用法与边界 |
| --- | --- |
| 相机 | 拖动平移，滚轮或双指在指针位置缩放，点小地图定位，双击设备或标签聚焦。点击缩放百分比恢复 100%，居中适配当前场景。画布聚焦时可用方向键和 Home，也可用 `+`、`-`、`0` 和 `F`（放大或返回）。 |
| 图层与维度 | 名称、节点 ID、玻璃顶棚和小地图独立开关。只列出快照中有设备或区块的维度。选址锁定主世界，临时隐藏标签和顶棚。 |
| 选择 `1` | 点设备或标签高亮，检查器显示对应机器或箱子。基础 GT 机器可查看状态、槽位、进度、EU、EU/t 与输入电压电流，并暂停或恢复。只读设备保留权限限制。点工作台可进入合成，普通熔炉用专用三槽面板，匠魂控制器可进入冶炼浇铸。 |
| 转移 `3` | 选来源、物品和数量，点设备或用下拉框指定目标，再点「转移物品」。一次提交一次 `inventory.move`，GT 机器只取输出、只送输入。熔炉原料与燃料可在检查器明确选槽。转移期间暂存蓝图，返回蓝图会恢复预览。 |
| 背包 `B` | 拖动或点击两格整理，可选数量。搜索只高亮匹配物品。右键或「详情与配方」查看手册，悬停、聚焦或选中物品后用 `R` 查来源、`U` 查用途。输入框和选择框内不触发工厂快捷键。 |
| 建造 `G` / 拆除 `Delete` | 选择蓝图，移动指针预览，右键、`T` 或按钮旋转。点地面固定落点，也可填写区内坐标。「核对蓝图」回到材料与位置检查。报价通过并二次确认才写入。拆前先清空，匠魂冶炼炉暂不可拆。`Esc` 依次用于退出放大、退出选址或取消背包选择。 |
| 区块 `5` | 领取起始地块或选择服务端提供的新建、补顶位置，核算材料后确认付费建造。 |

**尚未接入的 GTIdle 操作**包括移动或旋转已放置机器（`4` 未绑定）、批量搬迁或移除区块、拖接物品管、流体管和电缆、编组以及电网和流量覆盖层。当前接口没有这些世界写入能力或网络遥测。转移只搬运这一批物品，蓝图旋转只作用于预览。

[桌面工作区](../docs/assets/gtnh-web-terminal-factory-desktop.png) · [建造与缺料核对](../docs/assets/gtnh-web-terminal-factory-blueprint.png) · [手机分屏](../docs/assets/gtnh-web-terminal-factory-mobile.png) · [手机放大工厂](../docs/assets/gtnh-web-terminal-factory-focus.png) · [手机冒险](../docs/assets/gtnh-web-terminal-factory-adventure.png)

以上截图来自无头 Edge，以本地前端文件覆盖浏览器静态资源，登录、快照、背包和报价来自已有 8767 服务。测试账号只有只读工作台。可在仓库根目录运行 `node scripts/verify-terminal-workspace.mjs` 复测多维度、机器启停、熔炉和物品转移。该脚本使用断网 Edge 和测试数据，所有请求都由脚本拦截。

`inventory.move` 的 `expectedFrom` 和显式目标的 `expectedTo` 取自最近一次读取的槽位 `stamp`，空格为 `empty`。旧客户端可省略，新页面会提交。内容改变返回 409，由用户核对后重新选择，不自动重试。写入后核对两端，保存失败尝试恢复；只回写被修改的主背包槽。不能保证断电、进程退出或模组拒绝恢复时跨存档原子提交。

#### 等距工厂的原版材质

登录后，`src/render/platform.ts` 从同源受保护接口获取 20 张方块面和 4 张箱子图。下面列出有原版资源时的取样规则。缺图、损坏或尺寸不符只对当前面使用自绘图案。

- `minecraft/textures/blocks/` 中的 `crafting_table_top/side/front` 分别用于工作台顶、侧、正面。按终端朝向显示正面，工作台快照缺少朝向时默认朝南。普通炉使用 `furnace_top/side`，依据快照 `active` 切换 `furnace_front_on/off`。朝北或朝西时炉口在背面。
- 炼药锅用 `cauldron_top/side/inner/bottom` 表现锅沿、侧壁、内底和底部。地板、围栏、顶棚与照明取自原版草方块、泥土、圆石、橡木板、玻璃、火把和萤石。草顶及侧面蒙版采用固定平原色调，未读取存档的逐格群系颜色。
- `minecraft/textures/entity/chest/` 中的 `normal.png`、`trapped.png` 为 64×64，对应的 `normal_double.png`、`trapped_double.png` 为 128×64。按箱盖、箱身与锁扣分别取样，双箱用连续箱盖和一个锁扣，两半库存仍独立。箱盖固定闭合，炼药锅未表现液面，围栏、火把和顶棚保留简化几何。选中高亮、面明暗与接触阴影由等距渲染器叠加。

以下三图来自 **1440×900 断网 Edge**，使用候选静态文件、归档原图及模拟快照。第二图复用开局记录的位置和朝向，朝北的熔炉和箱子从此视角看不到炉口与锁扣。第三图打开顶棚，玻璃沿用较低的不透明度，以便查看下方设备。旧版实服截图保留作历史记录。

![离线等距视图中的工作台、点燃与熄灭的熔炉、炼药锅、单箱、双箱及陷阱箱](../docs/assets/gtnh-web-terminal-materials-01-faces.png)

![离线重现工作台、朝北的熔炉与单箱，选中工作台](../docs/assets/gtnh-web-terminal-materials-02-workshop.png)

![离线预览橡木板和圆石地板、围栏、火把、玻璃顶棚与萤石](../docs/assets/gtnh-web-terminal-materials-03-platforms.png)

在仓库根目录运行 `npm run build:terminal3d` 后，执行 `npx vitest run tests/terminal-materials.test.js` 核对资源、朝向和裁切，再用 `node scripts/verify-terminal-workspace.mjs` 比对浏览器图集内 16 张合成方块图和 4 张箱体图的 RGBA 像素，检查损坏、尺寸错误和全部缺图时仍能初始化。

2026-12-26 已部署到唯一 8767 服。真实页面（不注入静态文件）加载了工作台、普通炉、单箱与原地块的候选原版纹理；浏览器记录 45 次材质响应且 0 次失败、0 个页面错误，选中工作台显示正常。实服[工作台、熔炉与箱内石头截图](../docs/assets/gtnh-web-terminal-materials-04-live.png)；当时选中的是朝北工作台，炉口和锁扣在背后。

GTNH **2.9.3** / Minecraft **1.7.10** / Forge **10.13.4.1614** 的专用服务端 mod。采集、合成、建造、工厂与回合制「冒险」都可直接在内嵌网页完成，不需要进入 Minecraft 客户端。

> 这不是 GTIdle 模拟引擎。机器、配方、EU、成长进度的规则都只在 GTNH 服务端；页面只是投影和动作入口。网页是玩家的一个终端界面，不是共享口令的另一个管理后台。

![GTNH Web Terminal 页面：WebTester 通过 offline-mode 玩家会话登录后的界面](../docs/assets/gtnh-web-terminal-first-slice.png)

*真实 GTNH 2.9.3 专用服务端（本机测试为 offline-mode）· WebTester 的玩家会话 · 页面内嵌 gtidle-3d 等距 3D 工厂视图、机器卡片和箱子物品栏*

![gtidle-3d 等距 3D 工厂视图：Basic Macerator 与相邻 Chest](../docs/assets/gtnh-web-terminal-3d-view.png)

*3D 渲染器复用 gtidle-3d 的 WebGL2 Renderer；等距图集在浏览器用本服 GT5U 图层和自绘图案合成。GTNH 服务端快照给出机器位置、状态、EU 与物品栏，GTNH→SceneData 适配器把它交给 3D 视图。*

![gtidle-3d 视图：磨粉机运行中](../docs/assets/gtnh-web-terminal-3d-running.png)

*真实磨粉机处理橡木原木时，顶部状态与 EU 条随快照更新；右下的 Chest 仍有 E2E 留下的 Wood Pulp。*

![GTNH Web Terminal 页面：磨粉机运行中，3D 视图与数据卡片同屏](../docs/assets/gtnh-web-terminal-macerator-running.png)

*点击「送入 Basic Macerator」后，真实磨粉机以 2 EU/t 处理橡木原木；进度来自服务端 tick。*

![GTNH Web Terminal 玩家背包：GTIdle 式格子和装备栏](../docs/assets/gtnh-web-terminal-backpack.png)

*WebTester 登录后的真实 GTNH 玩家背包：横向 9 列的格子、GTNH 原生 16×16 物品图标、空格、物品数量和手持槽；装备栏只读。GTNH 的 `mainInventory` 实测是 37 格（36 标准格 + 1 个 mod 扩展格），页面按实际长度显示。*

![GTNH Web Terminal 玩家背包操作后：真实磨粉机产出 Wood Pulp](../docs/assets/gtnh-web-terminal-backpack-after-play.png)

*通过背包 UI 选中格、填数量、合并/拆分/交换，再从 Chest 取原木送入真实 Macerator，并把真实产物 Wood Pulp 取回背包、存入 Chest。*

## 当前切片能做什么

- 新装默认从 <http://127.0.0.1:8765/> 打开内嵌网页。现有长期服的 HTTP 端口为 `8767`，绑定地址以启动日志为准。
- 工厂快照在请求时生成，含本人有效申领内的工坊设备、机器和箱子。
- 领取地块后，可通过 `/api/v1/actions` 提交采集、合成、蓝图建拆、冶炼与「冒险」及进食/穿脱装备等动作，由服务端校验并执行。
- 页面显示机器名称、坐标、EU 缓冲、输入电压/电流、工作开关、进度、机器槽位与箱子内容。
- machine 节点额外带 `tickTimer`、`worldTime`、`raining` 诊断字段，便于确认机器是否真的在 tick（而不只是服务器 TPS 高）。
- **GTNH 玩家背包**（本轮先做）：
  - `GET /api/v1/player/inventory` 只按当前登录 session 的 UUID 定位玩家：在线时读 `EntityPlayerMP.inventory`，离线时读 `world/playerdata/<uuid>.dat` 的 `Inventory` NBT；不接受请求里自选别的玩家。响应包含全部槽位（包括空槽）、物品名/数量/meta、手持槽、占用统计；
  - **首次建档**。还没有档案时 GET 返回 `exists:false`。初始化使用原版基础 NBT、空物品栏、出生点、能力和生存数值，不构造玩家实体。首次进入客户端时各模组扩展数据的初始化仍需真实环境核对。
  - 页面新增 GTIdle 风格的 9 列背包面板：主背包（动态至实际 `mainInventory.length`）、热键栏 9 格和 4 个装备槽。点源格再点目标格移动；上方「移动数量」留空=整组，填正整数可合并/拆分；异类物品在留空时互换。装备槽由冒险面板的 `hunt.equip`/`hunt.unequip` 写回；
  - `inventory.move` 的 `from`/`to` 现在也认同一个保留端点 `"player"`：可在背包内合并/拆分/交换，也可以在箱子/机器输出 → 背包、背包 → 真实机器输入 / 附近箱子之间移动；普通 `inventory.move` 仍不直接写装备槽（400 拒绝）；冒险面板是穿戴/卸下的入口。所有槽位、数量、可放规则仍由服务器主线程校验；
  - 离线玩家的写入是临时文件 → 原子替换，并在 `playerdata/<uuid>.dat.gtweb.bak` 保留一份上一版；在线玩家通过 `openContainer.detectAndSendChanges()` 同步客户端；
  - `src/main/java/.../PlayerInventoryAccess.java` 是唯一的玩家背包访问层；GTNH 的 `mainInventory` 长度按实际数组动态读取（本机实测 37），`armorStart = mainInventory.length`，不要把槽号硬编码成 36。

- **使用玩家的 Minecraft 身份，而不是共享 authToken：**
  - online-mode 服务器走 Microsoft 设备码登录 → Xbox Live/XSTS → Minecraft Services 档案，以 Java 档案的 UUID 作为玩家身份；
  - offline-mode 服务器像离线 Minecraft 一样用玩家名登录，并由 `OfflinePlayer:<name>` 形成 UUID；
  - 浏览器只预填最近一次成功登录的离线用户名，保留原始大小写。隐私边界和清除方法见[离线用户名与断线恢复](#离线用户名与断线恢复)。
  - 登录时在服务器主线程调用 Minecraft 自己的白名单/OP 查询（`func_152607_e`、`func_152596_g`）。白名单启用时，未在白名单且非 OP 的玩家不能登录；
  - 成功后服务器签发随机、不透明、`HttpOnly; SameSite=Strict` 的 `gtw_session` cookie。它存于服务端内存，默认 12 小时，服务器重启后失效；页面 JS 不读取它。
- **gtidle-3d 等距 3D 工厂视图**。
  - `../gtidle-multiplayer/scripts/prepare-assets.mjs` 从本仓库取油猴版 3D 工厂，去掉脚本头后生成 `public/gtidle-3d.js`。两端共享源代码。`src/render/factory-view.ts` 提取自 `src/userscript/widget.ts`，共享可点选小地图、滚轮与双指锚点缩放。小地图样式取自 `src/userscript/styles.ts`，名称和玻璃顶棚可切换，建造选址暂时隐藏遮挡层。用 GTNH 的真实坐标、背包和蓝图报价代替 GTIdle 的存档写回与模拟生产。
  - `src/terminal/adapter.ts` 把真实 `/api/v1/snapshot` 转成 gtidle-3d 的 `SceneData`/`RenderVisual`：保留原区块内的相对位置（重基到 chunk 0,0），映射 LV 磨粉机贴图 `lv_macerator` 与箱子 `chest`，并生成 EU 顶条和运行状态；
  - 等距视图复用 Renderer，保留拖动平移、缩放、居中、悬停标签和点选机器。
  - 选中与检查器共用 `state.machine` 和 `state.chest`；快照刷新时 3D 机器状态、进度、EU 条同步更新，`machine.setWorking` / `inventory.move` 仍只走原来的 `/api/v1/actions`；
  - `/terminal3d.js` 随模组提供，浏览器按 401 个固定槽位合成图集，缺少图层时保留槽位、别名和动画帧。
- **本地贴图**
  - 登录会话可访问 `/api/v1/artwork/texture?path=…` 白名单路径。未命中、损坏或空图标均回退首字或名称。
  - 物品图标解析：GT5U 的 `MetaGeneratedItem` 走反射 `getIconContainer(meta)` 找到真实 `ResourceLocation`（如 Wood Pulp → `materialicons/WOOD/dust.png`）；普通物品先按注册名/元数据找 `textures/items|blocks`，再尝试原版 Item 的 icon-string 字段（如 `minecraft:redstone` → `redstone_dust.png`），`minecraft:log:0` → `log_oak.png`；
  - 灰度判定在后台进行，未就绪时先显示原色。物品图标只近似客户端展示，复杂多层物品可能只有名称。
- **GTNH 原生 i18n（物品、机器、箱子及任务书）**
  - 任务和章节用 BQ 的 UUID 短编码查已有词典中的 `betterquesting.quest` 与 `betterquesting.questline` 键。英文取当前数据库内容。地图无需额外语言包，也不会改写 BQ 属性或进度。
  - 按原版、激活模组、可选 txloader 合并标准语言文件。先铺英文再覆盖简中。根目录 GT 语言配置不参与。
  - `GtnhI18n` 使用独立只读词典，不修改服务器全局语言。保留自定义名称，普通物品按翻译键查找，GT 材料按矿辞关联解析模板（如木末），复杂或缺失的物品名回退服务端原名。
  - `webLocale` 支持 `zh_CN`（默认）和 `en_US`，修改后重启。

- 基础物流与控制动作，全部在 Minecraft 服务器主线程上执行并经过服务端校验：
  - `machine.setWorking`：调用机器的 `enableWorking()` / `disableWorking()`；
  - `inventory.move`：在真实机器/箱子的 `IInventory` 之间移动已有物品堆（只允许从机器输出槽取、向机器输入槽放）。响应里的 `actor` 是当前登录玩家的名字与 UUID。
 - 服务端控制台命令 `/gtweb status`、`/gtweb fixture`、`/gtweb backpackfixture <player>`、`/gtweb importbag <file> <player> <check|apply|claim>`（仅 OP）。`fixture` 会生成一台**已充电的 LV 磨粉机**和一个装有 **2 个橡木原木**的真实箱子，用来验证“原料 → 真实 GT 配方处理 → 产物 → 箱子”的闭环。`backpackfixture <player>` 是本地测试夹具；`importbag` 只允许离线模式的 `GTIdleTrial`，先 `check` 再 `apply`，会把根 `inventory` 写入真实玩家档案，槽位不足的栈保存到同一 NBT 的待领区，腾出槽位后以 `claim` 续领，并拒绝重复 `apply` 或在线玩家。
- API：`/health`、登录接口、`/api/v1/me`、`/api/v1/snapshot`、`/api/v1/player/inventory`、`/api/v1/actions` 和页面；快照、背包和动作需要玩家会话 cookie。详见下方 API 速查。

## 明确还没有做的

- 工坊权限目前按本人 UUID 生效。不支持团队共享工坊，任务队伍独立按 BQ 处理。无完备审计和通用幂等键，限可信网络。
- **online-mode 的 Microsoft 登录链已实现但未端到端验证**：它需要服主配置 `microsoftClientId`；Minecraft Services 的 `login_with_xbox` 通常还要求 Microsoft/Mojang 应用审批（见 <https://aka.ms/mce-reviewappid>）。没有获批应用时，请把它视为未完成的能力，而不是已验证可用的登录。
- offline-mode 的玩家名登录**不是密码认证**；它只适用于本来就把离线玩家当作可信身份的服务器，安全性取决于白名单/OP/网络边界。
- **3D 已绘制平台、设备和箱子**：`edges` 还是空数组，没有线缆/管道网、3D A* 走线、端口或流向动画；不能拖动/移动机器并写回世界，也没有自动布局编辑。
- 3D 贴图覆盖有限：已映射工作台、熔炉、箱子和 LV Macerator 等设备；其他已知机器按名字 heuristic 选择现有图集，未知基础机器退化为纯 casing 方块。尚未覆盖通用多方块、AE2、抽屉、流体和电网层。
- 背包移动只操作主背包/热键栏；随身护甲通过冒险面板穿戴/卸下。不支持向世界丢弃、通用使用或模组背包。任务地图与独立的消耗提交见文首。
- 网页快照本身只读已驻留区块。加载由个人申领生命周期控制。
- 回合动作、距离、缠身和伏击是 Terminal 规则。六类行为模型包含僵尸、蜘蛛、骷髅、末影人、僵尸猪人、恶魂。只有路线池中实际注册的类别可遇到，未开放下界传送。没有仿真复杂弹道、爆炸、特殊变种、模组额外掉落或全部附魔效果。离线验证可运行 node scripts/adventure-rules.cjs、node scripts/quest-offline.cjs、node scripts/workshop-offline.cjs。

## 本机构建与运行

本机已下载并解压：

- GTNH 2.9.3 客户端 Prism 实例：`C:\Users\LiuXi\src\play\gtnh-runtime\client\GT New Horizons 2.9.3`
- GTNH 2.9.3 本机长期服目录 `C:\Users\LiuXi\src\play\gtnh-runtime\terminal-import-8767`
- Microsoft OpenJDK 25.0.5.1：`C:\Users\LiuXi\src\play\gtnh-runtime\jdk\jdk-25.0.5.1+2`（运行 Gradle 和服务端）
- Microsoft OpenJDK 17.0.21.1：`C:\Users\LiuXi\src\play\gtnh-runtime\jdk\jdk-17.0.21.1+2`（Gradle 构建工具链；已把两个 JDK 路径登记在 `C:\Users\LiuXi\.gradle\gradle.properties` 的 `org.gradle.java.installations.paths`）
- Gradle 9.7.1：`C:\Users\LiuXi\src\play\gtnh-runtime\gradle\gradle-9.7.1`

本机离线构建使用已缓存依赖与同版本 Gradle，详见[编译输入与验包方法](../docs/release.md#从本地缓存离线构建)。

~~~powershell
$env:JAVA_HOME = 'C:\Users\LiuXi\src\play\gtnh-runtime\jdk\jdk-25.0.5.1+2'
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
Set-Location 'C:\Users\LiuXi\src\gtnh-terminal\gtnh-web-terminal'
& 'C:\Users\LiuXi\src\play\gtnh-runtime\gradle\gradle-9.7.1\bin\gradle.bat' reobfJar --offline --no-daemon --console=plain
~~~

本机实际验证的是 `reobfJar`：它在 `build/libs/` 产出供生产 Forge 使用的非 `-dev` jar（另有 `-dev` jar 不要装进服务端）。部署由 lead 统一安排。

修改 3D 前端后、运行 Gradle 前，在仓库根目录先打包一次：

~~~powershell
Set-Location 'C:\Users\LiuXi\src\gtnh-terminal'
npm run build:terminal3d
~~~

构建仅处理本项目的 TypeScript 和固定 UV 布局。版本包、模组和语言文件只在运行时由服务端读取。资源来源及缺失时的行为见[发布说明](../docs/release.md#包内与包外)。


> 备注：`gradle build` 会在本机尝试下载 Spotless 的 Google Java Format，因网络超时没有跑完；`reobfJar` 不依赖 Spotless。网络正常时也可尝试 `.\gradlew.bat build`。

现有服务器的终端使用受信网络地址的 8767 端口，以 `GTNH Web Terminal listening at …` 日志为准。本机不运行其他服务实例，不使用重置背包或机器的命令。

- **online-mode 服务器**：在 `config/gtnhwebterminal.cfg` 填 `microsoftClientId`。它应是一个支持个人 Microsoft 账户、开启“允许公共客户端流程”的 Microsoft Entra 应用；完成 Mojang 对 Minecraft Services 的应用审批后，在页面点击“使用 Microsoft 账号登录”，按显示的一次性代码到 Microsoft 设备登录页完成授权。若未配置，`/api/v1/auth/microsoft/start` 会返回 503，页面显示配置提示。
- 旧的 `authToken` 已不再读取/生成，本机配置里也已删除；现有部署升级时可忽略或删除这个旧字段。

配置项：`enabled`（默认 true）、`bindAddress`（默认 `127.0.0.1`）、`httpPort`（默认 8765；0 表示临时端口）、`microsoftClientId`（默认空；online-mode 登录必需）、`sessionHours`（默认 12）、`secureCookies`（默认 false；HTTPS 反代后设 true）、 `maxNodes`（默认 400）、`includeChests`、`containerRadius`（0 关闭箱子）。旧 `snapshotIntervalTicks` 与 `keepTickingWhenEmpty` 已停用。 `webLocale`（默认 **`zh_CN`**）：物品、机器名称和任务内容使用的 GTNH 语言，支持 `zh_CN` / `en_US`，改后需重启。

### API 速查

~~~text
GET  /health                           公开：{ ok, mod, version, authRequired, playerSessionLogin, snapshotRevision }
GET  /api/v1/auth/mode                 公开：{ onlineMode, offlineLoginEnabled, microsoftConfigured }
POST /api/v1/auth/offline              offline-mode：{ name } → 200 + Set-Cookie gtw_session
POST /api/v1/auth/microsoft/start      online-mode：启动 Microsoft 设备码流程
GET  /api/v1/auth/microsoft/poll/<id>  轮询流程；成功后 Set-Cookie
POST /api/v1/auth/logout               清除 cookie
GET  /api/v1/me                        会话探测：200 { authenticated, player? }
GET  /api/v1/snapshot                  需要 gtw_session cookie
GET  /api/v1/player/inventory          需要 cookie：当前登录玩家的 GTNH 背包（含空槽）
POST /api/v1/player/inventory/init     需要 cookie：首次为当前 session 玩家创建空白 playerdata（无需进入 Minecraft）
POST /api/v1/actions                   需要 cookie + Content-Type: application/json
POST /api/v1/recipes                   需要 cookie + JSON，按真实槽位只读查询来源或用途
GET  /terminal3d.js                  内嵌 3D bundle（gtidle-3d Renderer + GTNH 适配器）
GET  /api/v1/artwork/meta             需要 cookie，返回已索引数量、字节数和正文缓存占用
GET  /api/v1/artwork/sound?path=...   需要 cookie，返回本机原版 Ogg Vorbis
GET  /api/v1/artwork/texture?path=... 需要 cookie，返回允许路径的本地 PNG
GET  /                                 内嵌页面
~~~


**手动采集 API**　以已领取开局平台的当前会话调用 `POST /api/v1/actions`。请求体平铺，读取响应的 `result`。

| type | 参数和返回 |
|---|---|
| `mine.list` | 可选 `before`，倒序每页最多 20 条。返回 `latest`、`records` 和可选的下一页 `before`。未决写入标记为 `locked` |
| `mine.explore` | 带刚读取的 `latest`，首次为 0。旧值冲突返回 409，刷新列表核对，勿盲重发 |
| `mine.read` | 带 `region` 编号。与探索都返回 `number/revision/biome/depth/path/down/along/exposed/outcrops/surface/exhausted`。`path` 只含已挖过的孔内材料，`along` 只返回露出的面，孔到底时无 `down` |
| `mine.start` | `seq:0`，`resource` 为 `gravel/sand/dirt/cobblestone/water` 或有限的 `log/reeds/clay/dig`。使用工具时带 `toolSlot/toolStamp`。有限项必须带 `region/revision`，原木还要带 `wood`（从 `surface` 的 `log:0`、`log:2` 等取数字）。`dig` 要带 `face` 为 `down`、`along`（另带已挖开的 `level`）或当前 `outcrops[].key` |
| `mine.heartbeat` | 带本次 `id` 和从 1 逐次加一的 `seq`。响应含 `progress/progressMax`、累计格数 `completed`、实际件数 `collected`。成功采集后读取 `last` 与有限资源的新 `region`。每次最多计 6 tick，20 tick 无心跳超时。挖矿先沿用圆石持镐的 12 tick 初值 |
| `mine.stop` | 仅取消匹配的 `id`。切换面前先松手。战斗、断线或停止均不继续产出 |
| `mine.remove` | 带 `region/revision`。采集中拒绝移除。旧编号永不复用 |

常采旧客户端可省略整组序号，有限项必须使用序号。每个账号同时只允许一个采集任务。乱序或失步时松开，刷新记录和背包再继续。

**蓝图报价与确认**沿用 `POST /api/v1/actions` 和平铺的请求体。`build.quote` 与 `build.place` 都用地面锚点 Y=200，匠魂控制器在 Y=201。悬停、快照轮询不查地下。

- `blueprint:"smeltery"` 的放置报价增加 `result.fuelCheck`。`source` 为 `candidate`、`none` 或 `unavailable`。前两种附带布尔值 `backpackFuel`，按标准 0–35 槽、无自定义 NBT、真实流体容器、玻璃熔点和燃料时长、原生空罐模拟整桶接收判定。无法检查时不允许提交。未加载或非本人地块仍返回原 HTTP 错误和 `error`，在错误对象顶层附 `fuelCheck.source = "unavailable"`。不返回源位置或数量。
- `canBuild` 仍表示材料和现场能否通过基本检查。新客户端在 `build.place` 带上 `expectedLavaSource`。候选消失返回 409，先重新报价。当前无源但背包有合法燃料时可按新报价放置。无源且背包无燃料时，只有明确确认后才可发送 `expectedLavaSource:"none"` 和布尔值 `confirmNoFuel:true`。旧请求无附加字段时仍可凭当前候选源或背包燃料建造。服务端每次独立复核，确认不绕过材料、地块或空间检查。
- 独立 `blueprint:"furnace"` 的放置报价增加 `result.furnaceCheck`。当 `available=true` 时，`cobblestone` 与 `clayBucketUnfired` 分别给出实际烧制产物，缺项表示未找到对应炉方或输入未注册。有普通橡木原木时附 `oakBurnTicks`，值为零表示不能燃烧。检查不可用不阻止普通炉报价。

动作示例（`node` 的格式是 `block:<dim>:<x>:<y>:<z>`，来自快照）：

~~~json
{"type":"machine.setWorking","node":"block:0:24:200:8","expectedMachine":42,"expectedWorking":true,"working":false}
{"type":"inventory.move","from":"block:0:9:200:8","fromSlot":0,"to":"block:0:8:200:8","expectedFrom":"<源指纹>"}
{"type":"inventory.move","from":"player","fromSlot":10,"to":"player","toSlot":4,"expectedFrom":"<源指纹>","expectedTo":"<目标指纹>"}
{"type":"inventory.move","from":"player","fromSlot":4,"to":"player","toSlot":10,"count":2,"expectedFrom":"<源指纹>","expectedTo":"<目标指纹>"}
{"type":"inventory.move","from":"player","fromSlot":10,"to":"block:0:68:200:-35","count":1,"expectedFrom":"<源指纹>"}
{"type":"inventory.move","from":"block:0:69:200:-35","fromSlot":0,"to":"player","expectedFrom":"<源指纹>"}
~~~

`inventory.move` 省略 `count` 时会移动该槽整组；`count` 必须为正整数且会被夹到源数量 / 目标剩余空间。`from` 或 `to` 为 `"player"` 时指当前登录玩家；背包内同类可合并、空格可放、**异类且没有 count** 则整组互换；异类 + count 返回 409。装备槽（`index >= mainInventory.length`）只读。所有动作（包括背包）仍走 `POST /api/v1/actions`，响应里的 `actor` 是当前登录玩家的名字与 UUID。

## 历史实测记录（2026-12-17～18，GTNH 2.9.3 专用服务端）

- 官方 2.9.3 Java 17–26 客户端 Prism ZIP 与服务端 ZIP 均已下载解压（当时的路径与 SHA-256 记录在仓库外的 `gtnh-runtime/README.md`）。本次只启动了专用服务端，未启动客户端。
- `gradle reobfJar` 构建成功，生产的非 dev jar 被复制进 `server/mods/`。服务端日志确认 298 个 mod 被识别，`gtnhwebterminal` 已加载并输出 `GTNH Web Terminal listening at http://127.0.0.1:8765/`。
- **online-mode 行为**：`/api/v1/auth/mode` 返回 `{onlineMode:true, offlineLoginEnabled:false, microsoftConfigured:false}`；不带 cookie 的 `/api/v1/snapshot` 返回 401；`POST /api/v1/auth/offline` 返回 403（要求 Microsoft 登录）；未配置 client ID 时 `POST /api/v1/auth/microsoft/start` 返回 503。
- **本机随后切到 offline-mode 测试**：`server.properties` 的 `online-mode=false`、`white-list=false`；`/api/v1/auth/mode` 返回 `{onlineMode:false, offlineLoginEnabled:true}`。服务端控制台执行 `gtweb fixture` 后，快照只含 2 个节点：`Basic Macerator`（block:0:68:200:-35）与相邻的 `Chest`（block:0:69:200:-35，2 Oak Wood）。周围 35 个世界箱子不进入快照。
- **自动化真实闭环**（在 `gtnh-web-terminal` 目录运行 `node scripts/smoke-e2e.cjs http://127.0.0.1:8765 WebTester`）：脚本先用 offline-mode 的 `WebTester` 登录并拿到 `gtw_session` cookie；无 cookie 的快照是 401。之后 `machine.setWorking(false/true)` 在快照中可见；箱子真实物品移入磨粉机输入槽（Oak Wood x1）；真实 GT 配方开始处理，观察到 19 ticks 进度；产出 `Wood Pulp x6` 并由输入/输出槽校验移回真实箱子；动作响应的 actor 是 WebTester。
- **gtidle-3d 接入测试**：`npx vitest run tests/terminal-3d.test.ts` 4 项适配器单测通过（LV Macerator/Chest 映射、区块内相对坐标与 chunks、维度隔离、稀疏/重复坐标自动布局、未知机器 casing fallback）。`node gtnh-web-terminal/scripts/ui-smoke.cjs` 在 Edge headless 中确认：WebGL2 canvas 1390×430 初始化成功，3D 标签为 `基础研磨机` / `箱子`，点击标签与下方 `article.machine.selected` 联动；缩放按钮、拖动平移、滚轮缩放和`居中`都改变并恢复投影；控制台错误 0。
- **浏览器 UI**（同一脚本）：没有 token 输入框；offline-mode 玩家名 `WebTester` 登录后，3D 视图和机器卡片同屏。在页面点击「送入 基础研磨机」触发真实移料，页面显示 `19 / 400 ticks` 与 `RUNNING`；点「暂停工作」与「恢复工作」均被服务器接受；退出后重新登录，3D 标签和场景重新建立；浏览器控制台错误 0。
- **当时未完成/未验证**：Microsoft 设备码→Xbox Live→XSTS→Minecraft 档案的完整登录链没有真实账号/获批 client ID 的端到端验证；Spotless 格式化检查因 Google Java Format 下载超时未完成；没有按玩家归属过滤数据或细粒度动作权限；没有多机器家族扩展。

- **空服持续运行验证**：在 keepTickingWhenEmpty 构建上无玩家等待 70 秒，机器 `tickTimer` 从 101 到 1501，`progress` 从 120 到 0 完成并 active=false；随后重新核对原版 API smoke、3D UI smoke、inventory E2E 与 backpack UI smoke 全部通过。
- **玩家背包接口 E2E**（`node gtnh-web-terminal/scripts/inventory-e2e.cjs http://127.0.0.1:8765 WebTester`，先运行两个 fixture）：确认 37 main + 4 armor 槽、11 叠 / 82 件；苹果 10→4 合并为 ×5；4→10 移 2、10→9 拆 1；9↔20 异类互换；给异类带 count 的请求 409、装备槽请求 400；Chest 原木 → 背包 → 真实 Macerator 输入 → 木末产出 → 背包；重新登录后 all edits 仍在；另一个离线玩家 `Other_Tester` 得到 `exists:false`，没有读取到 WebTester 的背包。
- **玩家背包 UI**（`node gtnh-web-terminal/scripts/backpack-ui-smoke.cjs`，Playwright + Edge headless）：登录后显示 27 个主背包格 + 1 扩展格+9 热键栏+4 装备槽、`11/37 格 · 82 件物品`；选择槽后可见「已选」；合并、填数量 1 拆分、异类互换都通过 UI 完成；背包→Chest、Chest→背包、背包→机器、真实产物→背包、背包→Chest 全部通过；浏览器控制台错误 0。截图见 `docs/assets/gtnh-web-terminal-backpack.png` 与 `gtnh-web-terminal-backpack-after-play.png`。

- **Web-first 首次登录验证**（`node gtnh-web-terminal/scripts/onboarding-ui-smoke.cjs`）：以全新网页登录名（从未进服）登录，GET 得到 `exists:false`；点击「创建空白背包」后，响应 created=true，随后 27 主背包 + 1 扩展格 + 9 热键栏 + 4 装备槽、`0/37 格 · 0 件物品`；再从真实 Chest 取 2 个橡木，`#bpMeta` 变成 `1/37 格 · 2 件物品`，证明创建的不是预览而是可操作的持久化 GTNH 玩家存档。测试账号仅用于一次性预览世界，脚本不会删除玩家文件。
- **运行时资源检查**　`RuntimeAssetsCheck.java` 使用自造 PNG、语言表、微型归档与对象索引检查回退、冲突、损坏、缓存和路径校验。提供本机样本时另做只读对照。

## 设计约束

- **探矿数据与备份**　主世界存档下 `gtnhwebterminal-mines/<UUID>/<编号>.json` 独立保存固定序列和进度。移除只保留防重用编号的标记。与玩家数据一同停写备份和还原。文件经同目录临时文件、强制刷盘和原子替换写入，文件系统须支持原子移动。先写 `.pending`，再提交背包，成功后转正。明确拒绝不扣量，若异常中断或写入结果不明，会锁定该条，人工对照背包和两版进度后再恢复。跨文件没有统一事务，在线背包仍由 MC 存档，异常崩溃可能回退。列表需枚举账号目录，数据量随探索次数增长。
- **模拟边界**　`MiningGenerator` 使用 GT5U 5.09.54.279 的主世界石质静态快照，21 项总权重 1,520，11 种独立小矿。候选预滤后最多试放 8 次。按原高度、四边外延、窗口密度、九层主次夹杂与零星分支计算数量，按近远段固定顺序，不保存三维体素。临时露头模型在主体顶层至 255 间均匀选一层作为表面，以上的小矿忽略。这个接触率、围岩压缩和宿主条件均为模拟近似，真实生态不干预选矿。
- **地表基准待校准**　`MiningSurface` 暂用四个等权条件算例，普通森林、白桦林、平原直河岸、沼泽浅池。按 9 窗分别尝试树干、岸边甘蔗和去重黏土盘。仅生成橡木、白桦，忽略树冠与跨区装饰。水岸、单层泥底和甘蔗参考列高 63 是条件假设。固定随机源 8767 的 1,000 次独立地表模拟中，原木、甘蔗、黏土各出现 753、194、489 次。没有采集本服联合分布，这些数字不能用作 GTNH 实测概率。更新采样规则只应影响新记录。
- **v3 验证范围**　`npx vitest run --dir tests` 本轮 273/273 通过，含离线 Java 文件重载、持久化与替身背包测试；根目录全量 922/923，唯一失败是并行工作树 `.work-filter-order` 的旧贴图相对路径，切到该工作树自己的目录复跑 17/17 通过，未改动该工作树。`node tests/mining-ui-smoke.cjs` 当前用模拟 API 在 1440 与 390 宽度检查 404 与损坏贴图的降级；`node gtnh-web-terminal/scripts/workshop-offline.cjs` 也通过。Lead 复核时修正了有露天孔口时沿层第一层的编号偏移，并在 Java 回归中增加了该情形断言。部署后已用普通账号核验工具等级、真实 GT 小矿掉落、入包、页面重开与停服重启持久化；完整矿脉采尽和主体矿真实掉落尚未实服闭环，详见上一节。
- **快照**：仅在 `ServerTickEvent`（END）里由 `SnapshotCollector` 采集，构建成 JSON 字符串后由 `volatile` 字段发布；HTTP 工作线程只读发布后的字符串，从不持有世界或 TileEntity。
- **动作**：HTTP 线程把 Callable 放进有界队列，由同一 tick 处理器在服务器主线程最多运行 16 个；HTTP 侧最多等 2.5 秒，超时返回 504（超时不代表动作未执行）。
- **玩家会话**：不使用共享 authToken。会话 id 是 SecureRandom 的 256-bit 随机值，只放 `HttpOnly; SameSite=Strict` cookie；默认未加 `Secure`，由 HTTPS 反向代理配合 `secureCookies=true`。会话过期、退出、服务器重启即失效。写接口要求 `Content-Type: application/json`，与 SameSite 和同源策略一起防跨站表单提交。
- **online-mode 身份链**：Microsoft 设备码（服务器轮询 Microsoft，浏览器不接触密码）→ Xbox Live → XSTS → Minecraft Services `login_with_xbox` → `/minecraft/profile`；最终用档案 UUID 与名字。它受 Microsoft/Mojang 应用审批约束，未在本地完成端到端验证。
- **3D 适配边界**：`src/terminal/adapter.ts` 只把服务端 `SceneData` 映射到 gtidle-3d 的渲染模型；真实机器/EU/配方不进 GTIdle 存档，物品写入仍走服务端动作队列。若节点坐标重复或跨度超过 64 格，适配器会改用无重叠的紧凑自动布局。
- **静态资源与 CSP**　网页与脚本从同源加载，贴图和音效接口校验会话，合成图集仅在浏览器内存中存在。
- **3D 交互**支持选择节点，也可在建造模式下点地面选址并预览蓝图。确认放置或拆除后，网页通过 `/api/v1/actions` 提交请求，服务端复核地块、库存和建拆条件。
- **空服运行**由有效个人申领和 Forge 票决定。上文全局保持运行的数据只适用于历史版本。
- **背包权限边界**：`PlayerInventoryAccess` 只拿传入的 session UUID（不读请求 uuID）查玩家；在线实体优先，离线才读写 playerdata。槽位范围/堆叠上限/`isItemValidForSlot` 都检查，在线与离线走同一套 `ServerActions`；HTTP 线程不直接碰 `InventoryPlayer`，读写都在 server thread 的排队任务里。
- **背包持久化**：offline 的 NBT 只改 `Inventory` 列表，先写 `<uuid>.dat.gtweb.tmp` 再原子替换，旧档留 `.gtweb.bak`；online 修改走 `openContainer.detectAndSendChanges()`。当前 GTNH 的 `mainInventory.length` 是 37（mod 扩展槽），不是原版 36——背包显示按实际长度计算。开局合成与建造使用标准的 0–35 槽。
- **GT5U 接口固定**：依赖 `com.github.GTNewHorizons:GT5-Unofficial:5.09.54.279:dev`，与 GTNH 2.9.3 服务端中的 `gregtech-5.09.54.279.jar` 对齐。这是原型，不是跨 GTNH 版本承诺。

## 目录

- `src/main/java/dev/liooil/gtnhwebterminal/` 包含 Forge 入口、认证、背包、快照、动作、命令，以及 `RuntimeAssets`、`AssetIndex`、`TextureStore` 和 `AssetLanguages`。
- `src/main/resources/assets/gtnhwebterminal/web/` 保存页面与脚本。`src/terminal/local-atlas.ts` 和 `src/terminal/gtnh-atlas-uv.ts` 描述合成规则与坐标。
- `src/terminal/adapter.ts`、`src/terminal/terminal3d.ts`、`src/terminal/entry.ts`：GTNH 快照→SceneData 适配器、嵌入 gtidle-3d 的画布控制器、全局 `window.GTNH3D.mount` 入口。
- `scripts/build-terminal3d.mjs` 生成 WT 网页 3D 脚本。旧 GTIdle 用户脚本的图片和构建流程独立。
- `scripts/smoke-e2e.cjs`：offline-mode 登录 + 真实磨粉机 API 闭环测试；`scripts/ui-smoke.cjs`：3D 视图、相机交互、移料、暂停/恢复、退出/重登的 Playwright 测试；`scripts/inventory-e2e.cjs` / `scripts/backpack-ui-smoke.cjs`：本轮玩家背包的 API 与 UI 测试。
- `../gtnh-runtime/README.md`：本机 GTNH 2.9.3 客户端/服务端/JDK 的下载记录与校验和。

## 下一步（按优先级）

1. 在现有背包、合成中心和工坊操作基础上，扩展装备槽操作、丢弃与通用物品使用。
2. 用真实 online-mode 账号验证 Microsoft 登录链：注册/配置 Microsoft Entra 公共 client ID、申请 Minecraft Services 审批，并验证白名单与 OP 权限结果。
3. 在个人地块权限基础上增加团队授权、写动作权限等级、持久化审计与幂等键。
4. 给快照补真实的供电/物流 `edges`，调用 gtidle-3d `computePaths3D` 画 3D 线缆/管道和流向动画；增加更多机器/多方块的视觉映射与维度切换。
5. 在现有单方块设备、组合蓝图和匠魂冶炼炉之外，扩展机器类型，补充供电与物流网络快照。
6. 玩家配置持久化（布局、偏好）、多人协作与更细的会话管理。
