package mint.soda.service;

import mint.soda.commons.AiringUtils;
import mint.soda.commons.ExceptionUtils;
import mint.soda.util.basic.HttpReq;
import mint.soda.commons.FileUtils;
import mint.soda.commons.PinyinUtils;
import mint.soda.comparator.WeekComparator;
import mint.soda.config.DefaultAniFactory;
import mint.soda.entity.*;
import mint.soda.entity.dto.IdDTO;
import mint.soda.entity.dto.ImportAniDataDTO;
import mint.soda.entity.dto.GlobalRuleSyncDTO;
import mint.soda.entity.dto.ReverseMatchTestDTO;
import mint.soda.entity.torrent.TorrentsInfo;
import mint.soda.enums.AniSortTypeEnum;
import mint.soda.plugin.PluginManager;
import mint.soda.task.RssTask;
import mint.soda.util.other.*;
import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.date.DatePattern;
import cn.hutool.core.date.DateUtil;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.lang.Assert;
import cn.hutool.core.lang.UUID;
import cn.hutool.core.thread.ThreadUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.File;
import java.util.*;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

@Slf4j
@Service
public class AniService {
    @Resource
    private DownloadService downloadService;

    @Resource
    private ClearService clearService;

    @Resource
    private mint.soda.plugin.PluginHook pluginHook;

    /**
     * 添加订阅
     *
     * @param ani      订阅
     * @param override 是否覆盖重复订阅
     */
    public void addAni(Ani ani, Boolean override) {
        // 导入接口可能缺少字段，统一补齐后再进入下载流程。
        DefaultAniFactory.normalize(ani);
        Optional<Ani> first = AniUtil.ANI_LIST.stream()
                .filter(it -> it.getId().equals(ani.getId()))
                .findFirst();

        if (first.isPresent()) {
            if (!override) {
                throw new IllegalArgumentException("此订阅已存在");
            }
            AniUtil.ANI_LIST.remove(first.get());
        }

        first = AniUtil.ANI_LIST.stream()
                .filter(it -> it.getTitle().equals(ani.getTitle()) && Objects.equals(it.getSeason(), ani.getSeason()))
                .findFirst();

        String title = ani.getTitle();
        Integer season = ani.getSeason();

        if (first.isPresent()) {
            if (override) {
                AniUtil.ANI_LIST.remove(first.get());
                log.info("覆盖订阅 {} 第{}季", title, season);
            } else {
                throw new IllegalArgumentException("订阅标题重复");
            }
        }

        AniUtil.ANI_LIST.add(ani);
        AniUtil.sync();
        pluginHook.fire(PluginManager.SubscriptionEvent.CREATED, ani);
        Boolean enable = ani.getEnable();
        if (enable) {
            ThreadUtil.execute(() -> {
                if (TorrentUtil.login()) {
                    downloadService.downloadAni(ani);
                }
            });
        } else {
            // 如果未开启订阅则只获取一下集数
            ThreadUtil.execute(() -> {
                try {
                    List<Item> items = ItemsUtil.getItems(ani);
                    int currentEpisodeNumber = ItemsUtil.currentEpisodeNumber(ani, items);
                    ani.setCurrentEpisodeNumber(currentEpisodeNumber);
                } catch (Exception e) {
                    log.error(ExceptionUtils.getMessage(e), e);
                }
            });
        }
        log.info("添加订阅 {} {} {}", title, HttpReq.safeUrl(ani.getUrl()), ani.getId());
    }

