# 仓库与文档导航

**给 GTNH 2.9.3 服务器安装 WT** 请看[发布与安装指南](release.md)：只需要一个服务端生产 JAR。玩法、接口与验收记录见[模块手册](../gtnh-web-terminal/README.md)。

## 从哪里改起

| 区域 | 用途 |
| --- | --- |
| [gtnh-web-terminal/](../gtnh-web-terminal/) | 主产品：Forge 服务端 Java 代码、内嵌网页和资源、Gradle 配置、离线检查脚本与模块手册。生产包由模块的 `reobfJar` 生成。 |
| [src/terminal/](../src/terminal/) · [src/render/](../src/render/) · [src/core/](../src/core/) · [src/gtidle/catalog.ts](../src/gtidle/catalog.ts) | 浏览器 3D/等距工坊前端源码与共享视觉清单。改动后在根目录执行 `npm run build:terminal3d` 更新内嵌网页里的 `terminal3d.js`，再构建 JAR。 |
| [scripts/](../scripts/) | `build-terminal3d.mjs`（3D 打包）、`terminal-artwork.mjs`（测试用合成贴图）、`verify-terminal-workspace.mjs`（Edge 离线 3D 检查）。 |
| [tests/](../tests/) | 终端单元测试（`terminal-*.test.*`）、手采界面检查 `mining-ui-smoke.cjs` 与 Java 回归夹具 `tests/java/`。运行 `npx vitest run tests/terminal`。 |
| [docs/](./) · [docs/assets/](assets/) | 发布指南、仓库导航、GTNH 接入调研与 WT 实机截图。 |
| [.github/workflows/release.yml](../.github/workflows/release.yml) | main 分支自动构建 JAR、校验并发布 GitHub Release `v<版本>`。 |
| [package.json](../package.json) · [tsconfig.json](../tsconfig.json) | 根目录 Node/TypeScript 工具链（3D 打包、类型检查、Vitest）。 |
| [gtnh-web-terminal/version.txt](../gtnh-web-terminal/version.txt) | 发布版本号（当前 `0.1`）；构建时作为 `VERSION` 传入 Gradle，决定 JAR 名与 `mcmod.info`。 |

## 延伸阅读

- [发布与安装](release.md) · [GTNH 接入调研](research-gtnh-server-mod.md) · [历史存档导入计划](../gtnh-web-terminal/docs/gtnh-import-plan.md)

## 本地目录与版本管理

- `node_modules/`、`gtnh-web-terminal/.gradle/`、`build/`、`run/` 是本机环境、构建或运行目录。`build/libs/` 可能存在多批同名或不同版本的 JAR，清理前先按哈希另存已验收包和回滚包。
- 发布流水线：`.github/workflows/release.yml`；推送到 `main`（仅文档改动会跳过）会重建并更新同一版本 Release 的附件；修改 `gtnh-web-terminal/version.txt` 后自动创建新 tag/release。
- 相关项目：《放置格雷 GTIdle》用户脚本是独立仓库 <https://github.com/liooil/gtidle-3d>。

[项目首页](../README.md) · [发布与安装](release.md)
