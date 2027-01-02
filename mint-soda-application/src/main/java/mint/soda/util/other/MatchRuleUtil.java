package mint.soda.util.other;

import mint.soda.entity.Ani;
import mint.soda.entity.Config;
import mint.soda.entity.Item;
import mint.soda.entity.ReverseMatchAssignment;
import mint.soda.entity.ReverseMatchRule;
import mint.soda.enums.StringEnum;
import mint.soda.plugin.PluginHooks;
import cn.hutool.core.util.ReUtil;
import cn.hutool.core.util.StrUtil;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Shared item filtering for RSS downloads and collection previews. */
@Slf4j
public final class MatchRuleUtil {
    private static final Config CONFIG = ConfigUtil.CONFIG;

    /**
     * 把订阅字幕组写成该值时，视为“反匹配订阅”：条目按反匹配规则路由到目标字幕组。
     * <p>
     * 英文标识 {@code REVERSE_MATCH} 同样接受，避免导入的配置因大小写或本地化失效。
     */
    public static final String REVERSE_MATCH_SUBGROUP = "反匹配";
    private static final String REVERSE_MATCH_ALIAS = "REVERSE_MATCH";
    /**
     * 单条订阅保留的路由记录上限。
     */
    private static final int MAX_ASSIGNMENTS = 500;
    private static final Pattern SUBGROUP_RULE = Pattern.compile(StringEnum.SUBGROUP_REG_STR);

    private MatchRuleUtil() {
    }

    /**
     * Applies the configured rule priority: reverse match, global match, then exclusions.
     * Local inclusion rules remain a required condition for the normal matching path.
     */
    public static Evaluation evaluate(Ani ani, String title, String subgroupName) {
        boolean reverseEnabled = isReverseEnabled(ani);
        // 反匹配标记本身不是字幕组，后续判定统一使用占位名。
        String currentSubgroup = plainSubgroup(subgroupName);
        if (reverseEnabled) {
            LinkedHashSet<String> targets = new LinkedHashSet<>();
            if (Boolean.TRUE.equals(ani.getReverseMatchEnabled()) || isReverseMarker(ani.getSubgroup())) {
                collectTargets(ani.getReverseMatchRules(), title, subgroupName, targets);
            }
            if (Boolean.TRUE.equals(ani.getGlobalReverseMatch()) || isReverseMarker(ani.getSubgroup())) {
                collectTargets(CONFIG.getGlobalReverseMatchRules(), title, subgroupName, targets);
            }
            if (!targets.isEmpty()) {
                // 命中后才过滤停用组，避免 NORMAL / ALLOW 把已停用的资源重新放行。
                Set<String> disabled = ani.getDisabledReverseMatchSubgroups();
                if (disabled != null && !disabled.isEmpty()) targets.removeIf(disabled::contains);
                if (targets.isEmpty()) return Evaluation.reject(currentSubgroup);
                return new Evaluation(true, targets.getFirst(), List.copyOf(targets));
            }

            // 订阅未单独指定时跟随设置中的全局默认。
            String missBehavior = StrUtil.blankToDefault(
                    ani.getReverseMatchMissBehavior(),
                    StrUtil.blankToDefault(CONFIG.getReverseMatchMissBehavior(), "SKIP"));
            if ("ALLOW".equalsIgnoreCase(missBehavior)) {
                return Evaluation.accept(currentSubgroup);
            }
            if (!"NORMAL".equalsIgnoreCase(missBehavior)) {
                return Evaluation.reject(currentSubgroup);
            }
        }

        List<String> localMatch = applicableRules(ani.getMatch(), currentSubgroup);
        if (!localMatch.isEmpty() && !matchesAll(localMatch, title)) {
            return Evaluation.reject(currentSubgroup);
        }

        if (Boolean.TRUE.equals(ani.getGlobalMatch())) {
            List<String> globalMatch = applicableRules(CONFIG.getGlobalMatch(), currentSubgroup);
            if (!globalMatch.isEmpty()) {
                // A positive global match has higher priority than exclusion rules.
                return matchesAll(globalMatch, title)
                        ? Evaluation.accept(currentSubgroup)
                        : Evaluation.reject(currentSubgroup);
            }
        }

        if (matchesAny(ani.getExclude(), title, currentSubgroup)) {
            return Evaluation.reject(currentSubgroup);
        }
        if (Boolean.TRUE.equals(ani.getGlobalExclude())
                && matchesAny(CONFIG.getExclude(), title, currentSubgroup)) {
            return Evaluation.reject(currentSubgroup);
        }
        return Evaluation.accept(currentSubgroup);
    }