    /**
     * 修改订阅
     *
     * @param ani 订阅
     */
    public void setAni(Ani ani) {
        boolean preserveDisabled = ani.getDisabledReverseMatchSubgroups() == null;
        boolean preserveOffsets = ani.getReverseMatchSubgroupOffsets() == null;
        DefaultAniFactory.normalize(ani);
        Optional<Ani> first = AniUtil.ANI_LIST.stream()
                .filter(it -> !it.getId().equals(ani.getId()))
                .filter(it -> it.getTitle().equals(ani.getTitle()) && Objects.equals(it.getSeason(), ani.getSeason()))
                .findFirst();
        if (first.isPresent()) {
            throw new IllegalArgumentException("订阅标题重复");
        }

        first = AniUtil.ANI_LIST.stream()
                .filter(it -> it.getId().equals(ani.getId()))
                .findFirst();
        if (first.isEmpty()) {
            throw new IllegalArgumentException("订阅不存在");
        }
        HttpServletRequest request = Global.REQUEST.get();

        // 移动视频文件
        String move = request.getParameter("move");
        if (Boolean.parseBoolean(move)) {
            Ani oldAni = ObjectUtil.clone(first.get());
            ThreadUtil.execute(() -> {
                String downloadPath = downloadService.getDownloadPath(oldAni);
                String newDownloadPath = downloadService.getDownloadPath(ani);
                if (downloadPath.equals(newDownloadPath)) {
                    // 位置未发生改变
                    return;
                }

                List<TorrentsInfo> torrentsInfos = TorrentUtil.findTorrentsInfosByAni(oldAni);
                for (TorrentsInfo torrentsInfo : torrentsInfos) {
                    // 修改保存位置
                    TorrentUtil.setSavePath(torrentsInfo, newDownloadPath);
                }

                try {
                    FileUtil.mkdir(newDownloadPath);
                    List<File> files = FileUtils.listFileList(downloadPath);
                    for (File oldFile : files) {
                        log.info("移动文件 {} ==> {}", oldFile, newDownloadPath);
                        FileUtil.move(oldFile, new File(newDownloadPath), true);
                    }
                    clearService.clearDir(downloadPath);
                } catch (Exception e) {
                    log.error(ExceptionUtils.getMessage(e), e);
                }
            });
        }

        //  移动种子
        File torrentDir = TorrentUtil.getTorrentDir(first.get());
        String[] ignoreProperties = new String[]{"currentEpisodeNumber", "lastDownloadTime"};
        Ani current = first.get();
        synchronized (current) {
            if (preserveDisabled) ani.setDisabledReverseMatchSubgroups(current.getDisabledReverseMatchSubgroups());
            if (preserveOffsets) ani.setReverseMatchSubgroupOffsets(current.getReverseMatchSubgroupOffsets());
            MatchRuleUtil.mergeAssignments(current, ani);
            BeanUtil.copyProperties(ani, current, ignoreProperties);
        }
        File newTorrentDir = TorrentUtil.getTorrentDir(first.get());
        if (!torrentDir.equals(newTorrentDir)) {
            FileUtil.mkdir(newTorrentDir);
            if (torrentDir.exists()) {
                FileUtil.move(torrentDir, newTorrentDir.getParentFile(), true);
            }
        }
        clearService.clearDir(torrentDir);
        AniUtil.sync();
        pluginHook.fire(PluginManager.SubscriptionEvent.UPDATED, first.get());

        log.info("修改订阅 {} {} {}", ani.getTitle(), HttpReq.safeUrl(ani.getUrl()), ani.getId());
    }

    public void deleteAni(List<String> ids, Boolean deleteFiles) {
        Assert.notEmpty(ids, "未选择订阅");
        List<Ani> anis = AniUtil.ANI_LIST.stream()
                .filter(it -> ids.contains(it.getId()))
                .toList();
        if (anis.isEmpty()) {
            throw new IllegalArgumentException("订阅不存在");
        }

        AniUtil.ANI_LIST.removeAll(anis);
        AniUtil.sync();
        anis.forEach(ani -> pluginHook.fire(PluginManager.SubscriptionEvent.DELETED, ani));

        ThreadUtil.execute(() -> {
            // 删除种子
            for (Ani ani : anis) {
                File torrentDir = TorrentUtil.getTorrentDir(ani);
                FileUtil.del(torrentDir);
                clearService.clearDir(torrentDir);
                log.info("删除订阅 {} {} {}", ani.getTitle(), HttpReq.safeUrl(ani.getUrl()), ani.getId());
            }

            if (deleteFiles) {
                // 删除任务
                List<TorrentsInfo> torrentsInfoList = TorrentUtil.findTorrentsInfosByAni(anis);
                for (TorrentsInfo torrentsInfo : torrentsInfoList) {
                    TorrentUtil.delete(torrentsInfo, true, true);
                }
                // 删除本地视频
                for (Ani ani : anis) {
                    String downloadPath = downloadService.getDownloadPath(ani);
                    FileUtil.del(downloadPath);
                    log.info("删除本地文件 {}", downloadPath);
                    clearService.clearDir(downloadPath);
                }
            }
        });
    }

