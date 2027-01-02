package mint.soda.util.other;

import mint.soda.commons.FileUtils;
import mint.soda.commons.StoragePaths;
import mint.soda.commons.URLUtils;
import mint.soda.download.BaseDownload;
import mint.soda.download.qBittorrent;
import mint.soda.entity.Ani;
import mint.soda.entity.Config;
import mint.soda.entity.Item;
import mint.soda.entity.torrent.TorrentsInfo;
import mint.soda.enums.StringEnum;
import mint.soda.enums.TorrentsStateEnum;
import mint.soda.enums.TorrentsTagEnum;
import mint.soda.service.ClearService;
import mint.soda.service.DownloadService;
import mint.soda.service.support.DownloadPass;
import mint.soda.util.basic.HttpReq;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.text.StrFormatter;
import cn.hutool.core.thread.ThreadUtil;
import cn.hutool.core.util.ReUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.extra.spring.SpringUtil;
import lombok.extern.slf4j.Slf4j;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 管理下载器的调用与种子存取
 */
@Slf4j
public class TorrentUtil {
    private static final Config CONFIG = ConfigUtil.CONFIG;
    private static final Pattern SUBSCRIPTION_ID = Pattern.compile("[a-zA-Z0-9_-][a-zA-Z0-9_.-]*");
    private static BaseDownload DOWNLOAD;

    /**
     * 单轮刷新内的任务列表缓存，避免每个订阅都请求一次下载器。
     */
    private static final ThreadLocal<TorrentSnapshot> PASS_TORRENTS = new ThreadLocal<>();

    /** 单轮任务快照只交给刷新线程使用。轮询确认时可能连续替换列表，等订阅查询时再建索引。 */
    public static final class TorrentSnapshot {
        private final List<TorrentsInfo> tasks = new ArrayList<>();
        private final Map<String, String> submitted = new HashMap<>();
        private boolean available;
        private Index index;

        private TorrentSnapshot(List<TorrentsInfo> tasks) {
            refresh(tasks);
        }

        private void refresh(List<TorrentsInfo> latest) {
            // 空响应也可能是请求失败。保留已知任务用于判重，但不能再靠种子记录推断任务已删除。
            available = !latest.isEmpty();
            if (!available) return;
            tasks.clear();
            tasks.addAll(latest);
            index = null;
        }

        private static final class Index {
            final Map<String, List<TorrentsInfo>> byPath = new HashMap<>();
            final Map<String, TorrentsInfo> byHash = new HashMap<>();
            final Map<String, List<TorrentsInfo>> byName = new HashMap<>();
            int unfinished;

            Index(List<TorrentsInfo> tasks) {
                for (TorrentsInfo task : tasks) {
                    byPath.computeIfAbsent(task.getSavePath(), ignored -> new ArrayList<>()).add(task);
                    if (StrUtil.isNotBlank(task.getHash())) byHash.put(task.getHash().toLowerCase(Locale.ROOT), task);
                    if (StrUtil.isNotBlank(task.getName())) {
                        byName.computeIfAbsent(task.getName().toLowerCase(Locale.ROOT), ignored -> new ArrayList<>()).add(task);
                    }
                    if (!task.finished()) unfinished++;
                }
            }
        }

        private Index index() {
            if (index == null) index = new Index(tasks);
            return index;
        }

        public List<TorrentsInfo> atPath(String path) {
            return Collections.unmodifiableList(index().byPath.getOrDefault(path, List.of()));
        }

        public int unfinished() {
            return index().unfinished;
        }

        public boolean hasTaskEvidence() {
            return available && !tasks.isEmpty();
        }

        public boolean wasSubmitted(String hash) {
            return hash != null && submitted.containsKey(hash.toLowerCase(Locale.ROOT));
        }

        public TorrentsInfo byHash(String hash) {
            return index().byHash.get(hash.toLowerCase(Locale.ROOT));
        }

        public boolean containsHash(String hash) {
            return wasSubmitted(hash) || byHash(hash) != null;
        }

        public List<TorrentsInfo> named(String name) {
            if (StrUtil.isBlank(name)) return List.of();
            return Collections.unmodifiableList(index().byName.getOrDefault(name.toLowerCase(Locale.ROOT), List.of()));
        }

        /** 下载器已在确认添加时刷新列表，RSS 标识只用于去重，不再作为第二个任务计数。 */
        public void recordSubmission(String hash, String downloadHash) {
            String actual = StrUtil.blankToDefault(downloadHash, hash).toLowerCase(Locale.ROOT);
            submitted.put(hash.toLowerCase(Locale.ROOT), actual);
            submitted.put(actual, actual);
        }

