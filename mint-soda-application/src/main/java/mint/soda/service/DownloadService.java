package mint.soda.service;

import mint.soda.commons.FileUtils;
import mint.soda.entity.Ani;
import mint.soda.entity.Config;
import mint.soda.entity.Item;
import mint.soda.entity.StandbyRss;
import mint.soda.entity.torrent.TorrentsInfo;
import mint.soda.enums.AutoDisabledModeEnum;
import mint.soda.enums.NotificationStatusEnum;
import mint.soda.plugin.PluginHook;
import mint.soda.service.support.DownloadNotifier;
import mint.soda.service.support.DownloadPass;
import mint.soda.service.support.DownloadPathResolver;
import mint.soda.service.support.StandbyReplacement;
import mint.soda.plugin.PluginHooks;
import mint.soda.util.other.*;
import mint.soda.util.other.TorrentUtil.TorrentSnapshot;
import cn.hutool.core.date.DateField;
import cn.hutool.core.date.DateUtil;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import lombok.Synchronized;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.File;
import java.util.*;

/**
 * 下载的主要逻辑
 */
@Slf4j
@Service
public class DownloadService {
    private static final Config CONFIG = ConfigUtil.CONFIG;
    private static final Object LOCK = new Object();

    /** 只有轮次开始时已有的种子记录可用于完结兜底。 */
    private enum ItemState { RECORDED, SKIPPED, PENDING }

    /**
     * 开始一轮处理，建立本轮缓存。委托给 {@link DownloadPass}。
     */
    public static void beginPass() {
        DownloadPass.begin();
    }

    /**
     * 结束一轮处理，释放本轮缓存。
     */
    public static void endPass() {
        DownloadPass.end();
    }

    @Synchronized("LOCK")
    public void downloadAni(Ani ani) {
        // 单条刷新（如添加订阅后立即下载）没有外层轮次时，自行建立并释放本次缓存。
        boolean ownsPass = !DownloadPass.active();
        if (ownsPass) {
            beginPass();
        }
        try {
            if (ownsPass) TorrentUtil.beginPass();
            downloadAniInternal(ani);
        } finally {
            if (ownsPass) {
                TorrentUtil.endPass();
                endPass();
            }
        }
    }

