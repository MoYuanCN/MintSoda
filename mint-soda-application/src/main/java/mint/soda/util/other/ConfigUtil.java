package mint.soda.util.other;

import mint.soda.commons.FileUtils;
import mint.soda.commons.MavenUtils;
import mint.soda.commons.StoragePaths;
import mint.soda.commons.URLUtils;
import mint.soda.config.DefaultConfigFactory;
import mint.soda.entity.Config;
import mint.soda.entity.Login;
import mint.soda.entity.NotificationConfig;
import mint.soda.entity.NotificationStatusStyle;
import mint.soda.entity.NotificationTemplate;
import mint.soda.enums.NotificationTypeEnum;
import mint.soda.enums.BgmTokenTypeEnum;
import mint.soda.handle.JsonReader;
import mint.soda.handle.JsonWriter;
import mint.soda.util.basic.LogUtil;
import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.bean.DynaBean;
import cn.hutool.core.bean.copier.CopyOptions;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.lang.func.Func1;
import cn.hutool.core.lang.func.LambdaUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.system.OsInfo;
import cn.hutool.system.SystemUtil;
import lombok.extern.slf4j.Slf4j;

import java.io.File;
import java.net.Proxy;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Slf4j
public class ConfigUtil {

    public static final Config CONFIG = DefaultConfigFactory.create();
    public static final String FILE_NAME = StoragePaths.CONFIG_FILE_NAME;
    private static volatile File resolvedConfigDir;

    /**
     * 获取设置文件夹，并确保存储布局已绑定。
     *
     * @return 文件夹
     */
    public static File getConfigDir() {
        File dir = resolveConfigDir();
        StoragePaths.bind(dir);
        return dir;
    }

    /**
     * 解析设置文件夹，不触发存储布局初始化。
     *
     * @return 文件夹
     */
    private static File resolveConfigDir() {
        String configDir = SystemUtil.get("CONFIG");
        if (StrUtil.isNotBlank(configDir)) {
            return new File(configDir);
        }

        File cachedConfigDir = resolvedConfigDir;
        if (cachedConfigDir != null) {
            return cachedConfigDir;
        }

        synchronized (ConfigUtil.class) {
            if (resolvedConfigDir != null) {
                return resolvedConfigDir;
            }

            OsInfo osInfo = SystemUtil.getOsInfo();
            File applicationDir = MavenUtils.getApplicationDir();
            if (osInfo.isWindows()) {
                MavenUtils.CurrentFile currentFile = MavenUtils.getCurrentFile();
                if (currentFile.isExe()) {
                    // 便携运行：配置与数据始终跟随 EXE 所在目录。
                    File exeDir = currentFile.getFile().getAbsoluteFile().getParentFile();
                    resolvedConfigDir = new File(exeDir, "config");
                    return resolvedConfigDir;
                }
            }

            // 程序目录下的 config/ 或 data/ 视为挂载或便携布局，优先于工作目录。
            if (applicationDir != null
                    && (new File(applicationDir, "config").isDirectory()
                    || new File(applicationDir, "data").isDirectory())) {
                resolvedConfigDir = new File(applicationDir, "config");
                return resolvedConfigDir;
            }

            // 若当前目录存在 config 则优先使用
            File file = new File("config").getAbsoluteFile();
            if (file.exists()) {
                resolvedConfigDir = file;
                return resolvedConfigDir;
            }

            // Windows（非 exe 运行）默认为 用户目录/MintSoda
            if (osInfo.isWindows()) {
                file = new File(FileUtil.getUserHomePath(), "MintSoda");
            }

            resolvedConfigDir = file;
            return resolvedConfigDir;
        }
    }

    /**
     * 获取设置文件
     *
     * @return 设置文件
     */
    public static File getConfigFile() {
        getConfigDir();
        return StoragePaths.configFile();
    }

    /**
     * 加载设置
     */
    public static synchronized void load() {
        File configFile = getConfigFile();

        Config config = JsonReader.getInstance(configFile)
                .toObject(Config.class, CONFIG);

        // 恢复旧备份时不能继承当前实例的本机访问授权。
        if (config.getLoopbackRssUrls() == null) config.setLoopbackRssUrls("");
        CopyOptions copyOptions = CopyOptions
                .create()
                .setIgnoreNullValue(true);
        BeanUtil.copyProperties(config, CONFIG, copyOptions);
        format(CONFIG);
        RssFetcher.clear();
        LogUtil.loadLogback();
        log.info("配置目录 {}，数据目录 {}", StoragePaths.configDir(), StoragePaths.dataDir());
        log.debug("加载配置文件 {}", configFile);
        TorrentUtil.loadDownloadTool();
    }

