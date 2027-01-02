package mint.soda.service;

import mint.soda.cache.CacheUtils;
import mint.soda.commons.GroupRegexUtils;
import mint.soda.entity.Ani;
import mint.soda.entity.Mikan;
import mint.soda.entity.MikanInfo;
import mint.soda.util.other.AniUtil;
import mint.soda.util.other.ConfigUtil;
import cn.hutool.core.util.ReUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.http.HtmlUtil;
import cn.hutool.http.HttpUtil;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

@Service
public class MikanService {
    private static final int FIRST_YEAR = 2020;
    private static final List<String> SEASONS = List.of("冬", "春", "夏", "秋");

    public static String getMikanHost() {
        String host = StrUtil.blankToDefault(ConfigUtil.CONFIG.getMikanHost(), "https://mikanani.me");
        return StrUtil.removeSuffix(host.trim(), "/");
    }

    public Mikan list(String text, Mikan.Season season) {
        return search(text, season);
    }

    /** 从下一季度倒序生成至 2020 年冬季，默认仍选中当前季度。 */
    static List<Mikan.Season> buildSeasons(YearMonth now, Mikan.Season requested) {
        boolean useCurrent = requested == null || requested.getYear() == null || StrUtil.isBlank(requested.getSeason());
        List<Mikan.Season> seasons = new ArrayList<>();
        // 提前开放下一季度，秋季时自动跨年到次年冬季。
        for (YearMonth month = now.plusMonths(3); month.getYear() >= FIRST_YEAR; month = month.minusMonths(3)) {
            // 一月冬、四月春、七月夏、十月秋。
            int year = month.getYear();
            String name = SEASONS.get((month.getMonthValue() - 1) / 3);
            boolean selected = useCurrent ? month.equals(now)
                    : requested.getYear() == year && name.equals(requested.getSeason());
            seasons.add(new Mikan.Season()
                    .setYear(year)
                    .setSeason(name)
                    .setSeasonLabel(year + " " + name)
                    .setSelect(selected));
        }
        return seasons;
    }

    /** 关键词和精确 ID 搜索不限制季度，清空搜索时仍可回到之前选择的季度。 */
    public Mikan search(String text, Mikan.Season season) {
        MikanClient client = new MikanClient(getMikanHost());
        List<Mikan.Season> seasons = buildSeasons(YearMonth.now(MikanClient.SITE_ZONE), season);
        List<Mikan.Week> weeks;
        if (StrUtil.isBlank(text)) {
            // 下拉框仅展示 2020 年起的季度，仍允许调用方显式查询更早的年份。
            Mikan.Season selected = seasons.stream().filter(Mikan.Season::getSelect).findFirst().orElse(season);
            weeks = client.listSeason(selected);
        } else {
            String keyword = HtmlUtil.unescape(text).trim();
            String id = ReUtil.get("^id:\\s*([1-9]\\d*)$", keyword, 1);
            List<MikanInfo> results = new ArrayList<>();
            if (id != null) {
                // 只过滤搜索结果，已有订阅仍可通过详情接口补全元数据。
                MikanInfo detail = client.getDetail(id);
                if (!detail.getGroups().isEmpty()) {
                    results.add(detail);
                }
            } else {
                results = client.searchTitles(keyword);
            }
            weeks = results.isEmpty() ? List.of() : List.of(new Mikan.Week().setWeekLabel("Search").setItems(results));
        }

        // 按蜜柑 RSS 中的番剧编号识别已订阅项。
        Set<String> ids = AniUtil.ANI_LIST.stream()
                .map(AniUtil::getBangumiId)
                .filter(StrUtil::isNotBlank)
                .collect(Collectors.toSet());
        int total = 0;
        for (Mikan.Week week : weeks) {
            total += week.getItems().size();
            for (MikanInfo info : week.getItems()) {
                info.setExists(ids.contains(MikanClient.bangumiId(info.getUrl())));
            }
        }
        return new Mikan().setWeeks(weeks).setTotalItem(total).setSeasons(seasons);
    }

    /** 全部资源分页合并后再生成字幕组匹配规则，避免漏掉后续页中的版本。 */
    public List<Mikan.Group> getGroups(String url) {
        MikanClient client = new MikanClient(getMikanHost());
        List<Mikan.Group> groups = client.listGroups(MikanClient.bangumiId(url));
        for (Mikan.Group group : groups) {
            group.setGroupRegex(GroupRegexUtils.toGroupRegx(group.getItems(), Mikan.Item::getTitle));
        }
        return groups;
    }

    private record DetailKey(String host, String id) {}

    /** 补全订阅时复用详情，避免缺少 Bangumi 链接的模板逐集请求蜜柑。返回值只读。 */
    public static MikanInfo getMikanInfo(String bangumiId) {
        DetailKey key = new DetailKey(getMikanHost(), MikanClient.bangumiId(bangumiId));
        Optional<MikanInfo> result = CacheUtils.computeIfAbsent(key,
                info -> info.isPresent() && StrUtil.isNotBlank(info.get().getBgmUrl())
                        ? TimeUnit.MINUTES.toMillis(10) : TimeUnit.SECONDS.toMillis(30),
                () -> {
                    try {
                        return Optional.of(new MikanClient(key.host()).getDetail(key.id()));
                    } catch (RuntimeException e) {
                        return Optional.empty();
                    }
                });
        return result.orElseThrow(() -> new IllegalStateException("获取蜜柑番剧详情失败"));
    }

    /** 从现有 RSS 地址补全蜜柑标题、Bangumi 链接和指定字幕组名称。 */
    public static void getMikanInfo(Ani ani, String subgroupId) {
        String bangumiId = AniUtil.getBangumiId(ani);
        if (StrUtil.isBlank(bangumiId)) {
            return;
        }
        MikanInfo info = getMikanInfo(bangumiId);
        ani.setMikanTitle(info.getTitle());
        if (StrUtil.isNotBlank(info.getBgmUrl())) ani.setBgmUrl(info.getBgmUrl());
        for (Mikan.Group group : info.getGroups()) {
            if (Objects.equals(subgroupId, group.getSubgroupId())) {
                ani.setSubgroup(group.getLabel());
                break;
            }
        }
    }

    /** 从 RSS 地址提取字幕组编号，兼容不同大小写的参数名。 */
    public static String getSubgroupId(String url) {
        Map<String, String> params = HttpUtil.decodeParamMap(url, StandardCharsets.UTF_8);
        for (Map.Entry<String, String> entry : params.entrySet()) {
            if ("subgroupid".equalsIgnoreCase(entry.getKey())) {
                return entry.getValue();
            }
        }
        return "";
    }
}
