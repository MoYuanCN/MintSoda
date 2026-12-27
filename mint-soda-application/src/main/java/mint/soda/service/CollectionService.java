package mint.soda.service;

import mint.soda.commons.FileUtils;
import mint.soda.download.qBittorrent;
import mint.soda.entity.Ani;
import mint.soda.entity.CollectionInfo;
import mint.soda.entity.Config;
import mint.soda.entity.Item;
import mint.soda.entity.torrent.TorrentsInfo;
import mint.soda.entity.torrent.qBittorrentTorrentsInfo;
import mint.soda.enums.TorrentsTagEnum;
import mint.soda.util.basic.HttpReq;
import mint.soda.plugin.PluginHooks;
import mint.soda.util.other.*;
import cn.hutool.core.codec.Base64;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.lang.Assert;
import cn.hutool.core.text.StrFormatter;
import cn.hutool.core.thread.ThreadUtil;
import cn.hutool.core.util.CharsetUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.ReUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.http.HttpResponse;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.File;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

@Slf4j
@Service
public class CollectionService {

    private static final Config CONFIG = ConfigUtil.CONFIG;
    /**
     * 等待下载器返回任务文件列表的轮询次数与间隔。
     */
    private static final int FILE_POLL_ATTEMPTS = 20;
    private static final long FILE_POLL_INTERVAL_MS = 250L;

    @Resource
    private DownloadService downloadService;

    /**
     * 开始下载合集
     *
     * @param collectionInfo 合集信息
     */
    public void startCollection(CollectionInfo collectionInfo) {
        File tempFile = FileUtil.createTempFile();
        try {
            Base64.decodeToFile(collectionInfo.getTorrent(), tempFile);
            TorrentMetadata torrentFile = parseTorrent(tempFile);
            Ani ani = collectionInfo.getAni();
            String title = ani.getTitle();
            String subgroup = ani.getSubgroup();
            // 保存位置始终按当前标题/TMDB/季重新计算，避免界面未手动刷新时使用过期或空路径。
            String downloadPath = resolveDownloadPath(ani);

            String name = StrFormatter.format("[{}] {} 第{}季", subgroup, title, ani.getSeason());
            download(name, tempFile, downloadPath, List.of(TorrentsTagEnum.COLLECTION.getValue(), subgroup));

            String hash = torrentFile.getHash();
            TorrentsInfo torrentsInfo = new TorrentsInfo()
                    .setHash(hash);

            List<qBittorrentTorrentsInfo.FileEntity> files = waitFiles(torrentsInfo);
            if (files.isEmpty()) {
                throw new IllegalStateException("未能获取合集种子文件列表");
            }

            Map<String, String> reNameMap = buildRenameMap(collectionInfo, torrentFile, files);
            applyRename(hash, files, reNameMap);

            qBittorrent.start(torrentsInfo);
        } finally {
            FileUtil.del(tempFile);
        }
    }

