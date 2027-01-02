package mint.soda.service.support;

import mint.soda.entity.Ani;
import mint.soda.entity.ReverseMatchAssignment;
import mint.soda.entity.StandbyRss;
import mint.soda.entity.torrent.TorrentsInfo;
import mint.soda.enums.NotificationStatusEnum;
import mint.soda.enums.TorrentsTagEnum;
import mint.soda.plugin.PluginHook;
import mint.soda.plugin.PluginHooks;
import mint.soda.util.other.AniUtil;
import mint.soda.util.other.ConfigUtil;
import mint.soda.util.other.MatchRuleUtil;
import mint.soda.util.other.NotificationStatusUtil;
import mint.soda.util.other.NotificationUtil;
import mint.soda.util.other.TorrentUtil;
import cn.hutool.core.util.StrUtil;
import lombok.extern.slf4j.Slf4j;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * 下载完成通知与完结迁移。
 * <p>
 * 从下载服务中拆出：下载服务只负责“把种子交给下载器”，完成通知、字幕组反查与
 * 完结后迁移属于独立的收尾流程，改动频率与触发时机都不同。
 */
@Slf4j
public final class DownloadNotifier {

    private DownloadNotifier() {
    }

    /**
     * 处理下载完成：打标签防重复、推断字幕组、发送通知并执行完结迁移。
     *
     * @param torrentsInfo 种子信息
     * @param resolver     由下载路径反查订阅
     */
    public static void completed(TorrentsInfo torrentsInfo, Function<TorrentsInfo, Optional<Ani>> resolver) {
        if (!Boolean.TRUE.equals(torrentsInfo.finished())) {
            return;
        }
        List<String> tags = torrentsInfo.getTagList();
        // 完成标签是幂等标记，重复通知会打扰用户。
        if (tags.contains(TorrentsTagEnum.DOWNLOAD_COMPLETE.getValue())) {
            return;
        }
        if (!Boolean.TRUE.equals(TorrentUtil.addTags(torrentsInfo, TorrentsTagEnum.DOWNLOAD_COMPLETE.getValue()))) {
            return;
        }
        // 合集任务没有对应的订阅，跳过反查订阅、通知与完结迁移。
        if (tags.contains(TorrentsTagEnum.COLLECTION.getValue())) {
            return;
        }

        Optional<Ani> aniOpt = resolver.apply(torrentsInfo);
        if (aniOpt.isEmpty()) {
            log.debug("未能获取番剧对象: {}", torrentsInfo.getName());
            return;
        }
        Ani ani = aniOpt.get();

        String subgroup = resolveSubgroup(ani, tags, torrentsInfo.getHash());
        Ani notification = NotificationStatusUtil.withSubgroup(ani, subgroup);

        String source = tags.contains(TorrentsTagEnum.STANDBY_RSS.getValue()) ? "备用RSS" : "";
        String text = NotificationStatusUtil.text(NotificationStatusEnum.DOWNLOAD_END, notification,
                torrentsInfo.getName(), source);
        NotificationUtil.send(ConfigUtil.CONFIG, notification, text, NotificationStatusEnum.DOWNLOAD_END);

        PluginHooks.downloadEvent(PluginHook.DownloadEvent.COMPLETED, ani,
                PluginHooks.downloadSnapshot(ani,
                        StrUtil.nullToEmpty(torrentsInfo.getHash()),
                        torrentsInfo.getName(), torrentsInfo.getName(), subgroup,
                        null, StrUtil.nullToEmpty(torrentsInfo.getSavePath()), tags, null));

        try {
            AniUtil.completed(ani);
        } catch (Exception e) {
            log.error("番剧完结迁移失败 {}", ani.getTitle());
            log.error(e.getMessage(), e);
        }
    }

    /** 优先使用提交时确认的处理组。旧记录用种子哈希反查，多组时再由标签消歧。 */
    private static String resolveSubgroup(Ani ani, List<String> tags, String hash) {
        if (MatchRuleUtil.isReverseEnabled(ani) && StrUtil.isNotBlank(hash) && ani.getReverseMatchAssignments() != null) {
            Set<String> confirmed = new LinkedHashSet<>();
            Set<String> remembered = new LinkedHashSet<>();
            for (ReverseMatchAssignment record : ani.getReverseMatchAssignments()) {
                if (record == null || StrUtil.isBlank(record.getInfoHash())) continue;
                if (hash.equalsIgnoreCase(record.getDownloadHash()) && validGroup(record.getDownloadSubgroup())) {
                    confirmed.add(record.getDownloadSubgroup());
                } else if (StrUtil.isBlank(record.getDownloadHash()) && hash.equalsIgnoreCase(record.getInfoHash())
                        && validGroup(record.getSubgroup())) {
                    remembered.add(record.getSubgroup());
                }
            }
            Set<String> groups = confirmed.isEmpty() ? remembered : confirmed;
            if (groups.size() > 1) {
                groups.retainAll(tags);
                if (groups.size() != 1) return "未知字幕组";
            }
            if (groups.size() == 1) return groups.iterator().next();
        }
        Set<String> labels = new LinkedHashSet<>();
        for (StandbyRss rss : Optional.ofNullable(ani.getStandbyRssList()).orElseGet(List::of)) {
            if (rss != null && validGroup(rss.getLabel())) labels.add(rss.getLabel());
        }
        for (String tag : tags) if (labels.contains(tag)) return tag;
        return validGroup(ani.getSubgroup()) ? ani.getSubgroup() : "未知字幕组";
    }

    private static boolean validGroup(String group) {
        return StrUtil.isNotBlank(group) && !MatchRuleUtil.isReverseMarker(group);
    }
}
