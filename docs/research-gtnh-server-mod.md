# GTIdle 做成 GTNH 服务端 mod：可行性调研

> 调研日期：2026-12-17。对象：公开线上的《放置格雷 · 登月长路》v0.13.11，以及本仓库 `gtidle-3d`。
> 结论只覆盖公开可验证的材料；没有在真实 GTNH 服务器里编译/跑过本文建议的 mod。
>
> 2026-12-17 追加：用户把目标明确为「不用 MC 客户端，在 mod 的 Web 服务里实际游玩 GTNH」，并明确不要 GTIdle 模拟引擎。原报告里的只读 Web 视图只是缩小版的第一步；修订后的产品判断见第 8 节。

## 结论先说

**可以做，但需要把两个目标拆开：**

1. **在 GTNH 的服务端 Forge mod 里启动 Web 服务** —— 可行，且有先例。Forge 1.7.10 的专用服务端没有图形界面，但完全可以起第 3 方 HTTP 端口；GTNH Web Map 就是在服务端 mod 里提供浏览器地图（默认端口 8123）。[^gwm]
2. **用 GTNH 服务端的世界/机器/库存数据驱动一个 `gtidle-3d` 风格页面** —— 可行，但这实际上是给 GTNH 做一个 **3D Web 控制台**，不是把现有 GTIdle 游戏原样搬过去：要新写服务端数据适配层、线程桥、鉴权和前端 API 客户端。
3. **把 GTIdle 的 `Game` 原封不动放到 GTNH 服务端 JVM 里跑，让它成为 GTNH 的玩法** —— 目前没有现成路径。引擎是浏览器 JavaScript、单存档单例、依赖浏览器时钟与 `localStorage`；多人、重放、服务端 tick、权限与持久化都要重做。技术上可探索（见第 5 节），但成本和风险明显高于 1、2，不建议作为第一版。

**推荐路线：** 先把 mod 定位成只读的「GTNH 实时工厂 Web 视图」，复用本仓库的 3D 渲染与布线代码，不搬 GTIdle 的模拟引擎。服务端只做数据快照和静态资源；写入操作等读链路跑通后，再按动作白名单逐个开放。

| 目标 | 判断 | 主要工作 | 风险 |
|---|---|---|---|
| mod 内置 HTTP，提供页面 / API / SSE | **能，低风险** | Forge 生命周期、HTTP 服务、配置、静态资源 | 端口/鉴权/资源占用 |
| 只读展示 GTNH 实际工厂（机器、库存、电网、状态） | **能，中高风险** | 新 DTO、线程安全的采样器、图标/名称、前端适配 | GTNH 内部 API 易随版本变化 |
| 网页安全地操作 GTNH（暂停机器、下单、搬物品） | **能，但高风险** | 权限、白名单、审计、幂等、撤销 | 误操作、重复提交、越权 |
| 将 GTIdle 的 idle 玩法跑在服务端，存档改存服务端 | **可探索** | JS 运行时、多实例状态、服务端时钟、持久化 | 多人语义、资源占用、许可 |
| 让 GTNH 世界成为 GTIdle 完整玩法的权威数据源 | **没有现成方案** | 重写或大幅改造 4,362 物品 / 10,553 配方相关模拟与规则 | 工作量很大，产品形态也会变 |

## 1. 调研证据与关键事实

### 1.1 GTIdle 是纯浏览器游戏，没有可接入的服务端数据接口

B 站 Toy 外壳页里的 iframe 指向 `www.bilibilitoy.com/toy/GTIdle/.../index.html`；游戏本体在 `script.js`，页面描述就是「GTNH 风格的点击放置游戏原型」。[^gtidle]

对抓取到的 v0.13.11 脚本做静态拆分后的数字：

| 项目 | 数值 |
|---|---:
| `script.js` 下载体积 / 字符数 | 14,766,526 字节 / 13,895,605 字符 |
| 打包的源码模块 | 104 个，约 215.7 万字符、28,726 行 |
| 其中 `Game` 模块 | 662,345 字符、13,257 行 |
| 顶层内容数据 | 4,362 个物品、10,553 条配方 |
| 配方/工业数据注明的版本 | GTNH 2.8.4 |

