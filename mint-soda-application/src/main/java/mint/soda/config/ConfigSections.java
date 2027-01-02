package mint.soda.config;

import mint.soda.commons.GsonStatic;
import mint.soda.entity.Config;
import mint.soda.entity.Login;
import mint.soda.enums.BgmTokenTypeEnum;
import cn.hutool.core.util.ReflectUtil;
import cn.hutool.core.util.StrUtil;

import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 配置分块定义与白名单读写。
 * <p>
 * 分块与设置页一一对应，读取与保存都只处理属于该分块的字段，
 * 避免前端一次性推送全量配置导致多个页面互相覆盖。
 * 内部字段（会话密钥、令牌标识）不进入任何分块。
 */
public final class ConfigSections {

    /** 配置分块清单。新增配置字段时必须归入且仅归入一个分块。 */
    public enum Section {
        APPEARANCE("appearance", true,
                "accentColor", "themeDynamicColor", "cardOpacity", "cardBlur", "appCornerRadius",
                "navOpacity", "navBlur", "dialogOpacity", "dialogBlur",
                "appBackgroundImage", "appBackgroundImageDark", "loginBackgroundImage", "loginBackgroundImageDark",
                "backgroundBlur", "backgroundOpacity", "loginLogoImage", "appLogoImage",
                "customCss", "customJs", "sortType",
                "appFontFamily", "appFontBuiltin", "appFontFile", "appFontSize", "appTextColor", "appFontBold"),

        SUBSCRIPTION("subscription", true,
                "rss", "rssSleepSeconds", "rssConcurrency", "rssTimeout",
                "fileExist", "skip5", "omit", "updateTotalEpisodeNumber", "forceUpdateTotalEpisodeNumber",
                "autoDisabled", "autoDisabledMode", "completed", "completedPathTemplate", "standbyRss", "coexist",
                "downloadNew", "titleYear", "offset", "offsetType", "bgmJpName", "bgmImageSize",
                "customEpisode", "customEpisodeStr", "customEpisodeGroupIndex",
                "enabledExclude", "importExclude", "enabledGlobalMatch", "importGlobalMatch",
                "enabledGlobalReverseMatch", "importGlobalReverseMatch", "followDay"),

        DOWNLOAD("download", true,
                "rename", "renameSleepSeconds", "renameTemplate", "maxFileNameBytes",
                "renameDelYear", "renameDelTmdbId", "subtitleIndependentFolderEnabled",
                "subtitleIndependentFolderName",
                "downloadToolType", "downloadToolHost", "downloadToolPassword", "qbAuthType",
                "qbUsername", "qbPassword", "qbUseDownloadPath", "qbContentLayout",
                "ratioLimit", "seedingTimeLimit", "inactiveSeedingTimeLimit", "upLimit", "dlLimit",
                "downloadCount", "delayedDownload", "downloadRetry", "customTags",
                "downloadPathTemplate", "ovaDownloadPathTemplate", "collectionDownloadPathTemplate",
                "delete", "awaitStalledUP", "deleteStandbyRSSOnly",
                "priorityKeywordsEnable", "priorityKeywords"),

        MATCH("match", true,
                "exclude", "globalMatch", "globalReverseMatchRules", "reverseMatchMissBehavior"),

        NOTIFICATION("notification", true,
                "notificationConfigList", "notificationTemplateList", "notificationStatusStyles"),

        METADATA("metadata", true,
                "mikanHost", "bgmApi", "bgmTokenType", "bgmToken", "bgmAppID", "bgmAppSecret",
                "bgmRefreshToken", "bgmRedirectUri", "tmdb", "tmdbId", "tmdbIdPlexMode",
                "tmdbLanguage", "tmdbRomaji", "tmdbOriginalName", "tmdbApiKey", "tmdbApi", "tmdbImage",
                "tmdbAnime", "githubToken", "bangumiIniEnabled"),

