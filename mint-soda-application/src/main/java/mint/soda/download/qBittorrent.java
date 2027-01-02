package mint.soda.download;

import mint.soda.commons.ExceptionUtils;
import mint.soda.commons.FileUtils;
import mint.soda.commons.GsonStatic;
import mint.soda.entity.Ani;
import mint.soda.entity.Config;
import mint.soda.entity.Item;
import mint.soda.entity.torrent.TorrentsInfo;
import mint.soda.entity.torrent.qBittorrentTorrentsInfo;
import mint.soda.enums.StringEnum;
import mint.soda.enums.TorrentsStateEnum;
import mint.soda.enums.TorrentsTagEnum;
import mint.soda.service.DownloadService;
import mint.soda.util.basic.HttpReq;
import mint.soda.util.other.ConfigUtil;
import mint.soda.util.other.MatchRuleUtil;
import mint.soda.util.other.RenameUtil;
import mint.soda.util.other.TorrentMetadata;
import mint.soda.util.other.TorrentUtil;
import cn.hutool.core.codec.Base32;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.lang.Assert;
import cn.hutool.core.thread.ThreadUtil;
import cn.hutool.core.util.ReUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.http.Header;
import cn.hutool.http.HttpRequest;
import cn.hutool.http.HttpResponse;
import com.google.gson.JsonObject;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * qBittorrent
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class qBittorrent implements BaseDownload {

    private static final Config CONFIG = ConfigUtil.CONFIG;
    private static volatile String sessionCookie = "";

    private final DownloadService downloadService;


    /**
     * 获取对应任务的文件列表
     *
     * @param torrentsInfo 种子信息
     * @param filter       过滤出视频与字幕
     * @return 文件列表
     */
    public static List<qBittorrentTorrentsInfo.FileEntity> files(TorrentsInfo torrentsInfo, Boolean filter) {
        String hash = torrentsInfo.getHash();

        return getApi("/api/v2/torrents/files")
                .form("hash", hash)
                .thenFunction(res -> {
                    HttpReq.assertStatus(res);
                    List<qBittorrentTorrentsInfo.FileEntity> list = GsonStatic.fromJsonList(res.body(), qBittorrentTorrentsInfo.FileEntity.class);
                    return list.stream()
                            .filter(fileEntity -> {
                                if (!filter) {
                                    return true;
                                }
                                String name = fileEntity.getName();
                                String extName = FileUtil.extName(name);
                                if (StrUtil.isBlank(extName)) {
                                    return false;
                                }
                                extName = extName.toLowerCase();
                                Long size = fileEntity.getSize();
                                if (size < 1) {
                                    return false;
                                }
                                return FileUtils.isVideoFormat(extName) || FileUtils.isSubtitleFormat(extName);
                            })
                            .sorted((fileEntity1, fileEntity2) -> Long.compare(fileEntity2.getSize(), fileEntity1.getSize()))
                            .toList();
                });
    }

    @Override
    public Boolean login(Boolean test, Config config) {
        String host = config.getDownloadToolHost();
        String authType = StrUtil.blankToDefault(config.getQbAuthType(), "API_KEY");

        if (StrUtil.isBlank(host)) {
            log.warn("qBittorrent 未配置完成");
            return false;
        }

        try {
            if ("USER_PASSWORD".equalsIgnoreCase(authType)) {
                String username = config.getQbUsername();
                String password = config.getQbPassword();
                if (StrUtil.isBlank(username) || StrUtil.isBlank(password)) {
                    log.warn("qBittorrent 用户名或密码未配置");
                    return false;
                }
                return HttpReq.post(host + "/api/v2/auth/login")
                        .form("username", username)
                        .form("password", password)
                        .thenFunction(response -> {
                            if (!response.isOk() || !"Ok.".equalsIgnoreCase(response.body().trim())) {
                                return false;
                            }
                            String cookie = response.header(Header.SET_COOKIE);
                            if (StrUtil.isBlank(cookie)) {
                                return false;
                            }
                            sessionCookie = cookie.split(";", 2)[0];
                            return true;
                        });
            }

            String apiKey = config.getDownloadToolPassword();
            if (StrUtil.isBlank(apiKey) || !apiKey.startsWith("qbt_")) {
                log.warn("qBittorrent ApiKey 未正确配置");
                return false;
            }
            sessionCookie = "";
            return HttpReq.post(host + "/api/v2/app/version")
                    .header(Header.AUTHORIZATION, "Bearer " + apiKey)
                    .thenFunction(HttpResponse::isOk);
        } catch (Exception e) {
            String message = ExceptionUtils.getMessage(e);
            log.error("登录 qBittorrent 失败 {}", message);
        }
        return false;
    }

    @Override
    public Boolean download(Ani ani, Item item, String savePath, File torrentFile) {
        String name = item.getReName();
        Boolean qbUseDownloadPath = CONFIG.getQbUseDownloadPath();

        List<String> tags = newTags(ani, item);

        Integer ratioLimit = CONFIG.getRatioLimit();
        Integer seedingTimeLimit = CONFIG.getSeedingTimeLimit();
        Integer inactiveSeedingTimeLimit = CONFIG.getInactiveSeedingTimeLimit();
        Boolean rename = CONFIG.getRename();

        Long upLimit = CONFIG.getUpLimit() * 1024;
        Long dlLimit = CONFIG.getDlLimit() * 1024;

        String qbContentLayout = CONFIG.getQbContentLayout();

        HttpRequest httpRequest = postApi("/api/v2/torrents/add")
                .form("addToTopOfQueue", false)
                .form("autoTMM", false)
                .form("category", TorrentsTagEnum.MINT_SODA.getValue())
                .form("contentLayout", qbContentLayout)
                .form("dlLimit", dlLimit)
                .form("firstLastPiecePrio", false)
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
                .form("inactiveSeedingTimeLimit", inactiveSeedingTimeLimit);

        String hash = FileUtil.mainName(torrentFile).trim();
        String magnet = null;
        if ("txt".equals(FileUtil.extName(torrentFile))) {
            magnet = FileUtil.readUtf8String(torrentFile);
        } else if (torrentFile.length() == 0) {
            magnet = "magnet:?xt=urn:btih:" + hash;
        }
        if (magnet != null) {
            httpRequest.form("paused", false).form("stopped", false).form("urls", magnet);
        } else {
            // 开启了重命名则在重命名后再开始下载
            httpRequest.form("paused", rename).form("stopped", rename).form("torrents", torrentFile);
        }

        List<TorrentsInfo> previous = TorrentUtil.currentSnapshot().named(name);
        boolean accepted = httpRequest.thenFunction(res ->
                res.isOk() && !"Fails.".equalsIgnoreCase(StrUtil.trim(res.body())));
        if (!accepted) return false;

        // 首次未命中 RSS 标识时才读取种子元数据，后续轮询复用实际哈希。
        String actual = null;
        for (int i = 0; i < 10; i++) {
            List<TorrentsInfo> tasks = TorrentUtil.refreshTorrentsInfos();
            TorrentsInfo found = findTask(tasks, savePath, hash);
            if (found == null && actual == null) {
                actual = metadataHash(torrentFile, magnet);
                if (!actual.isEmpty() && !actual.equalsIgnoreCase(hash)) {
                    hash = actual;
                    found = findTask(tasks, savePath, hash);
                }
            }
            if (found == null && StrUtil.isBlank(actual)) {
                found = findNewTask(tasks, previous, savePath, item);
            }
            if (found != null) {
                item.setDownloadHash(found.getHash());
                return true;
            }
            if (i < 9) ThreadUtil.sleep(i < 2 ? 500 : 1000);
        }
        return false;
    }

    private static TorrentsInfo findTask(List<TorrentsInfo> tasks, String savePath, String hash) {
        for (TorrentsInfo task : tasks) {
            if (hash.equalsIgnoreCase(task.getHash()) && savePath.equals(task.getSavePath())) return task;
        }
        return null;
    }

    /** 无法解析实际哈希时，只接受目录、名称、字幕组唯一匹配且提交前不存在的同来源任务。 */
    private static TorrentsInfo findNewTask(List<TorrentsInfo> tasks, List<TorrentsInfo> previous,
                                            String savePath, Item item) {
        String subgroup = StrUtil.blankToDefault(item.getSubgroup(), "未知字幕组");
        TorrentsInfo found = null;
        for (TorrentsInfo task : tasks) {
            if (!savePath.equals(task.getSavePath()) || !item.getReName().equals(task.getName())
                    || !task.getTagList().contains(subgroup)) continue;
            if (found != null || StrUtil.isBlank(task.getHash())) return null;
            found = task;
        }
        if (found == null || found.getTagList().contains(TorrentsTagEnum.STANDBY_RSS.getValue())
                != Boolean.FALSE.equals(item.getMaster())) return null;
        for (TorrentsInfo task : previous) {
            if (found.getHash().equalsIgnoreCase(task.getHash())) return null;
        }
        return found;
    }

    private static String metadataHash(File torrentFile, String magnet) {
        try {
            if (magnet == null) return TorrentMetadata.from(torrentFile).getHash();
            String btih = ReUtil.get(StringEnum.MAGNET_REG, magnet, 1);
            if (btih != null && btih.matches("(?i)[0-9a-f]{40}")) return btih;
            if (btih != null && btih.matches("(?i)[a-z2-7]{32}")) {
                return HexFormat.of().formatHex(Base32.decode(btih.toUpperCase(Locale.ROOT)));
            }
        } catch (IOException | RuntimeException e) {
            log.debug("无法从种子读取任务哈希 {}", e.getClass().getSimpleName());
        }
        return "";
    }

    /**
     * 开始下载
     *
     * @param torrentsInfo 种子信息
     * @return 下载是否成功
     */
    public static Boolean start(TorrentsInfo torrentsInfo) {
        return postApi("/api/v2/torrents/start")
                .form("hashes", torrentsInfo.getHash())
                .thenFunction(HttpResponse::isOk);
    }

    @Override
    public List<TorrentsInfo> getTorrentsInfos() {
        String host = CONFIG.getDownloadToolHost();
        if (StrUtil.isBlank(host) || !configured()) {
            return new ArrayList<>();
        }

        try {
            return fetchTorrents().stream()
                    .filter(qBittorrent::isAniRssTorrent)
                    .map(qBittorrentTorrentsInfo::toTorrentsInfo)
                    .toList();
        } catch (Exception ignored) {
        }
        return new ArrayList<>();
    }

    /** 获取任务快照。完结迁移依赖它区分空列表和查询失败。 */
    private static List<qBittorrentTorrentsInfo> fetchTorrents() {
        return getApi("/api/v2/torrents/info").thenFunction(response -> {
            HttpReq.assertStatus(response);
            return GsonStatic.fromJsonList(response.body(), qBittorrentTorrentsInfo.class);
        });
    }

    /** 识别有本应用标签或分类的下载任务，兼容旧标识。 */
    private static boolean isAniRssTorrent(qBittorrentTorrentsInfo torrent) {
        if (TorrentsTagEnum.matches(torrent.getCategory())) {
            return true;
        }
        List<String> tagList = StrUtil.split(torrent.getTags(), ",", true, true);
        return tagList.stream().anyMatch(TorrentsTagEnum::matches);
    }

    /**
     * 当前认证方式所需凭据是否已配置。
     * API Key 模式需要以 qbt_ 开头的密钥；用户名密码模式需要账号和密码。
     *
     * @return 是否已配置
     */
    private static boolean configured() {
        if ("USER_PASSWORD".equalsIgnoreCase(CONFIG.getQbAuthType())) {
            return StrUtil.isNotBlank(CONFIG.getQbUsername())
                    && StrUtil.isNotBlank(CONFIG.getQbPassword());
        }
        return StrUtil.startWith(CONFIG.getDownloadToolPassword(), "qbt_");
    }

    @Override
    public Boolean delete(TorrentsInfo torrentsInfo, Boolean deleteFiles) {
        String hash = torrentsInfo.getHash();
        try {
            // 只由下载器处理任务文件。其父目录可能还包含其他任务或用户自己的文件。
            return postApi("/api/v2/torrents/delete")
                    .form("hashes", hash)
                    .form("deleteFiles", deleteFiles)
                    .thenFunction(HttpResponse::isOk);
        } catch (Exception e) {
            log.error("下载器删除任务失败 {}", e.getClass().getSimpleName());
            return false;
        }
    }

    @Override
    public Boolean rename(TorrentsInfo torrentsInfo) {
        String reName = torrentsInfo.getName();

        if (StrUtil.isBlank(reName) || !ReUtil.contains(StringEnum.SEASON_REG, reName)) {
            // 剧场版 OR OVA 直接开始任务
            Boolean start = start(torrentsInfo);
            Assert.isTrue(start, "开始任务失败 {}", reName);
            if (start) {
                log.info("开始任务 {}", reName);
            }
            return true;
        }

        String hash = torrentsInfo.getHash();

        Optional<Ani> aniOpt = downloadService.findAniByDownloadPath(torrentsInfo);

        if (aniOpt.isEmpty()) {
            log.error("未能获取番剧对象: {}", torrentsInfo.getName());
            return false;
        }

        Ani ani = aniOpt.get();

        List<qBittorrentTorrentsInfo.FileEntity> files = files(torrentsInfo, true);

        if (files.isEmpty()) {
            log.debug("{} 磁力链接还在获取原数据中", hash);
            return false;
        }

        // 合集（多集打包）按文件各自的集数重命名，单集任务仍以任务名称统一命名。
        String subgroup = renameSubgroup(ani, torrentsInfo);
        boolean reverseHit = MatchRuleUtil.isRememberedTorrent(ani, hash, subgroup);
        PackRenames packRenames = packRenames(ani, files, subgroup, torrentsInfo.getSavePath(), reverseHit);

        if (packRenames == null) {
            List<String> priorityKeywords = getPriorityKeywords(ani);
            if (!priorityKeywords.isEmpty()) {
                files = files.stream()
                        .sorted(Comparator.comparingInt(file -> {
                            String fileName = file.getName();
                            String mainName = FileUtil.mainName(fileName);
                            int minIndex = Integer.MAX_VALUE;
                            for (int i = 0; i < priorityKeywords.size(); i++) {
                                String priorityKeyword = priorityKeywords.get(i);
                                if (!mainName.contains(priorityKeyword)) {
                                    continue;
                                }
                                minIndex = Math.min(minIndex, i);
                            }
                            return minIndex;
                        }))
                        .toList();
            }
        }

        List<String> names = files.stream()
                .map(qBittorrentTorrentsInfo.FileEntity::getName)
                .toList();

        Boolean subtitleIndependentFolderEnabled = CONFIG.getSubtitleIndependentFolderEnabled();
        String subtitleIndependentFolderName = CONFIG.getSubtitleIndependentFolderName();

        List<String> newNames = new ArrayList<>();

        for (qBittorrentTorrentsInfo.FileEntity fileEntity : files) {
            String name = fileEntity.getName();
            if (packRenames != null && packRenames.disabled().contains(name)) {
                disableFile(hash, fileEntity);
                continue;
            }
            String renameBase;
            if (packRenames == null) {
                renameBase = reName;
            } else {
                renameBase = packRenames.renames().get(name);
                if (StrUtil.isBlank(renameBase)) {
                    // 未识别出集数的附随文件保持原名
                    continue;
                }
            }

            String newPath = getFileReName(name, renameBase);

            if (
                    FileUtils.isSubtitleFormat(newPath) &&
                            subtitleIndependentFolderEnabled &&
                            StrUtil.isNotBlank(subtitleIndependentFolderName)
            ) {
                // 字幕独立文件夹
                newPath = subtitleIndependentFolderName + "/" + newPath;
            }

            if (names.contains(newPath)) {
                continue;
            }
            if (newNames.contains(newPath)) {
                // 停止不必要的文件下载
                disableFile(hash, fileEntity);
                continue;
            }
            newNames.add(newPath);

            // 文件名未发生改变
            if (name.equals(newPath)) {
                continue;
            }

            log.info("重命名 {} ==> {}", name, newPath);

            Boolean b = postApi("/api/v2/torrents/renameFile")
                    .form("hash", hash)
                    .form("oldPath", name)
                    .form("newPath", newPath)
                    .thenFunction(HttpResponse::isOk);
            Assert.isTrue(b, "重命名失败 {} ==> {}", name, newPath);
        }

        Boolean start = start(torrentsInfo);
        Assert.isTrue(start, "开始任务失败 {}", reName);
        log.info("开始任务 {}", reName);

        if (newNames.isEmpty()) {
            return true;
        }

        // qb重命名具有延迟，等待重命名完成
        for (int i = 0; i < 10; i++) {
            ThreadUtil.sleep(1000);
            names = torrentsInfo.getFilesSupplier().get();
            if (new HashSet<>(names).containsAll(newNames)) {
                return true;
            }
        }

        log.warn("重命名貌似出现了问题？{}", reName);
        return false;
    }

    /**
     * 合集条目的文件重命名方案。至少两个不同集数的视频文件时按合集处理，
     * 逐文件解析集数后生成目标名称；禁止下载或本地已存在的集数关闭文件。
     */
    private static PackRenames packRenames(Ani ani, List<qBittorrentTorrentsInfo.FileEntity> files,
                                           String subgroup, String savePath, boolean reverseHit) {
        Map<String, Item> parsed = new LinkedHashMap<>();
        Set<Integer> videoEpisodes = new HashSet<>();
        for (qBittorrentTorrentsInfo.FileEntity file : files) {
            Item item = parseFileItem(ani, file.getName(), subgroup, reverseHit);
            if (item == null || item.getEpisode() == null) {
                continue;
            }
            parsed.put(file.getName(), item);
            if (FileUtils.isVideoFormat(FileUtil.extName(file.getName()))) {
                videoEpisodes.add(item.getEpisode().intValue());
            }
        }
        if (videoEpisodes.size() < 2) {
            return null;
        }

        List<Double> notDownload = Optional.ofNullable(ani.getNotDownload()).orElseGet(List::of);
        Set<Double> localEpisodes = Boolean.TRUE.equals(ani.getOva())
                ? Set.of()
                : localEpisodes(ani, savePath);

        Map<String, String> renames = new HashMap<>();
        Set<String> disabled = new HashSet<>();
        for (qBittorrentTorrentsInfo.FileEntity file : files) {
            String name = file.getName();
            Item item = parsed.get(name);
            if (item == null) {
                continue;
            }
            Double episode = item.getEpisode();
            if (notDownload.contains(episode) || localEpisodes.contains(episode)) {
                disabled.add(name);
                continue;
            }
            renames.put(name, item.getReName());
        }
        return new PackRenames(renames, disabled);
    }

    /**
     * 按文件名解析集数并生成重命名结果，无法解析时返回 null。
     */
    private static Item parseFileItem(Ani ani, String path, String subgroup, boolean reverseHit) {
        String title = FileUtil.mainName(FileUtil.getName(path));
        if (StrUtil.isBlank(title)) {
            return null;
        }
        Item item = new Item()
                .setTitle(title)
                .setSubgroup(subgroup);
        if (reverseHit) item.setReverseMatchSubgroups(List.of(subgroup));
        try {
            return RenameUtil.rename(ani, item) ? item : null;
        } catch (Exception e) {
            log.debug("解析任务文件集数失败 {} {}", path, e.getMessage());
            return null;
        }
    }

    /**
     * 保存位置根目录中已存在的集数。
     */
    private static Set<Double> localEpisodes(Ani ani, String savePath) {
        Set<Double> episodes = new HashSet<>();
        if (StrUtil.isBlank(savePath)) {
            return episodes;
        }
        File[] files = new File(savePath).listFiles();
        if (files == null) {
            return episodes;
        }
        Integer season = ani.getSeason();
        for (File file : files) {
            if (!file.isFile() || !FileUtils.isVideoFormat(file.getName())) {
                continue;
            }
            String fileName = file.getName();
            if (!ReUtil.contains(StringEnum.SEASON_REG, fileName)) {
                continue;
            }
            String seasonStr = ReUtil.get(StringEnum.SEASON_REG, fileName, 1);
            String episodeStr = ReUtil.get(StringEnum.SEASON_REG, fileName, 2);
            if (StrUtil.isBlank(seasonStr) || StrUtil.isBlank(episodeStr)) {
                continue;
            }
            try {
                if (season != null && season != Integer.parseInt(seasonStr)) {
                    continue;
                }
                episodes.add(Double.parseDouble(episodeStr));
            } catch (NumberFormatException ignored) {
            }
        }
        return episodes;
    }

    /**
     * 任务字幕组优先取标签，标签缺失时回落到订阅字幕组。
     */
    private static String renameSubgroup(Ani ani, TorrentsInfo torrentsInfo) {
        for (String tag : torrentsInfo.getTagList()) {
            if (StrUtil.isBlank(tag)) {
                continue;
            }
            if (TorrentsTagEnum.matches(tag)
                    || TorrentsTagEnum.COLLECTION.getValue().equals(tag)
                    || TorrentsTagEnum.RENAME.getValue().equals(tag)
                    || TorrentsTagEnum.STANDBY_RSS.getValue().equals(tag)
                    || TorrentsTagEnum.DOWNLOAD_COMPLETE.getValue().equals(tag)) {
                continue;
            }
            return tag;
        }
        String subgroup = ani.getSubgroup();
        if (MatchRuleUtil.isReverseMarker(subgroup)) {
            return "未知字幕组";
        }
        return StrUtil.blankToDefault(subgroup, "未知字幕组");
    }

    /**
     * 关闭单个文件的下载。
     */
    private static void disableFile(String hash, qBittorrentTorrentsInfo.FileEntity fileEntity) {
        if (fileEntity.getPriority() != null && fileEntity.getPriority() == 0) {
            return;
        }
        postApi("/api/v2/torrents/filePrio")
                .form("hash", hash)
                .form("id", fileEntity.getIndex())
                .form("priority", 0)
                .thenFunction(HttpResponse::isOk);
    }

    private record PackRenames(Map<String, String> renames, Set<String> disabled) {
    }

    @Override
    public Boolean addTags(TorrentsInfo torrentsInfo, String tags) {
        String hash = torrentsInfo.getHash();
        return postApi("/api/v2/torrents/addTags")
                .form("hashes", hash)
                .form("tags", tags)
                .thenFunction(res -> {
                    boolean ok = res.isOk();
                    if (!ok) {
                        log.error("qBittorrent 添加标签失败，状态码 {}", res.getStatus());
                    }
                    return ok;
                });
    }

    @Override
    public void setSavePath(TorrentsInfo torrentsInfo, String path) {
        postApi("/api/v2/torrents/setAutoManagement")
                .form("hashes", torrentsInfo.getHash())
                .form("enable", false)
                .then(HttpReq::assertStatus);
        postApi("/api/v2/torrents/setSavePath")
                .form("id", torrentsInfo.getHash())
                .form("path", path)
                .then(HttpReq::assertStatus);
    }

    /** 先让 qBittorrent 搬运种子文件，确认下载器状态与磁盘文件一致后才允许处理源目录。 */
    public void moveCompletedTorrents(String oldPath, String newPath) {
        Path source = Path.of(oldPath).toAbsolutePath().normalize();
        Path target = Path.of(newPath).toAbsolutePath().normalize();
        List<qBittorrentTorrentsInfo> torrents = new ArrayList<>();
        Set<Path> torrentFiles = new HashSet<>();
        Set<Path> filesToVerifyAtTarget = new HashSet<>();

        for (qBittorrentTorrentsInfo torrent : fetchTorrents()) {
            Path savePath = torrentPath(torrent.getSavePath());
            Path contentPath = torrentPath(torrent.getContentPath());
            boolean inSource = source.equals(savePath) || (contentPath != null && contentPath.startsWith(source));
            // 重试时，目标目录中已有的任务也可能在源目录留下同名文件。
            boolean inTarget = target.equals(savePath) && isAniRssTorrent(torrent);
            if (!inSource && !inTarget) {
                continue;
            }
            // 同目录中存在其他任务时，保留目录，避免把其文件当成附属文件搬走。
            Assert.isTrue(isAniRssTorrent(torrent) && (source.equals(savePath) || target.equals(savePath)),
                    "源目录仍有其他 qBittorrent 任务: {}", torrent.getName());
            torrents.add(torrent);

            List<qBittorrentTorrentsInfo.FileEntity> files = files(torrent, false);
            Assert.notEmpty(files, "无法确认 qBittorrent 任务文件: {}", torrent.getName());
            for (qBittorrentTorrentsInfo.FileEntity file : files) {
                String name = file.getName();
                Assert.notBlank(name, "qBittorrent 任务包含空文件路径: {}", torrent.getName());
                Path sourceFile = source.resolve(name).normalize();
                Assert.isTrue(sourceFile.startsWith(source) && !sourceFile.equals(source),
                        "qBittorrent 任务文件不在源目录下: {}", name);
                Path relative = source.relativize(sourceFile);
                torrentFiles.add(relative);
                torrentFiles.add(partialFile(relative));
                if (!Files.notExists(sourceFile, LinkOption.NOFOLLOW_LINKS)
                        || !Files.notExists(source.resolve(partialFile(relative)), LinkOption.NOFOLLOW_LINKS)) {
                    filesToVerifyAtTarget.add(relative);
                }
            }
        }

        if (torrents.isEmpty()) {
            return;
        }

        for (qBittorrentTorrentsInfo torrent : torrents) {
            // 重试时，已经排队或正在移动的任务继续由 qBittorrent 处理。
            if (torrent.getState() != TorrentsStateEnum.moving && !target.equals(torrentPath(torrent.getSavePath()))) {
                log.info("修改保存位置 {} ==> {}", torrent.getName(), newPath);
                setSavePath(torrent, newPath);
            }
        }

        // 设置保存位置的响应只确认请求已受理。跨卷复制期间源文件可能仍然存在。
        Set<String> hashes = torrents.stream().map(TorrentsInfo::getHash).collect(Collectors.toSet());
        long deadline = System.nanoTime() + TimeUnit.MINUTES.toNanos(5);
        do {
            long moved = fetchTorrents().stream()
                    .filter(torrent -> hashes.contains(torrent.getHash()))
                    .filter(torrent -> hasMovedTo(torrent, target))
                    .count();
            if (moved == hashes.size()
                    && torrentFiles.stream().allMatch(relative -> Files.notExists(source.resolve(relative), LinkOption.NOFOLLOW_LINKS))
                    && filesToVerifyAtTarget.stream().allMatch(relative ->
                    Files.exists(target.resolve(relative)) || Files.exists(target.resolve(partialFile(relative))))) {
                return;
            }
            ThreadUtil.sleep(2000);
        } while (!Thread.currentThread().isInterrupted() && System.nanoTime() < deadline);
        throw new IllegalStateException("未能确认 qBittorrent 已完成迁移，保留源目录: " + oldPath);
    }

    /** 获取启用未完成文件后缀时的文件路径。 */
    private static Path partialFile(Path path) {
        return path.resolveSibling(path.getFileName() + ".!qB");
    }

    /** 同时检查配置的保存路径和下载器报告的实际内容位置。 */
    private static boolean hasMovedTo(qBittorrentTorrentsInfo torrent, Path target) {
        Path content = torrentPath(torrent.getContentPath());
        return torrent.getState() != TorrentsStateEnum.moving && target.equals(torrentPath(torrent.getSavePath()))
                && content != null && content.startsWith(target);
    }

    /** 将下载器返回的路径转换成可比较的本地路径。没有元数据时内容路径可能为空。 */
    private static Path torrentPath(String path) {
        return StrUtil.isBlank(path) ? null : Path.of(FileUtils.getAbsolutePath(path)).normalize();
    }

    private static List<String> getPriorityKeywords(Ani ani) {
        Boolean priorityKeywordsEnable = CONFIG.getPriorityKeywordsEnable();
        Boolean customPriorityKeywordsEnable = ani.getCustomPriorityKeywordsEnable();

        if (customPriorityKeywordsEnable) {
            return ani.getCustomPriorityKeywords();
        }

        if (priorityKeywordsEnable) {
            return CONFIG.getPriorityKeywords();
        }

        return new ArrayList<>();
    }

    public static HttpRequest postApi(String path) {
        String downloadToolHost = CONFIG.getDownloadToolHost();
        HttpRequest request = HttpReq.post(downloadToolHost + path);
        return applyAuthentication(request);
    }

    public static HttpRequest getApi(String path) {
        String downloadToolHost = CONFIG.getDownloadToolHost();
        HttpRequest request = HttpReq.get(downloadToolHost + path);
        return applyAuthentication(request);
    }

    private static HttpRequest applyAuthentication(HttpRequest request) {
        if ("USER_PASSWORD".equalsIgnoreCase(CONFIG.getQbAuthType())) {
            if (StrUtil.isNotBlank(sessionCookie)) {
                request.header(Header.COOKIE, sessionCookie);
            }
            return request;
        }
        String apiKey = CONFIG.getDownloadToolPassword();
        return request.header(Header.AUTHORIZATION, "Bearer " + apiKey);
    }

}
