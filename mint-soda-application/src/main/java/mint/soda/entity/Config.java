package mint.soda.entity;

import mint.soda.enums.AniSortTypeEnum;
import mint.soda.enums.AutoDisabledModeEnum;
import mint.soda.enums.BgmTokenTypeEnum;
import mint.soda.enums.OffsetTypeEnum;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.experimental.Accessors;

import java.io.Serializable;
import java.net.Proxy;
import java.util.List;
import java.util.Map;

/**
 * 设置
 */
@Data
@Accessors(chain = true)
@Schema(description = "设置")
public class Config implements Serializable {
    /**
     * Mikan Host
     */
    @Schema(description = "Mikan Host")
    private String mikanHost;

    /**
     * tmdbApi
     */
    @Schema(description = "TMDB API")
    private String tmdbApi;

    /**
     * tmdbApiKey
     */
    @Schema(description = "TMDB API Key")
    private String tmdbApiKey;

    @Schema(description = "TMDB IMAGE")
    private String tmdbImage;

    /**
     * 仅获取动漫
     */
    @Schema(description = "仅获取动漫")
    private Boolean tmdbAnime;

    /**
     * 下载工具
     */
    @Schema(description = "下载工具类型")
    private String downloadToolType;

    /**
     * 下载重试次数
     */
    @Schema(description = "下载重试次数")
    private Integer downloadRetry;

    /**
     * 下载工具 地址
     */
    @Schema(description = "下载工具地址")
    private String downloadToolHost;

    /**
     * 下载工具 密码
     */
    @Schema(description = "下载工具密码")
    private String downloadToolPassword;

    /** qBittorrent Web API authentication mode: API_KEY or USER_PASSWORD. */
    private String qbAuthType;
    private String qbUsername;
    private String qbPassword;

    /**
     * qb下载时，使用qb自身的保存路径配置(未下载完成的使用临时目录，复制种子文件)
     */
    @Schema(description = "使用 qb 自身保存路径")
    private Boolean qbUseDownloadPath;

    /**
     * qb下载时的内容布局
     * <ul>
     *   <li>Original：原始布局</li>
     *   <li>Subfolder：创建子文件夹</li>
     *   <li>NoSubfolder：不创建子文件夹</li>
     * </ul>
     */
    @Schema(description = "qb 内容布局")
    private String qbContentLayout;

    /**
     * 分享率
     */
    @Schema(description = "分享率")
    private Integer ratioLimit;

    /**
     * 总做种时长
     */
    @Schema(description = "总做种时长")
    private Integer seedingTimeLimit;

    /**
     * 非活跃时长
     */
    @Schema(description = "非活跃时长")
    private Integer inactiveSeedingTimeLimit;

    /**
     * 下载路径
     */
    @Schema(description = "下载路径模版")
    private String downloadPathTemplate;

    /**
     * 剧场版下载路径
     */
    @Schema(description = "剧场版下载路径模版")
    private String ovaDownloadPathTemplate;

    /**
     * 合集下载路径，留空时使用普通保存位置
     */
    @Schema(description = "合集下载路径模版")
    private String collectionDownloadPathTemplate;

    /**
     * 自定义标签
     */
    @Schema(description = "自定义标签")
    private List<String> customTags;

    /*
     * 优先保留开关
     */
    @Schema(description = "优先保留开关")
    private Boolean priorityKeywordsEnable;

    /**
     * 优先保留关键词列表
     */
    @Schema(description = "优先保留关键词列表")
    private List<String> priorityKeywords;

    /**
     * 校验登录IP
     */
    @Schema(description = "校验登录 IP")
    private Boolean verifyLoginIp;

    /**
     * 延迟下载
     */
    @Schema(description = "延迟下载(分钟)")
    private Integer delayedDownload;

    /** RSS interval in seconds. */
    @Schema(description = "RSS 间隔(秒)")
    private Integer rssSleepSeconds;