        private void remove(String hash) {
            if (StrUtil.isBlank(hash)) return;
            tasks.removeIf(info -> hash.equalsIgnoreCase(info.getHash()));
            submitted.values().removeIf(value -> value.equalsIgnoreCase(hash));
            index = null;
        }
    }

    public static void beginPass() {
        PASS_TORRENTS.set(new TorrentSnapshot(DOWNLOAD.getTorrentsInfos()));
    }

    public static void endPass() {
        PASS_TORRENTS.remove();
    }

    public static TorrentSnapshot currentSnapshot() {
        TorrentSnapshot snapshot = PASS_TORRENTS.get();
        return snapshot != null ? snapshot : new TorrentSnapshot(DOWNLOAD.getTorrentsInfos());
    }

    /** 下载器查询失败时返回空列表，保留本轮已有记录，避免丢失刚添加的任务。 */
    public static List<TorrentsInfo> refreshTorrentsInfos() {
        List<TorrentsInfo> tasks = DOWNLOAD.getTorrentsInfos();
        TorrentSnapshot pass = PASS_TORRENTS.get();
        if (pass != null) pass.refresh(tasks);
        return tasks;
    }

    public static List<TorrentsInfo> getTorrentsInfos() {
        TorrentSnapshot pass = PASS_TORRENTS.get();
        return new ArrayList<>(pass == null ? DOWNLOAD.getTorrentsInfos() : pass.tasks);
    }

    /**
     * 获取种子存放文件夹
     *
     * @param ani 订阅
     * @return 文件夹
     */
    public static File getTorrentDir(Ani ani) {
        String id = StrUtil.blankToDefault(ani.getId(), "_");

        if (!SUBSCRIPTION_ID.matcher(id).matches()) {
            throw new IllegalArgumentException("订阅标识无效");
        }
        File dir = StoragePaths.resolveInside(StoragePaths.torrentsDir(), id.charAt(0) + "/" + id);
        if (dir == null) throw new IllegalArgumentException("种子目录无效");
        return dir;
    }

    /**
     * 获取种子
     *
     * @param ani  订阅
     * @param item 资源项
     * @return 种子文件
     */
    public static File getTorrent(Ani ani, Item item) {
        return getTorrent(ani, item.getInfoHash(), item.getTorrent());
    }

    /** 备用条目已离开 RSS 时，只凭本订阅的种子记录验证任务归属。 */
    public static boolean hasTorrentRecord(Ani ani, String hash) {
        return getTorrent(ani, hash, "").isFile();
    }

    private static File getTorrent(Ani ani, String infoHash, String torrent) {
        File torrents = getTorrentDir(ani);

        if (StrUtil.isBlank(infoHash) || StrUtil.containsAny(infoHash, "/", "\\", ":")) {
            throw new IllegalArgumentException("种子标识无效");
        }
        File txtFile = StoragePaths.resolveInside(torrents, infoHash + ".txt");
        File torrentFile = StoragePaths.resolveInside(torrents, infoHash + ".torrent");
        if (txtFile == null || torrentFile == null) throw new IllegalArgumentException("种子路径无效");

        if (txtFile.exists()) {
            return txtFile;
        }
        if ((ReUtil.contains(StringEnum.MAGNET_REG, torrent)
                || ReUtil.contains(StringEnum.ED2K_REG, torrent)) && !torrentFile.exists()) {
            return txtFile;
        }
        return torrentFile;
    }

