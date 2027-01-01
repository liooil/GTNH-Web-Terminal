# GTNH Web Terminal

[GitHub 仓库](https://github.com/liooil/GTNH-Web-Terminal) · [发布页](https://github.com/liooil/GTNH-Web-Terminal/releases) · 当前版本 **0.2**

**GTNH Web Terminal（WT）v0.2** 是给 GTNH 2.9.3（Minecraft 1.7.10 / Forge 10.13.4.1614）专用服务器使用的**服务端 mod + 内嵌网页终端**：在浏览器里操作游戏里真实的背包、合成、炉子/箱子、任务、农牧、野采与冒险等。加入专服的客户端无需加装 WT；自动行为只在 WT 自己申领的区块，任务由 WT 按真实物品与条件等价判卷，不直接改写 BetterQuesting 进度。

- [发布与安装](docs/release.md)：单 JAR、验包、配置、备份/升级/回滚、源码构建与发布流水线
- [模块文档](gtnh-web-terminal/README.md)：玩法、接口、离线与实服验收记录
- [仓库与文档导航](docs/repository.md)：源码、构建脚本、测试与文档

**v0.2 支持单机房主和本地多人。** 房主把同一 JAR 安装到 GTNH 客户端，进世界后打开网页，退出世界即停。WT 跟随游戏暂停。加入他人世界的访客无需安装。集成服默认在线认证，未配置 `general.microsoftClientId` 无法网页登录。请先看[单机与本地多人](docs/release.md#单机与本地多人)。

**v0.2 的玩法引导由[任务地图](gtnh-web-terminal/README.md#betterquesting-任务地图与可选中文)承担。** 从顶部页签切换工厂视图、背包、手动采集等页面。地表露头按矿种列出，选镐后按住对应方块采集。服主开启进度后，点「任务地图」或按 `~` 查看目标、前置和奖励。合成中心空搜索每页列出最多 24 种可合成物品，用 ‹ 和 › 翻页。

**v0.2 新增聊天和快捷键。** 登录后点底栏「聊天」，按 Enter 发送。在常规页面按 `/` 打开聊天，命令候选附有简短说明。用方向键选择、Tab 补全，空格后可补参数。仅登录网页时可用 `/help` 查看分页帮助，非 OP 也能用 [`/list`](docs/web-commands.md) 查公开在线名单。最近 20 秒活跃的网页玩家标为「仅网页」，多会话去重，隐身玩家不显示。`/me 挥手` 会公开发给网页和游戏玩家。在线命令按本人的游戏权限执行，可能改变真实世界。仅凭玩家名登录的服务必须限制在可信网络。详见[聊天与命令范围](gtnh-web-terminal/README.md#聊天与任务地图快捷键)。

## 快速安装

以下步骤适用于 v0.2 专服包。

1. 从 [Releases](https://github.com/liooil/GTNH-Web-Terminal/releases) 下载 `gtnh-web-terminal-0.2.jar` 与 `.sha256`，按 [docs/release.md](docs/release.md#选对文件) 校验。
2. 放入 GTNH 2.9.3 **专用服务器**的 `mods/`（可改名为 `gtnh-web-terminal.jar`；`-dev.jar` 是开发包不要装）。先停服做完整备份，再按原方式启动整合包。
3. 首次启动生成 `config/gtnhwebterminal.cfg`：默认 `enabled=true`、`127.0.0.1:8765`、`allowProgression=false`。要使用网页开局/首地/任务，停服后设 `B:allowProgression=true`；付费扩建另设 `B:allowPlatformBuild=true`。重启后浏览器打开启动日志里的 `GTNH Web Terminal listening at …` 地址。

## 资源与许可

- JAR 只包含 WT 自己的 Java 代码、网页、自有说明与 MIT 许可，**不打包任何第三方贴图、译文或图集**。贴图与物品名默认从服务端已加载的 GTNH 模组 JAR 和服务端原版英文读取；缺失时使用自绘图案、首字或原文回退。需要更完整的中文/原版贴图时，可在服务器本机通过 JVM 属性（`-Dgtweb.clientDir=…`、`-Dgtweb.launcherRoot=…` 等）只读提供同版本客户端资源，详见 [docs/release.md](docs/release.md#包内与包外)。
- 翻译属于 GTNH 社区：WT 不内置词典、不补写译文；缺译时显示 BQ 原文/英文回退，玩家可使用浏览器翻译插件。
- 联机访客免装。WT 不代理角色、不修改 BQ/SU JAR、不直接写任务进度或伪造事件。

## 从源码构建与测试

**Mod JAR**（模块目录 `gtnh-web-terminal/`；需要 JDK 25 与 Gradle 9.7.1，首次构建联网从 GTNH Maven 解析依赖）：

```powershell
cd gtnh-web-terminal
$env:VERSION = (Get-Content .\version.txt -Raw).Trim()
./gradlew reobfJar --no-daemon --console=plain
```

产物为 `build/libs/gtnhwebterminal-<版本>.jar`（当前 `0.2`）；`-dev.jar` 是开发包。详见 [docs/release.md](docs/release.md#从源码构建与发布)。

**网页 3D 前端**（根目录 Node 工具链，`npm install` 后）：

```powershell
npm run build:terminal3d   # 打包 src/terminal|render|core → 模块内嵌 web/terminal3d.js
npx tsc --noEmit
npx vitest run tests/terminal
```

## 自动发布

[`.github/workflows/release.yml`](.github/workflows/release.yml) 在 `main` 分支推送时（文档类改动除外）自动构建 JAR、校验 `mcmod.info` 版本与包内无第三方素材、生成 `.sha256`，并创建/更新 GitHub Release `v<版本>`；版本号来自 `gtnh-web-terminal/version.txt`（当前 `0.2`）。

## 仓库结构

- `gtnh-web-terminal/` — 主产品：Java 双端 Forge mod、内嵌网页与资源、Gradle 构建、离线验证脚本与模块文档。
- `src/terminal`、`src/render`、`src/core`、`src/gtidle/catalog.ts` — 浏览器 3D/等距工坊前端源码。
- `scripts/`、`tests/`、`package.json`、`tsconfig.json` — 3D 构建、离线渲染检查与单元测试。
- `docs/` — 发布/安装指南、仓库导航、接入调研与 WT 实机截图。
- `.github/workflows/release.yml` — 自动构建与发布流水线。
- `LICENSE` — MIT（代码）；第三方贴图/译文不在本仓库内。

## 相关项目

旧的《放置格雷 GTIdle》用户脚本（gtidle-3d）是独立项目，见 <https://github.com/liooil/gtidle-3d>；本仓库只包含 GTNH Web Terminal。