        NETWORK("network", true,
                "proxy", "proxyHost", "proxyPort", "proxyType", "proxyUsername", "proxyPassword", "proxyList"),

        SECURITY("security", true,
                "login", "loginConfigured", "loginEffectiveHours", "multiLoginForbidden",
                "verifyLoginIp", "limitLoginAttempts",
                "innerIP", "allowCors", "ipWhitelist", "ipWhitelistStr", "loopbackRssUrls",
                "reverseProxyTrustIpListEnabled", "reverseProxyTrustIpList", "apiKey"),

        SYSTEM("system", true,
                "configBackup", "configBackupDay", "cacheAutoClear", "cacheAutoClearHours",
                "cacheLastClearTime", "logsMax", "debug", "autoUpdate", "autoStart", "pluginMarketUrl"),

        DEVELOPER("developer", true,
                "developerOptionsEnabled", "customTorrentUrl", "customUserAgent", "devHttpTrace"),

        ABOUT("about", false,
                "gitInfo", "version", "uuid");

        private final String id;
        private final boolean writable;
        private final Set<String> keys;

        Section(String id, boolean writable, String... keys) {
            this.id = id;
            this.writable = writable;
            this.keys = Set.copyOf(List.of(keys));
        }

        public String id() {
            return id;
        }

        public boolean writable() {
            return writable;
        }

        public Set<String> keys() {
            return keys;
        }
    }

    /** 仅由服务端维护，不通过配置接口暴露或写入。 */
    private static final Set<String> INTERNAL_KEYS = Set.of("jwtKey", "tokenId");

    /** 分块内只读字段，仅由服务端维护，不接受客户端写入。 */
    private static final Set<String> READ_ONLY_KEYS = Set.of(
            "loginConfigured", "cacheLastClearTime", "gitInfo", "version", "uuid");

    /** WebUI 与现有全量接口一致：密码留空表示不修改。 */
    private static final Set<String> WEB_UI_BLANK_KEYS = Set.of(
            "downloadToolPassword", "qbPassword", "proxyPassword", "bgmRefreshToken");

    /** 插件只读快照额外遮蔽的凭据字段。 */
    private static final Set<String> PLUGIN_REDACTED_KEYS = Set.of(
            "downloadToolPassword", "qbPassword", "proxyPassword", "apiKey",
            "tmdbApiKey", "bgmToken", "bgmAppSecret", "bgmRefreshToken", "githubToken",
            "customJs", "customCss", "customTorrentUrl", "customUserAgent", "pluginMarketUrl",
            "qbUsername", "proxyUsername", "loopbackRssUrls");

