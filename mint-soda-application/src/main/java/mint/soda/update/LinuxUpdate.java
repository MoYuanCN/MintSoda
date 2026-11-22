package mint.soda.update;

import mint.soda.commons.MavenUtils;
import cn.hutool.core.io.FileUtil;
import lombok.extern.slf4j.Slf4j;

import java.io.File;

/**
 * Linux 更新。
 * <p>
 * 运行中的 JAR 可能被 JVM 持续读取，直接覆盖会读到半截数据；这里先把旧文件改名保留为
 * {@code *.versionsBackup}，再把更新包改名到目标位置，同一文件系统内重命名是原子的。
 * 退出码 {@link #RESTART_EXIT_CODE} 让 systemd 的 {@code Restart=on-failure} 重新拉起进程。
 */
@Slf4j
public class LinuxUpdate implements BaseUpdate {

    /**
     * 更新完成后用于触发 systemd 重启的退出码。
     */
    public static final int RESTART_EXIT_CODE = 75;

    @Override
    public void update(File updateFile) {
        MavenUtils.CurrentFile currentFile = MavenUtils.getCurrentFile();
        File target = currentFile.getFile().getAbsoluteFile();
        File backup = new File(target.getParentFile(), target.getName() + ".versionsBackup");
        try {
            FileUtil.del(backup);
            if (target.isFile()) {
                FileUtil.move(target, backup, true);
            }
            FileUtil.move(updateFile, target, true);
            log.info("程序已更新，退出后由 systemd 重新启动");
        } catch (Exception e) {
            // 替换失败时尽量恢复旧文件，避免服务无法再次启动。
            if (!target.isFile() && backup.isFile()) {
                FileUtil.move(backup, target, true);
            }
            log.error("替换程序文件失败: {}", e.getMessage(), e);
            return;
        }
        System.exit(RESTART_EXIT_CODE);
    }
}