`Game` 是一个立即执行的闭包单例，状态存在一个 `state` 对象中，`exportSave()` 就是 `JSON.stringify(state)`；持久化是 `localStorage`（普通档键 `idle-greg-save-v080`）、IndexedDB 存档库以及 B 站 Toy SDK 的云存档。云存档走的是 `window.loadToySDK()`，不是可给服务端复用的通用 HTTP 存档 API。[^bundle]

这解释了为什么不能直接「读 server 端数据」：**GTNH 服务器上没有 GTIdle 的 `devices` / `containers` / `edges` 存档**。反过来，GTIdle 存档也没有 Minecraft 的世界坐标、方块、TileEntity 或真实电网。

### 1.2 现有 `gtidle-3d` 的绑定位置

- 油猴桥在页面上下文里探测词法作用域中的 `Game`，暴露 `Game.state`、`Game.connect`、`Game.moveNode` 等实时对象（`src/userscript/bridge.ts`）。这依赖 B 站 GTIdle 页面，不能搬到服务端直接使用。
- `src/gtidle/importer.ts` 的输入是 GTIdle 存档里的 `devices / containers / edges / positions`；`positions` 是 2D 卡片画布坐标，不是 Minecraft 坐标。
- [`src/core/routing.ts`](../src/core/routing.ts)、[`src/render/renderer.ts`](../src/render/renderer.ts) 是 WebGL2 浏览器代码，可以在新的独立网页里复用，但不会在 Forge 服务端 JVM 里运行。

也就是说，**能直接复用的是 Web 端的 3D 表现层；不能直接复用的是 GTIdle 的存档形状、`Game` 生命周期和油猴桥。**

### 1.3 一次无头运行烟雾测试

从线上 bundle 抽出 `Game` 模块，在 Node 24 的 `vm` 上下文里补了 `localStorage`、`performance`、`crypto`、`TextEncoder/TextDecoder` 等垫片后：能创建 `Game.state`，能调用 `Game.tick(1)`，初始存档导出约 1.6 KB；4,362 个物品、10,553 条配方可读。

**这说明 `Game` 的核心模拟代码大部分并不依赖 DOM，做无头引擎研究是可行的。** 但该测试只是一个全新的空状态、只跑了一个 tick；没有证明复杂真实存档、十倍时间瓶、多人实例、长时间运行和 GTNH JVM 内嵌是否可行。

## 2. 「使用服务端数据」先要拆成三种不同的问题

### A. 只是把 GTIdle 存档放到服务端

GTIdle 的模拟仍在服务端运行，网页只是连它；玩法仍是独立的「放置格雷」，并不读取 GTNH 的机器和库存。

- 适合：多设备续玩、共享进度、反作弊、给 GTIdle 加多人/团队。
- 代价：仍要决定 JS 引擎怎么在服务端存活（Node 旁路、JVM 内嵌 JS、或重写），并重做存档、时钟与多实例。
- **这不是通常所说的 GTNH 服务端数据。**

### B. 把 GTNH 实际工厂数据渲染成 GTIdle 风格页面

GTNH 是世界与模拟的权威数据源；mod 读取服务器上的玩家、基地、机器、库存、电网/网络，生成快照给 Web 端展示。

- 适合：远程看工厂、看哪些机器停机/缺电、找库存、查看产线。
- **GTIdle 的「Game」在这一步基本用不上，主要是复用 `gtidle-3d` 的渲染和交互。**
- 这是本文推荐的第一个产品形态。

### C. 用 GTNH 的实际数据来驱动整套 idle 玩法

例如在网页里给真实 GTNH 机器下单、搬库存、消耗真实电力、产出进真实世界。

- 这不是「展示」，而是一套带真实副作用的服务器命令系统。
- 要做权限、幂等、审计、并发、越权与误操作保护；GTNH 的配方/机器数据还需要和 idle 规则逐一对应。
- 建议在 B 的只读版本被验证后，按动作逐个做。

## 3. 推荐的 MVP 架构