    /**
     * 把全局匹配规则应用到所有订阅。
     * <p>
     * 引用方式只打开订阅的全局规则开关，规则本身仍由设置统一维护，后续修改自动生效；
     * 导入方式把当前全局规则复制进每条订阅的本地规则列表，适合需要逐条调整的订阅。
     *
     * @param dto 同步范围与方式
     * @return 同步结果：修改的订阅数与总数
     */
    public Map<String, Object> syncGlobalRules(GlobalRuleSyncDTO dto) {
        if (dto == null || (!Boolean.TRUE.equals(dto.getExclude())
                && !Boolean.TRUE.equals(dto.getMatch())
                && !Boolean.TRUE.equals(dto.getReverseMatch()))) {
            throw new IllegalArgumentException("未选择要同步的规则");
        }
        boolean exclude = Boolean.TRUE.equals(dto.getExclude());
        boolean match = Boolean.TRUE.equals(dto.getMatch());
        boolean reverseMatch = Boolean.TRUE.equals(dto.getReverseMatch());
        String mode = StrUtil.blankToDefault(dto.getMode(), "REFERENCE").trim().toUpperCase();
        if (!Set.of("REFERENCE", "IMPORT").contains(mode)) {
            throw new IllegalArgumentException("不支持的同步方式");
        }
        boolean reference = "REFERENCE".equals(mode);
        Config config = ConfigUtil.CONFIG;
        List<String> globalExclude = Optional.ofNullable(config.getExclude()).orElseGet(List::of);
        List<String> globalMatch = Optional.ofNullable(config.getGlobalMatch()).orElseGet(List::of);
        List<ReverseMatchRule> globalReverse = Optional.ofNullable(config.getGlobalReverseMatchRules())
                .orElseGet(List::of);

        int updated = 0;
        for (Ani ani : AniUtil.ANI_LIST) {
            boolean changed = false;
            if (exclude) {
                if (reference) {
                    if (!Boolean.TRUE.equals(ani.getGlobalExclude())) {
                        ani.setGlobalExclude(true);
                        changed = true;
                    }
                } else {
                    List<String> merged = mergeRules(ani.getExclude(), globalExclude);
                    if (merged != ani.getExclude()) {
                        ani.setExclude(merged);
                        changed = true;
                    }
                }
            }
            if (match) {
                if (reference) {
                    if (!Boolean.TRUE.equals(ani.getGlobalMatch())) {
                        ani.setGlobalMatch(true);
                        changed = true;
                    }
                } else {
                    List<String> merged = mergeRules(ani.getMatch(), globalMatch);
                    if (merged != ani.getMatch()) {
                        ani.setMatch(merged);
                        changed = true;
                    }
                }
            }
            if (reverseMatch) {
                if (reference) {
                    if (!Boolean.TRUE.equals(ani.getGlobalReverseMatch())) {
                        ani.setGlobalReverseMatch(true);
                        changed = true;
                    }
                } else {
                    List<ReverseMatchRule> local = Optional.ofNullable(ani.getReverseMatchRules())
                            .orElseGet(List::of);
                    Set<String> existing = local.stream()
                            .map(it -> StrUtil.nullToEmpty(it.getPattern()) + "||SUBG||" + StrUtil.nullToEmpty(it.getSubgroup()))
                            .collect(java.util.stream.Collectors.toSet());
                    List<ReverseMatchRule> merged = new ArrayList<>();
                    boolean added = false;
                    for (ReverseMatchRule rule : globalReverse) {
                        if (StrUtil.isBlank(rule.getPattern()) || StrUtil.isBlank(rule.getSubgroup())) {
                            continue;
                        }
                        String key = StrUtil.nullToEmpty(rule.getPattern()) + "||SUBG||" + StrUtil.nullToEmpty(rule.getSubgroup());
                        if (!existing.add(key)) {
                            continue;
                        }
                        merged.add(new ReverseMatchRule()
                                .setPattern(rule.getPattern())
                                .setSubgroup(rule.getSubgroup()));
                        added = true;
                    }
                    if (added) {
                        merged.addAll(local);
                        ani.setReverseMatchRules(merged)
                                .setReverseMatchEnabled(true);
                        changed = true;
                    }
                }
            }
            if (changed) {
                updated++;
                pluginHook.fire(PluginManager.SubscriptionEvent.UPDATED, ani);
            }
        }
        if (updated > 0) {
            AniUtil.sync();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("updated", updated);
        result.put("total", AniUtil.ANI_LIST.size());
        result.put("mode", mode);
        return result;
    }

    /**
     * 合并规则列表，保持原列表顺序，仅在缺少全局规则时生成新列表。
     */
    private static List<String> mergeRules(List<String> local, List<String> global) {
        List<String> current = Optional.ofNullable(local).orElseGet(List::of);
        List<String> source = Optional.ofNullable(global).orElseGet(List::of);
        if (current.containsAll(source)) {
            return current;
        }
        List<String> merged = new ArrayList<>(current);
        for (String rule : source) {
            if (StrUtil.isNotBlank(rule) && !merged.contains(rule)) {
                merged.add(rule);
            }
        }
        return merged;
    }

    public ListAni listAni() {
        return listAni(null);
    }

    /**
     * 订阅列表，可临时指定排序方式，不改写配置。
     *
     * @param sortTypeName 排序方式，为空时使用设置中的默认值
     * @return 订阅列表
     */
    public ListAni listAni(String sortTypeName) {
        Config config = ConfigUtil.CONFIG;
        AniSortTypeEnum sortType = config.getSortType();
        if (sortTypeName != null && !sortTypeName.isBlank()) {
            try {
                sortType = AniSortTypeEnum.valueOf(sortTypeName.trim().toUpperCase());
            } catch (IllegalArgumentException ignored) {
                // 前端传入了未知排序方式时回退到设置中的默认值
            }
        }

        ListAni listAni = new ListAni();
        List<ListAni.WeekAni> weekAniList = new ArrayList<>();

        List<String> weeks = List.of("星期日", "星期一", "星期二", "星期三", "星期四", "星期五", "星期六");
        Map<String, List<Ani>> weekItemsMap = new HashMap<>();

        for (String week : weeks) {
            List<Ani> items = new ArrayList<>();
            weekAniList.add(new ListAni.WeekAni(week, items));
            weekItemsMap.put(week, items);
        }

        WeekComparator weekComparator = new WeekComparator();
        weekAniList = weekAniList.stream()
                .sorted((a, b) ->
                        weekComparator.compare(a.getWeekLabel(), b.getWeekLabel())
                ).toList();
        listAni.setWeekList(weekAniList);

        // 默认顺序由 sortType 决定，未指定时使用设置中的默认排序。
        List<Ani> aniList = AniUtil.ANI_LIST;

        List<String> releaseDateList = aniList.stream()
                .map(Ani::getReleaseDate)
                .map(DateUtil::beginOfMonth)
                .sorted(Comparator.comparingLong(Date::getTime).reversed())
                .map(it -> DateUtil.format(it, DatePattern.NORM_MONTH_PATTERN))
                .distinct()
                .toList();
        int todayWeek = AiringUtils.todayWeek();
        listAni.setReleaseDateList(releaseDateList)
                .setTotal(aniList.size())
                .setTodayWeek(todayWeek)
                .setTodayWeekLabel(weeks.get(todayWeek));

        aniList = CollUtil.sort(aniList, sortType.comparator);

        int index = 0;
        for (Ani ani : aniList) {
            ani.setSort(index++);
            String title = ani.getTitle();
            String pinyin = PinyinUtils.getPinyin(title, "");
            String pinyinInitials = PinyinUtils.getFirstLetter(title, "");

            int week = AiringUtils.weekOf(ani.getReleaseDate());
            // 日期缺失时归入当前放送日，避免落到固定分组。
            String weekLabel = weeks.get(week < 0 ? AiringUtils.todayWeek() : week);

            ani
                    .setPinyin(pinyin)
                    .setPinyinInitials(pinyinInitials)
                    .setWeekLabel(weekLabel);

            List<Ani> anis = weekItemsMap.get(weekLabel);
            anis.add(ani);
        }
        return listAni;
    }

    public void updateTotalEpisodeNumber(Boolean force, List<String> ids) {
        Assert.notEmpty(ids, "未选择订阅");
        ThreadUtil.execute(() -> {
            log.info("开始手动更新总集数");
            int count = 0;
            for (Ani ani : AniUtil.ANI_LIST) {
                String id = ani.getId();
                if (!ids.contains(id)) {
                    continue;
                }
                BgmInfo bgmInfo;
                try {
                    bgmInfo = BgmUtil.getBgmInfo(ani);
                } catch (Exception e) {
                    log.error(e.getMessage(), e);
                    continue;
                }
                Boolean b = updateTotalEpisodeNumber(ani, bgmInfo, force);
                if (b) {
                    count++;
                }
            }
            AniUtil.sync();
            log.info("手动更新总集数完成 共更新{}条订阅", count);
        });
    }

    /**
     * 更新订阅总集数
     *
     * @param ani     订阅
     * @param bgmInfo bgm信息
     * @param force   强制
     * @return 是否已发生更新
     */
    public Boolean updateTotalEpisodeNumber(Ani ani, BgmInfo bgmInfo, Boolean force) {
        Integer totalEpisodeNumber = ani.getTotalEpisodeNumber();
        if (!force) {
            // 未开启强制更新
            if (totalEpisodeNumber > 0) {
                // 总集数不为 0
                return false;
            }
        }

        String title = ani.getTitle();

        // 自动更新总集数信息
        int bgmEp = BgmUtil.getEps(bgmInfo);
        if (bgmEp == totalEpisodeNumber) {
            // 集数未发生改变
            return false;
        }

        ani.setTotalEpisodeNumber(bgmEp);

        log.info("{} 总集数发生更新: {}", title, bgmEp);
        return true;
    }

    public void batchEnable(Boolean value, List<String> ids) {
        Assert.notEmpty(ids, "未选择订阅");

        for (Ani ani : AniUtil.ANI_LIST) {
            String id = ani.getId();
            if (!ids.contains(id)) {
                continue;
            }
            ani.setEnable(value);
        }
        AniUtil.sync();
        if (Boolean.FALSE.equals(value)) {
            for (Ani ani : AniUtil.ANI_LIST) {
                if (ids.contains(ani.getId())) {
                    pluginHook.fire(PluginManager.SubscriptionEvent.DISABLED, ani);
                }
            }
        }
    }

    public void refreshAll() {
        RssTask.syncLock();
        // 未传Body, 刷新所有订阅
        ThreadUtil.execute(() -> {
            try {
                RssTask.syncDownload();
            } catch (Exception e) {
                String message = ExceptionUtils.getMessage(e);
                log.error(message, e);
            }
        });
    }

    public void refreshAni(IdDTO dto) {
        Optional<Ani> first = AniUtil.ANI_LIST.stream()
                .filter(it -> it.getId().equals(dto.getId()))
                .findFirst();
        if (first.isEmpty()) {
            throw new IllegalArgumentException("订阅不存在");
        }
        Ani downloadAni = first.get();
        RssTask.syncLock();
        ThreadUtil.execute(() -> {
            try {
                RssTask.syncDownload(List.of(downloadAni));
            } catch (Exception e) {
                String message = ExceptionUtils.getMessage(e);
                log.error(message, e);
            }
        });
    }

    /** 设置页只写入所选订阅的反匹配字段，不覆盖同步过程中变化的其他订阅数据。 */
    public List<ReverseMatchAssignment> setReverseMatch(Ani patch) {
        Assert.notBlank(patch.getId(), "订阅标识不能为空");
        Ani current = AniUtil.ANI_LIST.stream().filter(it -> Objects.equals(it.getId(), patch.getId())).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("订阅不存在"));
        synchronized (current) {
            if (patch.getReverseMatchSubgroupOffsets() == null) patch.setReverseMatchSubgroupOffsets(current.getReverseMatchSubgroupOffsets());
            if (patch.getReverseMatchEnabled() == null) patch.setReverseMatchEnabled(current.getReverseMatchEnabled());
            if (patch.getGlobalReverseMatch() == null) patch.setGlobalReverseMatch(current.getGlobalReverseMatch());
            patch.setSubgroup(current.getSubgroup());
            MatchRuleUtil.mergeAssignments(current, patch);
            current.setReverseMatchEnabled(patch.getReverseMatchEnabled()).setGlobalReverseMatch(patch.getGlobalReverseMatch())
                    .setReverseMatchSubgroupOffsets(patch.getReverseMatchSubgroupOffsets())
                    .setReverseMatchAssignments(patch.getReverseMatchAssignments());
            if (patch.getReverseMatchRules() != null) current.setReverseMatchRules(patch.getReverseMatchRules());
            if (patch.getDisabledReverseMatchSubgroups() != null) current.setDisabledReverseMatchSubgroups(patch.getDisabledReverseMatchSubgroups());
            if (patch.getReverseMatchMissBehavior() != null) current.setReverseMatchMissBehavior(patch.getReverseMatchMissBehavior());
        }
        AniUtil.sync();
        pluginHook.fire(PluginManager.SubscriptionEvent.UPDATED, current);
        return current.getReverseMatchAssignments();
    }