    private void downloadAniInternal(Ani ani) {
        Boolean autoDisabled = Boolean.TRUE.equals(CONFIG.getAutoDisabled());
        Integer downloadCount = ObjectUtil.defaultIfNull(CONFIG.getDownloadCount(), 0);
        Integer delayedDownload = ObjectUtil.defaultIfNull(CONFIG.getDelayedDownload(), 0);

        String title = ani.getTitle();
        Integer season = ani.getSeason();
        Boolean downloadNew = Boolean.TRUE.equals(ani.getDownloadNew());
        // 导入的订阅可能没有该字段，缺省视为没有禁止下载的集数。
        Set<Double> notDownload = ani.getNotDownload() == null || ani.getNotDownload().isEmpty()
                ? Set.of() : new HashSet<>(ani.getNotDownload());

        TorrentSnapshot snapshot = TorrentUtil.currentSnapshot();
        boolean torrentListAvailable = snapshot.hasTaskEvidence();

        // 共存时同集的不同字幕组可能有不同进度，先按条目记录，再按集数统计。
        Map<Item, ItemState> states = new IdentityHashMap<>();
        AutoDisabledModeEnum autoDisabledMode = ObjectUtil.defaultIfNull(
                CONFIG.getAutoDisabledMode(), AutoDisabledModeEnum.MAIN);
        Map<Double, List<Item>> standbyItems = StandbyReplacement.enabled() ? new HashMap<>() : null;
        List<Item> items = ItemsUtil.getItems(ani, standbyItems);

        ItemsUtil.omit(ani, items);
        log.debug("{} 共 {} 个", title, items.size());
        if (items.isEmpty()) return;

        String savePath = getDownloadPath(ani);
        boolean sync = false;

        for (Item item : items) {
            String reName = item.getReName();
            File torrent = TorrentUtil.getTorrent(ani, item);
            if (torrent.exists()) {
                states.put(item, ItemState.RECORDED);
                log.debug("种子记录已存在 {}", reName);
                continue;
            }
            String hash = item.getInfoHash().trim();

            Double episode = item.getEpisode();
            // .5 集
            boolean is5 = ItemsUtil.is5(episode);

            boolean banned = !notDownload.isEmpty() && (is5
                    ? notDownload.contains(episode)
                    : ItemsUtil.episodes(item).stream().allMatch(ep -> notDownload.contains(ep.doubleValue())));
            if (banned) {
                states.put(item, ItemState.SKIPPED);
                log.debug("已被禁止下载: {}", reName);
                continue;
            }

            if (ItemsUtil.isCollection(item) && packCoverage(ani, item, snapshot, savePath).covered()) {
                log.debug("合集条目已有对应任务或文件: {}", reName);
                continue;
            }

            boolean reverseHit = MatchRuleUtil.isReverseHit(ani, item);
            // 最新集的多组和修正版可能有不同的发布日期。
            if (downloadNew && !((reverseHit || item.isRevisionV2()) && Objects.equals(episode, items.getLast().getEpisode()))) {
                Item newItem = items.getLast();

                // 日期一致也可下载, 防止字幕组同时发多集
                Date pubDate = item.getPubDate();
                Date newPubDate = newItem.getPubDate();
                if (Objects.nonNull(pubDate) && Objects.nonNull(newPubDate)) {
                    String pubDateFormat = DateUtil.format(pubDate, "yyyy-MM-dd");
                    String newPubDateFormat = DateUtil.format(newPubDate, "yyyy-MM-dd");
                    // 日期不一致则跳过
                    if (!pubDateFormat.equals(newPubDateFormat)) {
                        states.put(item, ItemState.SKIPPED);
                        continue;
                    }
                } else if (item != newItem) {
                    states.put(item, ItemState.SKIPPED);
                    continue;
                }
            }

            Date pubDate = item.getPubDate();
            if (Objects.nonNull(pubDate) && delayedDownload > 0) {
                Date now = DateUtil.offset(new Date(), DateField.MINUTE, -delayedDownload);
                if (now.getTime() < pubDate.getTime()) {
                    states.put(item, ItemState.PENDING);
                    log.info("延迟下载 {}", reName);
                    continue;
                }
            }

            // 已经下载过
            if (snapshot.containsHash(hash)
                    || (StrUtil.isNotBlank(item.getDownloadHash()) && snapshot.containsHash(item.getDownloadHash()))) {
                log.info("已有下载任务 hash:{} name:{}", hash, reName);
                continue;
            }

            // 未开启rename不进行检测
            if (itemDownloaded(ani, item, savePath, snapshot.named(reName))) {
                TorrentUtil.saveTorrent(ani, item);
                log.info("已有同名任务或本地文件 {}", reName);
                continue;
            }

            // 名额不足或仍需等待备用任务时，旧文件不能让未提交的主条目提前完结。
            states.put(item, ItemState.PENDING);
            if (downloadCount > 0 && snapshot.unfinished() >= downloadCount) {
                log.debug("达到同时下载数量限制 {}", downloadCount);
                continue;
            }

            if (!AniUtil.contains(ani)) return;
            List<Item> backups = standbyItems == null ? List.of() : standbyItems.getOrDefault(episode, List.of());
            if (!download(ani, item, savePath, null, backups)) continue;
            sync = true;
            snapshot.recordSubmission(hash, item.getDownloadHash());
        }

        if (sync) {
            int currentEpisodeNumber = ItemsUtil.currentEpisodeNumber(ani, items);
            // 更新当前集数
            ani.setCurrentEpisodeNumber(currentEpisodeNumber);
            // 更新下载时间
            ani.setLastDownloadTime(System.currentTimeMillis());
            AniUtil.sync();
        }

        if (!autoDisabled) {
            return;
        }
        int totalEpisodeNumber = ani.getTotalEpisodeNumber();
        if (totalEpisodeNumber < 1) {
            return;
        }
        // 任务列表为空时无法区分“任务已完成并被删除”和“下载器请求失败”，此时不做兜底判定。
        Completion completion = downloadedEpisodes(ani, items, savePath, snapshot,
                states, torrentListAvailable && snapshot.hasTaskEvidence());
        if (isCompleted(ani, items, completion, autoDisabledMode, totalEpisodeNumber)) {
            log.info("{} 第 {} 季 共 {} 集 已全部下载完成, 自动停止订阅", title, season, totalEpisodeNumber);
            Ani summary = NotificationStatusUtil.summary(ani, items);
            NotificationUtil.send(CONFIG, summary,
                    NotificationStatusUtil.text(NotificationStatusEnum.COMPLETED, summary, title, ""),
                    NotificationStatusEnum.COMPLETED);
            ani.setEnable(false);
            AniUtil.sync();
            mint.soda.plugin.PluginHooks.fire(mint.soda.plugin.PluginManager.SubscriptionEvent.COMPLETED, ani);
        }
    }