    /**
     * 下载种子文件
     *
     * @param ani  订阅
     * @param item 资源项
     * @return 种子文件
     */
    public static File saveTorrent(Ani ani, Item item) {
        String torrent = item.getTorrent();
        String reName = item.getReName();

        if (!ReUtil.contains(StringEnum.MAGNET_REG, torrent)
                && !ReUtil.contains(StringEnum.ED2K_REG, torrent)) {
            String customUrl = Boolean.TRUE.equals(CONFIG.getDeveloperOptionsEnabled())
                    ? StrUtil.trimToEmpty(CONFIG.getCustomTorrentUrl())
                    : "";
            String infoHash = StrUtil.trimToEmpty(item.getInfoHash());
            if (StrUtil.isNotBlank(customUrl) && StrUtil.isNotBlank(infoHash)) {
                String normalizedHash = infoHash.toLowerCase(Locale.ROOT);
                if (customUrl.contains("<info_hash>") || customUrl.contains("${info_hash}")) {
                    torrent = customUrl.replace("<info_hash>", normalizedHash)
                            .replace("${info_hash}", normalizedHash);
                } else {
                    torrent = StrUtil.removeSuffix(customUrl, "/") + "/" + normalizedHash;
                }
                log.debug("使用自定义种子获取地址 {}", HttpReq.safeUrl(torrent));
            }
        }

        log.info("下载种子 {}", reName);
        File saveTorrentFile = getTorrent(ani, item);
        if (saveTorrentFile.exists()) {
            return saveTorrentFile;
        }

        File temp = null;
        try {
            Path dir = Files.createDirectories(saveTorrentFile.toPath().getParent());
            File staging = Files.createTempFile(dir, "torrent-", ".tmp").toFile();
            temp = staging;
            if (ReUtil.contains(StringEnum.MAGNET_REG, torrent) || ReUtil.contains(StringEnum.ED2K_REG, torrent)) {
                FileUtil.writeUtf8String(torrent, staging);
            } else {
                URLUtils.verify(torrent);
                HttpReq.verifiedGet(HttpReq.get(torrent), res -> {
                    // 404 保留空文件，后续由 getMagnet 处理。
                    if (res.getStatus() != 404) {
                        HttpReq.assertStatus(res);
                        HttpReq.saveLimited(res, staging, 32L * 1024 * 1024);
                    }
                    return null;
                });
            }
            FileUtils.move(staging.toPath(), saveTorrentFile.toPath());
            log.info("种子下载完成 {}", reName);
        } catch (Exception e) {
            log.error("下载种子失败 {} {}", HttpReq.safeUrl(torrent), e.getClass().getSimpleName());
        } finally {
            if (temp != null) FileUtil.del(temp);
        }
        return saveTorrentFile;
    }