    /**
     * 将设置保存到磁盘
     */
    public static synchronized void sync() {
        File configFile = getConfigFile();
        log.debug("保存配置 {}", configFile);
        try {
            ConfigUtil.format(CONFIG);

            // 写入到硬盘
            JsonWriter.getInstance(configFile)
                    .writer(CONFIG);

            LogUtil.loadLogback();
            log.debug("保存成功 {}", configFile);
        } catch (Exception e) {
            log.error("保存失败 {}", configFile);
            log.error(e.getMessage(), e);
        }
    }

    /**
     * 处理设置内的url与文件路径标准
     *
     * @param config 设置
     */
    public static void format(Config config) {
        // 日志条数允许 16-100000，缺字段或越界时补齐到合法范围。
        if (config.getLogsMax() == null) config.setLogsMax(128);
        config.setLogsMax(Math.max(16, Math.min(100000, config.getLogsMax())));
        if (config.getExclude() == null) config.setExclude(new java.util.ArrayList<>());
        if (config.getGlobalMatch() == null) config.setGlobalMatch(new java.util.ArrayList<>());
        if (config.getGlobalReverseMatchRules() == null) config.setGlobalReverseMatchRules(new java.util.ArrayList<>());
        if (config.getImportGlobalReverseMatch() == null) config.setImportGlobalReverseMatch(false);
        if (config.getEnabledGlobalReverseMatch() == null) config.setEnabledGlobalReverseMatch(false);
        if (config.getImportGlobalMatch() == null) config.setImportGlobalMatch(false);
        if (config.getEnabledGlobalMatch() == null) config.setEnabledGlobalMatch(false);
        if (config.getImportExclude() == null) config.setImportExclude(false);
        if (config.getEnabledExclude() == null) config.setEnabledExclude(false);
        if (config.getNotificationTemplateList() == null) config.setNotificationTemplateList(new java.util.ArrayList<>());
        if (config.getNotificationConfigList() == null) {
            config.setNotificationConfigList(new java.util.ArrayList<>());
        }
        // 状态样式允许逐项覆盖：缺字段时补默认值，不覆盖用户已经调整的项。
        Map<String, NotificationStatusStyle> statusStyles = config.getNotificationStatusStyles();
        if (statusStyles == null) {
            statusStyles = new java.util.LinkedHashMap<>();
        }
        for (Map.Entry<String, NotificationStatusStyle> entry : NotificationStatusUtil.defaultStyles().entrySet()) {
            NotificationStatusStyle style = statusStyles.get(entry.getKey());
            NotificationStatusStyle value = entry.getValue();
            if (style == null) {
                statusStyles.put(entry.getKey(), value);
                continue;
            }
            if (StrUtil.isBlank(style.getEmoji())) style.setEmoji(value.getEmoji());
            if (StrUtil.isBlank(style.getLabel())) style.setLabel(value.getLabel());
            if (StrUtil.isBlank(style.getTemplate())) style.setTemplate(value.getTemplate());
        }
        config.setNotificationStatusStyles(statusStyles);
        if (config.getPluginMarketUrl() == null) config.setPluginMarketUrl("");
        // 实验性功能默认开启；显式关闭的保持不变。
        if (config.getDeveloperOptionsEnabled() == null) {
            config.setDeveloperOptionsEnabled(true);
        }
        if (config.getCardOpacity() == null) config.setCardOpacity(80);
        if (config.getCardBlur() == null) config.setCardBlur(14);
        if (config.getAppCornerRadius() == null) config.setAppCornerRadius(12);
        if (config.getAppFontFamily() == null) config.setAppFontFamily("");
        // 字体名会写入 CSS 变量，仅保留字母、数字与常见分隔符，避免破坏样式。
        String fontFamily = StrUtil.trimToEmpty(config.getAppFontFamily())
                .replaceAll("[^\\p{L}\\p{N} ._-]", "");
        config.setAppFontFamily(StrUtil.maxLength(fontFamily, 120));
        String builtinFont = StrUtil.nullToEmpty(config.getAppFontBuiltin());
        config.setAppFontBuiltin(Set.of("sans", "serif").contains(builtinFont) ? builtinFont : "");
        String fontFile = FileUtil.getName(StrUtil.nullToEmpty(config.getAppFontFile()));
        config.setAppFontFile(mint.soda.commons.FontUtils.allowedExtension(fontFile) ? fontFile : "");
        if (config.getAppFontSize() == null) config.setAppFontSize(14);
        config.setAppFontSize(Math.max(12, Math.min(22, config.getAppFontSize())));
        if (config.getAppTextColor() == null) config.setAppTextColor("");
        String textColor = StrUtil.trimToEmpty(config.getAppTextColor());
        config.setAppTextColor(textColor.matches("#[0-9a-fA-F]{6}") ? textColor.toLowerCase() : "");
        if (config.getAppFontBold() == null) config.setAppFontBold(false);
        // 旧配置没有完结判定方式，或写出了未知值时统一回落到主 RSS 完结即禁用。
        if (config.getAutoDisabledMode() == null) {
            config.setAutoDisabledMode(mint.soda.enums.AutoDisabledModeEnum.MAIN);
        }
        // 已移除评分排序，SCORE 会解析为 null，统一回落到按更新星期。
        if (config.getSortType() == null) {
            config.setSortType(mint.soda.enums.AniSortTypeEnum.UPDATE_WEEK);
        }
        if (config.getQbContentLayout() == null) config.setQbContentLayout("Original");
        if (config.getOffsetType() == null) config.setOffsetType(mint.soda.enums.OffsetTypeEnum.AUTO_OFFSET);
        if (config.getTmdbOriginalName() == null) config.setTmdbOriginalName(false);
        if (config.getProxyType() == null) config.setProxyType(Proxy.Type.HTTP);
        if (config.getMaxFileNameBytes() == null) config.setMaxFileNameBytes(240);
        config.setMaxFileNameBytes(Math.max(0, config.getMaxFileNameBytes()));
        if (config.getQbAuthType() == null) {
            config.setQbAuthType(StrUtil.startWith(config.getDownloadToolPassword(), "qbt_") ? "API_KEY" : "USER_PASSWORD");
        }
        if (config.getBgmTokenType() == null) config.setBgmTokenType(BgmTokenTypeEnum.INPUT);
        if (config.getQbUsername() == null) config.setQbUsername("");
        if (config.getQbPassword() == null) config.setQbPassword("");
        if (config.getCustomTorrentUrl() == null) config.setCustomTorrentUrl("");
        if (config.getCustomUserAgent() == null) config.setCustomUserAgent("");
        // User-Agent 会被写入每个出站请求头，去掉控制字符并限制长度，防止请求头注入。
        String userAgent = StrUtil.trimToEmpty(config.getCustomUserAgent())
                .replaceAll("[\r\n\t]", "");
        config.setCustomUserAgent(StrUtil.maxLength(userAgent, 256));
        if (config.getDevHttpTrace() == null) config.setDevHttpTrace(false);
        if (config.getCollectionDownloadPathTemplate() == null) config.setCollectionDownloadPathTemplate("");
        String reverseMissBehavior = StrUtil.trimToEmpty(config.getReverseMatchMissBehavior())
                .toUpperCase(java.util.Locale.ROOT);
        if (!Set.of("SKIP", "NORMAL", "ALLOW").contains(reverseMissBehavior)) {
            reverseMissBehavior = "SKIP";
        }
        config.setReverseMatchMissBehavior(reverseMissBehavior);
        if (config.getRssConcurrency() == null) config.setRssConcurrency(4);
        config.setRssConcurrency(Math.max(1, Math.min(16, config.getRssConcurrency())));
        if (config.getRssTimeout() == null) config.setRssTimeout(20);
        if (config.getLoopbackRssUrls() == null) config.setLoopbackRssUrls("");
        if (config.getAppBackgroundImage() == null) config.setAppBackgroundImage("");
        if (config.getLoginBackgroundImage() == null) config.setLoginBackgroundImage("");
        if (config.getAppBackgroundImageDark() == null) config.setAppBackgroundImageDark("");
        if (config.getLoginBackgroundImageDark() == null) config.setLoginBackgroundImageDark("");
        if (config.getBackgroundBlur() == null) config.setBackgroundBlur(10);
        config.setBackgroundBlur(Math.max(0, Math.min(40, config.getBackgroundBlur())));
        if (config.getBackgroundOpacity() == null) config.setBackgroundOpacity(100);
        config.setBackgroundOpacity(Math.max(0, Math.min(100, config.getBackgroundOpacity())));
        if (config.getLoginLogoImage() == null) config.setLoginLogoImage("");
        if (config.getAppLogoImage() == null) config.setAppLogoImage("");
        if (config.getAccentColor() == null) config.setAccentColor("");
        if (config.getThemeDynamicColor() == null) config.setThemeDynamicColor(false);
        if (config.getNavBlur() == null) config.setNavBlur(18);
        if (config.getNavOpacity() == null) config.setNavOpacity(78);
        if (config.getDialogBlur() == null) config.setDialogBlur(16);
        if (config.getDialogOpacity() == null) config.setDialogOpacity(84);
        if (config.getCacheAutoClear() == null) config.setCacheAutoClear(false);
        if (config.getCacheAutoClearHours() == null) config.setCacheAutoClearHours(72);
        config.setCacheAutoClearHours(Math.max(1, Math.min(24 * 30, config.getCacheAutoClearHours())));
        if (config.getCacheLastClearTime() == null) config.setCacheLastClearTime(0L);
        syncLoginState(config);

        // 下载器只有 qBittorrent，保存时统一归一化。
        config.setDownloadToolType("qBittorrent");
        if (config.getRssSleepSeconds() == null) config.setRssSleepSeconds(15 * 60);
        config.setRssSleepSeconds(Math.max(1, config.getRssSleepSeconds()));
        formatPath(config);
        formatUrl(config);

        NotificationConfig newNotificationConfig = NotificationConfig.createNotificationConfig();

        List<NotificationConfig> notificationConfigList = config.getNotificationConfigList();

        // 只保留当前支持的通知类型。
        notificationConfigList.removeIf(notificationConfig ->
                notificationConfig == null || notificationConfig.getNotificationType() == null
                        || !Set.of(
                        NotificationTypeEnum.TELEGRAM,
                        NotificationTypeEnum.EMBY_REFRESH,
                        NotificationTypeEnum.CUSTOM_REQUEST,
                        NotificationTypeEnum.PLUGIN
                ).contains(notificationConfig.getNotificationType()));

        CopyOptions copyOptions = CopyOptions
                .create()
                .setIgnoreNullValue(true)
                // 禁止覆盖模式 仅补全null值
                .setOverride(false);

        for (NotificationConfig notificationConfig : notificationConfigList) {
            if (StrUtil.isBlank(notificationConfig.getNotificationTemplateId())) {
                notificationConfig.setNotificationTemplateId(null);
            }
            BeanUtil.copyProperties(newNotificationConfig, notificationConfig, copyOptions);
        }
        normalizeNotificationTemplates(config);
    }

