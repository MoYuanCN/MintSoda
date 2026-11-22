package mint.soda.update;

import mint.soda.commons.MavenUtils;
import mint.soda.entity.About;
import mint.soda.util.basic.HttpReq;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.lang.Assert;
import cn.hutool.crypto.SecureUtil;
import cn.hutool.system.OsInfo;
import cn.hutool.system.SystemUtil;

import java.io.File;

@FunctionalInterface
public interface BaseUpdate {
    static BaseUpdate getInstance() {
        OsInfo osInfo = SystemUtil.getOsInfo();

        if (osInfo.isLinux()) {
            return new LinuxUpdate();
        } else if (osInfo.isWindows()) {
            return new WindowsUpdate();
        } else {
            String name = osInfo.getName();
            throw new IllegalArgumentException("不支持的系统 " + name);
        }
    }

    void update(File updateFile);

    /**
     * 下载更新包并校验大小与 sha256。
     * <p>
     * 更新包写在目标程序旁边，便于同一文件系统内直接替换；校验失败会删除临时文件，
     * 避免下次更新误用不完整的包。
     *
     * @param about 更新信息
     * @return 下载完成的更新包
     */
    default File downloadUpdateFile(About about) {
        MavenUtils.CurrentFile currentFile = MavenUtils.getCurrentFile();
        File file = new File(currentFile.getFile().getAbsoluteFile() + ".tmp");
        String downloadUrl = about.getDownloadUrl();
        String sha256 = about.getSha256();
        long size = about.getSize();

        Assert.notBlank(downloadUrl, "更新地址为空");
        Assert.notBlank(sha256, "更新包缺少 sha256");
        Assert.isTrue(size > 0, "更新包大小异常");

        FileUtil.del(file);
        try {
            HttpReq.get(downloadUrl)
                    .then(res -> {
                        HttpReq.assertStatus(res);
                        FileUtil.writeFromStream(res.bodyStream(), file, true);
                        Assert.isTrue(file.length() == size, "下载的更新包大小不匹配");
                        Assert.isTrue(SecureUtil.sha256(file).equalsIgnoreCase(sha256), "更新包的 sha256 不匹配");
                    });
        } catch (Exception e) {
            FileUtil.del(file);
            throw e;
        }
        return file;
    }
}
