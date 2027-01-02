# MintSoda 开发指南

本指南面向在本仓库提交代码的开发者，说明模块划分、构建调试、代码约定与发布流程。CI、插件、接口与多语言各有独立文档，见文末链接。

## 本文目录

- [技术栈](#技术栈)
- [目录](#目录)
- [后端模块划分](#后端模块划分)
- [环境与构建](#环境与构建)
- [代码约定](#代码约定)
- [配置变更清单](#配置变更清单)
- [测试与自检](#测试与自检)
- [匹配规则维护](#匹配规则维护)
- [CI 与发布](#ci-与发布)

## 技术栈

- Java 25、Spring Boot 与 Maven：后端服务、定时 RSS 任务、qBittorrent 接入和本地配置。
- Vue 3、Vite、Element Plus 与 pnpm：WebUI。
- 配置以 JSON 文件保存，并通过实体对象向前后端传递。增加配置字段时同时考虑缺省值、已有配置升级和 UI 默认模型。

## 目录

- `mint-soda-application/`：Java 应用、服务、任务、接口和打包配置。
- `mint-soda-ui/`：Vue 页面和前端资源。
- `mint-soda-plugin-api/`：稳定的插件接口模块，插件以 `provided` 依赖。
- `examples/plugins/`：示例插件与市场索引，不参与正式构建。
- `linux/`：Linux JAR 的 systemd 安装、控制与卸载脚本。
- `.github/workflows/`：持续集成、发布与旧版本清理；`.github/actions/build-artifacts/` 是 CI 与发布共用的构建步骤。
- `docs/`：文档索引与用户、开发、插件、API、安全、多语言文档。

本项目只支持 Linux 与 Windows，不维护 Docker 或 macOS 构建。

接口清单与调用示例见 [API 参考](API.md)，插件开发与市场格式见 [插件开发指南](PLUGIN_DEVELOPMENT.md)，多语言与词条维护见 [多语言与翻译贡献](I18N.md)。协作与安全要求见 [贡献指南](CONTRIBUTING.md) 与 [安全说明](SECURITY.md)；面向 AI 编码代理的完整仓库约定见根目录 `AGENTS.md`。完整文档索引见 [文档导航](README.md)。

## 后端模块划分

下载链路按职责拆分为若干可独立替换的单元，新增能力时优先扩展这些单元而不是继续给大服务加方法：

| 单元 | 位置 | 职责 |
| --- | --- | --- |
| `DownloadService` | `service/` | 下载调度：判断是否需要下载、调用下载器、失败重试 |
| `DownloadPathResolver` | `service/support/` | 下载位置模板解析（剧场版、自定义位置、季度与年份替换） |
| `DownloadNotifier` | `service/support/` | 下载完成通知、字幕组反查与完结迁移 |
| `DownloadPass` | `service/support/` | 单轮刷新内的目录与路径缓存，降低机械硬盘唤醒 |
| `ItemsUtil` | `util/other/` | RSS 条目解析、过滤与订阅判断 |
| `RssFetcher` | `util/other/` | RSS 请求、条件缓存、失败退避、旧内容兜底与同地址单飞合并 |
| `BgmUtil` | `util/other/` | Bangumi 作品与剧集查询 |
| `BgmAuth` | `util/other/` | Bangumi 账号、Token 注入、有效期与自动刷新 |
| `PluginManager` | `plugin/` | 插件生命周期、调度与扩展点分发 |
| `PluginSource` | `plugin/runtime/` | 运行时抽象，Java / JavaScript / Lua 各自实现 |

约定：

- 大服务只做编排，具体规则放到 `support` 或独立工具类；旧入口保留为委托方法，避免一次性改动所有调用方。
- 拆分类时不要改变公开方法签名与静态入口，先委托再逐步迁移。
- 新增缓存要说明生命周期（单轮、进程内、跨轮次），跨线程共享必须使用并发结构。进程内缓存使用 `CacheUtils`，需要合并并发加载时用 `CacheUtils.computeIfAbsent`；新增长时间缓存需确认清理入口（手动/自动清理会调用 `CacheUtils.cleanup()`）。

## 环境与构建

### 本地调试

前端可以脱离 Maven 单独调试：

```bash
cd mint-soda-ui
./node/pnpm.cmd install     # Windows；Linux 使用 ./node/pnpm
./node/pnpm.cmd dev         # Vite 端口 37789，/api 代理到 127.0.0.1:17789
```

需要指向其它后端时设置 `SERVER_HOST`，例如 `SERVER_HOST=http://192.168.1.10:17789`。生产构建使用 `./node/pnpm.cmd build`，产物由 Maven 打入 JAR，不需要单独部署。

后端调试常用开关：

| 方式 | 作用 |
| --- | --- |
| `CONFIG=/path/to/config` 或 `--config=/path/to/config` | 指定配置目录；目录名为 `config` 时数据在旁路 `data/`，否则在目录内 |
| 程序目录下的 `config/` 或 `data/` | 未指定 `CONFIG` 时优先于工作目录，便于挂载配置与数据 |
| `--setup` | 尚未配置账号时强制进入 WebUI 初始化，已配置时无效 |
| `SWAGGER_ENABLED=true` | 临时开启 Swagger，默认关闭 |
| `MCP_ENABLED=true` | 临时开启 MCP 端点，默认关闭 |
| `MINT_SODA_USERNAME` / `MINT_SODA_PASSWORD` | 覆盖登录凭据，每次启动生效 |
| `SERVER_PORT` | 覆盖端口，默认 `17789` |

### 构建

需要 Java 25。Maven 前端插件会把 Node.js 和 pnpm 下载到 `mint-soda-ui/node/`，pnpm 依赖缓存写入 `mint-soda-ui/.tools/pnpm-store/`；两处都由 `.gitignore` 排除，不需要安装到系统目录。前端依赖使用 `pnpm-lock.yaml` 锁定。

只构建 JAR：

```bash
mvn -B package -DskipTests --file pom.xml
```

构建发布用 JAR 和 Windows EXE：

```bash
bash ./package.sh
```

`package.sh` 使用 Maven `windows` profile 以多线程并行构建（`-T 1C`）同时生成 EXE 与 JAR，可通过 `MVN` 环境变量指定 Maven 可执行文件。CI 与发布共用 `.github/actions/build-artifacts/` 这一个复合 Action：安装 JDK 25、缓存 Maven 依赖与前端工具链、直接解析 `pom.xml` 获取版本、执行 `package.sh`、校验 JAR 内包含前端资源、输出 `sha256` 并上传产物。

Linux 安装脚本使用 Java 直接运行 JAR，并将服务配置目录指向安装目录。手动运行时可通过 `CONFIG=/path/to/config java -jar MintSoda.jar` 指定配置目录；未指定时，程序目录下已存在的 `config/` 或 `data/` 优先，因此容器里把这两个目录挂载到 JAR 旁边即可，无需额外参数。

## 代码约定

- Java 使用现有包结构和 Lombok 实体风格；前端使用 Vue 3 `<script setup>` 与现有组件样式。
- 界面文案通过 `mint-soda-ui/src/i18n/` 的 `$t` / `t` 获取，新增文案需同步 `locales` 下三种语言；流程见[多语言与翻译贡献](I18N.md)。
- 配置字段需覆盖七处：实体类、后端默认值、字段补齐、分块归属、前端默认对象、对应设置界面、文档；清单见 [配置变更清单](#配置变更清单)。
- 一轮 RSS 刷新用 `AniUtil.beginDeferredSync` / `endDeferredSync` 包裹，期间 `AniUtil.sync` 只标记待保存，结束时写一次 `data/subscriptions.json`；新增的刷新入口要保持同样包裹，否则会退化为逐条写盘。
- 通知模板使用 `id / name / type / content` 字段；`type` 为 `TEXT` 或 `JSON`，直接渲染 `${title}`、`${subgroup}`、`${text}` 等字段变量。
- 实验性功能由 `developerOptionsEnabled` 控制，默认开启，无需额外验证；关闭后自定义种子地址与请求日志立即失效，设置页提供恢复默认值的操作。
- 过滤规则或业务条件有多个调用点时抽取共享逻辑。RSS 下载、RSS 预览和合集预览应保持一致。
- 合集保存位置由 `CollectionService#resolveDownloadPath` 计算：优先使用 `collectionDownloadPathTemplate`，其次为会话中的自定义位置，最后回落到普通保存位置；新增合集入口不要自行读取 `Ani#customDownloadPathTemplate`。
- RSS 读取走 `ItemsUtil#getRss`：同一轮内复用响应、跨轮使用 `ETag` 条件请求、失败时回退到上次成功内容。需要新增 RSS 请求入口时复用该方法，不要自行发 HTTP 请求。
- 短间隔轮询依赖单轮缓存：`ItemsUtil#beginRssBatch`/`endRssBatch`、`TorrentUtil#beginPass`/`endPass`、`DownloadService#beginPass`/`endPass` 分别缓存 RSS 响应、下载器任务列表和本地目录列表。新增轮次入口时要成对调用，避免使用过期数据。`RssFetcher` 的条件请求与批次复用共用按访问顺序淘汰的缓存，最多 4096 项、正文估算总量 64 MiB；只在读写缓存与更新计数时加锁，不在锁内请求网络。预取队列上限 32，拥塞时按需加载；只合并同批次、同缓存代次的在途请求。清理缓存会释放 RSS 正文、ETag 和退避状态，并阻止清理前发出的请求回写。
- `TorrentUtil.TorrentSnapshot` 只在当前刷新线程使用。按目录、任务哈希和名称延迟建立索引，同时统计未完成数。下载器返回新的非空列表或成功删除任务后，下一次读取重建索引。跨添加、删除操作时要重新取目录视图。空响应保留已知任务用于判重，暂停用种子记录推断完结。初始化或延迟写盘失败时也要释放所有轮次缓存。
- qBittorrent 接受添加请求后，在目标目录先按 RSS 标识查找任务。未命中时从种子元数据或磁力链接读取实际哈希并在轮询中复用。无法解析哈希时，只有名称、目录和字幕组标签唯一对应、主备标记一致且提交前不存在的任务才能确认成功。两种标识都参与本轮判重，下载名额只按实际未完成任务统计。反匹配仍使用 `infoHash` 选种，选种结束后恢复已确认的任务哈希。
- `StandbyReplacement.prepare` 在插件放行且未改变目标后记录旧任务和文件。只有提交成功才调用 `cleanup`，并用刷新后的快照重新核对。清理或插件回调失败不能触发再次提交。普通任务移除保留文件，禁止递归删除任务文件所在的目录。
- 下载路径缓存键 `DownloadPathResolver.PathKey` 包含生效的模板、订阅字段、TMDB 信息和插件变量。缓存键与渲染共用同一份插件返回值。`DownloadPass` 按目录和季号建立本轮视频文件索引，删除任务或本地文件时同步丢弃对应目录的缓存。预览复用已解析的目录，只读判重。
- `CacheUtils.computeIfAbsent` 支持按结果选择有效期。补全订阅用的蜜柑详情按站点和作品编号缓存。Bangumi 剧集列表按接口、条目和剧集类型合并请求，两种集数编号的标题索引按需建立并随列表过期。TMDB 集标题按接口、语言、动画设置、作品、剧集组和季隔离。缓存键中不要加入凭据。
- 修改配置语义时更新用户指南；修改发布流程时同步检查 workflow、安装脚本、README 和更新说明。
- 已有 JSON 中缺少新字段时应采用安全默认值，不要求用户手工重建配置。
- 提交遵循 Conventional Commits，摘要使用中文，例如 `feat(match): 支持全局反匹配规则`、`docs: 补充部署说明`、`build: 移除容器发布`。

## 配置变更清单

任何配置字段或语义变更必须同时处理：

1. 实体：`entity/Config.java`（或对应实体）。
2. 默认值：`config/DefaultConfigFactory.java`。
3. 字段补齐：`util/other/ConfigUtil.java` 的 `format`。
4. 分块归属：`config/ConfigSections.java`，所有字段必须归入且仅归入一个分块，内部字段加入 `INTERNAL_KEYS`。
5. 前端默认对象：`mint-soda-ui/src/js/config.js`。
6. 设置界面：`mint-soda-ui/src/view/config/*.vue`。
7. 文档：`docs/USER_GUIDE.md` 与 `docs/CONFIG.md` 的字段表，必要时同步本文件与 `docs/SPECIAL_FEATURE.md`。

规则：

- JSON 缺少新字段时必须安全降级，不能让用户重建配置。
- `format` 只补默认值并做范围校正，不丢弃用户已有数据。
- 密码类字段在前端传空表示“不修改”，后端 `ConfigService#setConfig` 与 `setConfigSection` 据此保留旧值。
- 设置页按分块懒加载与保存，新增配置项应归入对应分块，不要把整份配置作为一次请求推送。

## 测试与自检

- 现有自动化测试只有 `mint-soda-application/src/test/java/mint/soda/MintSodaApplicationTests.java`，会访问 Bangumi 接口，依赖网络。
- 用户未要求测试时不要主动新增测试；需要验证时优先选择可离线覆盖的点：模板渲染、匹配优先级、插件权限解析。
- 提交前至少运行 `mvn -B package -DskipTests --file pom.xml`；改动了前端则先执行一次 `pnpm build`。
- 提交信息可以用仓库脚本自查：`bash .github/scripts/check-commit-messages.sh`；启用本地钩子后每次提交都会自动检查，见[贡献指南 · 分支与提交](CONTRIBUTING.md#分支与提交)。
- 改动工作流时用 `actionlint` 校验 `.github/workflows/*.yml`。复合 Action 不是工作流，应将 `.github/actions/*/action.yml` 的输入、步骤、输出映射到临时工作流后交给 `actionlint`，另用 `bash -n` 检查内嵌脚本。

## 匹配规则维护

当前规则入口由 `MatchRuleUtil` 处理，RSS 下载与合集预览调用同一方法。反匹配规则由标题正则和目标字幕组组成；规则命中时使用目标字幕组。规则优先级和反匹配未命中行为定义见[用户指南](USER_GUIDE.md#标题匹配规则)。改变判定顺序或规则格式时，同时更新该文档和两个界面的标题测试行为。

## CI 与发布

| 工作流 | 触发 | 内容 |
| --- | --- | --- |
| `ci.yml` | PR、推送到 `main`、手动 | 校验工作流与脚本语法、提交信息、PR 标题与禁止文件/凭据，并构建 JAR / EXE |
| `release.yml` | 手动 | 构建产物、校验哈希与标签唯一性，创建 GitHub Release |
| `delete-old-releases.yml` | 手动 | 按保留数量清理旧 Release，可先试运行 |

- CI 的 `verify` 任务只完整检出一次，依次校验 PR 标题、提交、禁止文件、工作流和脚本。仅编辑 PR 描述或标题、仅修改文档、示例、Issue 模板、Linux 安装脚本等仍执行检查，但跳过打包；手动运行始终打包。
- `.github/scripts/check-forbidden-files.sh` 逐提交检查真实配置、备份、日志、本机工具目录与常见凭据模式。第三方 Action 固定到完整提交 SHA，更新时核对来源和版本。
- CI 和发布共用 `.github/actions/build-artifacts`，按平台、架构和工具链 POM 缓存 Node/pnpm，依赖仓库另外按 `package.json` 和锁文件缓存。`.github/scripts/project-version.py` 只读取根项目版本；`.github/scripts/verify-artifacts.py --write` 校验 EXE 文件头、JAR 内嵌前端模块的入口并生成哈希。上传前再次校验清单，附件仅含两个产物和清单，默认保留 7 天。
- 发布工作流在只读的 `build` 任务先校验标签格式和唯一性，通过后构建。标签默认由 `pom.xml` 版本加 `v` 生成，也可指定符合格式的预发布标签。`release` 任务不检出项目代码，先核对清单自身摘要，再复核两个产物。发布指向本次构建的提交，不覆盖同名附件。
- Release 附加 `MintSoda.jar`、`MintSoda.exe` 与 `sha256.txt`，说明由 GitHub 按 `.github/release.yml` 的分类规则自动生成。程序检查更新时读取 Release 资产的 `digest`（缺失则跳过更新），因此不要手工替换已发布资产。
- 工作流权限按实际操作设置最小范围：工作流默认 `contents: read`，仅发布与清理任务所在 job 授予 `contents: write`。
- 清理旧版本工作流先校验 `keep-count` 为正整数，默认 `dry-run=true`，仅列出待删除项；发布与清理共用并发组，避免同时修改 Release。
- 变更 Maven profile 或构建工具版本时，确认 JAR 与 EXE 都仍包含前端资源；不要恢复 Docker 镜像或 macOS 打包步骤。

## 延伸阅读

- [API 参考](API.md)：接口清单、鉴权与统一返回体。
- [配置参考](CONFIG.md)：`Config` 全字段、默认值、取值约束。
- [插件开发指南](PLUGIN_DEVELOPMENT.md)：扩展点、权限与三种运行时。
- [多语言与翻译贡献](I18N.md)：词条结构与新增语言流程。
- [贡献指南](CONTRIBUTING.md) · [安全说明](SECURITY.md) · [文档导航](README.md)。
