package mint.soda.service;

import mint.soda.commons.FileUtils;
import mint.soda.commons.MavenUtils;
import mint.soda.config.ConfigSections;
import mint.soda.download.qBittorrent;
import mint.soda.entity.Config;
import mint.soda.entity.GitInfo;
import mint.soda.entity.Login;
import mint.soda.entity.ProxyTest;
import mint.soda.enums.BgmTokenTypeEnum;
import mint.soda.commons.URLUtils;
import mint.soda.commons.CredentialUtils;
import mint.soda.auth.AuthUtil;
import mint.soda.start.BaseStart;
import mint.soda.util.basic.HttpReq;
import mint.soda.util.other.ConfigUtil;
import mint.soda.util.other.RssFetcher;
import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.bean.copier.CopyOptions;
import cn.hutool.core.codec.Base64;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.extra.spring.SpringUtil;
import cn.hutool.http.HttpRequest;
import jakarta.annotation.Resource;
import org.jsoup.Jsoup;
import org.springframework.boot.info.GitProperties;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class ConfigService {

    @Resource
    private ClearService clearService;

    @Resource
    private TaskService taskService;

    @Resource
    private GitProperties gitProperties;

    public Config config() {
        String version = MavenUtils.getVersion();
        Config config;
        synchronized (ConfigUtil.class) {
            config = ObjectUtil.clone(ConfigUtil.CONFIG);
        }
        config.setBgmRefreshToken("");
        if (config.getBgmTokenType() == BgmTokenTypeEnum.AUTO) {
            config.setBgmToken("");
        }
        config.getLogin().setPassword("");
        config.setDownloadToolPassword("").setQbPassword("").setProxyPassword("");
        config.setVersion(version)
                .setGitInfo(getGitInfo()).setJwtKey("").setTokenId("");
        return config;
    }

    public GitInfo getGitInfo() {
        return new GitInfo()
                .setBranch(gitProperties.getBranch())
                .setShortCommitId(gitProperties.getShortCommitId())
                .setCommitId(gitProperties.getCommitId());
    }

    /**
     * 按分块读取配置；敏感字段留空表示不修改。
     */
    public Map<String, Object> configSection(String sectionId) {
        synchronized (ConfigUtil.class) {
            return ConfigSections.snapshot(ConfigUtil.CONFIG, ConfigSections.of(sectionId));
        }
    }

    /**
     * 按分块保存配置，仅写入该分块白名单内的字段，不影响其他分块。
     *
     * @return 保存后该分块的最新快照
     */
    public Map<String, Object> setConfigSection(String sectionId, Config patch) {
        ConfigSections.Section section = ConfigSections.of(sectionId);
        Config delta = new Config();
        Set<String> copied = ConfigSections.copyFields(patch, delta, section);
        if (copied.isEmpty()) {
            throw new IllegalArgumentException("提交的配置分块为空");
        }
        applyConfig(delta, section);
        return configSection(sectionId);
    }

    public void setConfig(Config newConfig) {
        applyConfig(newConfig, null);
    }

    private synchronized void applyConfig(Config newConfig, ConfigSections.Section section) {
        Config config = ConfigUtil.CONFIG;
        Integer renameSleepSeconds = config.getRenameSleepSeconds();
        Integer sleep = config.getRssSleepSeconds();
        Boolean autoStart = config.getAutoStart();
        synchronized (ConfigUtil.class) {
            String loopbackRssUrls = config.getLoopbackRssUrls();
            mergeSettings(config, newConfig);
            if (!Objects.equals(loopbackRssUrls, config.getLoopbackRssUrls())) RssFetcher.clear();
            ConfigUtil.sync();
        }
        Integer newRenameSleepSeconds = config.getRenameSleepSeconds();
        Integer newSleep = config.getRssSleepSeconds();
        Boolean newAutoStart = config.getAutoStart();

        // 时间间隔发生改变，重启任务
        if (
                !Objects.equals(newSleep, sleep) ||
                        !Objects.equals(newRenameSleepSeconds, renameSleepSeconds)
        ) {
            taskService.restart();
        }
        // 开机自启发生改变
        if (!newAutoStart.equals(autoStart)) {
            if (BaseStart.isSupported()) {
                BaseStart instance = BaseStart.getInstance();
                instance.sync();
            }
        }
        if (section != null) {
            mint.soda.plugin.PluginHooks.configChanged(
                    section.id(), ConfigSections.pluginSnapshot(config, section));
        }
    }

    /** 全量与分块走相同的预校验，任何校验失败都不能改动正在使用的配置。 */
    private static void mergeSettings(Config current, Config patch) {
        if (patch.getLoopbackRssUrls() != null) {
            String urls = patch.getLoopbackRssUrls().lines()
                    .map(StrUtil::trim)
                    .filter(StrUtil::isNotBlank)
                    .distinct()
                    .map(URLUtils::verifyLoopbackRss)
                    .collect(Collectors.joining("\n"));
            patch.setLoopbackRssUrls(urls);
        }
        if (patch.getCustomTorrentUrl() != null) {
            String template = patch.getCustomTorrentUrl().trim();
            if (!template.isEmpty()) {
                URLUtils.verify(template.replace("<info_hash>", "0").replace("${info_hash}", "0"));
            }
            patch.setCustomTorrentUrl(template);
        }
        if (StrUtil.isNotBlank(patch.getMikanHost())) {
            URLUtils.verify(URLUtils.getUrlStr(patch.getMikanHost().trim()));
        }
        if (Boolean.TRUE.equals(ObjectUtil.defaultIfNull(patch.getProxy(), current.getProxy()))) {
            String host = ObjectUtil.defaultIfNull(patch.getProxyHost(), current.getProxyHost());
            Integer port = ObjectUtil.defaultIfNull(patch.getProxyPort(), current.getProxyPort());
            if (StrUtil.isBlank(host) || port == null || port < 1 || port > 65535) {
                throw new IllegalArgumentException("代理参数不完整或端口无效");
            }
        }
        Login login = current.getLogin();
        Login submitted = patch.getLogin();
        String username = submitted == null ? null : submitted.getUsername();
        String password = submitted == null ? null : submitted.getPassword();
        boolean rename = StrUtil.isNotBlank(username) && !username.equals(login.getUsername());
        boolean changePassword = StrUtil.isNotBlank(password) && !password.equalsIgnoreCase(login.getPassword());
        boolean changeKey = patch.getApiKey() != null && !patch.getApiKey().equals(current.getApiKey());
        if (rename) {
            String error = CredentialUtils.checkUsername(username);
            if (error != null) {
                throw new IllegalArgumentException(error);
            }
        }
        if (changePassword && CredentialUtils.md5("admin").equalsIgnoreCase(password)) {
            throw new IllegalArgumentException("不能使用 admin 作为密码");
        }

        if (StrUtil.isBlank(patch.getDownloadToolPassword())) patch.setDownloadToolPassword(null);
        if (StrUtil.isBlank(patch.getQbPassword())) patch.setQbPassword(null);
        if (StrUtil.isBlank(patch.getProxyPassword())) patch.setProxyPassword(null);
        // 旧页面提交的 OAuth 令牌不能覆盖回调或续期刚写入的值。
        BgmTokenTypeEnum mode = ObjectUtil.defaultIfNull(patch.getBgmTokenType(), current.getBgmTokenType());
        patch.setBgmRefreshToken(null);
        if (mode == BgmTokenTypeEnum.AUTO) {
            patch.setBgmToken(current.getBgmTokenType() == BgmTokenTypeEnum.AUTO ? null : "");
        } else if (patch.getBgmTokenType() == BgmTokenTypeEnum.INPUT) {
            patch.setBgmRefreshToken("");
            if (current.getBgmTokenType() == BgmTokenTypeEnum.AUTO && patch.getBgmToken() == null) {
                patch.setBgmToken("");
            }
        }
        BeanUtil.copyProperties(patch, current, CopyOptions.create().setIgnoreNullValue(true)
                .setIgnoreProperties("login", "jwtKey", "tokenId", "loginConfigured", "uuid", "version", "gitInfo", "cacheLastClearTime"));
        if (rename) login.setUsername(username);
        if (changePassword) login.setPassword(password);
        if (rename || changePassword || changeKey) {
            current.setTokenId(UUID.randomUUID().toString());
            AuthUtil.resetSessionId();
        }
        if (StrUtil.isAllNotBlank(login.getUsername(), login.getPassword())) {
            current.setLoginConfigured(true);
        }
    }

    public String clearCache() {
        Long size = clearService.clearUnusedCache();

        return FileUtils.formatSize(size, true);
    }

    public ProxyTest testProxy(String url, Config config) {
        url = Base64.decodeStr(url);

        URLUtils.verify(url);
        HttpRequest request = HttpReq.get(url);
        long start = System.nanoTime();
        ProxyTest result = HttpReq.verifiedGet(request, req -> HttpReq.setProxy(req, config), response -> new ProxyTest()
                .setStatus(response.getStatus())
                .setTitle(Jsoup.parse(HttpReq.readText(response, 2 * 1024 * 1024)).title()));
        return result.setTime((System.nanoTime() - start) / 1_000_000L);
    }

    public Boolean downloadLoginTest(Config config) {
        Config current = ConfigUtil.CONFIG;
        // 测试连接使用页面当前值，留空的凭据沿用已保存值，与保存接口语义一致。
        Config target = ObjectUtil.clone(current);
        BeanUtil.copyProperties(
                config,
                target,
                CopyOptions.create().setIgnoreNullValue(true)
        );
        if (StrUtil.isBlank(config.getDownloadToolPassword())) {
            target.setDownloadToolPassword(current.getDownloadToolPassword());
        }
        if (StrUtil.isBlank(config.getQbPassword())) {
            target.setQbPassword(current.getQbPassword());
        }
        ConfigUtil.format(target);
        target.setDownloadToolType("qBittorrent");
        qBittorrent download = SpringUtil.getBean(qBittorrent.class);
        return download.login(true, target);
    }


}
