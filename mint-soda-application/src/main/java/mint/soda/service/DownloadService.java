package mint.soda.service;

import mint.soda.commons.ExceptionUtils;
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
import mint.soda.plugin.PluginHooks;
import mint.soda.enums.StringEnum;
import mint.soda.enums.TorrentsStateEnum;
import mint.soda.enums.TorrentsTagEnum;
import mint.soda.util.other.*;
import cn.hutool.core.date.DateField;
import cn.hutool.core.date.DateUtil;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.lang.Opt;
import cn.hutool.core.text.StrFormatter;
import cn.hutool.core.thread.ThreadUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.ReUtil;
import cn.hutool.core.util.StrUtil;
import jakarta.annotation.Resource;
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

    /**
     * 下载动漫
     *
     * @param ani 订阅
     */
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
            downloadAniInternal(ani);
        } finally {
            if (ownsPass) {
                endPass();
            }
        }
    }

    private void downloadAniInternal(Ani ani) {
        Boolean delete = Boolean.TRUE.equals(CONFIG.getDelete());
        Boolean autoDisabled = Boolean.TRUE.equals(CONFIG.getAutoDisabled());
        Integer downloadCount = ObjectUtil.defaultIfNull(CONFIG.getDownloadCount(), 0);
        Integer delayedDownload = ObjectUtil.defaultIfNull(CONFIG.getDelayedDownload(), 0);
        Boolean deleteStandbyRSSOnly = CONFIG.getDeleteStandbyRSSOnly();

        String title = ani.getTitle();
        Integer season = ani.getSeason();
        Boolean downloadNew = Boolean.TRUE.equals(ani.getDownloadNew());
        // 导入的订阅可能没有该字段，缺省视为没有禁止下载的集数。
        List<Double> notDownload = ObjectUtil.defaultIfNull(ani.getNotDownload(), List.of());

        List<TorrentsInfo> torrentsInfos = TorrentUtil.getTorrentsInfos();

        // 共存时同集的不同字幕组可能有不同进度，先按条目记录，再按集数统计。
        Set<Item> settledItems = Collections.newSetFromMap(new IdentityHashMap<>());
        // 本轮刚提交的集：即使任务列表暂时查不到，也不能当成已下载完成。
        Set<Item> submittedItems = Collections.newSetFromMap(new IdentityHashMap<>());
        AutoDisabledModeEnum autoDisabledMode = ObjectUtil.defaultIfNull(
                CONFIG.getAutoDisabledMode(), AutoDisabledModeEnum.MAIN);
        List<Item> items = ItemsUtil.getItems(ani);

        ItemsUtil.omit(ani, items);
        log.debug("{} 共 {} 个", title, items.size());

        // 统计正在下载任务数量 计算同时下载数量限制
        long count = torrentsInfos
                .stream()
                .filter(it -> {
                    // 未下载完成
                    return !it.finished();
                })
                .count();

        String savePath = getDownloadPath(ani);

        // 实时保存文件
        boolean sync = false;

        // 同一订阅的任务只取一次，后续按名称/hash 匹配都在本地集合中完成。
        List<TorrentsInfo> aniTorrents = new ArrayList<>(
                TorrentUtil.findTorrentsInfosByAni(ani, torrentsInfos));
        Set<String> torrentHashes = new HashSet<>();
        for (TorrentsInfo torrentsInfo : torrentsInfos) {
            torrentHashes.add(StrUtil.nullToEmpty(torrentsInfo.getHash()).toLowerCase());
        }

        for (Item item : items) {
            if (!PluginHooks.accepts(ani, item)) {
                log.debug("插件已过滤 {}", item.getReName());
                continue;
            }
            String reName = item.getReName();
            File torrent = TorrentUtil.getTorrent(ani, item);
            boolean master = Boolean.TRUE.equals(item.getMaster());
            String hash = FileUtil.mainName(torrent)
                    .trim().toLowerCase();

            Double episode = item.getEpisode();
            // .5 集
            boolean is5 = ItemsUtil.is5(episode);
            // 合集条目覆盖的全部集数
            List<Integer> itemEpisodes = ItemsUtil.episodes(item);

            // 已经下载过
            if (torrent.exists()) {
                log.debug("种子记录已存在 {}", reName);
                continue;
            }

            if (ItemsUtil.isCollection(item) && packDownloaded(ani, item, aniTorrents, savePath)) {
                settledItems.add(item);
                log.debug("合集条目已全部下载: {}", reName);
                continue;
            }

            boolean banned = is5
                    ? notDownload.contains(episode)
                    : !itemEpisodes.isEmpty()
                    && itemEpisodes.stream().allMatch(ep -> notDownload.contains(ep.doubleValue()));
            if (banned) {
                if (!is5) {
                    settledItems.add(item);
                }
                log.debug("已被禁止下载: {}", reName);
                continue;
            }

            boolean reverseHit = MatchRuleUtil.isReverseHit(ani, item);
            // 只有反匹配同集多组才允许不同发布日期的最新集同时入选。
            if (downloadNew && !(reverseHit && Objects.equals(episode, items.getLast().getEpisode()))) {
                Item newItem = items.getLast();

                // 日期一致也可下载, 防止字幕组同时发多集
                Date pubDate = item.getPubDate();
                Date newPubDate = newItem.getPubDate();
                if (Objects.nonNull(pubDate) && Objects.nonNull(newPubDate)) {
                    String pubDateFormat = DateUtil.format(pubDate, "yyyy-MM-dd");
                    String newPubDateFormat = DateUtil.format(newPubDate, "yyyy-MM-dd");
                    // 日期不一致则跳过
                    if (!pubDateFormat.equals(newPubDateFormat)) {
                        if (!is5) {
                            settledItems.add(item);
                        }
                        continue;
                    }
                } else if (item != newItem) {
                    if (!is5) {
                        settledItems.add(item);
                    }
                    continue;
                }
            }

            Date pubDate = item.getPubDate();
            if (Objects.nonNull(pubDate) && delayedDownload > 0) {
                Date now = DateUtil.offset(new Date(), DateField.MINUTE, -delayedDownload);
                if (now.getTime() < pubDate.getTime()) {
                    log.info("延迟下载 {}", reName);
                    continue;
                }
            }

            // 仅在主RSS更新后删除备用RSS
            if (delete && master && deleteStandbyRSSOnly
                    && !(reverseHit && (item.isReverseV2() || Boolean.TRUE.equals(CONFIG.getCoexist())))) {
                TorrentsInfo standbyRSS = aniTorrents
                        .stream()
                        .filter(torrentsInfo -> {
                            if (!torrentsInfo.getSavePath().equals(savePath)) {
                                return false;
                            }
                            if (!ReUtil.contains(StringEnum.SEASON_REG, torrentsInfo.getName())) {
                                return false;
                            }
                            String s = ReUtil.get(StringEnum.SEASON_REG, torrentsInfo.getName(), 0);
                            if (!s.equals(ReUtil.get(StringEnum.SEASON_REG, reName, 0))) {
                                return false;
                            }
                            List<String> tags = torrentsInfo.getTagList();
                            // 包含 备用RSS 标签或者 无主RSS字幕组信息
                            return tags.contains(TorrentsTagEnum.STANDBY_RSS.getValue()) ||
                                    (!reverseHit && !tags.contains(ani.getSubgroup()));
                        })
                        .findFirst()
                        .orElse(null);

                if (Objects.nonNull(standbyRSS)) {
                    List<String> tags = standbyRSS.getTagList();
                    if (!tags.contains(TorrentsTagEnum.RENAME.getValue())) {
                        // 未完成重命名
                        continue;
                    }
                    if (!TorrentUtil.delete(standbyRSS)) {
                        log.debug("备用RSS可能还未做种完成 {}", standbyRSS.getName());
                        // 删除失败或者不允许删除
                        continue;
                    }
                    torrentsInfos.remove(standbyRSS);
                    // 同步移除，避免同一订阅的后续条目再次命中已删除的任务。
                    aniTorrents.remove(standbyRSS);
                    torrentHashes.remove(StrUtil.nullToEmpty(standbyRSS.getHash()).toLowerCase());
                }
            }

            // 已经下载过
            if (torrentHashes.contains(hash)) {
                log.info("已有下载任务 hash:{} name:{}", hash, reName);
                continue;
            }

            // 未开启rename不进行检测
            if (itemDownloaded(ani, item, aniTorrents)) {
                log.info("本地文件已存在 {}", reName);
                if (!is5) {
                    settledItems.add(item);
                }
                continue;
            }

            // 同时下载数量限制
            if (downloadCount > 0) {
                if (count >= downloadCount) {
                    log.debug("达到同时下载数量限制 {}", downloadCount);
                    continue;
                }
            }

            File saveTorrent = TorrentUtil.saveTorrent(ani, item);

            if (!saveTorrent.exists()) {
                // 种子下载失败
                continue;
            }

            deleteStandbyRss(ani, item, aniTorrents, torrentHashes);

            if (!AniUtil.contains(ani)) {
                return;
            }

            sync = true;

            download(ani, item, savePath, saveTorrent);
            torrentHashes.add(hash);
            if (!is5) {
                submittedItems.add(item);
            }
            count++;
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
        boolean torrentListAvailable = !torrentsInfos.isEmpty();
        Completion completion = downloadedEpisodes(ani, items, aniTorrents, torrentsInfos,
                settledItems, submittedItems, torrentListAvailable);
        if (isCompleted(ani, items, completion, autoDisabledMode, totalEpisodeNumber)) {
            log.info("{} 第 {} 季 共 {} 集 已全部下载完成, 自动停止订阅", title, season, totalEpisodeNumber);
            NotificationUtil.send(CONFIG, ani,
                    NotificationStatusUtil.text(NotificationStatusEnum.COMPLETED, ani, title, ""),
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
    private static Completion downloadedEpisodes(Ani ani, List<Item> items, List<TorrentsInfo> aniTorrents,
                                                   List<TorrentsInfo> allTorrents,
                                                   Set<Item> settledItems, Set<Item> submittedItems,
                                                   boolean torrentListAvailable) {
        // 只用该订阅自己的任务，避免不同订阅同名条目互相误判。
        Map<String, TorrentsInfo> byHash = new HashMap<>();
        Map<String, TorrentsInfo> byName = new HashMap<>();
        for (TorrentsInfo info : aniTorrents) {
            Optional.ofNullable(info.getHash())
                    .filter(StrUtil::isNotBlank)
                    .ifPresent(hash -> byHash.putIfAbsent(hash.toLowerCase(), info));
            Optional.ofNullable(info.getName())
                    .filter(StrUtil::isNotBlank)
                    .ifPresent(name -> byName.putIfAbsent(name.toLowerCase(), info));
        }
        // 任务仍在下载器中、只是保存位置与订阅当前路径不一致时，不能当成“已被删除”。
        Set<String> globalKeys = new HashSet<>();
        for (TorrentsInfo info : allTorrents) {
            Optional.ofNullable(info.getHash())
                    .filter(StrUtil::isNotBlank)
                    .ifPresent(hash -> globalKeys.add("h:" + hash.toLowerCase()));
            Optional.ofNullable(info.getName())
                    .filter(StrUtil::isNotBlank)
                    .ifPresent(name -> globalKeys.add("n:" + name.toLowerCase()));
        }

        // 下载目录只列一次，任务被删除时用实际文件确认该集确实已下载。
        List<File> localFiles = Boolean.FALSE.equals(ani.getOva())
                ? DownloadPass.listFiles(DownloadPathResolver.resolve(ani))
                : List.of();

        // 普通订阅沿用按集数统计；仅反匹配共存条目需要逐个字幕组核对进度。
        Set<Integer> downloaded = new HashSet<>();
        Set<Integer> submittedEpisodes = new HashSet<>();
        for (Item settled : settledItems) downloaded.addAll(ItemsUtil.episodes(settled));
        for (Item submitted : submittedItems) submittedEpisodes.addAll(ItemsUtil.episodes(submitted));
        Set<String> pendingSources = new HashSet<>();
        for (Item item : items) {
            if (ItemsUtil.is5(item)) {
                continue;
            }
            List<Integer> itemEpisodes = ItemsUtil.episodes(item);
            if (itemEpisodes.isEmpty()) continue;
            boolean separateGroups = Boolean.TRUE.equals(CONFIG.getCoexist()) && MatchRuleUtil.isReverseHit(ani, item);
            if (separateGroups ? settledItems.contains(item) : downloaded.containsAll(itemEpisodes)) continue;
            boolean submitted = separateGroups ? submittedItems.contains(item) : submittedEpisodes.contains(itemEpisodes.getFirst());
            File torrent = TorrentUtil.getTorrent(ani, item);
            String hash = FileUtil.mainName(torrent).trim().toLowerCase();
            TorrentsInfo info = byHash.get(StrUtil.nullToEmpty(item.getInfoHash()).toLowerCase());
            if (info == null) {
                info = byHash.get(hash);
            }
            if (info == null) {
                info = byName.get(StrUtil.nullToEmpty(item.getReName()).toLowerCase());
            }
            boolean stillInDownloader = globalKeys.contains("h:" + hash)
                    || globalKeys.contains("n:" + StrUtil.nullToEmpty(item.getReName()).toLowerCase());
            boolean done;
            if (info != null) {
                // 任务仍在下载器中时以实际状态为准，排队与下载中都视为未完成。
                done = Boolean.TRUE.equals(info.finished());
            } else if (submitted || stillInDownloader) {
                // 本轮刚提交或任务仍在下载器中，只是暂时没匹配到，不能据此判定完成。
                done = false;
            } else {
                // 任务已被自动删除：本地文件存在即视为已下载，其次才用种子记录兜底。
                // 合集以任一集数的本地文件确认任务确实完成过下载。
                done = itemEpisodes.stream().anyMatch(ep -> localVideoExists(ani, item, localFiles, ep))
                        || (torrentListAvailable && torrent.exists());
            }
            if (done) {
                downloaded.addAll(itemEpisodes);
            } else if (separateGroups) {
                // 同源其他组尚未完成时不能提前停订，也不能阻塞只要求主源完结的订阅。
                pendingSources.addAll(item.getRssSources());
            }
        }
        return new Completion(downloaded, pendingSources);
    }

    /**
     * 下载目录中是否存在该集的视频文件，按 SxxExx 编号匹配。
     */
    private static boolean localVideoExists(Ani ani, Item item, List<File> files, int episode) {
        if (files.isEmpty()) {
            return false;
        }
        return files.stream()
                .filter(file -> FileUtils.isVideoFormat(file.getName()))
                .filter(file -> sameReleaseGroup(ani, item, file.getName()))
                .map(file -> parseSeasonEpisode(ani.getSeason(), file.getName()))
                .anyMatch(episodeValue -> episodeValue != null && episodeValue == episode);
    }

    /**
     * 从文件名中解析指定季的集数，季不一致或无法解析时返回 null。
     */
    private static Double parseSeasonEpisode(Integer season, String fileName) {
        if (!ReUtil.contains(StringEnum.SEASON_REG, fileName)) {
            return null;
        }
        String seasonStr = ReUtil.get(StringEnum.SEASON_REG, fileName, 1);
        String episodeStr = ReUtil.get(StringEnum.SEASON_REG, fileName, 2);
        if (StrUtil.isBlank(seasonStr) || StrUtil.isBlank(episodeStr)) {
            return null;
        }
        try {
            if (season != null && season != Integer.parseInt(seasonStr)) {
                return null;
            }
            return Double.parseDouble(episodeStr);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * 已下载到本地目录的集数集合。
     */
    private static Set<Double> localEpisodes(Ani ani, Item item, List<File> files) {
        Set<Double> episodes = new HashSet<>();
        for (File file : files) {
            if (!FileUtils.isVideoFormat(file.getName())) {
                continue;
            }
            if (!sameReleaseGroup(ani, item, file.getName())) continue;
            Double episode = parseSeasonEpisode(ani.getSeason(), file.getName());
            if (episode != null) {
                episodes.add(episode);
            }
        }
        return episodes;
    }

    /** 共存模式下，只有模板能区分字幕组时才按组检查本地文件，避免同名覆盖。 */
    private static boolean sameReleaseGroup(Ani ani, Item item, String filename) {
        if (!MatchRuleUtil.isReverseHit(ani, item)) return true;
        if (item.isReverseV2() && !RenameUtil.isV2Release(filename)) return false;
        if (!Boolean.TRUE.equals(CONFIG.getCoexist())
                || !RenameUtil.getRenameTemplate(ani).contains("${subgroup}")) return true;
        String group = item.getSubgroup();
        if (StrUtil.isBlank(group)) return true;
        String token = StrUtil.contains(item.getReName(), "[" + group + "]") ? "[" + group + "]" : group;
        return StrUtil.containsIgnoreCase(filename, token);
    }

    /**
     * 合集条目的全部集数是否已存在于本地目录或本订阅的下载任务中。
     * 已经单集下载过的合集不再重复提交，避免整季合集重复下载。
     */
    private boolean packDownloaded(Ani ani, Item item, List<TorrentsInfo> aniTorrents, String savePath) {
        Set<Double> covered = localEpisodes(ani, item, DownloadPass.listFiles(savePath));
        for (TorrentsInfo torrentsInfo : aniTorrents) {
            String name = torrentsInfo.getName();
            if (StrUtil.isBlank(name) || !sameReleaseGroup(ani, item, name)) {
                continue;
            }
            Double episode = parseSeasonEpisode(ani.getSeason(), name);
            if (episode != null) {
                covered.add(episode);
            }
        }
        return covered.containsAll(ItemsUtil.episodeValues(item));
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
     * 删除备用rss
     *
     * @param ani           订阅
     * @param item          资源项
     * @param torrentsInfos 该订阅对应的任务列表
     * @param torrentHashes 本轮已存在任务的 hash 集合，删除任务后同步移除
     */
    private void deleteStandbyRss(Ani ani, Item item, List<TorrentsInfo> torrentsInfos,
                                  Set<String> torrentHashes) {
        Boolean standbyRss = CONFIG.getStandbyRss();
        Boolean coexist = CONFIG.getCoexist();
        Boolean delete = CONFIG.getDelete();
        String reName = item.getReName();

        if (!delete) {
            return;
        }

        if (!standbyRss) {
            return;
        }

        if (coexist || (MatchRuleUtil.isReverseHit(ani, item) && item.isReverseV2())) {
            // 共存和修正版任务都不按集数删除旧任务或本地文件
            return;
        }

        // 合集条目的名称只保留起始集数，按单集匹配会误删已有文件。
        if (ItemsUtil.isCollection(item)) {
            return;
        }

        if (!ReUtil.contains(StringEnum.SEASON_REG, reName)) {
            return;
        }

        String episode = ReUtil.get(StringEnum.SEASON_REG, reName, 0);

        String downloadPath = getDownloadPath(ani);

        // 删除备用rss任务
        for (TorrentsInfo torrentsInfo : torrentsInfos) {
            String name = torrentsInfo.getName();
            if (!ReUtil.contains(StringEnum.SEASON_REG, name)) {
                continue;
            }
            String s = ReUtil.get(StringEnum.SEASON_REG, name, 0);
            if (s.equalsIgnoreCase(episode)) {
                TorrentUtil.delete(torrentsInfo, true, true);
                torrentHashes.remove(StrUtil.nullToEmpty(torrentsInfo.getHash()).toLowerCase());
            }
        }

        List<File> files = DownloadPass.listFiles(downloadPath);
        boolean changed = false;
        for (File file : files) {
            String fileName = file.getName();
            if (!ReUtil.contains(StringEnum.SEASON_REG, fileName)) {
                continue;
            }
            fileName = ReUtil.get(StringEnum.SEASON_REG, fileName, 0);
            if (!fileName.equalsIgnoreCase(episode)) {
                continue;
            }
            boolean isDel = false;
            // 文件在删除前先判断其格式
            if (file.isFile()) {
                String extName = FileUtil.extName(file);
                // 没有后缀 跳过
                if (StrUtil.isBlank(extName)) {
                    continue;
                }
                if (FileUtils.isVideoFormat(extName)) {
                    isDel = true;
                }
                if (FileUtils.isSubtitleFormat(extName)) {
                    isDel = true;
                }
                if (List.of("nfo", "bif").contains(extName)) {
                    isDel = true;
                }
                if (file.getName().endsWith("-thumb.jpg")) {
                    isDel = true;
                }
            }
            if (file.isDirectory()) {
                isDel = true;
            }
            if (isDel) {
                log.info("已开启备用RSS, 自动删除 {}", file);
                try {
                    FileUtil.del(file);
                    changed = true;
                    log.info("删除成功 {}", file);
                } catch (Exception e) {
                    log.error("删除失败 {}", file);
                    log.error(e.getMessage(), e);
                }
            }
        }
        if (changed) {
            DownloadPass.invalidate(downloadPath);
        }
    }

    /**
     * 下载
     *
     * @param ani         订阅
     * @param item        资源项
     * @param savePath    保存位置
     * @param torrentFile 种子文件
     */
    public void download(Ani ani, Item item, String savePath, File torrentFile) {
        ani = ObjectUtil.clone(ani);

        String name = item.getReName();
        Boolean master = item.getMaster();
        String subgroup = item.getSubgroup();
        if (MatchRuleUtil.isReverseMarker(subgroup)) {
            // 反匹配标记不是实际字幕组，不使用历史记录给普通条目补组。
            subgroup = MatchRuleUtil.isReverseHit(ani, item) ? item.getReverseMatchSubgroups().getFirst() : "";
        }
        subgroup = StrUtil.blankToDefault(subgroup, "未知字幕组");
        ani.setSubgroup(subgroup);

        log.info("添加下载 {}", name);

        if (!torrentFile.exists()) {
            log.error("种子下载出现问题 {} {}", name, torrentFile);
            return;
        }
        savePath = FileUtils.getAbsolutePath(savePath);

        // 插件可在提交下载器之前调整保存位置、名称，或直接取消本次下载。
        PluginHook.InterceptResult intercept = PluginHooks.intercept(ani, item, savePath, name);
        if (!intercept.allowed()) {
            log.info("插件取消下载 {}", name);
            FileUtil.del(torrentFile);
            return;
        }
        savePath = FileUtils.getAbsolutePath(intercept.savePath());
        item.setReName(intercept.name());
        name = intercept.name();

        // 事件文案由设置中的状态模板决定，未自定义时使用默认文案。
        String text = NotificationStatusUtil.text(NotificationStatusEnum.DOWNLOAD_START, ani,
                name, master ? "" : "备用RSS");
        NotificationUtil.send(CONFIG, ani, text, NotificationStatusEnum.DOWNLOAD_START);

        Integer downloadRetry = CONFIG.getDownloadRetry();
        for (int i = 1; i <= downloadRetry; i++) {
            try {
                if (TorrentUtil.download(ani, item, savePath, torrentFile)) {
                    trackAddedTorrent(item, savePath, torrentFile);
                    PluginHooks.downloadEvent(PluginHook.DownloadEvent.ADDED, ani,
                            PluginHooks.downloadSnapshot(ani,
                                    FileUtil.mainName(torrentFile).trim().toLowerCase(),
                                    item.getReName(), item.getTitle(), item.getSubgroup(),
                                    item.getEpisode(), savePath, List.of(item.getSubgroup()),
                                    item.getLength()));
                    return;
                }
            } catch (Exception e) {
                String message = ExceptionUtils.getMessage(e);
                log.error(message, e);
            }
            log.error("{} 下载失败将进行重试, 当前重试次数为{}次", name, i);
        }

        // 删除下载失败的种子, 下次轮询仍会重试
        FileUtil.del(torrentFile);

        log.error("{} 添加失败，疑似为坏种", name);
        NotificationUtil.send(CONFIG, ani,
                NotificationStatusUtil.text(NotificationStatusEnum.ERROR, ani, name, ""),
                NotificationStatusEnum.ERROR);
        PluginHooks.downloadEvent(PluginHook.DownloadEvent.FAILED, ani,
                PluginHooks.downloadSnapshot(ani,
                        FileUtil.mainName(torrentFile).trim().toLowerCase(),
                        name, item.getTitle(), item.getSubgroup(), item.getEpisode(),
                        savePath, List.of(item.getSubgroup()), item.getLength()));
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
     * 将本轮新增的任务登记到刷新缓存，使同时下载限制在后续订阅中仍然准确。
     *
     * @param item        资源项
     * @param savePath    保存位置
     * @param torrentFile 种子文件
     */
    private void trackAddedTorrent(Item item, String savePath, File torrentFile) {
        String hash = FileUtil.mainName(torrentFile).trim().toLowerCase();
        TorrentUtil.trackTorrent(new TorrentsInfo()
                .setHash(hash)
                .setName(item.getReName())
                .setSavePath(savePath)
                .setState(TorrentsStateEnum.downloading)
                .setProgress(0.0));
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
        return itemDownloaded(ani, item, downloadList
                ? TorrentUtil.findTorrentsInfosByAni(ani)
                : List.of());
    }

    private Boolean itemDownloaded(Ani ani, Item item, List<TorrentsInfo> aniTorrents) {
        Boolean rename = CONFIG.getRename();
        if (!rename) {
            return false;
        }

        String downloadPathTemplate = CONFIG.getDownloadPathTemplate();

        if (StrUtil.isBlank(downloadPathTemplate)) {
            return false;
        }

        Boolean fileExist = CONFIG.getFileExist();
        if (!fileExist) {
            return false;
        }

        Boolean ova = ani.getOva();
        String reName = item.getReName();

        for (TorrentsInfo torrentsInfo : aniTorrents) {
            String name = torrentsInfo.getName();
            if (!name.equalsIgnoreCase(reName)) {
                continue;
            }
            log.info("已存在下载任务 {}", reName);
            TorrentUtil.saveTorrent(ani, item);
            return true;
        }

        String downloadPath = getDownloadPath(ani);
        List<File> files = DownloadPass.listFiles(downloadPath);

        boolean exists;
        if (Boolean.TRUE.equals(ova)) {
            exists = files.stream().anyMatch(file -> FileUtils.isVideoFormat(file.getName())
                    && sameReleaseGroup(ani, item, file.getName()));
        } else {
            // 合集条目需要区间内的全部集数都在本地才算已下载。
            List<Double> episodeValues = ItemsUtil.episodeValues(item);
            exists = !episodeValues.isEmpty() && localEpisodes(ani, item, files).containsAll(episodeValues);
        }

        if (exists) {
            // 保存 torrent 下次只校验 torrent 是否存在 ， 可以将config设置到固态硬盘，防止一直唤醒机械硬盘
            TorrentUtil.saveTorrent(ani, item);
            log.info("本地已存在 {}", reName);
            return true;
        }
        return false;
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
