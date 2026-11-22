package mint.soda.update;

import mint.soda.commons.MavenUtils;
import mint.soda.entity.Global;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.StrUtil;
import lombok.extern.slf4j.Slf4j;

import java.io.File;
import java.util.stream.Collectors;

/**
 * Windows 更新。
 * <p>
 * 运行中的 EXE / JAR 会被系统占用，无法自行覆盖；这里生成一个临时 PowerShell 脚本，
 * 等待当前进程退出后替换目标文件并重新启动，避免依赖外部更新器二进制。
 */
@Slf4j
public class WindowsUpdate implements BaseUpdate {

    private static final int MAX_RETRY = 30;

    @Override
    public void update(File updateFile) {
        MavenUtils.CurrentFile currentFile = MavenUtils.getCurrentFile();
        File target = currentFile.getFile().getAbsoluteFile();
        File source = updateFile.getAbsoluteFile();
        File script = new File(FileUtil.getTmpDir(), "MintSoda-update-" + System.nanoTime() + ".ps1");
        File updateLog = new File(target.getParentFile(), "update.log");

        // 重启参数沿用当前进程的启动参数，--gui 由 EXE 自行添加，这里不重复传递。
        String args = Global.ARGS.stream()
                .filter(s -> !"--gui".equals(s))
                .collect(Collectors.joining(" "));
        String executable;
        String launchArgs;
        if (currentFile.isJar()) {
            executable = new File(System.getProperty("java.home"), "bin/java.exe").getAbsolutePath();
            launchArgs = "-jar \"" + target.getAbsolutePath() + "\"" + (StrUtil.isBlank(args) ? "" : " " + args);
        } else {
            executable = target.getAbsolutePath();
            launchArgs = args;
        }

        String content = """
                $ErrorActionPreference = 'Stop'
                $source = '%s'
                $target = '%s'
                $exe = '%s'
                $targetArgs = '%s'
                $log = '%s'
                try {
                    Wait-Process -Id %d -Timeout 120 -ErrorAction SilentlyContinue
                } catch {}
                Start-Sleep -Milliseconds 500
                $ok = $false
                for ($i = 0; $i -lt %d; $i++) {
                    try {
                        Copy-Item -LiteralPath $source -Destination $target -Force
                        $ok = $true
                        break
                    } catch {
                        Start-Sleep -Seconds 1
                    }
                }
                if (-not $ok) {
                    Add-Content -LiteralPath $log -Value ('update replace failed: ' + (Get-Date))
                    exit 1
                }
                Remove-Item -LiteralPath $source -Force -ErrorAction SilentlyContinue
                if ($targetArgs) {
                    Start-Process -FilePath $exe -ArgumentList $targetArgs -WorkingDirectory (Split-Path $target)
                } else {
                    Start-Process -FilePath $exe -WorkingDirectory (Split-Path $target)
                }
                """.formatted(
                escape(source.getAbsolutePath()),
                escape(target.getAbsolutePath()),
                escape(executable),
                escape(launchArgs),
                escape(updateLog.getAbsolutePath()),
                ProcessHandle.current().pid(),
                MAX_RETRY);

        try {
            // PowerShell 5.1 按 ANSI 读取无 BOM 脚本，写入 UTF-8 BOM 才能保证中文不被打乱。
            try (var output = new java.io.FileOutputStream(script)) {
                output.write(new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF});
                output.write(content.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
            // 必须异步启动：脚本会等待当前进程退出，同步等待会互相卡死。
            new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-WindowStyle", "Hidden",
                    "-File", script.getAbsolutePath())
                    .redirectErrorStream(true)
                    .start();
            log.info("已启动 Windows 更新脚本，等待当前进程退出");
            System.exit(0);
        } catch (Exception e) {
            log.error("启动 Windows 更新失败: {}", e.getMessage(), e);
        }
    }

    /**
     * PowerShell 单引号字符串只需把单引号写成两个。
     */
    private static String escape(String value) {
        return StrUtil.nullToEmpty(value).replace("'", "''");
    }
}