    /**
     * 解析种子文件，损坏或格式不支持时抛出异常。
     *
     * @param torrent 种子文件
     * @return 种子元数据
     */
    private TorrentMetadata parseTorrent(File torrent) {
        try {
            return TorrentMetadata.from(torrent);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * 等待下载器返回任务文件列表。
     *
     * @param torrentsInfo 任务信息
     * @return 文件列表，超时未获取时返回空列表
     */
    private List<qBittorrentTorrentsInfo.FileEntity> waitFiles(TorrentsInfo torrentsInfo) {
        for (int i = 0; i < FILE_POLL_ATTEMPTS; i++) {
            if (i > 0) {
                ThreadUtil.sleep(FILE_POLL_INTERVAL_MS);
            }
            try {
                List<qBittorrentTorrentsInfo.FileEntity> files = qBittorrent.files(torrentsInfo, false);
                if (CollUtil.isNotEmpty(files)) {
                    return files;
                }
            } catch (Exception e) {
                log.error(e.getMessage(), e);
            }
        }
        return new ArrayList<>();
    }

    /**
     * 将合集预览条目映射到下载器文件。
     * 优先按完整路径与大小匹配，其次按文件名与大小匹配；同名文件逐个消费，避免重复指向同一文件。
     *
     * @param collectionInfo 合集信息
     * @param torrentFile    种子元数据
     * @param files          下载器文件列表
     * @return 文件名到重命名目标的映射
     */
    private Map<String, String> buildRenameMap(CollectionInfo collectionInfo, TorrentMetadata torrentFile,
                                               List<qBittorrentTorrentsInfo.FileEntity> files) {
        List<Item> items = preview(collectionInfo, torrentFile);
        Map<String, Deque<qBittorrentTorrentsInfo.FileEntity>> byPath = new HashMap<>();
        Map<String, Deque<qBittorrentTorrentsInfo.FileEntity>> byName = new HashMap<>();
        Map<Long, Deque<qBittorrentTorrentsInfo.FileEntity>> bySize = new HashMap<>();
        for (qBittorrentTorrentsInfo.FileEntity file : files) {
            String path = normalizePath(file.getName());
            byPath.computeIfAbsent(path, key -> new ArrayDeque<>()).add(file);
            byName.computeIfAbsent(leafName(path), key -> new ArrayDeque<>()).add(file);
            bySize.computeIfAbsent(file.getSize(), key -> new ArrayDeque<>()).add(file);
        }

        Map<String, String> reNameMap = new LinkedHashMap<>();
        Set<String> usedTargets = new HashSet<>();
        for (Item item : items) {
            String title = normalizePath(item.getTitle());
            qBittorrentTorrentsInfo.FileEntity file = takeFile(byPath, title, item.getLength());
            if (file == null) {
                file = takeFile(byName, leafName(title), item.getLength());
            }
            if (file == null) {
                file = takeUnique(byName, leafName(title));
            }
            if (file == null) {
                file = takeUnique(bySize, item.getLength());
            }
            if (file == null) {
                continue;
            }
            String filePath = normalizePath(file.getName());
            removeFile(byPath, filePath, file);
            removeFile(byName, leafName(filePath), file);
            removeFile(bySize, file.getSize(), file);

            String target = item.getReName();
            if (StrUtil.isBlank(target) || !usedTargets.add(target)) {
                continue;
            }
            reNameMap.put(file.getName(), target);
        }
        return reNameMap;
    }

    private static String normalizePath(String path) {
        if (StrUtil.isBlank(path)) {
            return "";
        }
        String normalized = path.replace("\\", "/");
        while (normalized.startsWith("./")) {
            normalized = normalized.substring(2);
        }
        return normalized;
    }

    private static String leafName(String path) {
        int index = path.lastIndexOf('/');
        return index >= 0 ? path.substring(index + 1) : path;
    }

    private static <K> qBittorrentTorrentsInfo.FileEntity takeFile(
            Map<K, Deque<qBittorrentTorrentsInfo.FileEntity>> index, K key, Long length) {
        Deque<qBittorrentTorrentsInfo.FileEntity> queue = index.get(key);
        if (queue == null) {
            return null;
        }
        for (qBittorrentTorrentsInfo.FileEntity file : queue) {
            if (length == null || Objects.equals(length, file.getSize())) {
                queue.remove(file);
                return file;
            }
        }
        return null;
    }

    private static <K> qBittorrentTorrentsInfo.FileEntity takeUnique(
            Map<K, Deque<qBittorrentTorrentsInfo.FileEntity>> index, K key) {
        Deque<qBittorrentTorrentsInfo.FileEntity> queue = index.get(key);
        return queue != null && queue.size() == 1 ? queue.pollFirst() : null;
    }

    private static <K> void removeFile(Map<K, Deque<qBittorrentTorrentsInfo.FileEntity>> index,
                                       K key, qBittorrentTorrentsInfo.FileEntity file) {
        Deque<qBittorrentTorrentsInfo.FileEntity> queue = index.get(key);
        if (queue != null) {
            queue.remove(file);
        }
    }

    /**
     * 按映射重命名下载器文件，未出现在映射里的文件关闭下载。
     * 重命名后重新拉取文件列表核对，只重试尚未生效的条目。
     *
     * @param hash       任务 hash
     * @param files      任务文件列表
     * @param reNameMap  文件名到重命名目标的映射
     */
    private void applyRename(String hash, List<qBittorrentTorrentsInfo.FileEntity> files,
                             Map<String, String> reNameMap) {
        for (qBittorrentTorrentsInfo.FileEntity file : files) {
            if (!reNameMap.containsKey(file.getName())) {
                disableFile(hash, file);
            }
        }

        Map<String, String> pending = new LinkedHashMap<>(reNameMap);
        pending.entrySet().removeIf(entry -> entry.getKey().equals(entry.getValue()));
        if (pending.isEmpty()) {
            return;
        }

        TorrentsInfo torrentsInfo = new TorrentsInfo().setHash(hash);
        for (int attempt = 0; attempt < 10 && !pending.isEmpty(); attempt++) {
            if (attempt > 0) {
                ThreadUtil.sleep(300);
            }
            for (Map.Entry<String, String> entry : pending.entrySet()) {
                log.info("重命名 {} ==> {}", entry.getKey(), entry.getValue());
                qBittorrent.postApi("/api/v2/torrents/renameFile")
                        .form("hash", hash)
                        .form("oldPath", entry.getKey())
                        .form("newPath", entry.getValue())
                        .thenFunction(HttpResponse::isOk);
            }
            try {
                Set<String> currentNames = qBittorrent.files(torrentsInfo, false)
                        .stream()
                        .map(qBittorrentTorrentsInfo.FileEntity::getName)
                        .collect(Collectors.toSet());
                pending.entrySet().removeIf(entry -> currentNames.contains(entry.getValue()));
            } catch (Exception e) {
                log.error(e.getMessage(), e);
            }
        }
        if (!pending.isEmpty()) {
            log.warn("合集重命名未完成: {}", pending.keySet());
        }
    }

    /**
     * 关闭单个文件的下载。
     */
    private static void disableFile(String hash, qBittorrentTorrentsInfo.FileEntity file) {
        Integer priority = file.getPriority();
        if (priority != null && priority == 0) {
            return;
        }
        qBittorrent.postApi("/api/v2/torrents/filePrio")
                .form("hash", hash)
                .form("id", file.getIndex())
                .form("priority", 0)
                .thenFunction(HttpResponse::isOk);
    }

    /**
     * 获取合集实际使用的保存位置。
     * 优先使用设置中的合集保存位置；未设置时沿用界面里的自定义位置，最后回落到普通保存位置。
     *
     * @param ani 合集关联的订阅信息
     * @return 保存位置
     */
    public String resolveDownloadPath(Ani ani) {
        // 名称为空会让 ${title} 变成空串，产生 /番剧/Season 1 这类缺少番剧名的路径。
        Ani source = ani;
        if (StrUtil.isBlank(ani.getTitle()) && StrUtil.isNotBlank(ani.getThemoviedbName())) {
            source = ObjectUtil.clone(ani).setTitle(ani.getThemoviedbName());
        }
        String collectionTemplate = CONFIG.getCollectionDownloadPathTemplate();
        if (StrUtil.isNotBlank(collectionTemplate)) {
            return downloadService.getDownloadPath(source, collectionTemplate);
        }
        // 弹窗里自动填入的是已解析的字面路径，换条目后可能过期，因此只有用户手动修改
        // （customDownloadPath 为 true）或仍是模板时才直接使用。
        String customTemplate = ani.getCustomDownloadPathTemplate();
        boolean manual = Boolean.TRUE.equals(ani.getCustomDownloadPath());
        if (StrUtil.isNotBlank(customTemplate) && (manual || customTemplate.contains("${"))) {
            return downloadService.getDownloadPath(source, customTemplate);
        }
        return downloadService.getDownloadPath(source);
    }

    /**
     * 合集保存位置与是否使用设置中的合集位置
     *
     * @param ani 合集关联的订阅信息
     * @return 保存位置信息
     */
    public Map<String, Object> downloadPath(Ani ani) {
        return Map.of(
                "downloadPath", resolveDownloadPath(ani),
                "useCollectionPath", StrUtil.isNotBlank(CONFIG.getCollectionDownloadPathTemplate())
        );
    }

    /**
     * 合集预览
     *
     * @param collectionInfo 合集信息
     * @return 预览的条目列表
     */
    public List<Item> previewCollection(CollectionInfo collectionInfo) {
        List<Item> preview = preview(collectionInfo);
        return CollUtil.sort(new ArrayList<>(preview), Comparator.comparingDouble(it -> {
            Double episode = it.getEpisode();
            return ObjectUtil.defaultIfNull(episode, 0.0);
        }));
    }

    /**
     * 获取合集字幕组
     *
     * @param collectionInfo 合集信息
     * @return 字幕组名称
     */
    public String getCollectionSubgroup(CollectionInfo collectionInfo) {
        List<Item> items = previewCollection(collectionInfo);
        return ItemsUtil.getSubgroup(items);
    }

    /**
     * 下载
     *
     * @param name        任务名称
     * @param torrentFile 种子
     * @param savePath    保存位置
     * @param tags        标签
     */
    public void download(String name, File torrentFile, String savePath, List<String> tags) {
        Assert.isTrue(TorrentUtil.login(), "下载器登录失败");

        Integer ratioLimit = CONFIG.getRatioLimit();
        Integer seedingTimeLimit = CONFIG.getSeedingTimeLimit();
        Integer inactiveSeedingTimeLimit = CONFIG.getInactiveSeedingTimeLimit();

        Long upLimit = CONFIG.getUpLimit() * 1024;
        Long dlLimit = CONFIG.getDlLimit() * 1024;

        Boolean qbUseDownloadPath = CONFIG.getQbUseDownloadPath();

        String qbContentLayout = CONFIG.getQbContentLayout();

        qBittorrent.postApi("/api/v2/torrents/add")
                .form("torrents", torrentFile)
                .form("addToTopOfQueue", false)
                .form("autoTMM", false)
                .form("category", TorrentsTagEnum.MINT_SODA.getValue())
                .form("contentLayout", qbContentLayout)
                .form("dlLimit", dlLimit)
                .form("firstLastPiecePrio", false)
                .form("paused", true)
                .form("stopped", true)
                .form("rename", name)
                .form("savepath", savePath)
                .form("sequentialDownload", false)
                .form("skip_checking", false)
                .form("stopCondition", "None")
                .form("upLimit", upLimit)
                .form("useDownloadPath", qbUseDownloadPath)
                .form("tags", CollUtil.join(tags, ","))
                .form("ratioLimit", ratioLimit)
                .form("seedingTimeLimit", seedingTimeLimit)
                .form("inactiveSeedingTimeLimit", inactiveSeedingTimeLimit)
                .then(HttpReq::assertStatus);
    }

    /**
     * 预览
     *
     * @param collectionInfo 合集信息
     * @return 项目列表
     */
    public List<Item> preview(CollectionInfo collectionInfo) {
        File tempFile = FileUtil.createTempFile();
        try {
            Base64.decodeToFile(collectionInfo.getTorrent(), tempFile);
            return preview(collectionInfo, parseTorrent(tempFile));
        } finally {
            FileUtil.del(tempFile);
        }
    }

    /**
     * 使用已解析的种子元数据生成预览，避免重复解码与解析。
     *
     * @param collectionInfo 合集信息
     * @param torrentFile    种子元数据
     * @return 项目列表
     */
    private List<Item> preview(CollectionInfo collectionInfo, TorrentMetadata torrentFile) {
        Ani ani = collectionInfo.getAni();
        long[] lengths = torrentFile.getLengths();
        AtomicInteger index = new AtomicInteger(0);

        return Arrays.stream(torrentFile.getFilenames())
                .map(name -> {
                    name = CharsetUtil.convert(name, "ISO-8859-1", CharsetUtil.UTF_8);
                    String normalized = normalizePath(ReUtil.replaceAll(name, "[\\\\/]$", ""));
                    Item item = new Item();
                    return item.setTitle(normalized)
                            .setLength(lengths[index.getAndIncrement()]);
                })
                .filter(item -> {
                    String name = item.getTitle();

                    if (name.startsWith("_____padding_file_") && name.contains("BitComet")) {
                        return false;
                    }

                    MatchRuleUtil.Evaluation match = MatchRuleUtil.evaluate(ani, name, ani.getSubgroup());
                    if (match.accepted()) item.setSubgroup(match.subgroup());
                    return match.accepted() && PluginHooks.accepts(ani, name, ani.getSubgroup());
                })
                .map(item -> {
                    long length = item.getLength();

                    String formatSize = FileUtils.formatSize(length, true);

                    item
                            .setFormatSize(formatSize)
                            .setSubgroup(StrUtil.blankToDefault(item.getSubgroup(), ani.getSubgroup()));

                    RenameUtil.rename(ani, item);

                    String reName = item.getReName();

                    if (StrUtil.isBlank(reName)) {
                        return null;
                    }

                    String title = item.getTitle();

                    String extName = FileUtil.extName(title);

                    if (FileUtils.isSubtitleFormat(extName)) {
                        String lang = FileUtil.extName(FileUtil.mainName(title));
                        if (StrUtil.isNotBlank(lang)) {
                            reName += "." + lang;
                        }
                    }

                    reName = reName + "." + extName;

                    return item.setReName(reName)
                            .setLength(length);
                })
                .filter(Objects::nonNull)
                .toList();
    }

}