    /**
     * 重命名间隔(秒)
     */
    @Schema(description = "重命名间隔(秒)")
    private Integer renameSleepSeconds;

    /**
     * 自动重命名
     */
    @Schema(description = "自动重命名")
    private Boolean rename;

    /**
     * rss开关
     */
    @Schema(description = "RSS 开关")
    private Boolean rss;

    /**
     * rss 超时时间 秒
     */
    @Schema(description = "RSS 超时时间(秒)")
    private Integer rssTimeout;

    /**
     * 单轮刷新并发拉取 RSS 的最大连接数
     */
    @Schema(description = "RSS 并发数")
    private Integer rssConcurrency;

    /**
     * 文件已下载自动跳过
     */
    @Schema(description = "文件已下载自动跳过")
    private Boolean fileExist;

    /**
     * 等待做种完毕
     */
    @Schema(description = "等待做种完毕")
    private Boolean awaitStalledUP;

    /**
     * 自动删除已完成任务
     */
    @Schema(description = "自动删除已完成任务")
    private Boolean delete;

    /**
     * 仅在主RSS更新后删除备用RSS
     */
    @Schema(description = "主RSS更新后删除备用RSS")
    private Boolean deleteStandbyRSSOnly;

    /**
     * 自动推断剧集偏移
     */
    @Schema(description = "自动推断剧集偏移")
    private Boolean offset;

    /**
     * 自动偏移方式
     */
    @Schema(defaultValue = "自动偏移方式")
    private OffsetTypeEnum offsetType;

    /**
     * 获取标题时带上年份
     */
    @Schema(description = "获取标题时带上年份")
    private Boolean titleYear;

    /**
     * 自动禁用已完结番剧的订阅
     */
    @Schema(description = "自动禁用已完结番剧订阅")
    private Boolean autoDisabled;

    /**
     * 自动禁用的完结判定方式：主 RSS / 任意 RSS / 全部 RSS
     */
    @Schema(description = "自动禁用完结判定方式")
    private AutoDisabledModeEnum autoDisabledMode;

    /**
     * 自动跳过 x.5 集数
     */
    @Schema(description = "自动跳过 x.5 集数")
    private Boolean skip5;

    /**
     * 备用RSS
     */
    @Schema(description = "备用RSS")
    private Boolean standbyRss;

    /**
     * 多字幕组共存模式
     */
    @Schema(description = "多字幕组共存模式")
    private Boolean coexist;

    /**
     * 最大日志条数
     */
    @Schema(description = "最大日志条数")
    private Integer logsMax;

    /**
     * DEBUG
     */
    @Schema(description = "DEBUG")
    private Boolean debug;

    /**
     * 代理是否开启
     */
    @Schema(description = "代理是否开启")
    private Boolean proxy;

    /**
     * 代理host
     */
    @Schema(description = "代理 host")
    private String proxyHost;

    /**
     * 代理端口
     */
    @Schema(description = "代理端口")
    private Integer proxyPort;

    /**
     * 代理用户名
     */
    @Schema(description = "代理用户名")
    private String proxyUsername;

    /**
     * 代理密码
     */
    @Schema(description = "代理密码")
    private String proxyPassword;

    /**
     * 代理类型
     */
    @Schema(description = "代理类型")
    private Proxy.Type proxyType;

    /**
     * 同时下载数量限制
     */
    @Schema(description = "同时下载数量限制")
    private Integer downloadCount;

    /**
     * 登录信息
     */
    @Schema(description = "登录信息")
    private Login login;

    /**
     * 是否已完成首次登录凭据配置
     */
    @Schema(description = "是否已完成首次登录凭据配置")
    private Boolean loginConfigured;

    /**
     * 禁止多端登录
     */
    @Schema(description = "禁止多端登录")
    private Boolean multiLoginForbidden;

    /**
     * 登录有效时间/小时
     */
    @Schema(description = "登录有效时间(小时)")
    private Integer loginEffectiveHours;

