package mint.soda.util.other;

import mint.soda.cache.CacheUtils;
import mint.soda.commons.FileUtils;
import mint.soda.entity.Ani;
import mint.soda.entity.Config;
import mint.soda.entity.Item;
import mint.soda.entity.StandbyRss;
import mint.soda.enums.NotificationStatusEnum;
import mint.soda.enums.StringEnum;
import mint.soda.plugin.PluginHooks;
import mint.soda.util.basic.HttpReq;
import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.date.DateTime;
import cn.hutool.core.date.DateUtil;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.text.StrFormatter;
import cn.hutool.core.util.*;
import cn.hutool.crypto.SecureUtil;
import lombok.extern.slf4j.Slf4j;
import org.w3c.dom.*;

import java.util.*;
import java.util.concurrent.*;
import java.util.function.Function;


@Slf4j
public class ItemsUtil {
    private static final Config CONFIG = ConfigUtil.CONFIG;
    /**
     * RSS 预取线程池。固定线程数、空闲线程回收后复用，避免每轮刷新都新建线程池；
     * 单轮并发上限由滑动窗口控制，在途任务数始终不超过配置的并发数。
     */
    private static final ThreadPoolExecutor PREFETCH_EXECUTOR = new ThreadPoolExecutor(
            16, 16, 60L, TimeUnit.SECONDS, new ArrayBlockingQueue<>(32), r -> {
        Thread thread = new Thread(r, "rss-prefetch");
        thread.setDaemon(true);
        return thread;
    }, new ThreadPoolExecutor.AbortPolicy());
    static {
        PREFETCH_EXECUTOR.allowCoreThreadTimeOut(true);
    }

    /**
     * 开始一轮任务，清理上一轮的响应缓存。委托给 {@link RssFetcher}。
     */
    public static void beginRssBatch() {
        RssFetcher.beginBatch();
    }

    /**
     * 结束一轮任务。
     */
    public static void endRssBatch() {
        RssFetcher.endBatch();
    }