```mermaid
flowchart LR
  subgraph JVM[GTNH dedicated server / Forge 1.7.10]
    T[Server thread<br/>世界 / TileEntity / 玩家]
    C[SnapshotCollector<br/>预算内采样 / 只读]
    R[(不可变快照<br/>revision + schemaVersion)]
    H[HTTP worker<br/>REST + SSE + 静态资源]
    A[ActionService<br/>白名单 + 幂等 + 审计]
    P[(WorldSavedData / 玩家 NBT<br/>布局与偏好)]
    T --> C --> R --> H
    H --> A -->|ServerTick 队列| T
    P --> C
    P --> H
  end
  B[独立 Web SPA<br/>gtidle-3d 渲染层 + API 客户端] <-->|HTTPS / fetch / SSE| H
```

### 3.1 服务端 mod 的职责

- **生命周期：** 在 dedicated server 启动完成后启动 HTTP 服务，服务端停止时关闭；不要做内置客户端 UI 或依赖客户端资源。只装服务端也能工作。
- **HTTP：** 优先用 JDK 自带的 `com.sun.net.httpserver.HttpServer`，少一个第三方容器，也少一类 Forge 旧 classpath 冲突。McWebAPI 就是这样起服务的。[^mcwebapi] 默认只监听 `127.0.0.1`，公网访问通过 Caddy / nginx 之类反向代理和 TLS；首次启用必须显式配置。
- **静态页面：** 可直接从 mod jar 的 classpath 提供构建后的 SPA（含 `gtidle-3d` 的 WebGL 渲染器），也可让运维把静态目录放到反向代理。SPA 路由要有 fallback。
- **API：** 初始快照用 `GET /api/v1/snapshot`，增量用 SSE（`text/event-stream`）或短轮询。每个快照带 `schemaVersion` 与 `revision`；断开重连能从完整快照恢复。先不用为了推送硬上 WebSocket。

### 3.2 线程模型是硬约束

Minecraft 的世界、TileEntity、GT 机器与 AE2 状态不是线程安全的，不能在 HTTP 工作线程里直接遍历。可行做法是：

1. HTTP 线程只读已经发布的**不可变快照**，不碰世界对象。
2. 在 `ServerTickEvent` 里用很小的预算收集数据；大基地分段/增量采样，慢任务进有上限的队列。
3. 需要改世界的网页操作只能排到服务器主线程执行，设置超时和取消；HTTP 请求不能把服务端主线程卡死。McWebAPI 的 `ServerThreadDispatcher` 就是一个现成例子：HTTP 侧排队，Tick 中按预算执行。
4. 只扫已加载的区块或已有摘要，避免为了刷新网页强迫加载区块。

**最容易被低估的就是这一点。** 用主线程直接读 TileEntity 的 POC 可能在单人小存档里「能跑」，到真实基地就会随机出错或拖低 TPS。

### 3.3 数据模型不要照搬 GTIdle 存档

建议新建一个独立、版本化的 DTO，例如：

- `node.id`：稳定的世界标识（维度 + 方块坐标/机器 ID）；
- `node.kind`：机器、箱子、储罐、线缆/管道、AE 节点等；
- `node.status`：运行/停机/缺电/缺料等摘要；
- `node.inventory`：物品或流体键、数量、容量；只发送页面需要的部分；
- `edge`：真实线缆、管道、接口或 AE 连接；
- `layout`：可选的 2D 画布位置——这是 UI 偏好，不等于世界坐标。

然后写一个 `GtnhSnapshot → SceneData` 的新适配器，尽量不改 3D 渲染器的数学与布线部分。GTIdle 的 `GtIdleSave` 是游戏存档，不是这个 DTO；把它硬当传输格式会把游戏版本、UI 坐标和服务端数据耦死。

### 3.4 真实 GTNH 数据的难点