    /**
     * 订阅是否按反匹配规则路由条目：显式开关、全局开关或字幕组标记三者之一。
     *
     * @param ani 订阅
     * @return 是否启用反匹配
     */
    public static boolean isReverseEnabled(Ani ani) {
        if (ani == null) {
            return false;
        }
        return Boolean.TRUE.equals(ani.getReverseMatchEnabled())
                || Boolean.TRUE.equals(ani.getGlobalReverseMatch())
                || isReverseMarker(ani.getSubgroup());
    }

    /**
     * 字幕组是否为反匹配标记。
     *
     * @param subgroup 字幕组
     * @return 是否为标记
     */
    public static boolean isReverseMarker(String subgroup) {
        if (StrUtil.isBlank(subgroup)) {
            return false;
        }
        String value = subgroup.trim();
        return REVERSE_MATCH_SUBGROUP.equals(value) || REVERSE_MATCH_ALIAS.equalsIgnoreCase(value);
    }

    /** 只有本条目实际命中反匹配并通过过滤才参与选种；历史记录、组名和版本号均不能触发。 */
    public static boolean isReverseHit(Ani ani, Item item) {
        return item != null && item.getReverseMatchSubgroups() != null
                && !item.getReverseMatchSubgroups().isEmpty() && isReverseEnabled(ani);
    }

    /** 下载器回调不再持有原条目，必须同时核对任务哈希和目标组，不能只看标签。 */
    public static boolean isRememberedTorrent(Ani ani, String hash, String group) {
        if (!isReverseEnabled(ani) || StrUtil.hasBlank(hash, group) || ani.getReverseMatchAssignments() == null) {
            return false;
        }
        return ani.getReverseMatchAssignments().stream().anyMatch(record -> record != null
                && hash.equalsIgnoreCase(record.getInfoHash()) && group.equals(record.getSubgroup()));
    }

    /** 只在实际提交的主组上绑定任务，不改选种键，也不把同一种子的次组当成下载组。 */
    public static void rememberDownload(Ani ani, Item item, String subgroup) {
        if (!isReverseHit(ani, item) || StrUtil.hasBlank(item.getInfoHash(), item.getDownloadHash())) return;
        String primary = item.getReverseMatchSubgroups().getFirst();
        Set<Double> episodes = new HashSet<>(ItemsUtil.episodeValues(item));
        synchronized (ani) {
            if (ani.getReverseMatchAssignments() == null) return;
            for (ReverseMatchAssignment record : ani.getReverseMatchAssignments()) {
                if (record != null && primary.equals(record.getSubgroup()) && episodes.contains(record.getEpisode())
                        && item.getInfoHash().equalsIgnoreCase(record.getInfoHash())) {
                    record.setDownloadHash(item.getDownloadHash()).setDownloadSubgroup(subgroup);
                }
            }
        }
    }

    /** RSS 和合集共用同一路由；插件按实际字幕组过滤，一个资源只改写和重命名一次。 */
    public static boolean route(Ani ani, Item item, Evaluation result) {
        item.setReverseMatchSubgroups(null).setRevisionV2(false);
        if (!result.accepted()) return false;
        if (!result.reverseMatched()) {
            item.setSubgroup(result.subgroup());
            return PluginHooks.accepts(ani, item);
        }
        List<String> accepted = new ArrayList<>();
        for (String subgroup : result.subgroups()) {
            item.setSubgroup(subgroup);
            if (PluginHooks.accepts(ani, item)) accepted.add(subgroup);
        }
        if (accepted.isEmpty()) return false;
        item.setSubgroup(accepted.getFirst()).setReverseMatchSubgroups(List.copyOf(accepted));
        return true;
    }

    private record AssignmentKey(double episode, String subgroup) {}