    /**
     * 登录 qBittorrent
     *
     * @return 是否登录成功
     */
    public static Boolean login() {
        String downloadPath = CONFIG.getDownloadPathTemplate();
        if (StrUtil.isBlank(downloadPath)) {
            log.warn("下载位置未设置");
            return false;
        }
        try {
            return DOWNLOAD.login(CONFIG);
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * 下载
     *
     * @param ani         订阅
     * @param item        下载项
     * @param savePath    保存位置
     * @param torrentFile 种子文件
     * @return 下载状态
     */
    public static Boolean download(Ani ani, Item item, String savePath, File torrentFile) {
        return DOWNLOAD.download(ani, item, savePath, torrentFile);
    }

    /**
     * 判断种子是否可以删除
     *
     * @param torrentsInfo 种子信息
     * @return 是否可以删除
     */
    public static Boolean allowDelete(TorrentsInfo torrentsInfo) {
        Boolean awaitStalledUP = CONFIG.getAwaitStalledUP();

        TorrentsStateEnum torrentsState = torrentsInfo.getState();

        // 是否等待做种完毕
        if (awaitStalledUP) {
            return torrentsState == TorrentsStateEnum.stoppedUP;
        }

        return torrentsInfo.finished();
    }


    /**
     * 删除已完成任务
     *
     * @param torrentsInfo 任务
     * @param forcedDelete 强制删除
     * @param deleteFiles  删除本地文件
     */
    public static Boolean delete(TorrentsInfo torrentsInfo, Boolean forcedDelete, Boolean deleteFiles) {
        String name = torrentsInfo.getName();

        if (!forcedDelete) {
            Boolean delete = CONFIG.getDelete();

            if (!delete) {
                return false;
            }

            if (!allowDelete(torrentsInfo)) {
                return false;
            }
        }

        log.info("删除任务 title: {} forcedDelete: {} deleteFiles: {}", name, forcedDelete, deleteFiles);

        ThreadUtil.sleep(500);
        Boolean b = DOWNLOAD.delete(torrentsInfo, deleteFiles);
        if (!b) {
            log.error("删除任务失败 {}", name);
            return false;
        }
        log.info("删除任务成功 {}", name);
        TorrentSnapshot pass = PASS_TORRENTS.get();
        if (pass != null) pass.remove(torrentsInfo.getHash());
        DownloadPass.invalidate(torrentsInfo.getSavePath());
        // 主备替换时目录已有新任务，不能递归清理该目录及其父目录。
        if (!deleteFiles || !forcedDelete) {
            return true;
        }
        // 清理空文件夹
        ClearService clearService = SpringUtil.getBean(ClearService.class);
        clearService.clearDir(torrentsInfo.getSavePath());
        return true;
    }


    /**
     * 删除已完成任务
     *
     * @param torrentsInfo 种子信息
     * @return 是否删除成功
     */
    public static Boolean delete(TorrentsInfo torrentsInfo) {
        return delete(torrentsInfo, false, false);
    }

    /**
     * 重命名
     *
     * @param torrentsInfo 种子信息
     */
    public static void rename(TorrentsInfo torrentsInfo) {
        Boolean rename = CONFIG.getRename();
        if (!rename) {
            return;
        }

        List<String> tags = torrentsInfo.getTagList();
        if (tags.contains(TorrentsTagEnum.RENAME.getValue())) {
            return;
        }

        ThreadUtil.sleep(1000);
        Boolean renamed = DOWNLOAD.rename(torrentsInfo);
        if (renamed) {
            addTags(torrentsInfo, TorrentsTagEnum.RENAME.getValue());
        }
    }

    /**
     * 添加标签
     *
     * @param torrentsInfo 种子信息
     * @param tags         标签
     * @return 是否添加成功
     */
    public static Boolean addTags(TorrentsInfo torrentsInfo, String tags) {
        if (StrUtil.isBlank(tags)) {
            return false;
        }
        String name = torrentsInfo.getName();
        log.debug("添加标签 {} {}", name, tags);
        boolean b = false;
        try {
            b = DOWNLOAD.addTags(torrentsInfo, tags);
        } catch (Exception e) {
            log.error(e.getMessage(), e);
        }
        return b;
    }


    /**
     * 修改保存位置
     *
     * @param torrentsInfo 种子信息
     * @param path         保存路径
     */
    public static void setSavePath(TorrentsInfo torrentsInfo, String path) {
        if (StrUtil.isBlank(path)) {
            return;
        }
        try {
            log.info("修改保存位置 {} ==> {}", torrentsInfo.getName(), path);
            DOWNLOAD.setSavePath(torrentsInfo, path);
            ThreadUtil.sleep(3000);
        } catch (Exception e) {
            log.error(e.getMessage(), e);
        }
    }

    /** 在处理完结目录的剩余文件之前，先迁移下载器管理的任务。 */
    public static void moveCompletedTorrents(Ani ani, String oldPath, String newPath) {
        if (DOWNLOAD instanceof qBittorrent qb) {
            qb.moveCompletedTorrents(oldPath, newPath);
            return;
        }

        List<TorrentsInfo> torrents = findTorrentsInfosByAni(ani);
        for (TorrentsInfo torrent : torrents) {
            setSavePath(torrent, newPath);
        }
    }

    /**
     * 初始化下载工具
     */
    public static void loadDownloadTool() {
        CONFIG.setDownloadToolType("qBittorrent");
        DOWNLOAD = SpringUtil.getBean(qBittorrent.class);
        log.info("下载工具 qBittorrent");
    }

    /**
     * 通过种子获取到磁力链接
     *
     * @param file 文件
     * @return 磁力链接
     */
    public static String getMagnet(File file) {
        String hexHash = FileUtil.mainName(file);
        if (file.length() < 1) {
            return StrFormatter.format("magnet:?xt=urn:btih:{}", hexHash);
        }
        String extName = FileUtil.extName(file);
        if ("txt".equals(extName)) {
            return FileUtil.readUtf8String(file);
        }
        try {
            return TorrentMetadata.from(file).getMagnetUri();
        } catch (Exception e) {
            log.error("转换种子为磁力链接时出现错误 {}", file);
            log.error(e.getMessage(), e);
        }
        return StrFormatter.format("magnet:?xt=urn:btih:{}", hexHash);
    }

    /**
     * 根据订阅查询到任务列表
     *
     * @param anis 订阅
     * @return 任务列表
     */
    public static List<TorrentsInfo> findTorrentsInfosByAni(Ani... anis) {
        return findTorrentsInfosByAni(List.of(anis));
    }


    /**
     * 根据订阅查询到任务列表
     *
     * @param anis 订阅
     * @return 任务列表
     */
    public static List<TorrentsInfo> findTorrentsInfosByAni(List<Ani> anis) {
        return findTorrentsInfosByAni(anis, getTorrentsInfos());
    }

    /**
     * 在已取得的任务列表中按订阅的保存位置过滤，避免同一轮内重复请求下载器。
     *
     * @param ani           订阅
     * @param torrentsInfos 已取得的任务列表
     * @return 该订阅对应的任务
     */
    public static List<TorrentsInfo> findTorrentsInfosByAni(Ani ani, List<TorrentsInfo> torrentsInfos) {
        return findTorrentsInfosByAni(List.of(ani), torrentsInfos);
    }

    public static List<TorrentsInfo> findTorrentsInfosByAni(List<Ani> anis, List<TorrentsInfo> torrentsInfos) {
        DownloadService downloadService = SpringUtil.getBean(DownloadService.class);

        List<TorrentsInfo> torrentsInfoList = new ArrayList<>();
        for (Ani ani : anis) {
            String downloadPath = downloadService.getDownloadPath(ani);
            for (TorrentsInfo torrentsInfo : torrentsInfos) {
                if (downloadPath.equals(torrentsInfo.getSavePath())) {
                    torrentsInfoList.add(torrentsInfo);
                }
            }
        }
        return torrentsInfoList;
    }

}