- **拓扑不是 `edges` 数组。** GT 的电缆/管道、机器接口、多方块结构、AE2 网络都要从方块/接口/覆盖板里推导。建议第一版只展示「机器 + 库存 + 状态」，连线拓扑作为后续增量，否则容易被网络遍历拖死。
- **版本耦合。** GT5 / AE2 的不少数据不是稳定公开 API，需要反射或 mixin。作为参照，McWebAPI 为 178 个 Java 文件、约 1.96 万行、20 个 mixin 文件，并明确只维护 GTNH 2.9.0（2.8.4 已停止维护）。[^mcwebapi] 如果复用它的 HTTP/数据层，要锁 GTNH 小版本并做回归测试；不要假设 2.8.4 的 GTIdle 配方数据等于当前服务器。
- **图标和本地化不在专用服务端上。** 专用服务端没有客户端贴图。要么随 mod 带已有图集（本仓库已有的 GT5U 子集），要么像 McWebAPI 那样从客户端导出物品/流体/语言 dumps。全物品图标不会凭服务端 API 自动出现。
- **未加载的基地不可读。** 至少要明确「只展示已加载的机器」或维护持久化的摘要；不要偷偷加载区块。
- **修改操作要针对真实副作用设计。** 「暂停/启动机器」看起来简单，也涉及谁有权限、机器是否被占用、AE 任务能否重定向、超时后是否重复执行。所有写操作应是显式动作（如 `pauseMachine`），不接受网页直接提交任意 GTOS 命令或服务器命令字符串。

### 3.5 鉴权、持久化与安全

- **默认不暴露公网。** 监听 `127.0.0.1`；要远程访问就通过 TLS 反向代理或内网/VPN，管理口令不能出现在 URL/前端 bundle 里。
- **身份。** 建议在游戏内命令生成一次性登录码，换取 `HttpOnly; SameSite=Strict; Secure` 的会话 cookie；会话绑定玩家 UUID，并区分「查看自己的基地 / 团队共享 / 管理员」。POC 可用安装级随机 token，但不要把它直接塞进静态 JS。
- **权限与审计。** 读接口和写接口分开；写接口做 CSRF/Origin 校验、速率限制、幂等键、操作者与结果审计。页面上的玩家名称、机器标签属于不可信输入，前端渲染要转义（XSS）。
- **持久化。** 布局、偏好、任何 GTIdle 风格进度放服务端的玩家 NBT 或 `WorldSavedData`（或单独数据库），不能继续依赖浏览器 `localStorage`。存档写入要原子、有备份和版本迁移。
- **资源。** 快照按需降频、压缩、分页；大基地不要每次全量序列化。CPU/内存预算应与 TPS 一同监测。

## 4. 已有先例说明「能启动 Web 服务」，也暴露了真正的成本