    /**
     * 统计每条 RSS 已发布的集数；同一集出现在多条 RSS 时，合并条目会为这些 RSS 同时记入。
     */
    private static Map<String, Set<Integer>> publishedEpisodes(List<Item> items) {
        Map<String, Set<Integer>> published = new LinkedHashMap<>();
        for (Item item : items) {
            // x.5 集不计入总集数，与下载计数的既有口径一致。
            if (ItemsUtil.is5(item)) {
                continue;
            }
            for (Integer episode : ItemsUtil.episodes(item)) {
                for (String source : Optional.ofNullable(item.getRssSources()).orElseGet(List::of)) {
                    if (StrUtil.isBlank(source)) {
                        continue;
                    }
                    published.computeIfAbsent(source, key -> new HashSet<>()).add(episode);
                }
            }
        }
        return published;
    }

    private record Completion(Set<Integer> episodes, Set<String> pendingSources) {}

    /**
     * 统计真正完成下载的集数。
     * <p>
     * 只有下载器中的任务已完成、本地文件已存在，或按规则主动跳过（禁止下载、只下载最新集）
     * 才算完成；本轮刚提交、仍在排队或下载中的任务不计入，因此满集但最后一集未下载完时
     * 不会提前禁用订阅。任务在下载器中被自动删除（做种完毕或清理）时，以本地视频文件兜底；
     * 仅当任务列表确实拿到了其它任务、确信是“任务已被删除”时才用种子记录兜底，避免把
     * “下载器请求失败查不到”误判成“已下载”。
     */
    private static Completion downloadedEpisodes(Ani ani, List<Item> items, String savePath,
                                                   TorrentSnapshot snapshot, Map<Item, ItemState> states,
                                                   boolean torrentListAvailable) {
        Set<Integer> downloaded = new HashSet<>();
        Set<String> pendingSources = new HashSet<>();
        for (Item item : items) {
            if (ItemsUtil.is5(item)) continue;
            ItemState state = states.get(item);
            boolean pending = state == ItemState.PENDING || snapshot.wasSubmitted(item.getInfoHash().trim());
            boolean done = state == ItemState.SKIPPED || (!pending && itemCompleted(ani, item, savePath,
                    snapshot, torrentListAvailable && state == ItemState.RECORDED));
            if (done) {
                downloaded.addAll(ItemsUtil.episodes(item));
            } else if (pending || Boolean.TRUE.equals(CONFIG.getCoexist())) {
                // 只阻止未完成条目所属的来源，避免备用组阻塞只要求主源完结的订阅。
                pendingSources.addAll(item.getRssSources());
            }
        }
        return new Completion(downloaded, pendingSources);
    }

