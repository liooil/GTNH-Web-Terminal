# GTNH Web Terminal v1 发布与安装

[GitHub 仓库](https://github.com/liooil/GTNH-Web-Terminal) · [发布页](https://github.com/liooil/GTNH-Web-Terminal/releases) · 当前版本 **0.2**（`main` 分支推送自动构建 JAR 并发布为 GitHub Release，见[自动发布](#github-actions-自动发布)）。

**专服安装 v0.2 只需把一个生产 JAR 放进已有 GTNH 2.9.3 专用服务端的 `mods/`。** Minecraft 客户端无需加装 Terminal，浏览器直接打开服务端提供的网页。无需单独部署前端、运行 Node.js 或安装 GTIdle 用户脚本。

## 选对文件

从 [GitHub Releases](https://github.com/liooil/GTNH-Web-Terminal/releases) 下载对应版本的 `gtnh-web-terminal-<版本>.jar` 及其 `.jar.sha256`。也可以按[从源码构建与发布](#从源码构建与发布)自行构建 `gtnh-web-terminal/build/libs/gtnhwebterminal-<版本>.jar`；同目录的 `-dev.jar` 是开发包，不要装。部署时可以改名为 `gtnh-web-terminal.jar`，改名不改变哈希。

| 当前发布（[GitHub Release v0.2](https://github.com/liooil/GTNH-Web-Terminal/releases/tag/v0.2)） | 核对值 |
| --- | --- |
| 发布附件 | `gtnh-web-terminal-0.2.jar`（仓库内 `gtnh-web-terminal/build/libs/gtnhwebterminal-0.2.jar`） |
| 模组 ID / 内部版本 | `gtnhwebterminal` / `0.2` |
| SHA-256 | `51c8984fd6b536cdd5479b49574d2513ba7cb65972ef6cb97f2c1ea991333d05` |


| 大小 / ZIP 条目 | 652,981 字节 / 180 项 |

[发布构建](https://github.com/liooil/GTNH-Web-Terminal/actions/runs/53092959872)已通过。已下载核对内部版本、附件摘要和包内资源，未在实服部署 v0.2。

### 先验包

下载 Release 附件 `gtnh-web-terminal-0.2.jar` 与其 `.sha256` 到同一目录后执行以下 PowerShell。核对已复制的文件时，把 `$jar` 换成实际路径。

```powershell
$jar = Get-Item -LiteralPath '.\gtnh-web-terminal-0.2.jar' -ErrorAction Stop
$expected = ((Get-Content -LiteralPath "$($jar.FullName).sha256" -Raw -ErrorAction Stop).Trim() -split '\s+')[0].ToLowerInvariant()
$hash = (Get-FileHash -LiteralPath $jar.FullName -Algorithm SHA256 -ErrorAction Stop).Hash.ToLowerInvariant()
if ($hash -ne $expected) { throw '发布包校验失败，停止替换' }
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [IO.Compression.ZipFile]::OpenRead($jar.FullName)
try {
    if (!$zip.GetEntry('mcmod.info')) { throw '缺少模组元数据' }
    if ($zip.Entries.FullName -match '/(art|i18n)/|\.(png|jpg|jpeg|zip|lang|ogg)$') { throw '发现不应打包的素材' }
    [pscustomobject]@{ SHA256 = $hash; Bytes = $jar.Length; Entries = $zip.Entries.Count }
} finally { $zip.Dispose() }
```

## 安装和访问

1. **准备整合包。** 目标是 GTNH 2.9.3 的 Minecraft 1.7.10 专用服，构建目标 Forge 10.13.4.1614。保留原整合包的模组、配置和任务库。v0.1 的单人集成服务器不会启动此 HTTP 服务。双端构建请看[单机与本地多人](#单机与本地多人)。
2. **停服备份。** 先按下文保存完整快照。把核验过的生产包放入 `mods/`，确认各模组扫描目录只有一份 Terminal，包括改名的旧包。按原方式启动整合包，不直接运行这个 JAR。
3. **检查首次配置。** Forge 首次启动时生成 `config/gtnhwebterminal.cfg`。`general` 默认 `B:enabled=true`、`S:bindAddress=127.0.0.1`、`I:httpPort=8765`。首次仅在本机打开 <http://127.0.0.1:8765/>。端口设为 `0` 时由系统分配，以日志 `GTNH Web Terminal listening at …` 为准。现有长期服使用受信网络地址的 **8767**，Minecraft 连接端口另为 **25577**。
4. **按需开启进度。** 要使用网页开局、首地和任务，停服后在 `general` 设 `B:allowProgression=true`。付费扩建还需 `B:allowPlatformBuild=true`。两者默认关闭。`performance` 的 `I:maxWorkshopChunks` 默认 4，范围 1–48。修改后重启生效，升级时已有配置不会自动补写新键。
5. **限制入口。** 离线模式只凭玩家名登录，能写真实背包和世界，仅限本机或可信私网。远程访问应限制网络来源并用 HTTPS 反向代理，HTTPS 下在 `authentication` 设置 `B:secureCookies=true`。在线模式还需 `general.microsoftClientId`、Microsoft 公共客户端流程及相应服务授权，登录链尚未端到端验收。

### 只读健康检查

从能访问服务的机器执行。示例使用新安装的默认地址，其他环境应把 `$base` 改成启动日志对应的可达地址。`GET /health` 无需登录，下列版本断言针对上表候选。

```powershell
$base = 'http://127.0.0.1:8765'
$h = Invoke-RestMethod -Uri "$base/health" -Method Get -TimeoutSec 10 -MaximumRedirection 0 -ErrorAction Stop
if ($h.ok -ne $true -or $h.mod -ne 'GTNH Web Terminal' -or
    $h.version -ne '02df3c5-master+02df3c5f9f-dirty' -or
    $h.authRequired -ne $true -or $h.playerSessionLogin -ne $true) { throw '服务或版本不符合预期' }
$h | Select-Object mod,version,ok,authRequired,playerSessionLogin,snapshotRevision,indexedTextures,languageKeys
```

应返回 HTTP 200 和上述 JSON 字段。再打开 `/` 确认页面、样式和脚本正常加载。健康检查只证明服务有响应，精确版本仍以实际加载文件的 SHA-256 为准。不要用登录、领取或写背包来代替健康检查。

## 单机与本地多人

以下适用于**v0.2 的双端构建**。已发布的 v0.1 只在专用服启动。先在独立实例和新建临时世界验证，保留原存档的完整离线备份。

1. **房主安装一份。** 将同一份 Forge 生产 JAR 放进房主 GTNH 2.9.3 实例的 `mods/`，移走重复版本。主菜单、加入别人的 LAN 或远端专服都不会在本机启动网页。专服仍只需在专服安装。
2. **启动一次客户端生成配置。** 使用实例的 `config/gtnhwebterminal.cfg`，Prism 通常在实例的 `.minecraft/config/`，专服使用专服工作目录的 `config/`。Forge 初始化时读取，修改后要完全重启相应进程。`general.enabled=true` 时随本机世界启动，退出世界即停，所有存档共用实例配置。设为 `false` 则不监听。`allowProgression`、`allowPlatformBuild` 默认都关闭，按上节开启。`webLocale`、`authentication`、`performance` 与专服共用。
3. **先准备网页登录。** 集成服默认 `online-mode=true`，房主和访客都要通过普通网页登录页完成 Microsoft 设备授权。须配置 `general.microsoftClientId`，对应应用要允许个人账号、公共客户端流程并获准访问 Minecraft Services。缺少 ID 时页面仍能打开，无法登录。游戏已登录也不会自动授权，WT 不读取启动器令牌。离线用户名入口仅在逻辑服实际处于离线模式时提供。账号、UUID、白名单、OP、会话和写入校验均沿用专服规则，注意使用与游戏一致的账号。
4. **进世界后打开网页。** 默认 <http://127.0.0.1:8765/>。若同机多开，给各实例设置不同 `general.httpPort` 或设为 `0` 并查看日志。占用指定端口会导致本次 WT 启动失败，检查日志，避免误操作占用该端口的另一个世界。
5. **本地多人由房主提供唯一的 WT。** 对局域网开放只改变游戏联机状态，WT 监听独立受 `general.bindAddress` 和 `httpPort` 控制。默认回环地址只有本机能访问。要共享时，可提前绑定房主的受信内网地址，限制防火墙来源，访客浏览器访问 `http://房主内网地址:WT端口/`，无须装 WT。MC 公布的 LAN 端口仅供游戏连接。即使未开放 LAN，已绑定内网的网页也可能可达。沿用上节的 HTTPS 和 Cookie 建议。房主退出后全员断开，存档留在房主 `saves/<世界>/`。

### 游戏暂停和恢复

WT 跟随实际游戏暂停。失焦或 Esc 触发单机暂停时，网页仍可访问，界面显示暂停，停止业务刷新、写入和手采心跳，只探测服务状态。需要切到浏览器继续玩时，玩家可自行关闭失焦暂停（原版 F3+P）或停在不暂停的聊天界面。WT 不修改设置，游戏继续运行时玩家仍会受伤、饥饿，机器也会运转。开放 LAN 后原版菜单通常不暂停世界。

排队未执行的请求会取消，正在执行的请求只结算一次。恢复时清掉旧手采和预览，已登录网页重新读取身份、背包和工厂，不补算暂停时间。重新按下才会继续手采。若提示结果未确认，先刷新并核对背包、任务及世界，勿重发。切档后刷新并重新登录。房主任务凭据不一致时暂停相关交易，先停服备份并核对整档，切勿单独删除凭据或重试领奖。

集成服会尝试从当前实例和可识别的启动器目录读取本地资源，含 txloader、原版版本包和对象库。优先级为显式 JVM 属性、Forge `assets` 配置、自动发现。缺失时沿用自绘、原文或静音回退。每次进入世界重建索引，耗时见日志。许可边界见[包内与包外](#包内与包外)。

**验证范围。** 已离线检查生命周期、暂停与恢复、重复请求、旧任务凭据和模拟 Prism 资源。正式使用前还需在隔离实例实测首次加载耗时、失焦与短暂停、A→B→A、房主重进、两端登录及 LAN、无访客模组连接、BQ/SU 同步和区块票回收。下方 v0.1 的实服记录仅适用于该版本。

## 当前源码的界面与旧客户端

玩法引导由任务地图承担。开启进度后，核对「任务地图」按钮与 `~` 都能打开任务并查看前置、进度和奖励。首次申领仍在「区块」操作。背包、装备和容器的 `R` / `U` 配方查询在工坊栏内显示。

升级后请刷新旧标签页。当前构建移除了 `/guide.js` 和 `guide.save` 动作，旧请求分别返回 404 和 400。快照不再附带 `guidePref` 及 `homestead`，农牧数据仍通过 `ranch.status` 读取。已有 `data/gtnhwebterminal_guide.dat` 原样保留，无需迁移。玩家档、任务和地块数据格式不变。

## 页面切换与采集检查

用 1440px 和 390px 视口核对顶部页签。工厂页缩放、拖拽并选中设备，切到背包或采集后只显示当前页。切回工厂，检查相机、画布比例和点击位置。试用蓝图的 3D 选址、旋转、落点和返回核对，确认转移与拆除仍需手动提交。区块申领数仅出现在区块页，玻璃需求保留在补顶预算中。

探索后对照 `mine.read` 的 `outcrops`。每个矿种应有独立的数量和镐选择框。按住矿块采集，核对回执、工具耐久、背包掉落和剩余数量。切页或松开后应停止，采完后禁用。再检查中央孔、沿层、树种切换和普通资源。

## 合成中心冷启动与连续合成检查

当前源码在启用 `allowProgression` 时，会在语言资源加载后、HTTP 开始监听前由逻辑服线程预热配方、工位、排序和搜索标签。专服重启或单机切档后，检查 `Craft catalog warm-up` 中的配方行数、产物键数和分段耗时。两种计数含义不同，多条配方可能指向同一物品，机器配方也不一定能在合成中心使用。如果出现预热失败警告，服务会保留按需初始化，需排查对应异常。

用已领取地块的身份首次打开「合成中心」，观察浏览器中 `craft.search` 的完整耗时和状态码，对照 `First craft.search on server thread` 的处理时间。空搜索应返回全部可合成物品的第一页，每页最多 24 项，推荐物品优先。用 ‹ 和 › 往返翻页，再按中文名和注册名筛选。另一次冷启动可先打开厨房或预览合成计划，确认工位、背包和配方仍按当前世界核验。

`craft.plan` 和 `craft.execute` 的 `count` 统一表示根配方执行次数（1–64）。同批采用一条根配方，子配方按需执行。核对返回的 `runs`、`perRun` 与 `output.count`，总产量应等于次数乘以单次产量。升级后刷新页面，按物品需求量调用接口的脚本须先换算成次数。

用恰好两批材料选择橡木木板，把「合成次数」设为 2。核对当前配方的单次产量。每次用 1 根原木产出 4 块木板时，每批应扣 2 根原木并新增 8 块木板。GT 的 `nerfedWoodPlank` 可能使徒手配方每次只产出 2 块，此时每批应新增 4 块。首批成功后，等背包同步和自动重算完成，直接再点「执行合成」。核对两次请求使用不同的 `planStamp`，材料耗尽后显示缺料并禁用执行。若执行未确认或背包同步失败，页面应提示核对，不会自动补交。

## 聊天与命令的部署检查

以下适用于 v0.2。自行构建时请核对本次构建清单、内部版本和哈希。

1. **先确认谁能登录。** 网页登录后即可聊天，工坊进度开关不限制游戏命令。离线模式只认玩家名，能访问网页的人可能以在线玩家甚至 OP 身份运行命令。请限制为受信用户和网络，公网入口应先解决身份验证。纯网页广播没有玩家实体，依赖 Forge 聊天事件的禁言或频道规则可能无法覆盖它。依赖此类规则的服主须先在隔离环境验证，再决定是否开放 WT。
2. **核对命令权限。** 在线按真实玩家权限执行。命令可修改世界、影响其他玩家或触发管理操作。网页禁用 `/gtweb`。纯网页管理员可实际执行踢人、封禁、白名单和保存命令。先在隔离环境复核当前 OP 等级、撤权及 ServerUtilities 拒绝，见[纯网页命令表](web-commands.md)。不要把令牌等秘密写入命令，游戏或代理可能记录输入。
3. **确认网页与游戏互通。** 用两名测试玩家验证网页与游戏普通聊天、取消事件、上下线提示和在线模组命令。纯网页输入 `/` 后用 ↑↓ 和 Tab 补全命令与参数，查看日志中每次开服首次查询的 `WT command bindings`，核对 `help`、`?`、`list` 等实际绑定。开启调试日志时，同次 `WT command registry` 会列出全部键及实现类。重复补全不应出现 MineTweaker 的发送者告警。检查 `/help 2`、`/?`、非 OP `/list` 可用与隐身过滤、`/time query day` 及禁止写入、`/msg` 回执仅发给本人。纯网页 `/me` 和授权 OP 的 `/say` 应在两页和游戏各出现一次，非 OP 的 `/say` 应拒绝。上翻、断线和恢复时核对消息顺序。
4. **检查切档与快捷键。** 在任意常规页面按 `/`，确认聊天展开、输入框聚焦且只有一个斜杠，可继续补全命令。开启进度后按 `~` 或反引号开关任务地图。任务地图打开时，`/` 不应唤起聊天。验证搜索、聊天、中文输入法与组合键不会触发。单机暂停时确认未执行的发言、命令已取消，恢复不补发，切档重新登录后无旧历史。

## 备份、升级与回滚

- **备份**　暂停入口，等操作结束，在现有服控制台执行 `save-all`，保存完成后 `stop`，确认进程退出。在服务目录外做同一时点全量备份，核对文件清单与哈希。覆盖整套模组、配置、启动参数和库、全部世界及维度、玩家档、任务定义与 BetterQuesting 进度/队伍、权限、区块票及外置数据目录。备份应限制访问。
- **别漏掉世界数据**　包括 `data/` 下的地块数据和旧版偏好文件、`gtnhwebterminal-mines/`、`gtnhwebterminal-battles/`、`gtnhwebterminal-ranches/`。若有 `.pending`，保留现场并对照玩家和相关进度记录，勿删除或直接重试。
- **升级**　完成备份后，把旧包移到扫描目录之外，再按上述步骤安装唯一新包并复核哈希。先限制入口，核对启动日志、网页、健康字段和世界选择。旧平台显示待确认时先核对坐标。重启后需重新登录。
- **回滚**　新台账写入后旧版可能无法读取。停服并保留故障现场，核准回滚点后恢复同一份完整备份，复核旧包哈希、配置、世界与健康状态。不要只换回旧 JAR，也不要把两个时点的背包与任务混用。若已产生新进度，先确认可接受的损失范围。

## 包内与包外

| 位置 | 内容及用途 |
| --- | --- |
| `dev/liooil/gtnhwebterminal/` | Forge 入口、HTTP、运行时资源服务和游戏逻辑。本次验收包 133 个类。 |
| `assets/gtnhwebterminal/web/` | 20 个自有网页文件，包括首页、样式、脚本、固定 UV 和自绘图案代码。包内没有第三方贴图、预合成图集、词典或提取清单。 |
| 其他条目 | `META-INF/MANIFEST.MF`、`mcmod.info` 和 [MIT 许可证](../gtnh-web-terminal/LICENSE)。 |
| 整合包提供 | GregTech、BetterQuesting、AppleCore、Spice of Life、GTNHLib、StructureLib、ModularUI/2、AE2 等。ServerUtilities 用于可选的重叠检查。它们未被打进 Terminal。 |
| 可选采矿音效 | 音频不随包分发。服务端可从本机已有的 Minecraft 1.7.10 资源读取 `indexes/1.7.10.json` 和 `objects/`，默认相对服务工作目录的 `../Prism-Portable/assets`，可用 JVM 属性 `-Dgtweb.minecraftAssets=资源目录` 指定。缺失则静音，无需玩家安装。 |
| 无需复制 | 不另装许可证、配置样例、网页目录或资源 ZIP。可随发布说明提供哈希和安装指南。`-dev.jar`、旧构建、`build/rfg/`、Gradle 缓存、`node_modules/`、`dist/` 用户脚本、截图、工作树和服务器存档均不属于安装包。 |

### 默认行为与降级

专用服启动时按 Forge 已激活模组定位来源，共用 JAR 去重并排除自身。按文件名稳定排序，支持目录来源。只读索引允许的物品、方块和四张箱子图，按需读取单张。登录后浏览器将机器底图、覆盖层和活动帧合成到固定的 401 个槽位。贴图、音效和资源计数接口均校验会话，返回的媒体只可私有缓存且复用前需重新验证。公开健康信息只报告计数，不提供路径、翻译或隐藏任务内容。

没有客户端文件也能操作。手采先画出可见面和同形命中区，缺图不改变服务端采集判定。工坊逐面回退，箱子也有独立自绘表面。缺失、损坏或尺寸不符的图不会中止工坊初始化。背包、配方、任务和容器可显示首字或名称。材料灰度在后台判定，首次读取可能先不染色。

`general.webLocale` 可选 `zh_CN`（默认）或 `en_US`。WT 独立读取服务端原版英文和激活模组的标准语言文件，先英文后中文，保留自定义名。缺译时沿用英文、服务端显示名、注册名或对应键。任务可显示 BQ 原文，有翻译时保留原文切换。没有 BQ 覆盖时任务通常是英文，玩家也可使用浏览器翻译。WT 不读根目录的 GT 语言配置，不补写译文，不改全局语言或任务进度。上游缺译可向 GTNH 反馈。

### 可选本地来源

设置 JVM 属性 `-Dgtweb.<键名>=值`，或在 Forge 配置的 `assets` 分类手工添加同名字符串键（例如 `S:packMode=fill`）。JVM 优先，专服未配置的客户端路径默认为空，集成服会尝试自动发现。仅在下次正常启动时生效，已有配置不会被自动改写。建议使用与 GTNH 2.9.3 匹配的只读目录。

| 键名 | 含义 |
| --- | --- |
| `clientDir` | 指向实例游戏目录。只读取 `config/txloader/{forceload,load}/…/lang/{en_US,zh_CN}.lang`。只需任务中文时可仅提供 `config/txloader/forceload/betterquesting/lang/zh_CN.lang` 这一份。 |
| `launcherRoot` | 只查固定的 `libraries/com/mojang/minecraft/1.7.10/minecraft-1.7.10-client.jar`、`versions/1.7.10/1.7.10.jar` 及 `assets`。也支持根下 `.minecraft/versions` 和 `.minecraft/assets`。不搜索实例。 |
| `minecraftClientJar` | 显式 1.7.10 客户端版本包优先于根目录探测，只作 ZIP 读取，不加载客户端类，不放进 `mods`。 |
| `minecraftAssets` | 显式指定 `indexes` 和 `objects` 的父目录，优先于根目录探测。原版中文对象只在明确指定对象库或启动器根时读取。旧的音效默认路径只用于声音。 |
| `resourcePacks` | 服主逐项指定最多 32 个本地 ZIP 或解压目录，顶层须含 `assets`。Windows 用分号，其他系统用平台路径分隔符，靠后的包优先。 |
| `packMode` | `fill` 默认只补各语言或纹理缺项。`override` 允许指定的资源包覆盖激活模组及 txloader。模组纹理优先于原版版本包。 |
| `textureCacheMiB` | 默认 16，范围 0–128，0 禁用 PNG 正文缓存。最多 2,048 项、8 个归档句柄、4 个后台读取线程、64 个排队位。失败短缓存 30 秒，图标 URL 和灰度判定各 8,192 项。 |

同机 Prism 的 JVM 参数示例，目录按安装位置调整。

```text
"-Dgtweb.clientDir=D:\Prism\instances\GTNH-2.9.3\.minecraft"
"-Dgtweb.launcherRoot=D:\Prism"
```

每份归档上限 512 MiB、10 万条，索引最多 20 万条，压缩比不超过 300。单图不超过 2 MiB、8192 像素边长和 4,194,304 像素。标准语言文件按严格 UTF-8 解码，每份最多 4 MiB，总预算 64 MiB，最多 20 万键。无法读取、链接、异常格式和超限输入将跳过，查看启动日志中的汇总计数检查来源。`/api/v1/artwork/meta` 的 `bytes` 是索引中的原始长度总和，`cacheBytes` 是当前 PNG 正文缓存占用。重启清空内存缓存。

**许可边界。** WT 只读服主本地文件，不自动下载，不要求玩家上传客户端，不生成可分发资源缓存。代码许可不授予第三方贴图、音效、译文的传播权。向已登录浏览器发送素材仍涉及网络提供，服主应事先核实授权、署名和受众范围。授权不清时请限制访问，并避免配置无权提供的来源。

## 从源码构建与发布

[构建入口](../gtnh-web-terminal/build.gradle.kts) 使用 GTNH convention 插件。[项目属性](../gtnh-web-terminal/gradle.properties) 关闭依赖打包，采用 Jabel。[依赖清单](../gtnh-web-terminal/dependencies.gradle) 的 `compileOnly` 依赖默认从 GTNH Maven 解析：GT5U `5.09.54.279:dev`、GTNHLib `0.11.58:dev`、StructureLib `1.4.46:dev`、ModularUI `1.3.4:dev`、ModularUI2 `2.3.92-1.7.10:dev`、AE2 `rv3-beta-999-GTNH:dev`，以及与 GTNH 2.9.3 同版本的 BetterQuesting `3.8.96-GTNH:dev`、AppleCore `3.3.13:dev`、SpiceOfLife `2.2.13-carrot:dev`、ServerUtilities `2.5.12:dev`。首次构建需要联网下载插件、映射与依赖；已经缓存后可加 `--offline`。准备 Gradle 9.7.1 与 JDK 25；`gradlew` 固定使用 Gradle 9.7.1。

如要改用本机 GTNH 运行目录里的模组 JAR 作为编译输入，可沿用四个覆盖属性（`questJar`、`appleCoreJar`、`spiceJar`、`serverUtilitiesJar`，值为本机文件绝对路径，在 Gradle 命令末尾加 `-P属性名=路径`）。不设置时全部走 Maven 坐标，CI 无需任何本地文件。

先保留已验收原件。改动 3D TypeScript 时在根目录执行 `npm run build:terminal3d` 更新网页脚本。运行时素材无需预处理。根目录的 `npm run build` 用于用户脚本。

版本号由 `gtnh-web-terminal/version.txt` 定义（当前 `0.2`）。GTNH 插件默认用 git 计算版本；正式发布构建用环境变量 `VERSION` 覆盖，使产物为 `gtnhwebterminal-0.2.jar` 且 `mcmod.info` 版本为 `0.2`。在模块目录执行（PowerShell；`JAVA_HOME` 指向 JDK 25）：

```powershell
$env:VERSION = (Get-Content .\version.txt -Raw).Trim()
gradle reobfJar --offline --no-daemon --console=plain
if ($LASTEXITCODE -ne 0) { throw '构建失败，不要使用目录中的旧包' }
Get-ChildItem -LiteralPath '.\build\libs' -Filter "gtnhwebterminal-$env:VERSION.jar" | Get-FileHash -Algorithm SHA256
```

按本次构建版本、包内 `mcmod.info` 和哈希核对产物。与已部署包哈希不同就保留两者，排查源码、内嵌资源、版本及工具链差异，未经复验不替换已部署包。

## GitHub Actions 自动发布

- 流水线：[.github/workflows/release.yml](../.github/workflows/release.yml)。`main` 分支每次推送（或手动 workflow_dispatch；仅改 `**.md`、`docs/**`、`.gitignore`、`.gitattributes` 时跳过）触发：检出 → JDK 25 (Temurin) → Gradle → 从 `gtnh-web-terminal/version.txt` 读取版本并设置 `VERSION` → `./gradlew reobfJar --no-daemon --console=plain` → 收集 `gtnhwebterminal-<版本>.jar` 为 `gtnh-web-terminal-<版本>.jar` 并生成 `.sha256`，校验 `mcmod.info` 版本且包内无 `art/`、`i18n/`、PNG/JPG/ZIP/lang/OGG 等第三方素材 → 创建或更新 GitHub Release `v<版本>`，附件为 JAR 与该 `.sha256`。同一版本后续 main 推送会更新该 release 的附件；修改版本号后自动创建新 tag 与 release。
- 历史发布 `v0.1`：[Release v0.1](https://github.com/liooil/GTNH-Web-Terminal/releases/tag/v0.1) 附件 `gtnh-web-terminal-0.1.jar`（595,508 字节，SHA-256 `0C8A873B659A24EDBB38A15F1363EB75C827BB69D51AB5200D8F9C1D621711E3`，另附 `.jar.sha256`）。首次流水线于 2026-12-29 运行通过（2m39s），已下载附件部署 8767 冒烟。用 `VERSION=0.1` 的本地 Windows 构建产物为 595,714 字节、`A24C…34FE`；不同平台或 JDK 小版本可能产生字节差异，请以 Release 附件及其 `.sha256` 为准。

## 验收覆盖

以下结果属于**历史部署的 Release v0.1**（`0C8A…11E3`，2026-12-29）。

- 业务回归与迁移前一致：纯网页路径完成并领取「由此开始」46/46，正常重启后进度保持；真实客户端基础游玩及同一玩家在线时网页与游戏双向同步背包、申领地块、采集和领奖（迁移前实服记录见 [模块文档](../gtnh-web-terminal/README.md)）。
- 运行时资源版已在 8767 实服验证：**默认模式**（只读服务端模组 + 原版英文 + 自绘兜底）`indexedTextures=44495`、`languageKeys=70712`，页面与 3D 工坊正常、任务按 BQ 原文回退、未登录取图/元数据返回 401；**显式客户端模式**（`-Dgtweb.clientDir=…\GTNH-2.9.3\.minecraft -Dgtweb.launcherRoot=…\Prism-Portable`）`indexedTextures=45061`、`languageKeys=86406`，物品名与任务/章节名恢复中文、原版苹果贴图 200。8767 验收后已恢复默认模式运行。
- GitHub Actions 流水线首次运行通过（2m39s）：构建、JAR 内容校验与发布 Release `v0.1` 成功；下载 Release 附件部署 8767 冒烟：`/health` 返回 `version: "0.1"`、默认模式 `indexedTextures:44495, languageKeys:70712`，页面无脚本错误，首章 46/46 仍 `claimed`，默认模式任务名按 BQ 原文回退。
- 未覆盖：纯客户端全章对照、容器界面双向同步、多人团队并发、长期空服负载、崩溃恢复、实际 GPU/桌面浏览器性能与完整压测；GT 根词典按用户决定不读取/不规范化。

[仓库分区](repository.md) · [项目首页](../README.md)