    private static LinkedHashMap<AssignmentKey, ReverseMatchAssignment> assignmentIndex(Ani ani, Ani offsets, Ani legacy) {
        LinkedHashMap<AssignmentKey, ReverseMatchAssignment> records = new LinkedHashMap<>();
        if (ani.getReverseMatchAssignments() != null) {
            for (ReverseMatchAssignment record : ani.getReverseMatchAssignments()) {
                if (record == null || record.getEpisode() == null || StrUtil.isBlank(record.getSubgroup())) continue;
                String group = record.getSubgroup().trim();
                int current = RenameUtil.reverseSubgroupOffset(offsets, group);
                int original = record.getSubgroupOffset() == null
                        ? RenameUtil.reverseSubgroupOffset(legacy, group) : record.getSubgroupOffset();
                double episode = record.getEpisode() - original + current;
                // 重新建立索引而不是原地修改，避免偏移 +1 时覆盖相邻集的记忆。
                if (original != current || record.getSubgroupOffset() == null) {
                    record = new ReverseMatchAssignment().setEpisode(episode).setSubgroup(group).setSubgroupOffset(current)
                            .setDownloadHash(record.getDownloadHash()).setDownloadSubgroup(record.getDownloadSubgroup())
                            .setTitle(record.getTitle()).setInfoHash(record.getInfoHash()).setUpdatedAt(record.getUpdatedAt());
                }
                records.put(new AssignmentKey(episode, group), record);
            }
        }
        return records;
    }

    /** 编辑和预览使用服务端已有的选择，旧页面缺少记录时不能清空新记忆。 */
    public static void mergeAssignments(Ani saved, Ani draft) {
        if (!isReverseEnabled(draft)) {
            // 关闭反匹配时只保留旧记录，不让普通预览或编辑更新选种。
            draft.setReverseMatchAssignments(saved.getReverseMatchAssignments() == null ? List.of() : saved.getReverseMatchAssignments());
            return;
        }
        var records = assignmentIndex(saved, draft, saved);
        assignmentIndex(draft, draft, saved).forEach((key, value) -> {
            ReverseMatchAssignment current = records.get(key);
            if (current == null || current.getInfoHash() == null) {
                records.put(key, value);
                return;
            }
            // 保存预览时允许普通版升级到 V2；旧页面不能反向覆盖新记忆。
            if (Objects.equals(current.getInfoHash(), value.getInfoHash())) return;
            boolean upgrade = StrUtil.isNotBlank(value.getInfoHash()) && RenameUtil.isV2Release(value.getTitle())
                    && !RenameUtil.isV2Release(current.getTitle());
            boolean reset = "".equals(value.getInfoHash()) && Objects.equals(value.getUpdatedAt(), current.getUpdatedAt());
            if (reset) value.setDownloadHash(null).setDownloadSubgroup(null);
            if (upgrade || reset) records.putLast(key, value);
        });
        updateAssignments(draft, records);
    }

    private static void updateAssignments(Ani ani, LinkedHashMap<AssignmentKey, ReverseMatchAssignment> records) {
        while (records.size() > MAX_ASSIGNMENTS) records.pollFirstEntry();
        List<ReverseMatchAssignment> updated = new ArrayList<>(records.values());
        if (!Objects.equals(ani.getReverseMatchAssignments(), updated)) ani.setReverseMatchAssignments(updated);
    }

    private static boolean conflicts(Map<AssignmentKey, ReverseMatchAssignment> records, List<Double> episodes,
                                     String group, String hash) {
        for (double episode : episodes) {
            ReverseMatchAssignment saved = records.get(new AssignmentKey(episode, group));
            if (saved != null && StrUtil.isNotBlank(saved.getInfoHash()) && !hash.equalsIgnoreCase(saved.getInfoHash())) {
                return true;
            }
        }
        return false;
    }

    private static void remember(Ani ani, LinkedHashMap<AssignmentKey, ReverseMatchAssignment> records,
                                 AssignmentKey key, Item item, long now) {
        records.putLast(key, new ReverseMatchAssignment().setEpisode(key.episode()).setSubgroup(key.subgroup())
                .setSubgroupOffset(RenameUtil.reverseSubgroupOffset(ani, key.subgroup()))
                .setInfoHash(item.getInfoHash()).setTitle(StrUtil.nullToEmpty(item.getTitle())).setUpdatedAt(now));
    }