    /** 测试区使用正式的 Java 规则判定，不请求 RSS、不触发插件或写入路由记录。 */
    public List<List<String>> testReverseMatch(ReverseMatchTestDTO request) {
        List<String> titles = request.getTitles();
        List<ReverseMatchRule> rules = request.getRules();
        Assert.isTrue(titles != null && !titles.isEmpty() && titles.size() <= 100
                && titles.stream().allMatch(title -> StrUtil.isNotBlank(title) && title.length() <= 1024),
                "每次可测试 1 至 100 个标题，每个标题最多 1024 个字符");
        Assert.isTrue(rules != null && rules.size() <= 500, "每次最多测试 500 条规则");
        for (ReverseMatchRule rule : rules) {
            Assert.isTrue(rule != null && StrUtil.isAllNotBlank(rule.getPattern(), rule.getSubgroup())
                    && !MatchRuleUtil.isReverseMarker(rule.getSubgroup()), "请填写正则和有效的目标字幕组");
            try {
                Pattern.compile(rule.getPattern());
            } catch (PatternSyntaxException e) {
                throw new IllegalArgumentException("反匹配规则包含无效正则");
            }
        }
        Ani probe = new Ani().setReverseMatchEnabled(true).setReverseMatchRules(rules)
                .setDisabledReverseMatchSubgroups(request.getDisabledReverseMatchSubgroups())
                .setGlobalReverseMatch(request.isIncludeGlobal()).setReverseMatchMissBehavior("SKIP");
        return titles.stream().map(title -> MatchRuleUtil.evaluate(probe, title, "").subgroups()).toList();
    }

