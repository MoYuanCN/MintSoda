package mint.soda.service;

import mint.soda.commons.FileUtils;
import mint.soda.commons.GsonStatic;
import mint.soda.entity.Config;
import mint.soda.entity.Github;
import mint.soda.entity.UpdateInfo;
import mint.soda.util.basic.HttpReq;
import mint.soda.util.other.ConfigUtil;
import cn.hutool.core.comparator.VersionComparator;
import cn.hutool.core.util.ReUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.http.Header;
import cn.hutool.http.HttpRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

@Slf4j
@Service
public class GithubService {

    public Optional<Github.Release> getLatest(String owner, String repo) {
        Config config = ConfigUtil.CONFIG;
        String githubToken = config.getGithubToken();


        String latestUrl = "https://api.github.com/repos/{}/{}/releases/latest";

        latestUrl = StrUtil.format(latestUrl, owner, repo);

        HttpRequest request = HttpReq.get(latestUrl)
                .timeout(10000);

        if (StrUtil.isNotBlank(githubToken)) {
            request.header(Header.AUTHORIZATION, "Bearer " + githubToken);
        }

        return request.thenFunction(res -> {
            int status = res.getStatus();
            if (status == 404) {
                return Optional.empty();
            }
            HttpReq.assertStatus(res);
            Github.Release release = GsonStatic.fromJson(res.body(), Github.Release.class);
            return Optional.of(release);
        });
    }

    public UpdateInfo getUpdateInfo(String owner, String repo, String filename, String currentVersion) {
        UpdateInfo updateInfo = new UpdateInfo();
        updateInfo
                .setUpdate(false)
                .setAutoUpdate(false)
                .setLatest("")
                .setDownloadUrl("")
                .setSha256("")
                .setMarkdownBody("")
                .setSize(0L)
                .setFormatSize("0 MiB");

        Optional<Github.Release> releaseOpt = getLatest(owner, repo);
        if (releaseOpt.isEmpty()) {
            return updateInfo;
        }

        Github.Release release = releaseOpt.get();

        String message = release.getMessage();
        if (StrUtil.isNotBlank(message)) {
            log.error("获取 {} 最新版本失败 {}", repo, message);
            return updateInfo;
        }
        // 草稿与预发布不作为更新目标，避免自动更新拿到未完成的产物。
        if (Boolean.TRUE.equals(release.getDraft()) || Boolean.TRUE.equals(release.getPrerelease())) {
            log.info("{} 最新版本为草稿或预发布，跳过更新检查", repo);
            return updateInfo;
        }
        if (StrUtil.isBlank(release.getTagName())) {
            return updateInfo;
        }

        String latest = release.getTagName().replaceFirst("^[Vv]", "");
        if (StrUtil.isBlank(latest)) {
            return updateInfo;
        }

        /*
        禁止非跨小版本的更新
        取前两位版本号判断是允许自动更新
        */
        String latestMinor = ReUtil.get("^(\\d+\\.\\d+)", latest, 1);
        String currentMinor = ReUtil.get("^(\\d+\\.\\d+)", StrUtil.nullToEmpty(currentVersion), 1);
        boolean autoUpdate = StrUtil.isNotBlank(latestMinor) && latestMinor.equals(currentMinor);

        boolean update = VersionComparator.INSTANCE.compare(latest, currentVersion) > 0;

        updateInfo
                .setDate(release.getPublishedAt())
                .setAutoUpdate(autoUpdate && update)
                .setUpdate(false)
                .setLatest(latest)
                .setMarkdownBody(StrUtil.nullToEmpty(release.getBody()));

        for (Github.Assets asset : Optional.ofNullable(release.getAssets()).orElse(List.of())) {
            if (asset == null || !filename.equals(asset.getName())) {
                continue;
            }

            Long size = asset.getSize();
            if (size == null || size <= 0 || StrUtil.isBlank(asset.getBrowserDownloadUrl())) {
                log.warn("{} 的发布产物 {} 缺少大小或下载地址，跳过更新", repo, filename);
                return updateInfo;
            }

            String formatSize = FileUtils.formatSize(size, true);
            String sha256 = StrUtil.removePrefix(StrUtil.nullToEmpty(asset.getDigest()), "sha256:");
            if (StrUtil.isBlank(sha256)) {
                log.warn("{} 的发布产物 {} 缺少 sha256，跳过更新", repo, filename);
                return updateInfo;
            }

            updateInfo
                    .setUpdate(update)
                    .setDownloadUrl(asset.getBrowserDownloadUrl())
                    .setSha256(sha256)
                    .setSize(size)
                    .setFormatSize(formatSize);
        }

        if (update && StrUtil.isBlank(updateInfo.getDownloadUrl())) {
            log.warn("{} 最新版本 {} 未提供 {}，跳过更新", repo, latest, filename);
        }

        return updateInfo;
    }

}