    static {
        Set<String> assigned = new LinkedHashSet<>(INTERNAL_KEYS);
        for (Section section : Section.values()) {
            for (String key : section.keys()) {
                if (!assigned.add(key)) {
                    throw new IllegalStateException("配置字段重复归属分块: " + key);
                }
            }
        }
        for (String key : READ_ONLY_KEYS) {
            if (!assigned.contains(key)) {
                throw new IllegalStateException("只读字段未归属任何分块: " + key);
            }
        }
        for (java.lang.reflect.Field field : Config.class.getDeclaredFields()) {
            if (field.isSynthetic() || Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            if (!assigned.contains(field.getName())) {
                throw new IllegalStateException("配置字段未归属任何分块: " + field.getName());
            }
        }
    }

    private ConfigSections() {
    }

    public record SectionInfo(String id, List<String> keys, boolean writable) {
    }

    public static Section of(String id) {
        String normalized = StrUtil.trimToEmpty(id).toLowerCase(java.util.Locale.ROOT);
        for (Section section : Section.values()) {
            if (section.id.equals(normalized)) {
                return section;
            }
        }
        throw new IllegalArgumentException("未知的配置分块: " + normalized);
    }

    public static List<SectionInfo> infos() {
        List<SectionInfo> result = new ArrayList<>();
        for (Section section : Section.values()) {
            result.add(new SectionInfo(section.id(), List.copyOf(section.keys()), section.writable()));
        }
        return List.copyOf(result);
    }

    /**
     * 读取分块快照，供 WebUI 使用。密码类字段按全量接口的语义留空。
     */
    public static Map<String, Object> snapshot(Config source, Section section) {
        return read(source, section, WEB_UI_BLANK_KEYS);
    }

    /**
     * 读取分块快照，供插件使用。除 WebUI 遮蔽字段外，额外清空全部凭据字段。
     */
    private static final java.lang.reflect.Type MAP_TYPE =
            new com.google.gson.reflect.TypeToken<Map<String, Object>>() {
            }.getType();

    public static Map<String, Object> pluginSnapshot(Config source, Section section) {
        Map<String, Object> view = new LinkedHashMap<>(read(source, section, PLUGIN_REDACTED_KEYS));
        if (section == Section.NOTIFICATION) {
            // 仅暴露渠道与模板元数据，不把嵌套凭据、请求头、模板正文或自定义插件选项带进快照。
            view.put("notificationConfigList", metadata(source.getNotificationConfigList(),
                    "enable", "notificationType", "notificationTemplateId", "pluginChannelId", "statusList", "sort"));
            view.put("notificationTemplateList", metadata(source.getNotificationTemplateList(), "id", "name", "type"));
        }
        // 深拷贝为原生对象，避免插件通过嵌套集合修改宿主配置。
        return Collections.unmodifiableMap(GsonStatic.GSON.fromJson(GsonStatic.GSON.toJsonTree(view), MAP_TYPE));
    }

    private static List<Map<String, Object>> metadata(List<?> entries, String... keys) {
        if (entries == null) return List.of();
        List<Map<String, Object>> result = new ArrayList<>();
        for (Object entry : entries) {
            if (entry == null) continue;
            Map<String, Object> item = new LinkedHashMap<>();
            for (String key : keys) item.put(key, ReflectUtil.getFieldValue(entry, key));
            result.add(item);
        }
        return result;
    }

    private static Map<String, Object> read(Config source, Section section, Set<String> blankKeys) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (String key : section.keys()) {
            Object value;
            if ("login".equals(key)) {
                Login login = source.getLogin();
                Map<String, String> loginView = new LinkedHashMap<>();
                loginView.put("username", StrUtil.nullToEmpty(login == null ? "" : login.getUsername()));
                loginView.put("password", "");
                value = loginView;
            } else if (blankKeys.contains(key) || ("bgmToken".equals(key) && source.getBgmTokenType() == BgmTokenTypeEnum.AUTO)) {
                value = "";
            } else {
                value = ReflectUtil.getFieldValue(source, key);
            }
            result.put(key, value);
        }
        return Collections.unmodifiableMap(result);
    }

    /**
     * 按分块白名单将非空字段从 {@code source} 拷贝到 {@code target}，返回实际拷贝的字段名。
     * <p>
     * 仅用于构造局部配置补丁，调用方再统一执行校验与持久化。
     */
    public static Set<String> copyFields(Config source, Config target, Section section) {
        if (!section.writable()) {
            throw new IllegalArgumentException("配置分块不支持修改: " + section.id());
        }
        Set<String> copied = new LinkedHashSet<>();
        for (String key : section.keys()) {
            if (READ_ONLY_KEYS.contains(key)) {
                continue;
            }
            Object value = ReflectUtil.getFieldValue(source, key);
            if (value == null) {
                continue;
            }
            if ("login".equals(key)) {
                Login patch = (Login) value;
                Login login = target.getLogin();
                if (login == null) {
                    login = new Login();
                    target.setLogin(login);
                }
                if (patch.getUsername() != null) {
                    login.setUsername(patch.getUsername());
                }
                if (patch.getPassword() != null) {
                    login.setPassword(patch.getPassword());
                }
            } else {
                ReflectUtil.setFieldValue(target, key, value);
            }
            copied.add(key);
        }
        return copied;
    }
}