    private static boolean itemCompleted(Ani ani, Item item, String savePath, TorrentSnapshot snapshot,
                                         boolean recorded) {
        String hash = StrUtil.blankToDefault(item.getDownloadHash(), item.getInfoHash()).trim();
        if (snapshot.wasSubmitted(hash)) return false;
        TorrentsInfo task = snapshot.byHash(hash);
        if (task != null) {
            return savePath.equals(task.getSavePath()) && task.finished();
        }
        List<TorrentsInfo> named = snapshot.named(item.getReName());
        if (!named.isEmpty()) {
            // 同名任务不能跨目录确认。若目录内有多个同名任务，必须用组标签唯一定位。
            TorrentsInfo only = null;
            TorrentsInfo tagged = null;
            int matches = 0;
            for (TorrentsInfo candidate : named) {
                if (!savePath.equals(candidate.getSavePath())) continue;
                matches++;
                only = candidate;
                if (candidate.getTagList().contains(item.getSubgroup())) {
                    if (tagged != null) return false;
                    tagged = candidate;
                }
            }
            boolean requireGroup = Boolean.TRUE.equals(CONFIG.getCoexist()) && MatchRuleUtil.isReverseHit(ani, item);
            task = matches == 1 && !requireGroup ? only : tagged;
            return task != null && !snapshot.wasSubmitted(task.getHash()) && task.finished();
        }

        if (ItemsUtil.isCollection(item)) {
            Coverage coverage = packCoverage(ani, item, snapshot, savePath);
            return !coverage.pending() && (coverage.covered() || recorded);
        }
        if (recorded) return true;
        if (Boolean.TRUE.equals(ani.getOva()) && !localCheckEnabled()) return false;
        return localItemExists(ani, item, savePath);
    }

    /**
     * 下载目录中是否存在该集的视频文件，按 SxxExx 编号匹配。
     */
    private static boolean localVideoExists(Ani ani, Item item, Map<Double, List<String>> files, double episode) {
        List<String> names = files.get(episode);
        if (names == null) return false;
        for (String name : names) {
            if (sameReleaseGroup(ani, item, name)) return true;
        }
        return false;
    }

    /** 共存模式下，只有模板能区分字幕组时才按组检查本地文件，避免同名覆盖。 */
    private static boolean sameReleaseGroup(Ani ani, Item item, String filename) {
        if (item.isRevisionV2() && !RenameUtil.isV2Release(filename)) return false;
        if (!MatchRuleUtil.isReverseHit(ani, item)) return true;
        if (!Boolean.TRUE.equals(CONFIG.getCoexist())
                || !RenameUtil.getRenameTemplate(ani).contains("${subgroup}")) return true;
        String group = item.getSubgroup();
        if (StrUtil.isBlank(group)) return true;
        String token = StrUtil.contains(item.getReName(), "[" + group + "]") ? "[" + group + "]" : group;
        return StrUtil.containsIgnoreCase(filename, token);
    }

    private record Coverage(boolean covered, boolean pending) {}

    /** 在途单集能防止重复提交合集，但不能算作已完成。仅为没有任务的集数读取本地目录。 */
    private static Coverage packCoverage(Ani ani, Item item, TorrentSnapshot snapshot, String savePath) {
        Set<Double> covered = new HashSet<>();
        boolean pending = false;
        for (TorrentsInfo task : snapshot.atPath(savePath)) {
            String name = task.getName();
            if (StrUtil.isBlank(name) || !sameReleaseGroup(ani, item, name)) continue;
            Double episode = DownloadPass.parseSeasonEpisode(ani.getSeason(), name);
            if (episode != null && episode >= item.getEpisode() && episode <= item.getEpisodeEnd()) {
                covered.add(episode);
                if (!task.finished() || snapshot.wasSubmitted(task.getHash())) pending = true;
            }
        }
        Map<Double, List<String>> localFiles = null;
        for (Double episode : ItemsUtil.episodeValues(item)) {
            if (covered.contains(episode)) continue;
            if (localFiles == null) localFiles = DownloadPass.episodeFiles(savePath, ani.getSeason());
            if (!localVideoExists(ani, item, localFiles, episode)) return new Coverage(false, pending);
        }
        return new Coverage(true, pending);
    }