    /**
     * 补齐登录凭据状态：已有用户名与密码视为已初始化。
     */
    private static void syncLoginState(Config config) {
        Login login = config.getLogin();
        if (login == null) {
            config.setLogin(new Login().setUsername("").setPassword(""));
            login = config.getLogin();
        }
        if (Boolean.TRUE.equals(config.getLoginConfigured())) {
            return;
        }
        config.setLoginConfigured(StrUtil.isNotBlank(login.getUsername())
                && StrUtil.isNotBlank(login.getPassword()));
    }

    /**
     * 规范化共享通知模板：只保留 TEXT / JSON 两种类型，内容以 content 为准。
     */
    private static void normalizeNotificationTemplates(Config config) {
        List<NotificationTemplate> templates = config.getNotificationTemplateList();
        List<NotificationTemplate> normalized = new java.util.ArrayList<>();
        for (NotificationTemplate template : templates) {
            if (template == null) continue;
            boolean json = "JSON".equalsIgnoreCase(template.getType());
            template.setType(json ? "JSON" : "TEXT")
                    .setName(StrUtil.nullToEmpty(template.getName()))
                    .setContent(StrUtil.nullToEmpty(template.getContent()));
            if (StrUtil.isBlank(template.getId())) {
                template.setId(java.util.UUID.randomUUID().toString());
            }
            normalized.add(template);
        }
        config.setNotificationTemplateList(normalized);
    }

