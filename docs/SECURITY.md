# 安全说明

MintSoda 是自托管的番剧订阅与下载服务，通常部署在家庭网络或 NAS 上，持有管理凭据、下载器凭据和第三方 API Token。本文说明威胁模型、默认安全机制、部署要求与已知限制。

> 接口清单与鉴权方式见 [API 参考](API.md)；插件运行边界同时见 [插件开发指南 · 权限管理](PLUGIN_DEVELOPMENT.md#权限管理)。

## 本文目录

- [支持范围](#支持范围)
- [报告漏洞](#报告漏洞)
- [威胁模型](#威胁模型)
- [认证与授权](#认证与授权)
- [部署要求](#部署要求)
- [数据处理](#数据处理)
- [出站请求](#出站请求)
- [上传与文件访问](#上传与文件访问)
- [插件](#插件)
- [前端](#前端)
- [已知限制](#已知限制)
- [安全变更要求](#安全变更要求)

## 支持范围

- 只维护最新发布版本的安全问题；旧版本先升级再报告。
- 只支持 Linux 与 Windows 的 JAR / Windows EXE 部署；Docker、macOS 与第三方打包不在范围内。

## 报告漏洞

- 漏洞经仓库的 GitHub Security Advisories（私密安全公告）提交，不要开公开 Issue。
- 报告包含受影响版本、部署方式、复现步骤与影响评估；不要附带真实凭据、配置、日志或种子文件，需要时用脱敏样例。
- 修复发布后会在 Release 说明中致谢（如报告者同意）。

## 威胁模型

假设：

- 攻击者可能位于同一网络，或通过端口映射直接访问 WebUI。
- 攻击者可能控制 RSS 源、种子站点、图片 URL 或通知目标，从而影响程序发起的出站请求与解析内容。
- 管理员自身的浏览器与配置目录是可信的；不防御已取得主机权限的攻击者。

重点保护：

- 登录凭据、API Key、JWT 签名密钥、qBittorrent 凭据、Telegram Bot Token、Bangumi / TMDB Token。
- `config/config.json`、`data/` 下的备份压缩包、日志、种子与上传文件。
- 对外的更新链路与 WebUI 资源。

## 认证与授权

- 除登录与少量公开接口外，所有 `/api` 接口都通过 `@Auth` 鉴权，支持四种方式：JWT 请求头、表单/查询参数 `s`、API Key、IP 白名单。
- JWT 使用 HS256，签名密钥为随机 32 字节并保存在配置中；有效期由 `loginEffectiveHours` 控制，`0` 表示不过期，默认 3 小时。
- 修改登录用户名、密码或 MintSoda API Key 会轮换 `tokenId`，使既有令牌失效；`multiLoginForbidden` 默认开启，新登录会顶掉旧会话。
- Passkey（WebAuthn）只接受 HTTPS 域名或 `localhost`，拒绝纯 IP 来源；挑战一次性消费、5 分钟过期，校验 Origin、RP ID、签名与 UP 标志，并在登录成功后更新签名计数器。凭证公钥保存在 `data/passkeys.json`，不包含任何可导出私钥。
- `verifyLoginIp` 可选地将会话绑定到登录 IP；`limitLoginAttempts` 默认开启，同一 IP 累计失败 30 次后当日拒绝登录。
- `innerIP` 开启后仅允许内网 IPv4 访问；`reverseProxyTrustIpListEnabled` 开启后只信任名单内代理转发的 `X-Forwarded-For`。
- API Key 可经 `api-key`、`x-api-key` 或 `s` 请求头传递，也可经查询参数 `s` 传递。

### 公开接口

以下接口不需要登录，修改时需评估信息暴露：

- `POST /api/login`、`POST /api/publicSettings`（登录页所需的外观资源名与数值）。
- `POST /api/passkey/status`（仅返回当前域名是否可用与是否已绑定）、`POST /api/passkey/login/options`（返回挑战与允许的凭证描述符）、`POST /api/passkey/login/verify`（校验断言并签发令牌）。三个接口在首次初始化完成前拒绝登录流程，且受登录失败次数限制约束。
- `GET /api/custom.js`、`GET /api/custom.css`（管理员配置的自定义资源，会注入页面）。
- `GET /api/uiAsset`（仅 `data/images/assets` 下的图片，路径经过规范化）。
- `POST /api/testIpWhitelist`（返回当前来源 IP 是否命中白名单）。

新增公开接口必须在评审中说明其“不含敏感信息”的理由。

## 部署要求

- 首次启动不提供默认口令：Windows 引导在浏览器中设置账号，Linux 生成随机强密码并只在首次启动日志输出一次，也可用 `MINT_SODA_USERNAME` / `MINT_SODA_PASSWORD` 强制覆盖。密码至少 8 位且包含大写字母、小写字母、数字、符号中的至少两类，以摘要形式存放。
- 不要把端口直接暴露到公网。需要外网访问时，置于 HTTPS 反向代理之后，并开启 `innerIP` 或 IP 白名单，只信任实际代理地址。
- 保持 `SWAGGER_ENABLED=false`、`MCP_ENABLED=false`，仅在受限网络内临时开启；MCP 端点只接受 API Key。
- `allowCors` 默认关闭。开启后服务会返回 `Access-Control-Allow-Origin: *`，任何站点都可发起跨域请求，仅在确有需要时开启。
- 配置目录包含全部凭据，应限制为服务账号可读写（例如 Linux 安装脚本使用的 `750` 目录与 `640` JAR）。不要将其放入同步盘、公开仓库或共享目录。
- 定期轮换 qBittorrent 凭据、API Key、Bot Token 与 Bangumi / TMDB Token；轮换后确认旧令牌立即失效。
- 备份文件包含完整配置与凭据，按敏感数据保管。

## 数据处理

- 配置以 JSON 保存在配置目录；`ConfigService#config` 返回给前端前会清空登录、下载器、代理密码以及 `jwtKey`、`tokenId`、`bgmRefreshToken` 和自动模式的 `bgmToken`；`apiKey` 和手动模式的 `bgmToken` 等仍会返回，该接口必须保持登录鉴权。
- 前端登录发送的是密码摘要，验证在与保存的摘要比较时完成。
- 日志默认写入配置目录下的 `logs/`，保留 7 天；日志不得记录密码、摘要、API Key、JWT、Bot Token、完整认证头或完整配置。
- 唯一例外是 Linux 首次启动生成的随机登录密码：它只在首次启动写一次日志，用于让用户取回凭据；其余场景（含环境变量覆盖、设置页保存）都不得输出密码。
- 上传文件只保存到 `data/` 下的图片、种子与 `webui/` 目录；备份导入只写入 `config/` 与 `data/`，并逐条映射条目路径。

## 出站请求

- RSS、远程封面、图片代理、Mikan、AniBT、种子下载、插件市场与远程插件包、代理测试使用 `HttpReq.verifiedGet`。每次连接前校验地址，最多跟随 5 次重定向，跳转不转发原始请求头或 Cookie。拒绝非 HTTP/HTTPS、URL 中的认证信息、链路本地及通配地址，默认拒绝回环地址。
- 本机 RSS 必须由管理员在 `security` 分块的 `loopbackRssUrls` 白名单中逐行指定。仅允许主、备用 RSS 直连 `127.0.0.1` 或 `[::1]` 的完整 HTTP/HTTPS 地址，禁止用户信息和片段。请求不使用代理，不跟随任何重定向。普通来源跳转到本机也不能使用白名单。更改名单后清空 RSS 缓存，插件读取配置时该字段置空。
- `URLUtils.verify` 默认拒绝内网字面地址。只有显式填写的主、备用 RSS 和同源跳转经 `URLUtils.rssValidator` 允许私有 IPv4、IPv6 ULA 和 `.local`；协议、主机或有效端口改变时恢复公网校验。该例外不传递给 RSS 中的资源链接。
- 更新包与自定义 WebUI 更新必须校验 `size` 与 `sha256` 后才落盘，落盘后才执行替换。
- 自定义种子地址在保存模板时和替换哈希后分别校验。按实际读取字节数限制 RSS（8 MiB）、图片（10 MiB）和种子（32 MiB），不只依赖 `Content-Length`。
- 代理、镜像地址、通知目标都由管理员配置，属于可信输入。

## 上传与文件访问

- 外观图片上传（`/api/uiAsset/upload`）只接受 `png`/`jpg`/`jpeg`/`webp`/`gif`，并校验文件头魔数；读取时限定在 `data/images/assets` 内。
- 封面上传（`/api/upload`）与外观图片使用同一扩展名和文件头校验。封面和代理图片按文件头决定响应类型并设置 `nosniff`，不提供 SVG。
- 备份导入（`/api/importBackup`）与 WebUI 上传/更新（`/api/webui/*`）会解压到配置目录，改动这些流程时必须确认解压实现能阻止路径穿越（zip-slip），并对条目路径做规范化校验。

## 插件

- 插件与服务**同权限**运行，可以读写配置目录、发起任意出站请求。插件页安装前必须由管理员确认，不要把来源不明的 JAR 加入市场。
- 远程安装与更新必须同时提供并校验 `sha256` 和字节数，下载流不超过申报大小及 64 MiB 上限；下载地址必须通过 `URLUtils#verify`，拒绝回环与内网字面地址。
- 安装先写入临时目录完成校验，再替换正式目录；校验失败不得留下半成品或覆盖已安装插件。
- 插件标识只允许 `A-Z a-z 0-9 . _ -`，所有插件路径都 `normalize()` 后校验在 `plugins/` 根目录内，禁止 `..` 与绝对路径。
- 插件包内的 `plugin.json` 只用于确定入口类与版本；不得据此执行插件目录之外的代码。
- 插件声明的设置字段只按白名单类型（文本、密码、数字、开关、选择）渲染，前端不得把插件字段当作 HTML 注入。
- 插件接口版本不兼容时拒绝加载，不得为兼容旧插件而放宽校验。
- 插件日志不得输出用户在渠道字段里填写的令牌、密码或完整响应体。配置查询和变更事件中的通知渠道、模板只提供白名单元数据，不下发渠道凭据、请求头、模板正文或插件选项。
- JavaScript 插件运行在沙箱中：`ClassShutter` 拒绝一切 Java 类，标准库使用 `initSafeStandardObjects`（无 `Packages`），单次调用按 5 秒超时中断。不得为提高兼容性放开类访问或移除超时。
- Lua 插件只装载 `BaseLib`、`StringLib`、`TableLib`、`MathLib`、`Bit32Lib`、`CoroutineLib` 与编译器，不装载 `IoLib`、`OsLib`、`DebugLib` 的用户接口或 `luajava`；隐藏 `dofile`、`loadfile`、`require`、`package.loadlib` 并清空 `package.path`，单次调用同样按 5 秒中断。不得为兼容追加库或恢复文件加载入口。
- 插件权限由宿主在注册阶段强制校验（`PluginContextImpl#require`）：未授予的扩展点不会注册。不得把权限校验下放到插件脚本自检，也不得让 Java 插件绕过校验注册扩展点。
- 取消下载是独立权限 `DOWNLOAD_CANCEL`：拦截器返回取消但未授权时，宿主忽略取消并继续下载，不得用拦截器返回值绕过授权。
- 下载事件由 `DOWNLOAD_EVENT` 授权，只读快照不可修改任务；快照中的 `savePath`、`hash` 等字段属于订阅元数据，监听器不得将其写入对外日志或第三方服务。
- 插件私有数据只允许通过 `PluginPaths.dataFile` 访问：先 `normalize()` 再校验位于 `plugins/{id}/data` 内，拒绝 `..`、绝对路径与符号链接；列表接口不跟随链接。
- 插件导出只打包 `plugins/` 目录且排除 `installed.json`；导入逐条校验路径前缀并在临时目录完成后整体替换，失败时保留原目录。不得让通用解压直接写 `plugins/`。
- 升级插件必须保留 `data/`；卸载会删除整个插件目录，需在文档中明确提示。
- 脚本 ZIP 解包必须逐条 `normalize()` 后校验在插件目录内，拒绝 `..` 与绝对路径；覆盖安装不得删除 `data/`。
- 插件自定义接口由 `/api/plugin/api/{pluginId}/**` 分发，必须保持 `@Auth`；不得为单个插件开放免鉴权路径。
- 插件接口请求体上限 256KB，插件只能拿到方法、路径、查询参数与请求体，不直接接触 Servlet 对象或会话。
- 模板变量提供方与下载拦截器在主流程同步执行，仍需遵守地址校验与文件路径约束，不得绕过 `URLUtils#verify` 与固定根目录校验。

## 前端

- API 响应为 `Result`，前端在 403 时清空令牌并跳回登录。
- Passkey 日志只记录设备名、RP ID 与来源 IP，不输出签名、认证器数据或令牌。
- `AboutView` 使用 `v-html` 渲染 GitHub Release 说明，Markdown 渲染开启了原始 HTML。该内容来自仓库 Release，属于受控外部内容；若更换来源或允许用户输入，必须先做净化。
- `/api/custom.js` 与 `/api/custom.css` 由管理员写入并注入页面，等同管理员拥有脚本执行能力；不要允许非管理员修改这两个配置项。

## 已知限制

以下是当前实现的风险点，改动相关代码时应优先修复，至少不得扩大：

1. 摘要传输：登录在客户端计算摘要，等价于口令本身可重放；首次初始化的 `/api/setup` 只允许本机或内网调用并接收明文以校验强度。必须配合 HTTPS 反向代理使用。
2. 文件接口路径：`/api/file` 在登录后按 Base64 的相对路径读取封面缓存，限定在 `data/images/covers` 内并只允许图片扩展名；绝对路径与越界路径会被拒绝。
3. SSRF 覆盖不完整：`URLUtils#verify` 会拒绝 `localhost`、回环、内网、链路本地与通配地址的 IPv4/IPv6 字面量（含纯数字主机名），但不解析普通域名。逐跳校验不能阻止 DNS 重绑定；未使用 `verifiedGet` 的其他客户端也不具备相同的跳转限制。建议在网络层限制服务的出站访问。
4. 明文 HTTP：默认以 HTTP 提供 WebUI，凭据与令牌在链路上未加密。
5. 更新流程不再引入外部更新器二进制；Windows 更新只使用系统自带 PowerShell，替换脚本由程序生成，更新包仍校验 `size` 与 `sha256`。
6. 公开自定义资源：`custom.js` / `custom.css` 无需登录即可读取，未限制响应头与内容类型之外的防护，配置内容会直接影响所有访问者。
7. 解锁文件与配置不加密：配置文件、备份与日志均以明文保存，依赖主机与目录权限保护。

## 安全变更要求

提交涉及认证、文件、网络请求、解压、模板渲染或依赖升级的改动时：

- 说明攻击面变化与新增的信任边界。
- 不为方便而放宽既有校验（URL 校验、扩展名与魔数校验、`startsWith(root)` 路径限制、大小与哈希校验）。
- 不新增记录敏感值的日志；调试信息用掩码或摘要。
- 依赖升级后检查是否有已知漏洞，并确认 JAR 与 EXE 仍能构建。
- 更新本文件中的“已知限制”或默认值说明，保持与实现一致。
