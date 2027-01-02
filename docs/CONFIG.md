# 配置参考

设置保存在 `config/config.json`，订阅保存在 `data/subscriptions.json`，两者都由程序读写。服务运行期间手工编辑不会生效，并可能在下次保存时被覆盖；修改前先停止服务。本文列出 `Config` 的全部字段、类型与默认值。

> 面向使用者的界面说明见[使用指南](USER_GUIDE.md)，接口清单见 [API 参考](API.md)，改动字段时必须遵守的流程见[开发指南 · 配置变更清单](DEVELOPMENT.md#配置变更清单)。

## 本文目录

- [文件与加载](#文件与加载)
- [字段清单](#字段清单)
- [取值约束](#取值约束)
- [安全相关字段](#安全相关字段)
- [新增字段的流程](#新增字段的流程)

## 文件与加载

| 文件 | 内容 |
| --- | --- |
| `config/config.json` | 设置（本文的 `Config`） |
| `data/subscriptions.json` | 订阅列表 |
| `data/passkeys.json` | Passkey 通行密钥凭证（公钥、传输方式与计数器） |
| `data/backups/yyyyMMddHHmmss.zip` | 开启“设置备份”后每日生成的压缩包，以及每次导入备份前自动生成的快照，保留 `configBackupDay` 天 |
| `data/plugins/installed.json` | 插件安装记录，不进入备份 |
| `data/fonts/` | 用户上传的字体文件 |

目录选择：`CONFIG` 环境变量或 `--config=` 优先；未指定时，程序目录（JAR / EXE 所在目录）存在 `config/` 或 `data/` 就使用程序目录，可以直接把两个目录挂载进容器或隔离环境；否则使用工作目录下的 `config/`，Windows 再回落到用户目录的 `MintSoda/`。启动时校验两个目录可写，失败即退出并指明目录。

加载顺序：先由 `DefaultConfigFactory` 生成完整默认值，再把磁盘上的 JSON 覆盖上去（`null` 不覆盖），最后由 `ConfigUtil#format` 补齐缺失字段并做范围校正。

自动备份的内容是 `data/images/covers/`、`data/torrents/`、`data/images/assets/`、`data/fonts/`、`data/subscriptions.json`、`data/passkeys.json`、`config/config.json` 与整个插件目录（含私有 `data/`，不含 `installed.json`），可用 `/api/importBackup` 或设置页导入恢复；导入只接受 `data/` 与 `config.json`、`subscriptions.json` 条目，导入前会先自动备份当前设置，便于误导入后回退。

## 字段清单

### 站点与元数据

| 字段 | 类型 | 默认值 | 说明 |
| --- | --- | --- | --- |
| `mikanHost` | `String` | `https://mikanani.me` | Mikan 站点，季度、详情与资源查询需支持 API v1 |
| `tmdbApi` | `String` | `https://api.themoviedb.org` | TMDB API |
| `tmdbApiKey` | `String` | 空 | TMDB API Key |
| `tmdbImage` | `String` | `https://image.tmdb.org` | TMDB IMAGE |
| `tmdbAnime` | `Boolean` | `true` | 仅获取动漫 |
| `tmdb` | `Boolean` | `true` | 启用 TMDB |
| `tmdbId` | `Boolean` | `false` | 标题带 TMDB ID |
| `tmdbIdPlexMode` | `Boolean` | `false` | Plex 命名方式 |
| `tmdbLanguage` | `String` | `zh-CN` | TMDB 语言 |
| `tmdbRomaji` | `Boolean` | `false` | 获取罗马音 |
| `tmdbOriginalName` | `Boolean` | `false` | 标题使用原始语言名称 |
| `bgmApi` | `String` | `https://api.bgm.tv` | bgmApi |
| `bgmJpName` | `Boolean` | `false` | BGM日语标题 |
| `bgmImageSize` | `String` | `medium` | BGM 封面图片质量 |

### 下载器

| 字段 | 类型 | 默认值 | 说明 |
| --- | --- | --- | --- |
| `downloadToolType` | `String` | `qBittorrent` | 下载工具类型 |
| `downloadToolHost` | `String` | 读环境变量 `DOWNLOAD_TOOL_HOST`，默认空 | 下载工具地址 |
| `downloadToolPassword` | `String` | 读环境变量 `DOWNLOAD_TOOL_PASSWORD`，默认空 | 下载工具密码 |
| `qbAuthType` | `String` | `API_KEY` | qBittorrent 认证方式：`API_KEY` 或 `USER_PASSWORD` |
| `qbUsername` | `String` | 空 | qBittorrent 用户名（`USER_PASSWORD` 时使用） |
| `qbPassword` | `String` | 空 | qBittorrent 密码（`USER_PASSWORD` 时使用） |
| `qbUseDownloadPath` | `Boolean` | `false` | 使用 qb 自身保存路径 |
| `qbContentLayout` | `String` | `Original` | qb 内容布局 |
| `ratioLimit` | `Integer` | `-2` | 分享率 |
| `seedingTimeLimit` | `Integer` | `-2` | 总做种时长 |
| `inactiveSeedingTimeLimit` | `Integer` | `-2` | 非活跃时长 |
| `upLimit` | `Long` | `0L` | 上传速度限制 |
| `dlLimit` | `Long` | `0L` | 下载速度限制 |
| `downloadRetry` | `Integer` | `3` | 下载重试次数 |

### 下载与路径

| 字段 | 类型 | 默认值 | 说明 |
| --- | --- | --- | --- |
| `downloadPathTemplate` | `String` | `{下载目录}/${title}` | 下载路径模版 |
| `ovaDownloadPathTemplate` | `String` | `{下载目录}/${title}` | 剧场版下载路径模版 |
| `collectionDownloadPathTemplate` | `String` | 空 | 合集下载路径模版 |
| `completedPathTemplate` | `String` | `{已完结目录}/${title}/Season ${season}` | 番剧完结迁移位置 |
| `completed` | `Boolean` | `false` | 番剧完结迁移 |
| `downloadCount` | `Integer` | `0` | 同时下载数量限制 |
| `delayedDownload` | `Integer` | `0` | 延迟下载(分钟) |
| `fileExist` | `Boolean` | `false` | 文件已下载自动跳过 |
| `awaitStalledUP` | `Boolean` | `true` | 等待做种完毕 |
| `delete` | `Boolean` | `false` | 自动移除已完成任务，常规移除保留文件。启用备用 RSS 和自动重命名时，主任务确认添加后可清理对应的备用单集文件 |
| `deleteStandbyRSSOnly` | `Boolean` | `false` | 开启自动删除后可用。勾选时保留主任务，仅在主任务确认添加后清理对应的备用任务及文件，仍遵守做种等待设置 |
| `downloadNew` | `Boolean` | `false` | 只下载最新集 |
| `skip5` | `Boolean` | `true` | 自动跳过 x.5 集数 |
| `customTags` | `List<String>` | `[]` | 自定义标签 |
| `priorityKeywordsEnable` | `Boolean` | `false` | 优先保留开关 |
| `priorityKeywords` | `List<String>` | `[]` | 优先保留关键词列表 |

### 刷新、偏移与重命名

| 字段 | 类型 | 默认值 | 说明 |
| --- | --- | --- | --- |
| `rss` | `Boolean` | `true` | RSS 开关 |
| `rssSleepSeconds` | `Integer` | `900`（15 分钟） | RSS 间隔(秒) |
| `rssTimeout` | `Integer` | `20` | RSS 超时时间(秒) |
| `rssConcurrency` | `Integer` | `4` | RSS 并发数 |
| `rename` | `Boolean` | `true` | 自动重命名 |
| `renameSleepSeconds` | `Integer` | `10` | 重命名间隔(秒) |
| `offset` | `Boolean` | `false` | 自动推断剧集偏移 |
| `offsetType` | `OffsetTypeEnum` | `AUTO_OFFSET` | 剧集偏移推断方式：`AUTO_OFFSET` 或 `BGM_OFFSET` |
| `omit` | `Boolean` | `true` | 检测遗漏集数 |
| `followDay` | `Integer` | `14` | 追更天数 |
| `autoDisabled` | `Boolean` | `false` | 自动禁用已完结番剧订阅 |
| `autoDisabledMode` | `AutoDisabledModeEnum` | `MAIN` | 完结判定方式：`MAIN` 主 RSS 完结即禁用、`ANY` 任意 RSS 完结即禁用、`ALL` 全部 RSS 完结后禁用；未启用备用 RSS 时三者相同 |
| `debug` | `Boolean` | `false` | DEBUG |
| `logsMax` | `Integer` | `128` | 最大日志条数，范围 16-100000 |
| `renameTemplate` | `String` | `[${subgroup}] ${title} S${seasonFormat}E${episodeFormat}` | 重命名模版 |
| `renameDelYear` | `Boolean` | `true` | 重命名剔除年份 |
| `renameDelTmdbId` | `Boolean` | `true` | 重命名剔除 TMDB ID |
| `titleYear` | `Boolean` | `true` | 获取标题时带上年份 |
| `maxFileNameBytes` | `Integer` | `240` | 主文件名 UTF-8 字节上限（不含扩展名），`0` 表示不限 |
| `customEpisode` | `Boolean` | `false` | 自定义集数获取规则 |
| `customEpisodeStr` | `String` | 内置集数正则 | 自定义集数获取规则表达式 |
| `customEpisodeGroupIndex` | `Integer` | `2` | 自定义集数获取规则 groupIndex |
| `bangumiIniEnabled` | `Boolean` | `false` | bangumi.ini |

### 匹配与字幕组

| 字段 | 类型 | 默认值 | 说明 |
| --- | --- | --- | --- |
| `exclude` | `List<String>` | `[720[Pp], 特别篇]` | 全局排除 |
| `enabledExclude` | `Boolean` | `false` | 默认启用全局排除 |
| `importExclude` | `Boolean` | `false` | 默认导入全局排除 |
| `globalMatch` | `List<String>` | `[]` | 全局匹配规则，格式 `{{字幕组}}:正则` |
| `enabledGlobalMatch` | `Boolean` | `false` | 添加订阅时默认启用全局匹配 |
| `importGlobalMatch` | `Boolean` | `false` | 添加订阅时默认导入全局匹配 |
| `globalReverseMatchRules` | `List<ReverseMatchRule>` | `[]` | 全局反匹配规则，每项含 `id`、`pattern`、`subgroup`；命中组按本地、全局顺序去重 |
| `enabledGlobalReverseMatch` | `Boolean` | `false` | 添加订阅时默认启用全局反匹配 |
| `importGlobalReverseMatch` | `Boolean` | `false` | 添加订阅时默认导入全局反匹配 |
| `reverseMatchMissBehavior` | `String` | `SKIP` | 反匹配未命中默认行为：`SKIP` 跳过、`NORMAL` 继续普通匹配、`ALLOW` 直接放行；订阅未单独指定时生效 |
| `standbyRss` | `Boolean` | `true` | 备用RSS |
| `coexist` | `Boolean` | `false` | 多字幕组共存模式，也适用于同一 RSS 内由反匹配识别的不同字幕组；同名目标仍合并 |
| `subtitleIndependentFolderEnabled` | `Boolean` | `false` | 启用 字幕独立文件夹 |
| `subtitleIndependentFolderName` | `String` | `Subs` | 字幕独立文件夹 |

### 通知

| 字段 | 类型 | 默认值 | 说明 |
| --- | --- | --- | --- |
| `notificationConfigList` | `List<NotificationConfig>` | `[]` | 通知配置列表 |
| `notificationTemplateList` | `List<NotificationTemplate>` | 内置“默认文本”“默认 JSON” | 共享通知模板，字段为 `id / name / type / content` |
| `notificationStatusStyles` | `Map<String, NotificationStatusStyle>` | 五种状态的默认表情、名称与事件模板 | 通知状态样式，键为 `DOWNLOAD_START`、`DOWNLOAD_END`、`OMIT`、`ERROR`、`COMPLETED`；字段为 `emoji / label / template` |

### 认证与安全

| 字段 | 类型 | 默认值 | 说明 |
| --- | --- | --- | --- |
| `login` | `Login` | 空，首次启动按平台生成或引导设置 | 用户名与口令摘要 |
| `loginConfigured` | `Boolean` | 按已有凭据推断 | 是否已完成首次登录凭据配置 |
| `multiLoginForbidden` | `Boolean` | `true` | 禁止多端登录 |
| `loginEffectiveHours` | `Integer` | `3` | 登录有效时间(小时) |
| `apiKey` | `String` | 随机 64 位字符串 | 修改后旧登录会话失效 |
| `verifyLoginIp` | `Boolean` | `false` | 校验登录 IP |
| `ipWhitelist` | `Boolean` | `false` | 开启 IP 白名单 |
| `ipWhitelistStr` | `String` | 空 | IP 白名单 |
| `innerIP` | `Boolean` | `false` | 仅允许内网 IP 访问 |
| `loopbackRssUrls` | `String` | 空 | 安全分块中的本机 RSS 白名单。每行一个完整 HTTP/HTTPS 地址，主机限 `127.0.0.1` 或 `[::1]`。主、备用 RSS 按完整地址直连，不使用代理，不跟随重定向。留空禁止访问。 |
| `limitLoginAttempts` | `Boolean` | `true` | 限制尝试次数 |
| `reverseProxyTrustIpListEnabled` | `Boolean` | `false` | 启用 受信任的反向代理IP |
| `reverseProxyTrustIpList` | `List<String>` | `[127.0.0.1]` | 受信任的反向代理IP |
| `allowCors` | `Boolean` | `false` | 允许跨域 |
| `jwtKey` | `String` | 随机 32 字节（Base64） | JwtKey |
| `tokenId` | `String` | 随机 UUID | tokenId |
| `uuid` | `String` | 随机 UUID | 唯一ID |

### Bangumi 账号

| 字段 | 类型 | 默认值 | 说明 |
| --- | --- | --- | --- |
| `bgmTokenType` | `BgmTokenTypeEnum` | `INPUT` | BGM Token 类型 |
| `bgmToken` | `String` | 空 | 手动模式可填写或清空；自动模式由回调与续期维护，不回显 |
| `bgmAppID` | `String` | 空 | BGM App ID |
| `bgmAppSecret` | `String` | 空 | BGM App Secret |
| `bgmRefreshToken` | `String` | 空 | 仅由服务端写入，不回显；切换到手动模式时清空 |
| `bgmRedirectUri` | `String` | 空 | BGM Redirect URI |

### 代理

| 字段 | 类型 | 默认值 | 说明 |
| --- | --- | --- | --- |
| `proxy` | `Boolean` | `false` | 代理是否开启 |
| `proxyHost` | `String` | 空 | 代理 host |
| `proxyPort` | `Integer` | `8080` | 代理端口 |
| `proxyType` | `Proxy.Type` | `HTTP` | 代理类型：`HTTP` 或 `SOCKS` |
| `proxyUsername` | `String` | 空 | 代理用户名 |
| `proxyPassword` | `String` | 空 | 代理密码，不回显，保存时留空表示保留 |
| `proxyList` | `String` | 内置常用站点列表 | 代理列表 |

### 外观

| 字段 | 类型 | 默认值 | 说明 |
| --- | --- | --- | --- |
| `accentColor` | `String` | 空 | 主题强调色 |
| `themeDynamicColor` | `Boolean` | `false` | 从背景图动态取色 |
| `appBackgroundImage` | `String` | 空 | 应用背景图文件名，位于 `data/images/assets/` |
| `appBackgroundImageDark` | `String` | 空 | 深色模式应用背景图 |
| `loginBackgroundImage` | `String` | 空 | 登录页背景图文件名，位于 `data/images/assets/` |
| `loginBackgroundImageDark` | `String` | 空 | 深色模式登录背景图 |
| `backgroundBlur` | `Integer` | `10` | 背景图模糊度 |
| `backgroundOpacity` | `Integer` | `100` | 背景图不透明度 |
| `appLogoImage` | `String` | 空 | 应用 Logo 文件名，位于 `data/images/assets/` |
| `loginLogoImage` | `String` | 空 | 登录页 Logo 文件名，位于 `data/images/assets/` |
| `cardOpacity` | `Integer` | `80` | 卡片不透明度（0–100） |
| `cardBlur` | `Integer` | `14` | 卡片模糊度 |
| `navOpacity` | `Integer` | `78` | 导航栏不透明度 |
| `navBlur` | `Integer` | `18` | 导航栏模糊度 |
| `dialogOpacity` | `Integer` | `84` | 弹窗不透明度 |
| `dialogBlur` | `Integer` | `16` | 弹窗模糊度 |
| `appCornerRadius` | `Integer` | `12` | 全局圆角（px） |
| `appFontFamily` | `String` | 空 | 系统字体名，留空使用系统默认字体 |
| `appFontBuiltin` | `String` | 空 | 内置字体：`sans`（梦源黑体 SC）或 `serif`（梦源宋体 SC），留空不使用 |
| `appFontFile` | `String` | 空 | 上传字体文件名，位于 `data/fonts/`，仅接受 `ttf`/`otf`/`woff`/`woff2` |
| `appFontSize` | `Integer` | `14` | 全局字号（12–22px），同步缩放 Element Plus 各级字号 |
| `appTextColor` | `String` | 空 | 文字颜色，仅接受 `#RRGGBB`，留空使用主题默认 |
| `appFontBold` | `Boolean` | `false` | 是否加粗页面文字 |
| `customCss` | `String` | 空 | 自定义 CSS |
| `customJs` | `String` | 空 | 自定义 JS |

### 缓存、备份与更新

| 字段 | 类型 | 默认值 | 说明 |
| --- | --- | --- | --- |
| `cacheAutoClear` | `Boolean` | `false` | 自动清理缓存 |
| `cacheAutoClearHours` | `Integer` | `72` | 自动清理缓存间隔(小时) |
| `cacheLastClearTime` | `Long` | `0L` | 上次清理缓存时间 |
| `configBackup` | `Boolean` | `false` | 设置备份 |
| `configBackupDay` | `Integer` | `7` | 备份天数 |
| `autoUpdate` | `Boolean` | `false` | 自动更新 |
| `updateTotalEpisodeNumber` | `Boolean` | `false` | 自动更新总集数信息 |
| `forceUpdateTotalEpisodeNumber` | `Boolean` | `false` | 强制更新总集数信息 |
| `version` | `String` | 空 | 版本 |

### 插件与实验性功能

| 字段 | 类型 | 默认值 | 说明 |
| --- | --- | --- | --- |
| `pluginMarketUrl` | `String` | 空 | 插件市场地址 |
| `developerOptionsEnabled` | `Boolean` | `true` | 实验性功能总开关，默认开启 |
| `customTorrentUrl` | `String` | 空 | 自定义种子下载地址，留空使用来源站默认；保存模板和实际请求时均校验地址 |
| `customUserAgent` | `String` | 空 | 自定义 User-Agent |
| `devHttpTrace` | `Boolean` | `false` | 实验性功能开启时记录出站方法、站点、状态码与耗时 |
| `githubToken` | `String` | 空 | GitHub Token，用于提高 GitHub 接口限额 |

### 其他

| 字段 | 类型 | 默认值 | 说明 |
| --- | --- | --- | --- |
| `sortType` | `AniSortTypeEnum` | `UPDATE_WEEK` | 订阅默认排序，`SCORE` 已移除，未知值回落到按更新星期 |
| `autoStart` | `Boolean` | `false` | 开机自启动 |
| `gitInfo` | `GitInfo` | 不落盘 | 读取时由构建信息填充，仅出现在接口响应中 |

## 取值约束

以下字段在 `ConfigUtil#format` 中会被强制校正，超出的值不会保留：

| 字段 | 约束 |
| --- | --- |
| `rssConcurrency` | 1–16 |
| `rssSleepSeconds` | 不小于 1 |
| `backgroundBlur` | 0–40 |
| `backgroundOpacity` | 0–100 |
| `cacheAutoClearHours` | 1–720 |
| `maxFileNameBytes` | 不小于 0 |
| `customUserAgent` | 去除换行与控制字符，最长 256 |

`downloadToolType` 会被强制归一化为 `qBittorrent`；`downloadToolPassword` 以 `qbt_` 开头时 `qbAuthType` 视为 `API_KEY`，否则为 `USER_PASSWORD`。

## 安全相关字段

| 字段 | 注意事项 |
| --- | --- |
| `login.password` | 口令摘要，不返回前端；留空表示不修改 |
| `apiKey` | 生成后可用于接口鉴权，视为敏感值 |
| `jwtKey`、`tokenId` | 签名密钥与会话标识，由服务端维护；凭据变更时轮换 `tokenId` |
| `qbPassword`、`bgmAppSecret`、`bgmRefreshToken`、`githubToken` | 第三方凭据，不写入日志与错误响应 |
| `ipWhitelist`、`ipWhitelistStr`、`innerIP` | 访问控制，默认关闭，启用后行为不得削弱 |
| `allowCors` | 默认 `false`，不要为方便调试长期开启 |

`POST /api/config` 返回前会把 `login.password`、`downloadToolPassword`、`qbPassword`、`proxyPassword`、`bgmRefreshToken`、`jwtKey`、`tokenId` 置空，并附带运行时的 `version` 与 `gitInfo`；`apiKey` 与手动输入模式的 `bgmToken` 仍会返回，因此该接口必须保持登录鉴权。保存时密码类字段传空表示“不修改”；只有登录用户名、密码或 MintSoda API Key 实际改变时才轮换 `tokenId`，保存其他设置不会使已登录会话失效。

设置页按分块读取与保存（`POST /api/config/sections`、`/api/config/section?section=`、`/api/setConfig/section?section=`）。分块由 `ConfigSections` 白名单定义，与设置页导航一一对应；`jwtKey`、`tokenId` 属于服务端内部字段，不进入任何分块，插件通过 `CONFIG_READ` 读取分块时会额外遮蔽全部凭据字段。旧的全量接口继续保留兼容。详见[安全说明](SECURITY.md)。

## 新增字段的流程

1. `entity/Config.java` 增加字段与 `@Schema` 说明。
2. `config/DefaultConfigFactory.java` 给出默认值。
3. `util/other/ConfigUtil.java#format` 补齐旧配置并做范围校正。
4. `config/ConfigSections.java` 把字段归入且仅归入一个分块；内部字段加入 `INTERNAL_KEYS`。
5. `mint-soda-ui/src/js/config.js` 同步默认对象。
6. 在对应 `mint-soda-ui/src/view/config/*.vue` 增加控件与词条。
7. 更新本文档字段表与[使用指南](USER_GUIDE.md)。

密码类字段保持“前端传空表示不修改”的语义；`format` 只补默认值与做范围校正。