    /**
     * 处理url
     *
     * @param config 设置
     */
    public static void formatUrl(Config config) {
        List<Func1<Config, String>> func1List = List.of(
                Config::getDownloadToolHost,
                Config::getMikanHost,
                Config::getTmdbApi
        );

        DynaBean dynaBean = DynaBean.create(config);

        for (Func1<Config, String> func1 : func1List) {
            String fieldName = LambdaUtil.getFieldName(func1);
            String v = func1.callWithRuntimeException(config);
            v = URLUtils.getUrlStr(v);
            dynaBean.set(fieldName, v);
        }
    }

    /**
     * 处理文件路径
     *
     * @param config 设置
     */
    public static void formatPath(Config config) {
        List<Func1<Config, String>> func1List = List.of(
                Config::getDownloadPathTemplate,
                Config::getOvaDownloadPathTemplate,
                Config::getCompletedPathTemplate
        );

        DynaBean dynaBean = DynaBean.create(config);

        for (Func1<Config, String> func1 : func1List) {
            String fieldName = LambdaUtil.getFieldName(func1);
            String v = func1.callWithRuntimeException(config);
            v = FileUtils.getAbsolutePath(v);
            dynaBean.set(fieldName, v);
        }

        // 合集保存位置留空表示不启用，不能归一化为当前工作目录。
        String collectionPath = config.getCollectionDownloadPathTemplate();
        config.setCollectionDownloadPathTemplate(
                StrUtil.isBlank(collectionPath) ? "" : FileUtils.getAbsolutePath(collectionPath));
    }

}