    /** 先跨主备源选出单目标修正版，再应用普通版记忆，避免先遍历到的旧版锁住这一集。 */
    private static Map<AssignmentKey, Item> preferV2(Ani ani, List<Item> candidates,
                                                      LinkedHashMap<AssignmentKey, ReverseMatchAssignment> records,
                                                      long now) {
        Map<AssignmentKey, Item> winners = new LinkedHashMap<>();
        for (Item item : candidates) {
            List<String> groups = item.getReverseMatchSubgroups();
            if (groups == null || groups.size() != 1 || item.getEpisode() == null || ItemsUtil.isCollection(item)
                    || StrUtil.isBlank(item.getInfoHash()) || !item.isRevisionV2()) continue;
            AssignmentKey key = new AssignmentKey(item.getEpisode(), groups.getFirst());
            if (winners.containsKey(key)) continue;
            ReverseMatchAssignment saved = records.get(key);
            if (saved != null && StrUtil.isNotBlank(saved.getInfoHash()) && RenameUtil.isV2Release(saved.getTitle())) {
                // 已选的 V2 优先于其他同级修正版，即使暂时不在源中也不降级。
                if (!item.getInfoHash().equalsIgnoreCase(saved.getInfoHash())) continue;
            } else {
                remember(ani, records, key, item, now);
            }
            winners.put(key, item);
        }
        return winners;
    }

    /** 同一目标组和集数：V2 优先，其次保留记忆，最后按来源与发布时间选择。 */
    static List<Item> selectReverseTorrents(Ani ani, List<Item> candidates) {
        if (!isReverseEnabled(ani) || candidates.isEmpty()) return candidates;
        if (candidates.stream().anyMatch(item -> !isReverseHit(ani, item))) {
            throw new IllegalArgumentException("反匹配选种只接受命中反匹配的条目");
        }
        LinkedHashMap<AssignmentKey, ReverseMatchAssignment> records = assignmentIndex(ani, ani, ani);
        Map<AssignmentKey, Set<String>> sources = new LinkedHashMap<>();
        Set<AssignmentKey> selectedKeys = new HashSet<>();
        List<Item> selected = new ArrayList<>();
        long now = System.currentTimeMillis();
        Map<AssignmentKey, Item> corrections = preferV2(ani, candidates, records, now);
        for (Item item : candidates) {
            List<String> targets = item.getReverseMatchSubgroups();
            String hash = item.getInfoHash();
            List<Double> episodes = ItemsUtil.episodeValues(item);
            if (StrUtil.isBlank(hash) || episodes.isEmpty()) continue;
            AssignmentKey primary = new AssignmentKey(item.getEpisode(), targets.getFirst());
            sources.computeIfAbsent(primary, ignored -> new LinkedHashSet<>()).addAll(item.getRssSources());
            Item correction = corrections.get(primary);
            if (correction != null && correction != item) continue;
            // 首组已决定实际偏移和文件名。已有记忆优先，不能把被淘汰的版本改派给次组。
            if (selectedKeys.contains(primary) || conflicts(records, episodes, primary.subgroup(), hash)) continue;
            selectedKeys.add(primary);
            List<String> groups = new ArrayList<>();
            for (String group : targets) {
                if (!group.equals(primary.subgroup()) && conflicts(records, episodes, group, hash)) continue;
                groups.add(group);
                for (double episode : episodes) {
                    AssignmentKey key = new AssignmentKey(episode, group);
                    ReverseMatchAssignment saved = records.get(key);
                    if (saved != null && StrUtil.isNotBlank(saved.getInfoHash())) continue;
                    remember(ani, records, key, item, now);
                }
            }
            selected.add(item.setReverseMatchSubgroups(List.copyOf(groups)));
        }
        // 即使备源发布的是另一个版本，也要保留该集在备源的发布信息。
        for (Item item : selected) {
            AssignmentKey key = new AssignmentKey(item.getEpisode(), item.getReverseMatchSubgroups().getFirst());
            item.setRssSources(new ArrayList<>(sources.get(key)));
            // 选种结束后再恢复下载器哈希，避免插件改名后只能依赖种子记录判断进度。
            ReverseMatchAssignment saved = records.get(key);
            if (saved != null && item.getInfoHash().equalsIgnoreCase(saved.getInfoHash())) {
                item.setDownloadHash(saved.getDownloadHash());
            }
        }
        // 本轮结束再淘汰，避免长列表把本轮尚未处理的选择提前挤出。
        updateAssignments(ani, records);
        return selected;
    }

