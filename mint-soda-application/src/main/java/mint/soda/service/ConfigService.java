package mint.soda.service;

import mint.soda.commons.FileUtils;
import mint.soda.commons.MavenUtils;
import mint.soda.config.ConfigSections;
import mint.soda.download.qBittorrent;
import mint.soda.entity.Config;
import mint.soda.entity.GitInfo;
import mint.soda.entity.Login;
import mint.soda.entity.ProxyTest;
import mint.soda.entity.web.Result;
import mint.soda.entity.web.ResultCode;
import mint.soda.start.BaseStart;
import mint.soda.util.basic.HttpReq;
import mint.soda.util.other.ConfigUtil;
import mint.soda.util.other.TorrentUtil;
import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.bean.copier.CopyOptions;
import cn.hutool.core.codec.Base64;
import cn.hutool.core.date.LocalDateTimeUtil;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.extra.spring.SpringUtil;
import cn.hutool.http.HttpRequest;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.jsoup.Jsoup;
import org.springframework.boot.info.GitProperties;
import org.springframework.stereotype.Service;

import java.io.File;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Slf4j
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
        Config config = ObjectUtil.clone(ConfigUtil.CONFIG);
        config.getLogin().setPassword("");
        config.setDownloadToolPassword("").setQbPassword("");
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
        return ConfigSections.snapshot(ConfigUtil.CONFIG, ConfigSections.of(sectionId));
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
        return ConfigSections.snapshot(ConfigUtil.CONFIG, section);
    }

    public void setConfig(Config newConfig) {
        applyConfig(newConfig, null);
    }

    private synchronized void applyConfig(Config newConfig, ConfigSections.Section section) {
        Config config = ConfigUtil.CONFIG;
        if (newConfig.getCustomTorrentUrl() != null) {
            String customTorrentUrl = StrUtil.trimToEmpty(newConfig.getCustomTorrentUrl());
            if (StrUtil.isNotBlank(customTorrentUrl)
                    && !(customTorrentUrl.startsWith("http://") || customTorrentUrl.startsWith("https://"))) {
                throw new IllegalArgumentException("自定义种子地址必须以 http:// 或 https:// 开头");
            }
            newConfig.setCustomTorrentUrl(customTorrentUrl);
        }
        Login login = config.getLogin();
        String username = login.getUsername();
        String password = login.getPassword();
        Integer renameSleepSeconds = config.getRenameSleepSeconds();
        Integer sleep = config.getRssSleepSeconds();
        Boolean autoStart = config.getAutoStart();

        if (StrUtil.isBlank(newConfig.getDownloadToolPassword())) {
            newConfig.setDownloadToolPassword(config.getDownloadToolPassword());
        }
        if (StrUtil.isBlank(newConfig.getQbPassword())) {
            newConfig.setQbPassword(config.getQbPassword());
        }

        // 凭据只按本次提交的内容判断是否变化，不能读取合并后的旧密码摘要。
        Login submittedLogin = newConfig.getLogin();
        String submittedUsername = submittedLogin == null ? null : submittedLogin.getUsername();
        String submittedPassword = submittedLogin == null ? null : submittedLogin.getPassword();

        newConfig.setJwtKey(null);
        newConfig.setTokenId(null);
        newConfig.setLogin(null);

        CopyOptions copyOptions = CopyOptions
                .create()
                .setIgnoreNullValue(true);

        BeanUtil.copyProperties(
                newConfig,
                config,
                copyOptions
        );

        boolean credentialChanged = false;
        if (StrUtil.isNotBlank(submittedUsername) && !submittedUsername.equals(username)) {
            String usernameError = mint.soda.commons.CredentialUtils.checkUsername(submittedUsername);
            if (usernameError != null) {
                throw new IllegalArgumentException(usernameError);
            }
            config.getLogin().setUsername(submittedUsername);
            credentialChanged = true;
        }
        if (StrUtil.isNotBlank(submittedPassword)) {
            // 前端传的是明文摘要，这里无法还原明文，只拦下明显的弱口令摘要。
            if (mint.soda.commons.CredentialUtils.md5("admin").equalsIgnoreCase(submittedPassword)) {
                throw new IllegalArgumentException("不能使用 admin 作为密码");
            }
            if (!submittedPassword.equalsIgnoreCase(StrUtil.nullToEmpty(password))) {
                config.getLogin().setPassword(submittedPassword);
                credentialChanged = true;
            }
            config.setLoginConfigured(true);
        }
        // 用户名或密码确实发生改动时才轮换令牌，普通设置保存不能使已登录会话失效。
        if (credentialChanged) {
            config.setTokenId(UUID.randomUUID().toString());
        }
        // 初始化状态由服务端维护；只有确实存在凭据时才标记完成，
        // 避免空凭据的配置通过保存接口绕过首次初始化。
        Login currentLogin = config.getLogin();
        if (StrUtil.isNotBlank(currentLogin.getUsername()) && StrUtil.isNotBlank(currentLogin.getPassword())) {
            config.setLoginConfigured(true);
        }

        Boolean proxy = config.getProxy();
        if (proxy) {
            String proxyHost = config.getProxyHost();
            Integer proxyPort = config.getProxyPort();
            if (StrUtil.isBlank(proxyHost) || Objects.isNull(proxyPort)) {
                throw new IllegalArgumentException("代理参数不完整");
            }
        }

        ConfigUtil.sync();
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

    public String clearCache() {
        Long size = clearService.clearUnusedCache();

        return FileUtils.formatSize(size, true);
    }

    public ProxyTest testProxy(String url, Config config) {
        url = Base64.decodeStr(url);

        log.debug("代理测试 {}", url);

        HttpRequest httpRequest = HttpReq.get(url);
        HttpReq.setProxy(httpRequest, config);

        ProxyTest proxyTest = new ProxyTest();
        Result<ProxyTest> result = Result.success(proxyTest);

        long start = LocalDateTimeUtil.toEpochMilli(LocalDateTimeUtil.now());
        try {
            httpRequest
                    .then(res -> {
                        int status = res.getStatus();
                        proxyTest.setStatus(status);

                        String title = Jsoup.parse(res.body())
                                .title();
                        proxyTest.setTitle(title);
                    });
        } catch (Exception e) {
            result.setMessage(e.getMessage())
                    .setCode(ResultCode.HTTP_INTERNAL_ERROR);
        }

        long end = LocalDateTimeUtil.toEpochMilli(LocalDateTimeUtil.now());
        proxyTest.setTime(end - start);
        return proxyTest;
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