| 项目 | 做法 | 对本项目的意义 |
|---|---|---|
| [GTNH-Web-Map](https://github.com/GTNewHorizons/GTNH-Web-Map)（GTNH 官方组织） | 1.7.10 Forge 服务端 mod，默认监听 8123，给浏览器提供共享地图[^gwm] | 证明服务端 mod 自带 Web 端口、静态资源和浏览器访问在本整合包是现实可行的 |
| [Rcrwrate/McWebAPI](https://github.com/Rcrwrate/McWebAPI)（MIT） | 服务端 GTNH mod；`HttpServer.create(new InetSocketAddress(port), 0)`；覆盖 GT5、AE2、配方、方块、SSE、认证、服务器线程调度；README 写明依赖 GTNH 2.9.0 / Java 25[^mcwebapi] | 可作为 HTTP 与数据读取的参考/依赖候选；也证明适配真实 GTNH 数据本身才是大工程 |
| [aruru-project/alu_gtnh_aiplayer](https://github.com/aruru-project/alu_gtnh_aiplayer)（MIT） | 服务端 Forge mod 是「身体」，独立 Node 24 程序是「大脑/网页面板」，通过本机 TCP 沟通[^alu] | 如果一定要复用 GTIdle 的 JS 引擎，**mod + Node 旁路服务** 是比把 JS 塞进 JVM 更现实的形态；代价是部署不再是单 jar |

## 5. 如果一定要保留 GTIdle 的 Game 引擎

这条路和「GTNH 实时数据展示」应当分开做。可行性判断如下：

1. **Node 旁路（推荐先验证）**：现有 `Game` 模块已经能在 Node 里带少量垫片启动（见 1.3）；可由 mod 把 GTNH 快照通过本机 TCP/HTTP 交给 Node，Node 负责模拟、存档和网页。优点是 JS 原样复用；缺点是要多一个进程，且存档、时钟、多人状态要自己重建。
2. **JVM 内嵌 JS（GraalJS / Rhino 等）**：可保留单 jar 的想象空间，但未验证。要考虑目标 GTNH 的 Java 版本（当前 GTNH 2.8+ 支持 Java 25，2.9+ 支持 Java 26；同时仍有 17–21 的平台[^java]）、JS 语法覆盖、jar 体积和 Forge 1.7.10 老 classpath 的冲突。**不要把它当成已解决的问题。**
3. **移植/重写为 Java**：最贴合「GTNH 的服务端 mod」和线程/tick 模型，但要重做或迁出 4,362 物品、10,553 配方相关内容，成本最高。只有确认要把它做成真正的 GTNH 服务端玩法时才值得评估。

此外，以下几点不是换个 HTTP 端口就能解决的：

- `Game` 是单个全局闭包实例，原生存档只有一份。服务端要按玩家/队伍拆成多份状态，处理登录、离线、并发与时间流逝。
- 原版节奏由浏览器 `requestAnimationFrame`/`setInterval` 驱动（250ms 运行时步），`tick(seconds)` 每次最多处理 2 秒；换到服务端需要公平、可预算的 tick 调度和离线追赶，并谨慎处理 GTIdle 的 1x–10x 时间瓶。
- B 站 Toy 的云存档/登录不能复用；服务端要有自己的身份和持久化。
- **许可要先确认。** 本仓库自己的代码是 MIT，但我在 GTIdle 的公开页面和 bundle 里没有找到它自身代码/美术的明确整体许可；能看到的只是若干第三方许可（如 pinyin-pro MIT、Noto Emoji Apache-2.0）。在把 GTIdle 的代码或素材复制进服务端 mod 前，应先取得作者许可；第三方素材仍受其各自许可约束。

## 6. 建议的阶段与 Go / No-Go

以下工期是粗估，假设目标 GTNH 版本固定、只做专用服务端、先做中文单服务器：

| 阶段 | 交付 | 粗估 | 通过条件 |
|---|---|---|---|
| M0 骨架 | Forge 服务端 mod + JDK HTTP + `/health` + 静态占位页 + 优雅关闭 | 约 1–2 人日 | 无客户端 mod 的专用服务端能启动/停止；端口只绑本机；无 TPS 异常 |
| M1 只读快照 | 玩家/若干机器/库存摘要的 `GtnhSnapshot`；快照 revision；SSE/轮询；鉴权登录 | 约 1–3 人周，取决于接入多少 GTNH 数据 | HTTP 线程不直接访问世界；大基地采样不超 tick 预算；版本固定可回归 |
| M2 3D 页面 | 独立 SPA；用 GTIdle 的 3D 布局/布线代码；`GtnhSnapshot → SceneData`；图标/语言导出；保存布局偏好 | 约 1–3 人周 | 页面能实时显示真实基地日常状态；断线重连一致；默认只读 |
| M3 写操作 | 从少量动作开始（如暂停/启动），逐动作做权限、幂等、审计、确认 | 每个动作单独评估 | 重复请求/超时重试不会出错；有审计与回滚路径 |
| 备选研究线 | Node 无头 GTIdle 多人原型 | 先做 2–3 天 spike | 能在独立进程里加载/保存/推进多个玩家状态，并实测 CPU/内存/追赶表现；否则不进入产品化 |

**建议的决策口径：** 「服务端数据」若指「让玩家在网页里看 GTNH 的真实基地」，按 M0→M2 做；若指「把 GTIdle 的 idle 游戏搬进 GTNH 服务器」，先做备选研究线，不要在没跑通无头多人原型前投入 Java 重写。

## 7. 开工前需要确认的问题

1. 目标是 **把 GTIdle 游戏放到服务端**，还是 **用 GTIdle 风格界面查看/操作 GTNH 的真实数据**？后者不建议先搬 `Game`。
2. 目标 GTNH 版本（如 2.8.4 / 2.9.0）与服务器 Java 版本；是否只做 dedicated server？
3. 是看自己的基地、团队基地，还是管理员查看全服？是否需要写入？
4. 是否接受独立的 Node 旁路进程，还是必须单 jar？
5. 是否已取得 GTIdle 作者对复制代码/美术素材的许可？如果不确定，先只复用本仓库 MIT 的渲染层与自制图集。

## 8. 定位修订：可交互的 GTNH Web 工厂终端

进一步明确后，产品目标不是「服务端版 GTIdle」，而是：**不用 Minecraft 客户端，在服务端 mod 提供的 Web 服务里实际游玩 GTNH**。GTIdle 的模拟引擎、配方和进度数据都不使用；借用的是它的拓扑表达（设备、端口、连线、网络），`gtidle-3d` 负责表现层。这个方向比把 GTIdle 模拟搬上服务端自洽得多。

### 8.1 我的判断

- **核心资产放对了位置。** GTNH 服务器是唯一规则与状态权威；GTIdle 的抽象把复杂的物理布线和机器状态转成可读的节点图；`gtidle-3d` 把这个图变成可操作界面。不再维护第二套不完整的模拟。
- **这已经不是 Web Map。** Web Map 是只读投影，显示滞后只是观感问题；这里是远程控制，错误、重复点击、越权、主线程阻塞都会改变世界。命令链、鉴权、审计和并发控制必须从第一版存在，不能等 UI 做完再补。
- **机会在「工厂层」，不是「完整无客户端 GTNH」。** 无客户端完成探索、战斗、研究小游戏、结构摆放等全部内容几乎等于重做客户端；但选配方、供电、机器队列、物流和 AE2 本来就是 GTNH 的大头，先让这一层闭环，就已经是一种真正的游玩方式。
- **浏览器游玩已有交互先例。** AE2 Web Integration 在 GTNH 1.7.10 上已能让玩家在浏览器里查看 AE2 存储和 CPU、提交/取消合成，并带有账号、网络访问权限和客户端图标导出。[^ae2web] 这既证明方向可行，也说明本项目的差异点应是 **GT 机器和工厂网络本身**，不是再做一个 AE2 终端。

### 8.2 产品边界：先完成一个真实闭环

建议用新名字（例如 GTNH Web Terminal / GTNH 工厂终端），把 GTIdle 留在灵感与致谢位置，避免被误认为又一个放置游戏。第一版「可玩」的验收不是能显示 3D 场景，而是：

> 看到一台真实 GT 机器 → 查看状态与 EU 缓冲 → 从该机器真实的可用配方中选配方 → 给它合法的物品/流体输入并供电 → 机器真实运行并产出 → 产物进入真实库存 → 暂停/取消/重连后状态一致。

从一种单方块 GT 机器、一个电压等级、一组接口开始。AE2 可以先与已有工具配合，不必第一天重做。没有这条闭环，产品仍然只是查看器；有了它，才值得把同类机器、物流和更大的网络接进来。

### 8.3 拓扑表达要改什么、保留什么

- 保留 GTIdle 的「节点 + 类型化端口 + 边 + 网络」表达；但网络要成为一等对象：电力网、物品管网、流体线、AE2 网络都可能多对多，只画「设备到设备」会丢掉电压/电流上限、损耗、方向、吞吐、堵塞和过滤信息。UI 可以简化，但不能显示不存在的等价连接。
- `positions` / 2D 板面坐标继续只作为布局偏好。真实身份由「维度 + 坐标 / 稳定机器 ID」决定；布局由服务端保存、自动生成并允许玩家拖动。世界坐标留给可选的地图模式，不要用真实三维位置破坏 GTIdle 式可读性。超大基地要支持折叠网络、聚合节点和按需展开。
- 网络和边从服务端真实状态推导，前端不猜；UI 只呈现服务端当前允许的动作，点击后服务端再次校验。`gtidle-3d` 里已有的关联高亮、诊断分组、端口拖线、搜索、拖放、快速归仓等交互可以直接迁移到新数据源。

### 8.4 让 GTNH 自己当唯一后端

- 不重写机器、配方或物流规则：每个网页动作都是 server thread 上的一个小型 use case，调用真实 GT 实现或包装既有逻辑。HTTP 线程只读版本化快照；写入带 revision 前置条件和幂等键，有结果和审计。AE 合成等长任务返回 job，网页订阅进度。
- 第一版只开放显式动作白名单（如 `setRecipe`、`toggleMachine`、`insertItems`），不做通用 NBT 修改或任意命令执行。授权按玩家/团队/终端划分。
- 要决定「网页玩家如何存在于世界中」。我建议引入需要游戏内建造/连接的远程终端（或复用无线终端/AE 终端的合法权限），只允许访问该终端可访问的机器和网络；不要默认给全图上帝权限。机器或区块未加载时不做假推进也不偷偷加载区块，只展示「未加载」状态。

### 8.5 第一个技术验证

先不要做完整 HTTP 框架或完整 3D 页面，先验证**单机器端到端控制**：
1. 固定目标 GTNH 版本和一台单方块机器，确认能读状态、列真实可用配方、选择配方、只喂合法输入、供电、取得产物。
2. 用一个最朴素的本机 HTTP 页面验证暂停/取消、并发点击、刷新重连、服务端重启后的行为；检查所有变化都由 GTNH 本身产生。
3. 再把同一台机器映射成「节点 + 端口 + 连线」，接进独立 Web 版的 `gtidle-3d`。

只有第 1 步成立，后面的拓扑和 3D 艺术才有意义。之后按机器家族逐步扩展，而不是承诺一开始就支持「所有 GT 机器」。

## 9. 主要来源与复现线索

- 本仓库代码：`src/userscript/bridge.ts`（页面注入桥）、`src/gtidle/importer.ts`（GTIdle 存档形状）、`src/core/routing.ts`、`src/render/renderer.ts`（浏览器 3D）。
- GTIdle 线上入口：<https://www.bilibili.com/toy/GTIdle/index.html>；调研时 iframe 是 `https://www.bilibilitoy.com/toy/GTIdle/43167311453184-v117154/index.html`，脚本 `script.js`，版本 v0.13.11。
- GTNH Wiki：<https://wiki.gtnewhorizons.com/wiki/Installing_and_Migrating>（Java 17–26 / Java 25 推荐）。
- GTNH-Web-Map：<https://github.com/GTNewHorizons/GTNH-Web-Map>（README，端口 8123）。
- McWebAPI：<https://github.com/Rcrwrate/McWebAPI>（README、`WebServer.java`、`ServerThreadDispatcher.java`）。
- alu GTNH AI player：<https://github.com/aruru-project/alu_gtnh_aiplayer>（README 的 mod + Node 架构）。
- AE2 Web Integration：<https://github.com/kuba6000/AE2-Web-Integration>（GTNH 1.7.10 服务端 mod、内置网页服务、账号和网络权限、AE2 下单；默认端口 2324）。

[^ae2web]: AE2 Web Integration README：<https://github.com/kuba6000/AE2-Web-Integration>。它只覆盖 AE2 终端层，不覆盖 GT 机器的工厂拓扑与通用控制。
[^gtidle]: GTIdle 是 B 站 Toy 中的浏览器游戏；线上版本与脚本 URL 会随版本变化。这里的数据来自 2026-12-17 抓取到的 v0.13.11 脚本。
[^bundle]: v0.13.11 `script.js` 中的 `Game` 模块、`SaveVault` 模块和 `advanceTime`/`tick` 函数为据；`localStorage` 键为 `idle-greg-save-v080`（月球版为 `idle-greg-save-v081-moon`）。
[^gwm]: GTNH-Web-Map README：<https://raw.githubusercontent.com/GTNewHorizons/GTNH-Web-Map/master/README.md>。
[^mcwebapi]: McWebAPI README 与源码：<https://github.com/Rcrwrate/McWebAPI>；文中数字按克隆时的 2.9.0 主线统计（178 个 Java 文件、20 个 mixin 文件）。
[^alu]: alu GTNH AI player README：<https://github.com/aruru-project/alu_gtnh_aiplayer>。
[^java]: GTNH Wiki「Installing and Migrating」的 Java/启动器基线；具体以目标整合包版本的发布说明为准。