    public static boolean accepts(Ani ani, String title, String subgroupName) {
        return evaluate(ani, title, subgroupName).accepted();
    }

    private static void collectTargets(List<ReverseMatchRule> rules, String title, String source, Set<String> targets) {
        if (rules == null) return;
        for (ReverseMatchRule rule : rules) {
            if (rule == null || StrUtil.isBlank(rule.getPattern())) continue;
            String target = StrUtil.blankToDefault(rule.getSubgroup(), source);
            if (isReverseMarker(target) || (isReverseMarker(source) && "未知字幕组".equals(target))) continue;
            target = StrUtil.blankToDefault(target, "未知字幕组").trim();
            if (!targets.contains(target) && contains(rule.getPattern(), title)) targets.add(target);
        }
    }

    /**
     * 反匹配标记只是开关，不能当作字幕组写入条目或标签；其余值原样返回。
     */
    private static String plainSubgroup(String subgroup) {
        return isReverseMarker(subgroup) ? "未知字幕组" : StrUtil.nullToEmpty(subgroup);
    }

    private static List<String> applicableRules(List<String> rules, String subgroupName) {
        if (rules == null || rules.isEmpty()) {
            return List.of();
        }
        List<String> result = null;
        for (String rule : rules) {
            String mapped = mapSubgroup(rule, subgroupName);
            if (StrUtil.isNotBlank(mapped)) {
                if (result == null) {
                    result = new ArrayList<>(Math.min(rules.size(), 8));
                }
                result.add(mapped);
            }
        }
        return result == null ? List.of() : result;
    }

    private static String mapSubgroup(String rule, String subgroupName) {
        if (StrUtil.isBlank(rule)) {
            return "";
        }
        String[] scoped = splitScopedRule(rule);
        if (scoped == null) {
            return rule;
        }
        return scoped[0].equals(subgroupName) ? scoped[1] : "";
    }

    /**
     * 拆分 {@code {{字幕组}}:正则} 形式的规则，普通规则返回 null。
     * <p>
     * 直接按分隔符拆分避免每条规则、每个条目都走正则匹配，遇到换行等特殊输入再回退正则。
     */
    private static String[] splitScopedRule(String rule) {
        if (rule.startsWith("{{") && rule.indexOf('\n') < 0) {
            int end = rule.lastIndexOf("}}:");
            if (end > 2 && end + 3 < rule.length()) {
                return new String[]{rule.substring(2, end), rule.substring(end + 3)};
            }
            return null;
        }
        Matcher matcher = SUBGROUP_RULE.matcher(rule);
        if (matcher.matches()) {
            return new String[]{matcher.group(1), matcher.group(2)};
        }
        return null;
    }

    private static boolean matchesAny(List<String> rules, String title, String subgroupName) {
        for (String rule : applicableRules(rules, subgroupName)) {
            if (contains(rule, title)) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchesAll(List<String> rules, String title) {
        for (String rule : rules) {
            if (!contains(rule, title)) {
                return false;
            }
        }
        return true;
    }

    private static boolean contains(String regex, String title) {
        try {
            return ReUtil.contains(regex, title);
        } catch (Exception e) {
            log.warn("匹配规则正则无效: {}", regex);
            return false;
        }
    }

    public record Evaluation(boolean accepted, String subgroup, List<String> subgroups) {
        public boolean reverseMatched() {
            return accepted && !subgroups.isEmpty();
        }

        private static Evaluation accept(String subgroup) {
            return new Evaluation(true, subgroup, List.of());
        }

        private static Evaluation reject(String subgroup) {
            return new Evaluation(false, subgroup, List.of());
        }
    }
}