    /**
     * 按配置的优先级判断订阅是否完结。
     * <p>
     * 主 RSS 始终参与判断；启用备用 RSS 时，每条备用 RSS 也各自统计。一条 RSS 完结指它已发布满
     * Bangumi 总集数，且这些集都已完成下载（含本地已有与主动跳过），仅发布或刚提交不算完成。
     */
    private static boolean isCompleted(Ani ani, List<Item> items, Completion completion,
                                       AutoDisabledModeEnum mode, int totalEpisodeNumber) {
        Map<String, Set<Integer>> published = publishedEpisodes(items);
        List<String> sources = new ArrayList<>();
        sources.add(StrUtil.nullToEmpty(ani.getUrl()));
        if (Boolean.TRUE.equals(CONFIG.getStandbyRss())) {
            Optional.ofNullable(ani.getStandbyRssList()).orElseGet(List::of)
                    .stream()
                    .map(StandbyRss::getUrl)
                    .map(StrUtil::nullToEmpty)
                    .forEach(sources::add);
        }
        List<String> active = sources.stream().filter(StrUtil::isNotBlank).distinct().toList();
        if (active.isEmpty()) {
            // 没有可判定的 RSS 时沿用主 RSS 口径，配合发布集数统计仍可覆盖手动填写的订阅。
            return rssCompleted(published, completion, StrUtil.nullToEmpty(ani.getUrl()), totalEpisodeNumber);
        }
        if (mode == AutoDisabledModeEnum.ANY) {
            return active.stream().anyMatch(source -> rssCompleted(published, completion, source, totalEpisodeNumber));
        }
        if (mode == AutoDisabledModeEnum.ALL) {
            return active.stream().allMatch(source -> rssCompleted(published, completion, source, totalEpisodeNumber));
        }
        return rssCompleted(published, completion, StrUtil.nullToEmpty(ani.getUrl()), totalEpisodeNumber);
    }

    private static boolean rssCompleted(Map<String, Set<Integer>> published, Completion completion,
                                        String source, int totalEpisodeNumber) {
        Set<Integer> episodes = published.get(source);
        return episodes != null
                && episodes.size() >= totalEpisodeNumber
                && !completion.pendingSources().contains(source)
                && completion.episodes().containsAll(episodes);
    }

    /**
     * 下载
     *
     * @param subscription 订阅
     * @param item        资源项
     * @param savePath    保存位置
     * @param torrentFile 种子文件
     * @return 下载器已确认添加时返回 true
     */
    public boolean download(Ani subscription, Item item, String savePath, File torrentFile) {
        return download(subscription, item, savePath, Objects.requireNonNull(torrentFile), List.of());
    }