    public Map<String, Object> previewAni(Ani ani) {
        // 旧页面提交部分数据时，不能意外启用已经停用的组。
        boolean preserveDisabled = ani.getDisabledReverseMatchSubgroups() == null;
        boolean preserveOffsets = ani.getReverseMatchSubgroupOffsets() == null;
        DefaultAniFactory.normalize(ani);
        if (StrUtil.isBlank(ani.getUrl())) {
            throw new IllegalArgumentException("RSS 地址不能为空");
        }
        boolean reverseEnabled = MatchRuleUtil.isReverseEnabled(ani);
        if (reverseEnabled) {
            AniUtil.ANI_LIST.stream().filter(saved -> Objects.equals(saved.getId(), ani.getId())).findFirst()
                    .ifPresent(saved -> {
                        if (preserveDisabled) ani.setDisabledReverseMatchSubgroups(saved.getDisabledReverseMatchSubgroups());
                        if (preserveOffsets) ani.setReverseMatchSubgroupOffsets(saved.getReverseMatchSubgroupOffsets());
                        MatchRuleUtil.mergeAssignments(saved, ani);
                    });
        }
        List<Item> items = ItemsUtil.getItems(ani);

        // 预览会逐个条目检查本地目录，启用单轮缓存避免重复列目录与下载路径计算。
        DownloadService.beginPass();
        String downloadPath;
        try {
            downloadPath = downloadService.getDownloadPath(ani);
            for (Item item : items) {
                item.setHasDownloaded(false);
                File torrent = TorrentUtil.getTorrent(ani, item);
                if (torrent.exists()) {
                    item.setHasDownloaded(true)
                            .setTorrentPath(torrent.getAbsolutePath());
                    continue;
                }
                if (downloadService.itemDownloaded(ani, item, downloadPath, List.of())) {
                    item.setHasDownloaded(true);
                }
            }
        } finally {
            DownloadService.endPass();
        }

        List<Integer> omitList = ItemsUtil.omitList(ani, items);
        if (items.isEmpty()) {
            log.warn("预览未匹配到条目 {} {}", ani.getTitle(), HttpReq.safeUrl(ani.getUrl()));
        }

        Map<String, Object> preview = new LinkedHashMap<>();
        preview.put("downloadPath", downloadPath);
        preview.put("items", items);
        preview.put("omitList", omitList);
        if (reverseEnabled) preview.put("reverseMatchAssignments", ani.getReverseMatchAssignments());
        return preview;
    }