    /**
     * 全局排除
     */
    @Schema(description = "全局排除")
    private List<String> exclude;

    /** Global inclusion rules; all configured regex rules must match the title. */
    private List<String> globalMatch;

    /** Shared reverse-match routing rules. */
    private List<ReverseMatchRule> globalReverseMatchRules;

    /**
     * 默认导入全局排除
     */
    @Schema(description = "默认导入全局排除")
    private Boolean importExclude;

    /**
     * 默认启用全局排除
     */
    @Schema(description = "默认启用全局排除")
    private Boolean enabledExclude;

    private Boolean importGlobalMatch;
    private Boolean enabledGlobalMatch;

    private Boolean importGlobalReverseMatch;
    private Boolean enabledGlobalReverseMatch;

    /** 反匹配未命中时的全局默认行为：SKIP、NORMAL 或 ALLOW。 */
    @Schema(description = "反匹配未命中默认行为")
    private String reverseMatchMissBehavior;

    /**
     * BGM日语标题
     */
    @Schema(description = "BGM日语标题")
    private Boolean bgmJpName;

    /**
     * tmdb
     */
    @Schema(description = "启用 TMDB")
    private Boolean tmdb;

    /**
     * 获取标题时带有tmdbId
     */
    @Schema(description = "标题带 TMDB ID")
    private Boolean tmdbId;

    /**
     * 剧集标题是否支持plex命名方式
     */
    @Schema(description = "Plex 命名方式")
    private Boolean tmdbIdPlexMode;

    /**
     * tmdb 语言
     */
    @Schema(description = "TMDB 语言")
    private String tmdbLanguage;

    /**
     * 获取罗马音
     */
    @Schema(description = "获取罗马音")
    private Boolean tmdbRomaji;

    /**
     * TMDB原标题
     */
    @Schema(defaultValue = "启用 TMDB 原标题")
    private Boolean tmdbOriginalName;

    /**
     * 开启ip白名单
     */
    @Schema(description = "开启 IP 白名单")
    private Boolean ipWhitelist;

    /**
     * ip白名单
     */
    @Schema(description = "IP 白名单")
    private String ipWhitelistStr;

    /**
     * 检测遗漏集数
     */
    @Schema(description = "检测遗漏集数")
    private Boolean omit;

    /**
     * bgmTokenType
     * <p>
     * INPUT or AUTO
     */
    @Schema(description = "BGM Token 类型")
    private BgmTokenTypeEnum bgmTokenType;

    /**
     * bgmToken
     */
    @Schema(description = "BGM Token")
    private String bgmToken;

    /**
     * bgmAppID
     */
    @Schema(description = "BGM App ID")
    private String bgmAppID;

    /**
     * bgmAppID
     */
    @Schema(description = "BGM App Secret")
    private String bgmAppSecret;

    /**
     * bgmRefreshToken
     */
    @Schema(description = "BGM Refresh Token")
    private String bgmRefreshToken;

    /**
     * bgmRedirectUri
     */
    @Schema(description = "BGM Redirect URI")
    private String bgmRedirectUri;

    /**
     * api key
     */
    @Schema(description = "API Key")
    private String apiKey;

    /**
     * 只下载最新集
     */
    @Schema(description = "只下载最新集")
    private Boolean downloadNew;

    /**
     * 仅允许内网ip访问
     */
    @Schema(description = "仅允许内网 IP 访问")
    private Boolean innerIP;

    @Schema(description = "允许直连的本机 RSS 完整地址，每行一个，默认不允许")
    private volatile String loopbackRssUrls;

    /**
     * 重命名模版
     */
    @Schema(description = "重命名模版")
    private String renameTemplate;

    /**
     * 重命名时剔除 年份 如 (2024)
     */
    @Schema(description = "重命名剔除年份")
    private Boolean renameDelYear;

    /**
     * 重命名时剔除 tmdbId [tmdbid=242143]
     */
    @Schema(description = "重命名剔除 TMDB ID")
    private Boolean renameDelTmdbId;