    private boolean download(Ani subscription, Item item, String savePath, File torrentFile,
                             List<Item> backups) {
        Ani ani = ObjectUtil.clone(subscription);

        String name = item.getReName();
        String subgroup = item.getSubgroup();
        if (MatchRuleUtil.isReverseMarker(subgroup)) {
            // 反匹配标记不是实际字幕组，不使用历史记录给普通条目补组。
            subgroup = MatchRuleUtil.isReverseHit(ani, item) ? item.getReverseMatchSubgroups().getFirst() : "";
        }
        subgroup = StrUtil.blankToDefault(subgroup, "未知字幕组");
        ani.setSubgroup(subgroup);

        if (torrentFile != null && !torrentFile.exists()) {
            log.error("种子下载出现问题 {} {}", name, torrentFile);
            return false;
        }
        savePath = FileUtils.getAbsolutePath(savePath);

        // 插件可在提交下载器之前调整保存位置、名称，或直接取消本次下载。
        PluginHook.InterceptResult intercept = PluginHooks.intercept(ani, item, savePath, name);
        if (!intercept.allowed()) {
            log.info("插件取消下载 {}", name);
            return false;
        }
        String targetPath = FileUtils.getAbsolutePath(intercept.savePath());
        StandbyReplacement replacement = StandbyReplacement.NONE;
        if (torrentFile == null && savePath.equals(targetPath) && name.equals(intercept.name())) {
            replacement = StandbyReplacement.prepare(subscription, item, savePath, TorrentUtil.currentSnapshot(), backups);
            if (!replacement.ready()) {
                log.debug("等待备用 RSS 任务重命名或做种完成 {}", name);
                return false;
            }
        }
        item.setReName(intercept.name());
        if (torrentFile != null) {
            return submit(subscription, ani, item, targetPath, torrentFile, replacement);
        }
        File saved = TorrentUtil.saveTorrent(subscription, item);
        if (!saved.exists()) return false;
        boolean confirmed = false;
        try {
            if (!AniUtil.contains(subscription)) return false;
            confirmed = submit(subscription, ani, item, targetPath, saved, replacement);
            return confirmed;
        } finally {
            // 仅清理本轮写入且尚未确认的种子，失败后允许下一轮重试。
            if (!confirmed) FileUtil.del(saved);
        }
    }

    private boolean submit(Ani subscription, Ani ani, Item item, String savePath, File torrentFile,
                           StandbyReplacement replacement) {
        String name = item.getReName();
        String subgroup = ani.getSubgroup();
        boolean master = Boolean.TRUE.equals(item.getMaster());
        log.info("添加下载 {}", name);
        // 事件文案由设置中的状态模板决定，未自定义时使用默认文案。
        Ani notification = MatchRuleUtil.isReverseEnabled(subscription)
                ? NotificationStatusUtil.withSubgroup(subscription, subgroup) : ani;
        String text = NotificationStatusUtil.text(NotificationStatusEnum.DOWNLOAD_START, notification,
                name, master ? "" : "备用RSS");
        NotificationUtil.send(CONFIG, notification, text, NotificationStatusEnum.DOWNLOAD_START);

        Integer downloadRetry = CONFIG.getDownloadRetry();
        for (int i = 1; i <= downloadRetry; i++) {
            boolean added = false;
            try {
                added = TorrentUtil.download(ani, item, savePath, torrentFile);
            } catch (Exception e) {
                log.error("下载器添加任务失败 {}", e.getClass().getSimpleName());
            }
            if (added) {
                // 下载器已确认，记录或插件回调失败也不能重复提交。
                try {
                    replacement.cleanup(item);
                } catch (Exception e) {
                    log.warn("主任务已添加，清理备用 RSS 失败 {}", e.getClass().getSimpleName());
                }
                try {
                    MatchRuleUtil.rememberDownload(subscription, item, subgroup);
                    PluginHooks.downloadEvent(PluginHook.DownloadEvent.ADDED, ani,
                            PluginHooks.downloadSnapshot(ani,
                                    FileUtil.mainName(torrentFile).trim().toLowerCase(Locale.ROOT),
                                    item.getReName(), item.getTitle(), item.getSubgroup(),
                                    item.getEpisode(), savePath, List.of(item.getSubgroup()),
                                    item.getLength()));
                } catch (Exception e) {
                    log.warn("下载已添加，处理下载记录或事件失败 {}", e.getClass().getSimpleName());
                }
                return true;
            }
            log.error("{} 下载失败将进行重试, 当前重试次数为{}次", name, i);
        }

        log.error("{} 添加失败，疑似为坏种", name);
        NotificationUtil.send(CONFIG, notification,
                NotificationStatusUtil.text(NotificationStatusEnum.ERROR, notification, name, ""),
                NotificationStatusEnum.ERROR);
        PluginHooks.downloadEvent(PluginHook.DownloadEvent.FAILED, ani,
                PluginHooks.downloadSnapshot(ani,
                        FileUtil.mainName(torrentFile).trim().toLowerCase(Locale.ROOT),
                        name, item.getTitle(), item.getSubgroup(), item.getEpisode(),
                        savePath, List.of(item.getSubgroup()), item.getLength()));
        return false;
    }

