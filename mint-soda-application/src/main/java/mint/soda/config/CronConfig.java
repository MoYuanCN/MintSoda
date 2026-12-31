package mint.soda.config;

import mint.soda.entity.About;
import mint.soda.entity.Config;
import mint.soda.service.BackupService;
import mint.soda.service.UpdateService;
import mint.soda.util.other.ConfigUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;


@Slf4j
@Component
public class CronConfig {

    private static final Config CONFIG = ConfigUtil.CONFIG;

    @Resource
    private BackupService backupService;

    @Resource
    private UpdateService updateService;

    @Scheduled(cron = "0 0 0 * * *")
    public void backupConfig() {
        if (!Boolean.TRUE.equals(CONFIG.getConfigBackup())) {
            return;
        }
        backupService.backup();
    }

    @Scheduled(cron = "0 0 6 * * *")
    public void autoUpdate() {
        Boolean autoUpdate = CONFIG.getAutoUpdate();
        if (!autoUpdate) {
            // 未开启 自动更新
            return;
        }
        log.info("定时任务 自动更新");
        try {
            About about = updateService.about();
            // 只有存在新版本且允许跨小版本时才执行更新，避免每天都下载同一版本。
            if (!Boolean.TRUE.equals(about.getUpdate())) {
                return;
            }
            if (!Boolean.TRUE.equals(about.getAutoUpdate())) {
                log.info("检测到 v{}，但跨小版本更新需手动执行", about.getLatest());
                return;
            }
            log.info("检测到可更新版本 v{}，开始自动更新", about.getLatest());
            updateService.update(about);
        } catch (Exception e) {
            log.error("自动更新失败: {}", e.getMessage(), e);
        }
    }

}