    /**
     * 自动更新
     * 自动更新
     */
    @Schema(description = "自动更新")
    private Boolean autoUpdate;

    /**
     * 版本
     */
    @Schema(description = "版本")
    private String version;

    /**
     * 获取BGM封面图片质量
     */
    @Schema(description = "BGM 封面图片质量")
    private String bgmImageSize;

    /**
     * 自定义CSS
     */
    @Schema(description = "自定义 CSS")
    private String customCss;

    /**
     * 自定义JS
     */
    @Schema(description = "自定义 JS")
    private String customJs;

    private String appBackgroundImage;
    private String loginBackgroundImage;

    /**
     * 深色模式下的应用背景图，留空时沿用浅色背景
     */
    @Schema(description = "深色模式应用背景图")
    private String appBackgroundImageDark;

    /**
     * 深色模式下的登录背景图，留空时沿用浅色背景
     */
    @Schema(description = "深色模式登录背景图")
    private String loginBackgroundImageDark;

    /**
     * 背景图模糊度
     */
    @Schema(description = "背景图模糊度")
    private Integer backgroundBlur;

    /**
     * 背景图不透明度
     */
    @Schema(description = "背景图不透明度")
    private Integer backgroundOpacity;

    private String loginLogoImage;
    private String appLogoImage;
    private Integer cardOpacity;
    private Integer cardBlur;
    private Integer appCornerRadius;

    /**
     * 自定义字体，留空使用默认字体
     */
    @Schema(description = "自定义字体")
    private String appFontFamily;

    /**
     * 内置字体：sans（梦源黑体）或 serif（梦源宋体），留空表示不使用
     */
    @Schema(description = "内置字体")
    private String appFontBuiltin;

    /**
     * 用户上传的字体文件名，位于 data/fonts
     */
    @Schema(description = "上传字体文件")
    private String appFontFile;

    /**
     * 全局字号，默认 14
     */
    @Schema(description = "全局字号")
    private Integer appFontSize;

    /**
     * 文字颜色，留空使用主题默认颜色
     */
    @Schema(description = "文字颜色")
    private String appTextColor;

    /**
     * 是否加粗正文
     */
    @Schema(description = "文字加粗")
    private Boolean appFontBold;

    /**
     * 主题强调色，留空使用默认蓝色
     */
    @Schema(description = "主题强调色")
    private String accentColor;

    /**
     * 是否从已配置的背景图动态取色作为强调色
     */
    @Schema(description = "从背景图动态取色")
    private Boolean themeDynamicColor;

    /**
     * 导航栏模糊度
     */
    @Schema(description = "导航栏模糊度")
    private Integer navBlur;

    /**
     * 导航栏不透明度
     */
    @Schema(description = "导航栏不透明度")
    private Integer navOpacity;

    /**
     * 弹窗模糊度
     */
    @Schema(description = "弹窗模糊度")
    private Integer dialogBlur;

    /**
     * 弹窗不透明度
     */
    @Schema(description = "弹窗不透明度")
    private Integer dialogOpacity;

    /**
     * 是否自动清理未被引用的缓存
     */
    @Schema(description = "自动清理缓存")
    private Boolean cacheAutoClear;

    /**
     * 自动清理间隔（小时）
     */
    @Schema(description = "自动清理缓存间隔(小时)")
    private Integer cacheAutoClearHours;

    /**
     * 上次自动清理缓存的时间戳
     */
    @Schema(description = "上次清理缓存时间")
    private Long cacheLastClearTime;

    /** Custom torrent file endpoint. Supports <info_hash> and ${info_hash}. */
    private String customTorrentUrl;

    /**
     * 覆盖出站请求的 User-Agent，留空使用内置标识
     */
    @Schema(description = "自定义 User-Agent")
    private String customUserAgent;

    /**
     * 记录出站请求的耗时与状态码，便于排查站点异常
     */
    @Schema(description = "记录出站请求日志")
    private Boolean devHttpTrace;