    /**
     * 下载完成通知。收尾逻辑见 {@link DownloadNotifier}。
     *
     * @param torrentsInfo 种子信息
     */
    public void notification(TorrentsInfo torrentsInfo) {
        DownloadNotifier.completed(torrentsInfo, this::findAniByDownloadPath);
    }

    /**
     * 获取下载位置。模板解析已抽到 {@link DownloadPathResolver}，此处保留原有入口。
     *
     * @param ani 订阅
     * @return 下载位置
     */
    public String getDownloadPath(Ani ani) {
        return DownloadPathResolver.resolve(ani);
    }

    /**
     * 使用指定模板获取下载位置，不修改订阅本身。
     *
     * @param ani                  订阅
     * @param downloadPathTemplate 下载位置模板
     * @return 下载位置
     */
    public String getDownloadPath(Ani ani, String downloadPathTemplate) {
        return DownloadPathResolver.resolve(ani, downloadPathTemplate);
    }

    /**
     * 使用指定配置获取下载位置。
     *
     * @param ani    订阅
     * @param config 配置
     * @return 下载位置
     */
    public String getDownloadPath(Ani ani, Config config) {
        return DownloadPathResolver.resolve(ani, config);
    }

    /**
     * 判断是否已经下载过
     *
     * @param ani          订阅
     * @param item         资源项
     * @param downloadList 下载列表
     * @return 是否已下载
     */
    public Boolean itemDownloaded(Ani ani, Item item, Boolean downloadList) {
        return itemDownloaded(ani, item, getDownloadPath(ani), downloadList
                ? TorrentUtil.findTorrentsInfosByAni(ani)
                : List.of());
    }

    private static boolean localCheckEnabled() {
        return Boolean.TRUE.equals(CONFIG.getRename()) && Boolean.TRUE.equals(CONFIG.getFileExist())
                && StrUtil.isNotBlank(CONFIG.getDownloadPathTemplate());
    }

    boolean itemDownloaded(Ani ani, Item item, String downloadPath, List<TorrentsInfo> candidates) {
        if (!localCheckEnabled()) return false;
        for (TorrentsInfo task : candidates) {
            if (downloadPath.equals(task.getSavePath()) && item.getReName().equalsIgnoreCase(task.getName())) return true;
        }
        return localItemExists(ani, item, downloadPath);
    }

    private static boolean localItemExists(Ani ani, Item item, String downloadPath) {
        if (Boolean.TRUE.equals(ani.getOva())) {
            return DownloadPass.listFiles(downloadPath).stream().anyMatch(file -> FileUtils.isVideoFormat(file.getName())
                    && sameReleaseGroup(ani, item, file.getName()));
        }
        Map<Double, List<String>> localFiles = DownloadPass.episodeFiles(downloadPath, ani.getSeason());
        if (!ItemsUtil.isCollection(item)) return localVideoExists(ani, item, localFiles, item.getEpisode());
        return ItemsUtil.episodeValues(item).stream().allMatch(episode -> localVideoExists(ani, item, localFiles, episode));
    }

    /**
     * 根据任务反查订阅
     *
     * @param torrentsInfo 种子信息
     * @return 订阅
     */
    public Optional<Ani> findAniByDownloadPath(TorrentsInfo torrentsInfo) {
        String downloadDir = torrentsInfo.getSavePath();
        return AniUtil.ANI_LIST
                .stream()
                .filter(ani -> {
                    String path = getDownloadPath(ani);
                    return path.equals(downloadDir);
                })
                .map(ObjectUtil::clone)
                .findFirst();
    }

}