    public Map<String, Object> downloadPath(Ani ani) {
        String downloadPath = downloadService.getDownloadPath(ani);

        boolean change = false;
        Optional<Ani> first = AniUtil.ANI_LIST.stream()
                .filter(it -> it.getId().equals(ani.getId()))
                .findFirst();
        if (first.isPresent()) {
            Ani oldAni = ObjectUtil.clone(first.get());
            // 只在名称改变时移动
            oldAni.setSeason(ani.getSeason());
            String oldDownloadPath = downloadService.getDownloadPath(oldAni);
            change = !downloadPath.equals(oldDownloadPath);
        }

        return Map.of(
                "change", change,
                "downloadPath", downloadPath
        );
    }

    public void importAni(ImportAniDataDTO dto) {
        List<Ani> aniList = dto.getAniList();
        if (aniList.isEmpty()) {
            throw new IllegalArgumentException("导入列表为空");
        }

        ImportAniDataDTO.Conflict conflict = dto.getConflict();

        for (Ani ani : aniList) {
            DefaultAniFactory.normalize(ani);
            String title = ani.getTitle();
            int season = ani.getSeason();
            Optional<Ani> first = AniUtil.ANI_LIST.stream()
                    .filter(it -> Objects.equals(it.getTitle(), title) && Objects.equals(it.getSeason(), season))
                    .findFirst();

            if (first.isEmpty()) {
                String image = ani.getImage();
                String cover = AniUtil.saveCover(image);
                ani.setCover(cover)
                        .setId(UUID.fastUUID().toString());
                AniUtil.ANI_LIST.add(ani);
                continue;
            }

            if (conflict == ImportAniDataDTO.Conflict.SKIP) {
                log.info("存在冲突，已跳过 {} 第{}季", title, season);
                continue;
            }

            log.info("存在冲突，已替换 {} 第{}季", title, season);
            String image = ani.getImage();
            String cover = AniUtil.saveCover(image);
            ani.setCover(cover);

            String[] ignoreProperties = new String[]{"id", "currentEpisodeNumber", "lastDownloadTime"};
            Ani current = first.get();
            synchronized (current) {
                MatchRuleUtil.mergeAssignments(current, ani);
                BeanUtil.copyProperties(ani, current, ignoreProperties);
            }
        }

        AniUtil.sync();
    }
}