    /** Whether authenticated developer-only configuration controls are enabled. */
    private Boolean developerOptionsEnabled;

    /**
     * 插件市场索引地址，留空表示不启用在线市场
     */
    @Schema(description = "插件市场地址")
    private String pluginMarketUrl;

    /**
     * 自定义集数获取规则
     */
    @Schema(description = "自定义集数获取规则")
    private Boolean customEpisode;

    /**
     * 自定义集数获取规则
     */
    @Schema(description = "自定义集数获取规则表达式")
    private String customEpisodeStr;

    /**
     * 自定义集数获取规则 groupIndex
     */
    @Schema(description = "自定义集数获取规则 groupIndex")
    private Integer customEpisodeGroupIndex;

    /**
     * 上传速度限制
     */
    @Schema(description = "上传速度限制")
    private Long upLimit;

    /**
     * 下载速度限制
     */
    @Schema(description = "下载速度限制")
    private Long dlLimit;

    /**
     * GithubToken
     */
    @Schema(description = "GitHubToken")
    private String githubToken;

    /**
     * 自动更新总集数信息
     */
    @Schema(description = "自动更新总集数信息")
    private Boolean updateTotalEpisodeNumber;

    /**
     * 强制更新总集数信息
     */
    @Schema(description = "强制更新总集数信息")
    private Boolean forceUpdateTotalEpisodeNumber;

    /**
     * 设置备份
     */
    @Schema(description = "设置备份")
    private Boolean configBackup;

    /**
     * 备份天数
     */
    @Schema(description = "备份天数")
    private Integer configBackupDay;

    /**
     * 番剧完结迁移
     */
    @Schema(description = "番剧完结迁移")
    private Boolean completed;

    /**
     * 番剧完结迁移位置
     */
    @Schema(description = "番剧完结迁移位置")
    private String completedPathTemplate;

    /**
     * 通知
     */
    @Schema(description = "通知配置列表")
    private List<NotificationConfig> notificationConfigList;

    private List<NotificationTemplate> notificationTemplateList;

    /**
     * 通知状态样式，键为 NotificationStatusEnum 名称
     */
    @Schema(description = "通知状态样式")
    private Map<String, NotificationStatusStyle> notificationStatusStyles;

    /**
     * 排序方式
     */
    @Schema(description = "排序方式")
    private AniSortTypeEnum sortType;

    /**
     * 代理列表
     */
    @Schema(description = "代理列表")
    private String proxyList;

    @Schema(description = "追更天数")
    private Integer followDay;

    @Schema(description = "bangumi.ini")
    private Boolean bangumiIniEnabled;

    /**
     * 主文件名的 UTF-8 字节上限，不包含扩展名，0 表示不限。
     */
    @Schema(description = "最大文件名长度（UTF-8 字节数，不含扩展名，0 不限）")
    private Integer maxFileNameBytes;

    /**
     * 限制尝试次数
     */
    @Schema(description = "限制尝试次数")
    private Boolean limitLoginAttempts;

    /**
     * 构建信息
     */
    @Schema(description = "Git信息")
    private GitInfo gitInfo;

    @Schema(description = "启用 受信任的反向代理IP")
    private Boolean reverseProxyTrustIpListEnabled;

    @Schema(description = "受信任的反向代理IP")
    private List<String> reverseProxyTrustIpList;

    @Schema(description = "启用 字幕独立文件夹")
    private Boolean subtitleIndependentFolderEnabled;

    @Schema(description = "字幕独立文件夹")
    private String subtitleIndependentFolderName;

    @Schema(description = "bgmApi")
    private String bgmApi;

    @Schema(description = "开机自启动")
    private Boolean autoStart;

    @Schema(description = "允许跨域")
    private Boolean allowCors;

    @Schema(description = "唯一ID")
    private String uuid;

    @Schema(description = "JwtKey")
    private String jwtKey;

    @Schema(description = "tokenId")
    private String tokenId;
}
