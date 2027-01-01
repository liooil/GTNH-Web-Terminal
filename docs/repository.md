# 仓库与文档导航

安装 GTNH 2.9.3 的 WT 请看[发布与安装指南](release.md)。v0.2 适用于专服，也支持[单机与本地多人](release.md#单机与本地多人)。房主安装一份，联机访客免装。玩法、接口与验收记录见[模块文档](../gtnh-web-terminal/README.md)。

## 从哪里改起

| 区域 | 用途 |
| --- | --- |
| [gtnh-web-terminal/](../gtnh-web-terminal/) | 主产品：Forge 双端 Java 代码、内嵌网页和资源、Gradle 配置、离线检查脚本与模块文档。生产包由模块的 `reobfJar` 生成。 |
| [src/terminal/](../src/terminal/) · [src/render/](../src/render/) · [src/core/](../src/core/) · [src/gtidle/catalog.ts](../src/gtidle/catalog.ts) | 浏览器 3D/等距工坊前端源码与共享视觉清单。改动后在根目录执行 `npm run build:terminal3d` 更新内嵌网页里的 `terminal3d.js`，再构建 JAR。 |
| [scripts/](../scripts/) | `build-terminal3d.mjs`（3D 打包）、`terminal-artwork.mjs`（测试用合成贴图）、`verify-terminal-workspace.mjs`（Edge 离线 3D 检查）。 |
| [tests/](../tests/) | 终端单元测试（`terminal-*.test.*`）、手采界面检查 `mining-ui-smoke.cjs` 与 Java 回归夹具 `tests/java/`。运行 `npx vitest run tests/terminal`。 |
| [docs/](./) · [docs/assets/](assets/) | 发布指南、仓库导航、GTNH 接入调研与 WT 实机截图。 |
| [.github/workflows/release.yml](../.github/workflows/release.yml) | main 分支自动构建 JAR、校验并发布 GitHub Release `v<版本>`。 |
| [package.json](../package.json) · [tsconfig.json](../tsconfig.json) | 根目录 Node/TypeScript 工具链（3D 打包、类型检查、Vitest）。 |
| [gtnh-web-terminal/version.txt](../gtnh-web-terminal/version.txt) | 发布版本号（当前 `0.2`）；构建时作为 `VERSION` 传入 Gradle，决定 JAR 名与 `mcmod.info`。 |

## 集成服实现与验证

`CommonProxy` 管理逻辑服生命周期，`ClientProxy` 只观察本机游戏暂停并提供实例目录。`ServerTasks` 管理队列、暂停序号和请求去重。认证、权限和存档由房主的逻辑服处理。用 [Vitest 入口](../tests/terminal-integrated.test.js) 和 [Java 夹具](../tests/java/IntegratedRegression.java) 验证切档、远端连接、启动失败与暂停竞态，另用模块的 `quest-offline.cjs` 检查 HTTP 和任务交易。验收边界见[模块文档](../gtnh-web-terminal/README.md#双端运行与暂停协议)。

## 聊天、命令与快捷键

当前源码中的 [ChatService](../gtnh-web-terminal/src/main/java/dev/liooil/gtnhwebterminal/ChatService.java) 管理公共事件、会话反馈和增量历史。[ChatCommands](../gtnh-web-terminal/src/main/java/dev/liooil/gtnhwebterminal/ChatCommands.java) 调用服务端命令与补全 API。[WebCommand](../gtnh-web-terminal/src/main/java/dev/liooil/gtnhwebterminal/WebCommand.java) 按已注册实现和参数约束无实体命令，[WebQueries](../gtnh-web-terminal/src/main/java/dev/liooil/gtnhwebterminal/WebQueries.java) 实现[纯网页的只读查询](web-commands.md)。[CommandFeedback](../gtnh-web-terminal/src/main/java/dev/liooil/gtnhwebterminal/CommandFeedback.java) 读取在线玩家的同步反馈。网页的 [chat.js](../gtnh-web-terminal/src/main/resources/assets/gtnhwebterminal/web/chat.js) 处理聊天与 Tab 补全，[terminal.js](../gtnh-web-terminal/src/main/resources/assets/gtnhwebterminal/web/terminal.js) 管理顶部导航、`/` 打开命令输入和 `~` 开关任务地图。[mining.js](../gtnh-web-terminal/src/main/resources/assets/gtnhwebterminal/web/mining.js) 为每个露头创建独立采集卡，并按区域版本更新数量。权限、纯网页身份及暂停边界见[模块文档](../gtnh-web-terminal/README.md#聊天与任务地图快捷键)。

运行模块 Gradle 构建后设置 `GTNH_JAVA_HOME` 或 `JAVA_HOME` 并运行根目录 Vitest。[Java 测试入口](../tests/terminal-chat-java.test.js) 使用已编译的 1.7.10 专服命令管理器、Netty 内存通道和[隔离夹具](../tests/java/ChatRegression.java)，缺少 JDK 或 patchedMc 时跳过。可通过 `GTWEB_PACK` 指定受信任的整合包目录以运行 HelpFixer 1.3.2 的注册入口，缺少该模组时使用帮助子类夹具。测试覆盖别名、分页、权限、屏蔽不相关的模组权限查询、公共广播去重和私有反馈隔离。完整服的命令绑定仍需按[部署检查](release.md#聊天与命令的部署检查)复核。

玩法引导集中在[任务地图](../gtnh-web-terminal/README.md#betterquesting-任务地图与可选中文)。[quests.js](../gtnh-web-terminal/src/main/resources/assets/gtnhwebterminal/web/quests.js) 展示任务关系和进度。[items.js](../gtnh-web-terminal/src/main/resources/assets/gtnhwebterminal/web/items.js) 在工坊栏中查询实际槽位的来源和用途。[合成目录夹具](../tests/java/CraftColdStart.java) 检查预热、翻页、配方替换和切档。

[网页测试](../tests/terminal-chat.test.js) 覆盖增量读取、输入法与快捷键。另运行 `node gtnh-web-terminal/scripts/guide-offline.cjs` 在 Edge 检查桌面及 390px 的聊天、地图、首次申领与槽位查询，`node gtnh-web-terminal/scripts/quest-offline.cjs` 检查 HTTP 会话和暂停拒绝。

## 延伸阅读

- [发布与安装](release.md) · [GTNH 接入调研](research-gtnh-server-mod.md) · [历史存档导入计划](../gtnh-web-terminal/docs/gtnh-import-plan.md)

## 本地目录与版本管理

- `node_modules/`、`gtnh-web-terminal/.gradle/`、`build/`、`run/` 是本机环境、构建或运行目录。`build/libs/` 可能存在多批同名或不同版本的 JAR，清理前先按哈希另存已验收包和回滚包。
- 发布流水线：`.github/workflows/release.yml`；推送到 `main`（仅文档改动会跳过）会重建并更新同一版本 Release 的附件；修改 `gtnh-web-terminal/version.txt` 后自动创建新 tag/release。
- 相关项目：《放置格雷 GTIdle》用户脚本是独立仓库 <https://github.com/liooil/gtidle-3d>。

[项目首页](../README.md) · [发布与安装](release.md)