    /**
     * 并发预取一批订阅的 RSS 响应，写入本轮缓存供下载流程直接命中。
     * 单个地址的失败只记录日志，不中断整轮刷新。
     *
     * @param aniList     订阅列表
     * @param concurrency 并发数
     */
    public static void prefetchRss(List<Ani> aniList, int concurrency) {
        Set<String> urls = new LinkedHashSet<>();
        boolean standbyRss = Boolean.TRUE.equals(CONFIG.getStandbyRss());
        for (Ani ani : aniList) {
            if (StrUtil.isNotBlank(ani.getUrl())) {
                urls.add(StrUtil.trim(ani.getUrl()));
            }
            if (!standbyRss) {
                continue;
            }
            Optional.ofNullable(ani.getStandbyRssList())
                    .orElseGet(List::of)
                    .stream()
                    .map(StandbyRss::getUrl)
                    .filter(StrUtil::isNotBlank)
                    .map(StrUtil::trim)
                    .forEach(urls::add);
        }

        urls.removeIf(RssFetcher::cached);
        if (urls.isEmpty()) {
            return;
        }

        int threads = Math.clamp(concurrency, 1, Math.min(PREFETCH_EXECUTOR.getMaximumPoolSize(), urls.size()));
        long batch = RssFetcher.currentBatchId();
        List<String> urlList = new ArrayList<>(urls);
        ExecutorCompletionService<Void> completion = new ExecutorCompletionService<>(PREFETCH_EXECUTOR);
        // 始终只有并发数上限以内的任务在途：某个站点迟迟不返回时，其余地址完成后立即补位。
        int next = 0;
        int finished = 0;
        int rssTimeout = Math.max(1, ObjectUtil.defaultIfNull(CONFIG.getRssTimeout(), 20));
        long budgetSeconds = (long) Math.ceil((double) urlList.size() / threads) * rssTimeout;
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(Math.max(10, Math.min(budgetSeconds, rssTimeout * 2L)));
        int inFlight = 0;
        try {
            while (next < urlList.size() || inFlight > 0) {
                while (next < urlList.size() && inFlight < threads && System.nanoTime() < deadline) {
                    String url = urlList.get(next++);
                    completion.submit(() -> {
                        try {
                            if (RssFetcher.currentBatchId() == batch && System.nanoTime() < deadline) {
                                RssFetcher.getForBatch(url, batch);
                            }
                        } catch (Exception e) {
                            log.debug("预取 RSS 失败 {} {}", HttpReq.safeUrl(url), e.getClass().getSimpleName());
                        }
                        return null;
                    });
                    inFlight++;
                }
                long remaining = deadline - System.nanoTime();
                if (remaining <= 0) {
                    // 到达整体预算后不再等待；未完成任务若仍属于同一批次，会在后台写入本轮缓存。
                    log.debug("预取 RSS 超时，已完成 {}/{}", finished, urlList.size());
                    break;
                }
                Long waitNanos = Math.min(remaining, TimeUnit.SECONDS.toNanos(rssTimeout));
                // 至少等一个任务完成；已完成的其余任务一并回收，失败只记录日志。
                Future<Void> done = null;
                try {
                    done = completion.poll(waitNanos, TimeUnit.NANOSECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    log.warn("预取 RSS 被中断");
                    return;
                }
                while (done != null) {
                    inFlight--;
                    finished++;
                    try {
                        done.get();
                    } catch (ExecutionException e) {
                        log.debug("预取 RSS 失败 {}", e.getMessage());
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                    done = completion.poll();
                }
            }
        } catch (RejectedExecutionException ignored) {
            // 预取拥塞时交给主流程按需读取，不能中断整轮订阅。
            log.debug("RSS 预取队列已满，剩余来源按需加载");
        } finally {
            log.debug("预取 RSS 结束 {}/{}", finished, urlList.size());
        }
    }

    /**
     * 获取视频列表
     *
     * @param ani 订阅
     * @return 视频列表
     */
    public static List<Item> getItems(Ani ani) {
        return getItems(ani, null);
    }

    /** 下载时可保留合并前的备用条目，供已移除下载器任务的文件核对原始名称。 */
    public static List<Item> getItems(Ani ani, Map<Double, List<Item>> standbyItems) {
        String url = ani.getUrl();
        String subgroup = StrUtil.blankToDefault(ani.getSubgroup(), "未知字幕组");
        List<Item> items = new ArrayList<>(readSource(ani, url, subgroup, true));
        List<StandbyRss> standbyRssList = Boolean.TRUE.equals(CONFIG.getStandbyRss())
                ? Optional.ofNullable(ani.getStandbyRssList()).orElseGet(List::of) : List.of();
        for (StandbyRss rss : standbyRssList) {
            subgroup = StrUtil.blankToDefault(rss.getLabel(), "未知字幕组");
            // 只需替换集数偏移，浅拷贝避免每个备用 RSS 都序列化整个订阅对象。
            Ani clone = new Ani();
            BeanUtil.copyProperties(ani, clone);
            clone.setOffset(rss.getOffset());
            List<Item> backups = readSource(clone, rss.getUrl(), subgroup, false);
            if (standbyItems != null) {
                for (Item backup : backups) {
                    if (!isCollection(backup) && !backup.isRevisionV2()) {
                        standbyItems.computeIfAbsent(backup.getEpisode(), ignored -> new ArrayList<>()).add(backup);
                    }
                }
            }
            items.addAll(backups);
        }
        // 未命中后继续普通匹配或直接放行的条目不能参与选种。
        List<Item> candidates = MatchRuleUtil.isReverseEnabled(ani)
                ? items.stream().filter(item -> MatchRuleUtil.isReverseHit(ani, item)).toList() : List.of();
        if (!candidates.isEmpty()) {
            Set<Item> selected = Collections.newSetFromMap(new IdentityHashMap<>());
            boolean changed;
            synchronized (ani) {
                var previous = ani.getReverseMatchAssignments();
                selected.addAll(MatchRuleUtil.selectReverseTorrents(ani, candidates));
                changed = previous != ani.getReverseMatchAssignments();
            }
            items.removeIf(item -> MatchRuleUtil.isReverseHit(ani, item) && !selected.contains(item));
            if (changed && AniUtil.ANI_LIST.stream().anyMatch(it -> it == ani)) AniUtil.sync();
        }
        if (!candidates.isEmpty() || Boolean.TRUE.equals(CONFIG.getStandbyRss())) {
            if (Boolean.TRUE.equals(CONFIG.getCoexist())) {
                // 同组主备源发布的 V1 / V2 仍是同一个版本槽位，其他字幕组可独立保留。
                items = mergeItems(items, item -> List.of(item.getEpisode(), StrUtil.nullToEmpty(item.getSubgroup())));
                items = mergeItems(items, Item::getReName);
            } else {
                items = mergeItems(items, Item::getEpisode);
            }
        }
        items.sort(Comparator.comparingDouble(Item::getEpisode));
        return items;
    }

    /**
     * 合并重复条目与来源；普通 RSS 修正版优先，同版本保留首个来源。
     * <p>
     * 同一集可能同时出现在主 RSS 与备用 RSS，自动禁用需要据此判断每条 RSS 是否完结。
     */
    private static List<Item> mergeItems(List<Item> items, Function<Item, Object> keyFn) {
        Map<Object, Item> merged = new LinkedHashMap<>();
        for (Item item : items) {
            Object key = keyFn.apply(item);
            Item exist = merged.get(key);
            if (exist == null) {
                merged.put(key, item);
                continue;
            }
            if (item.isRevisionV2() && !exist.isRevisionV2() && item.getReverseMatchSubgroups() == null
                    && exist.getReverseMatchSubgroups() == null) {
                merged.put(key, item);
                Item previous = exist;
                exist = item;
                item = previous;
            }
            List<String> sources = new ArrayList<>(exist.getRssSources());
            for (String source : Optional.ofNullable(item.getRssSources()).orElseGet(List::of)) {
                if (StrUtil.isNotBlank(source) && !sources.contains(source)) {
                    sources.add(source);
                }
            }
            exist.setRssSources(sources);
            if (Boolean.TRUE.equals(item.getMaster()) && !exist.isRevisionV2()) {
                exist.setMaster(true);
            }
        }
        return new ArrayList<>(merged.values());
    }

    /**
     * 获取视频列表
     *
     * @param ani          订阅
     * @param rssUrl       RSS链接
     * @param subgroupName 字幕组名
     * @return 视频列表
     */
    public static List<Item> getItems(Ani ani, String rssUrl, String subgroupName) {
        // 推断字幕组和自动偏移时还不知道最终集数，不能写入种子记忆。
        List<Item> items = readSource(ani, rssUrl, subgroupName, true);
        List<Item> result = mergeItems(items, Item::getEpisode);
        result.sort(Comparator.comparingDouble(Item::getEpisode));
        return result;
    }

    private static List<Item> readSource(Ani ani, String rssUrl, String subgroupName, boolean master) {
        String xml = getRss(rssUrl);

        List<Item> items = new ArrayList<>();
        // 记录各环节数量，最终为空时写入日志便于判断是规则过滤还是集数解析导致。
        int parsed = 0;
        int matched = 0;

        Document document = XmlUtil.readXML(xml);
        Node channel = document.getElementsByTagName("channel").item(0);
        if (channel == null) throw new IllegalArgumentException("RSS 缺少 channel 节点");
        NodeList childNodes = channel.getChildNodes();

        for (int i = childNodes.getLength() - 1; i >= 0; i--) {
            Node item = childNodes.item(i);
            String nodeName = item.getNodeName();
            if (!nodeName.equals("item")) {
                continue;
            }
            parsed++;
            String itemTitle = "";
            String torrent = "";
            String length = "";
            String infoHash = "";

            String formatSize = "0MiB";

            DateTime pubDate = null;

            NodeList itemChildNodes = item.getChildNodes();
            for (int j = 0; j < itemChildNodes.getLength(); j++) {
                Node itemChild = itemChildNodes.item(j);
                String itemChildNodeName = itemChild.getNodeName();
                if (itemChildNodeName.equals("title")) {
                    itemTitle = itemChild.getTextContent();
                }

                if (itemChildNodeName.equals("enclosure")) {
                    NamedNodeMap attributes = itemChild.getAttributes();
                    torrent = attributes.getNamedItem("url").getNodeValue();
                    length = Optional.of(attributes)
                            .map(it -> it.getNamedItem("length"))
                            .map(Node::getNodeValue)
                            .filter(NumberUtil::isLong)
                            .orElse("1");

                    if (ReUtil.contains(StringEnum.MAGNET_REG, torrent)) {
                        infoHash = ReUtil.get(StringEnum.MAGNET_REG, torrent, 1);
                    }
                    if (ReUtil.contains(StringEnum.ED2K_REG, torrent)) {
                        infoHash = ReUtil.get(StringEnum.ED2K_REG, torrent, 3);
                    }
                }

                if ("guid".equals(itemChildNodeName)) {
                    if (ReUtil.isMatch("^([a-z]|[0-9])+$", itemChild.getTextContent())) {
                        infoHash = itemChild.getTextContent();
                    }
                }

                if ("nyaa:infoHash".equals(itemChildNodeName)) {
                    infoHash = itemChild.getTextContent();
                }
                if (itemChildNodeName.equals("nyaa:size")) {
                    formatSize = itemChild.getTextContent();
                }

                if (itemChildNodeName.equals("pubDate")) {
                    try {
                        pubDate = DateUtil.parse(itemChild.getTextContent());
                    } catch (Exception ignored) {
                    }
                }

                if (itemChildNodeName.equals("torrent")) {
                    try {
                        Element infoHashEl = XmlUtil.getElement((Element) itemChild, "infohash");
                        if (Objects.nonNull(infoHashEl)) {
                            infoHash = infoHashEl.getTextContent();
                        }

                        Element pubDateEl = XmlUtil.getElement((Element) itemChild, "pubDate");
                        if (Objects.nonNull(pubDateEl) && Objects.isNull(pubDate)) {
                            String pubDateStr = pubDateEl.getTextContent();
                            pubDate = DateUtil.parse(pubDateStr);
                        }

                        Element contentLength = XmlUtil.getElement((Element) itemChild, "contentLength");
                        if (Objects.nonNull(contentLength) && StrUtil.isBlank(length)) {
                            length = contentLength.getTextContent();
                        }

                        Element magneturi = XmlUtil.getElement((Element) itemChild, "magneturi");
                        if (Objects.nonNull(magneturi) && StrUtil.isBlank(torrent)) {
                            torrent = magneturi.getTextContent();
                        }
                    } catch (Exception ignored) {
                    }
                }

                if (itemChildNodeName.equals("link")) {
                    String link = itemChild.getTextContent();
                    if (link.endsWith(".torrent")) {
                        torrent = link;
                    }
                }

            }

            if (StrUtil.isBlank(torrent)) {
                continue;
            }

            MatchRuleUtil.Evaluation match = MatchRuleUtil.evaluate(ani, itemTitle, subgroupName);
            if (!match.accepted()) continue;
            if (match.reverseMatched()) {
                infoHash = reverseTorrentId(torrent, infoHash);
            } else {
                // 普通订阅沿用原来的种子缓存键，不因开启其他订阅的反匹配而改变。
                if (StrUtil.isBlank(infoHash)) infoHash = FileUtil.mainName(torrent);
                infoHash = URLUtil.decode(infoHash.toLowerCase());
            }
            infoHash = FileUtil.cleanInvalid(infoHash);
            if (StrUtil.isBlank(infoHash)) continue;

            try {
                length = StrUtil.nullToDefault(length, "0");
                if (formatSize.equals("0MiB")) {
                    formatSize = FileUtils.formatSize(Long.parseLong(length), true);
                }
            } catch (Exception e) {
                log.warn(e.getMessage());
            }

            Item addNewItem = new Item();

            addNewItem
                    .setSubgroup(subgroupName)
                    .setEpisode(1.0)
                    .setTitle(itemTitle)
                    .setReName(itemTitle)
                    .setTorrent(torrent)
                    .setInfoHash(infoHash)
                    .setFormatSize(formatSize)
                    .setPubDate(pubDate);

            if (match.reverseMatched()) addNewItem.setMaster(master);
            if (!MatchRuleUtil.route(ani, addNewItem, match)) continue;
            matched++;
            // 改写发生在过滤之后、重命名之前，改后的字幕组会进入标签与保存路径。
            PluginHooks.transform(ani, addNewItem);
            items.add(addNewItem.setMaster(master).setRssSources(List.of(rssUrl)));
        }

        items = items.stream()
                .filter(item -> {
                    try {
                        if (!RenameUtil.rename(ani, item)) return false;
                        // 普通 RSS 只比较当前候选；只有反匹配单目标条目才会进一步覆盖选种记忆。
                        if (!isCollection(item) && (item.getReverseMatchSubgroups() == null || item.getReverseMatchSubgroups().size() == 1)
                                && RenameUtil.isV2Release(item.getTitle())) {
                            item.setRevisionV2(true).setReName(RenameUtil.v2FileName(item.getReName()));
                        }
                        return true;
                    } catch (Exception e) {
                        log.error("解析rss视频集次出现问题");
                        log.error(e.getMessage(), e);
                    }
                    return false;
                })
                .toList();
        List<Item> result = deduplicateSource(ani, items);
        // 空订阅源在未放送时没有条目，属正常情况；仅有条目却被全部过滤时才记录，便于排查规则问题。
        if (result.isEmpty() && parsed > 0) {
            log.warn("RSS 未得到可用条目 {}：原始条目 {} 条，规则与插件通过 {} 条，集数解析成功 {} 条",
                    HttpReq.safeUrl(rssUrl), parsed, matched, items.size());
        }
        return result;
    }

    private static String reverseTorrentId(String torrent, String infoHash) {
        if (ReUtil.contains(StringEnum.MAGNET_REG, torrent)) {
            infoHash = ReUtil.get(StringEnum.MAGNET_REG, torrent, 1);
        }
        if (StrUtil.isBlank(infoHash)) {
            // 仅靠接口名无法区分 /download?id=… 形式的种子，查询参数不能明文写入记忆。
            infoHash = FileUtil.mainName(StrUtil.subBefore(torrent, "?", false));
            if (torrent.contains("?") && !ReUtil.isMatch("(?i)[a-f0-9]{40}|[a-z2-7]{32}|[a-f0-9]{64}", infoHash)) {
                infoHash = SecureUtil.sha256(torrent);
            }
        }
        return URLUtil.decode(infoHash.trim()).toLowerCase(Locale.ROOT);
    }

    private static List<Item> deduplicateSource(Ani ani, List<Item> items) {
        Map<Double, Item> ordinary = new LinkedHashMap<>();
        List<Item> reverse = new ArrayList<>();
        for (Item item : items) {
            if (MatchRuleUtil.isReverseHit(ani, item)) {
                reverse.add(item);
                continue;
            }
            // 同版本按发布时间保留较新条目，同时间沿用 RSS 原有顺序。
            ordinary.merge(item.getEpisode(), item, (old, next) -> {
                if (old.isRevisionV2() != next.isRevisionV2()) return next.isRevisionV2() ? next : old;
                long oldTime = old.getPubDate() == null ? 0 : old.getPubDate().getTime();
                long nextTime = next.getPubDate() == null ? 0 : next.getPubDate().getTime();
                return nextTime >= oldTime ? next : old;
            });
        }
        if (reverse.isEmpty()) return new ArrayList<>(ordinary.values());
        reverse.sort(Comparator.comparingDouble(Item::getEpisode)
                .thenComparing(Item::getPubDate, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(Item::getInfoHash));
        reverse.addAll(ordinary.values());
        return reverse;
    }

    /**
     * 获取 RSS 内容。请求、条件缓存与退避都在 {@link RssFetcher}。
     *
     * @param url RSS链接
     * @return XML
     */
    public static String getRss(String url) {
        return RssFetcher.get(url);
    }

    /**
     * 条目覆盖的集数列表，合集条目返回起止之间的全部集数，x.5 集按原值返回。
     *
     * @param item 资源项
     * @return 集数列表
     */
    public static List<Double> episodeValues(Item item) {
        if (item == null || item.getEpisode() == null) return List.of();
        double start = item.getEpisode();
        double end = item.getEpisodeEnd() == null ? start : item.getEpisodeEnd();
        if (end <= start || is5(start)) return List.of(start);
        List<Double> list = new ArrayList<>();
        for (long episode = (int) start; episode <= (int) end; episode++) {
            list.add((double) episode);
        }
        return list;
    }

    /**
     * 条目覆盖的整数集数，用于任务去重与完结统计。
     *
     * @param item 资源项
     * @return 集数列表
     */
    public static List<Integer> episodes(Item item) {
        if (item == null || item.getEpisode() == null) return List.of();
        if (!isCollection(item)) return List.of(item.getEpisode().intValue());
        return episodeValues(item).stream().map(Double::intValue).toList();
    }

    /**
     * 判断条目是否为合集（多集打包）。
     *
     * @param item 资源项
     * @return 是否为合集
     */
    public static boolean isCollection(Item item) {
        return item != null && item.getEpisode() != null
                && item.getEpisodeEnd() != null && item.getEpisodeEnd() > item.getEpisode();
    }

    public static List<Integer> omitList(Ani ani, List<Item> items) {
        ArrayList<Integer> list = new ArrayList<>();
        Boolean omit = CONFIG.getOmit();
        if (!omit) {
            return list;
        }
        if (items.isEmpty()) {
            return list;
        }

        if (!ani.getOmit()) {
            return list;
        }

        Boolean ova = ani.getOva();
        if (ova) {
            return list;
        }

        Set<Integer> episodes = new HashSet<>();
        int max = Integer.MIN_VALUE;
        int min = Integer.MAX_VALUE;
        for (Item item : items) {
            List<Integer> itemEpisodes = episodes(item);
            episodes.addAll(itemEpisodes);
            if (!itemEpisodes.isEmpty()) {
                min = Math.min(min, itemEpisodes.get(0));
                max = Math.max(max, itemEpisodes.get(itemEpisodes.size() - 1));
            }
        }
        if (max == min) {
            return list;
        }

        for (long value = min; value <= max; value++) {
            int ep = (int) value;
            if (episodes.contains(ep)) {
                // 包含该集
                continue;
            }
            if (50 < list.size()) {
                // 防止list过多
                return list;
            }
            list.add(ep);
        }
        return list;
    }

    /**
     * 检测是否缺集
     *
     * @param ani   订阅
     * @param items 资源列表
     */
    public static void omit(Ani ani, List<Item> items) {
        List<Integer> list = omitList(ani, items);

        if (list.isEmpty()) {
            return;
        }

        // 缺少集数大于10个时可能是误判。因此不进行通知
        if (list.size() > 10) {
            return;
        }

        Integer season = ani.getSeason();
        String id = ani.getId();

        Ani summary = null;
        ArrayList<String> sList = new ArrayList<>();

        for (Integer ep : list) {
            String key = StrFormatter.format("omit:{}:s{}:ep-{}", id, season, ep);
            if (CacheUtils.containsKey(key)) {
                // 一天内已经提醒过了
                continue;
            }
            if (summary == null) summary = NotificationStatusUtil.summary(ani, items);
            String episodeLabel = String.format("S%02dE%02d", season, ep);
            String s = NotificationStatusUtil.text(NotificationStatusEnum.OMIT, summary, episodeLabel, "");
            log.info(s);
            // 缓存一天 不重复发送
            CacheUtils.put(key, Boolean.TRUE, TimeUnit.DAYS.toMillis(1));
            sList.add(s);
        }

        if (sList.isEmpty()) {
            return;
        }

        NotificationUtil.send(CONFIG, summary, CollUtil.join(sList, "\n"), NotificationStatusEnum.OMIT);
    }

    public static int currentEpisodeNumber(Ani ani, List<Item> items) {
        Boolean standbyRss = CONFIG.getStandbyRss();
        Boolean coexist = CONFIG.getCoexist();
        if (standbyRss && coexist) {
            // 开启多字幕组共存模式则只计算主rss集数
            items = items.stream()
                    .filter(Item::getMaster)
                    .toList();
        }

        // 过滤掉x.5集
        items = items
                .stream()
                .filter(it -> it.getEpisode() == it.getEpisode().intValue())
                .toList();

        if (items.isEmpty()) {
            return 0;
        }

        // 导入的订阅可能没有该字段，缺省按“下载全部”处理。
        Boolean downloadNew = Boolean.TRUE.equals(ani.getDownloadNew());
        if (downloadNew) {
            return items
                    .stream()
                    .mapToInt(item -> item.getEpisodeEnd() != null
                            ? item.getEpisodeEnd().intValue()
                            : item.getEpisode().intValue())
                    .max()
                    .orElse(0);
        }
        if (items.stream().noneMatch(ItemsUtil::isCollection)) {
            if (items.stream().noneMatch(item -> MatchRuleUtil.isReverseHit(ani, item))) return items.size();
            return (int) items.stream().map(Item::getEpisode).distinct().count();
        }
        // 合集条目覆盖多集，按实际覆盖的集数计数。
        return (int) items.stream()
                .flatMap(item -> episodes(item).stream())
                .distinct()
                .count();
    }

    public static String getSubgroup(List<Item> items) {
        String reg = "^\\[(.+?)]";
        for (Item item : items) {
            String title = item.getTitle();
            if (!ReUtil.contains(reg, title)) {
                title = FileUtil.getName(title);
            }
            if (ReUtil.contains(reg, title)) {
                return ReUtil.get(reg, title, 1);
            }
        }
        return "未知字幕组";
    }

    /**
     * 判断是否为 x.5 集
     *
     * @param item 集数
     * @return 判断结果
     */
    public static Boolean is5(Item item) {
        if (Objects.isNull(item)) {
            return false;
        }
        return is5(item.getEpisode());
    }

    /**
     * 判断是否为 x.5 集
     *
     * @param episode 集数
     * @return 判断结果
     */
    public static Boolean is5(Double episode) {
        if (Objects.isNull(episode)) {
            return false;
        }
        return episode.intValue() != episode;
    }

}
