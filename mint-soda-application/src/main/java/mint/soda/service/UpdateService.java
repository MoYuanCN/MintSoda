package mint.soda.service;

import mint.soda.commons.ExceptionUtils;
import mint.soda.commons.MavenUtils;
import mint.soda.entity.About;
import mint.soda.entity.UpdateInfo;
import mint.soda.update.BaseUpdate;
import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.lang.Assert;
import cn.hutool.core.thread.ThreadUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.File;

@Slf4j
@Service
@RequiredArgsConstructor
public class UpdateService {

    private final GithubService githubService;

    /**
     * 关于
     *
     * @return 关于信息
     */
    public synchronized About about() {
        String version = MavenUtils.getVersion();

        About about = (About) new About()
                .setVersion(version)
                .setUpdate(false)
                .setAutoUpdate(false)
                .setLatest("")
                .setMarkdownBody("");
        try {
            MavenUtils.CurrentFile currentFile = MavenUtils.getCurrentFile();

            String filename = currentFile.isJar() ? "MintSoda.jar" : "MintSoda.exe";

            UpdateInfo updateInfo = githubService.getUpdateInfo("MoYuanCN", "MintSoda", filename, version);

            BeanUtil.copyProperties(updateInfo, about, "version");
        } catch (Exception e) {
            String message = ExceptionUtils.getMessage(e);
            log.error("检测更新失败 {}", message);
            log.error(message, e);
        }
        return about;
    }

    /**
     * 更新程序
     *
     * @param about 关于信息
     */
    public synchronized void update(About about) {
        Boolean update = about.getUpdate();
        if (!Boolean.TRUE.equals(update)) {
            throw new IllegalStateException("当前已是最新版本");
        }

        MavenUtils.CurrentFile currentFile = MavenUtils.getCurrentFile();

        Assert.isTrue(currentFile.isFile(), "当前运行方式不支持更新");

        BaseUpdate baseUpdate = BaseUpdate.getInstance();

        // 下载与校验在主线程完成后才退出，失败会直接返回给调用方。
        File updateFile = baseUpdate.downloadUpdateFile(about);
        log.info("更新包已下载完成，准备替换 {} -> {}", updateFile.getName(), currentFile.getName());

        ThreadUtil.execute(() -> {
            try {
                baseUpdate.update(updateFile);
            } catch (Exception e) {
                log.error("更新时遇到错误: {}", e.getMessage(), e);
            }
        });
    }
}
