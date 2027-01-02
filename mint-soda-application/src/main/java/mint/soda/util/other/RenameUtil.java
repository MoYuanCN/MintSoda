package mint.soda.util.other;

import mint.soda.commons.NumberFormatUtils;
import mint.soda.entity.*;
import mint.soda.enums.StringEnum;
import cn.hutool.core.lang.Opt;
import cn.hutool.core.lang.func.Func1;
import cn.hutool.core.lang.func.LambdaUtil;
import cn.hutool.core.text.StrFormatter;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.ReUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.http.HtmlUtil;
import lombok.extern.slf4j.Slf4j;
import wushuo.tmdb.api.entity.TmdbEpisode;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
public class RenameUtil {
    private static final Config CONFIG = ConfigUtil.CONFIG;
    // 识别 01v2、[V2]、第01话 V2 等发布标记，排除 AV2、V20、V2.0 等非修订号。
    private static final String V2_TOKEN = "(?i)(?<![a-z])v2(?=$|[\\s\\p{Punct}【】（）话話集])(?!\\.\\d)";
    private static final Pattern RELEASE_V2 = Pattern.compile(V2_TOKEN);
    private static final Pattern V2_EPISODE = Pattern.compile("(?:^|[\\s._\\[【(第-])(\\d{1,3}(?:\\.5)?)[\\s_]*" + V2_TOKEN);
    private static final Pattern TRAILING_HASH = Pattern.compile("\\[([A-Z]|\\d){8}]$");
    private static final Map<Class<?>, String> FIELD_PLACEHOLDERS = new ConcurrentHashMap<>();
    public static final String REG_STR = "(.*|\\[.*])(( - |Vol |[Ee][Pp]?)\\d+(\\.5)?( ?\\(\\d+\\))?|【\\d+(\\.5)?】|\\[\\d+(\\.5)?( ?\\(\\d+\\))?( ?[vV]\\d)?( ?END)?( ?完)?( ?FIN)?]|第\\d+(\\.5)?[话話集]( - END)?|^\\[TOC].* \\d+|^六四位元字幕组.*★\\d+(\\.5)?★)";
    /**
     * 合集条目（小合集）的集数区间写法，例如 [01-06]、第1-3话、Anime 01-06。
     */
    private static final Pattern RANGE_BRACKET = Pattern.compile("[\\[【(（]\\s*(?<!\\d)(\\d{1,3})(?:\\.5)?\\s*[-~～至到]\\s*(\\d{1,3})(?:\\.5)?\\s*(?:合集|END|完)?\\s*[\\]】)）]");
    private static final Pattern RANGE_PREFIX = Pattern.compile("第?\\s*(?<!\\d)(\\d{1,3})\\s*[-~～至到]\\s*(\\d{1,3})(?:\\.5)?\\s*[话話集]");
    private static final Pattern RANGE_BARE = Pattern.compile("(?:^|[\\s\\[(（])(\\d{1,3})\\s*[-~～]\\s*(\\d{1,3})(?=[\\s\\[\\]()（）]|$)");
    private static final int MAX_RANGE_SPAN = 200;

    /**
     * 从标题中解析合集条目的起止集数。
     *
     * @param title 标题
     * @return 起止集数，单集或无法解析时返回 null
     */
    private static int[] parseEpisodeRange(String title) {
        if (StrUtil.isBlank(title)) {
            return null;
        }
        int[] range = matchRange(RANGE_BRACKET, title);
        if (range == null) {
            range = matchRange(RANGE_PREFIX, title);
        }
        if (range == null) {
            range = matchRange(RANGE_BARE, title);
        }
        return range;
    }

    private static int[] matchRange(Pattern pattern, String title) {
        Matcher matcher = pattern.matcher(title);
        while (matcher.find()) {
            int start = Integer.parseInt(matcher.group(1));
            int end = Integer.parseInt(matcher.group(2));
            if (end <= start || end - start > MAX_RANGE_SPAN) {
                continue;
            }
            return new int[]{start, end};
        }
        return null;
    }

    public static Boolean rename(Ani ani, Item item) {
        boolean reverseHit = MatchRuleUtil.isReverseHit(ani, item);
        int offset = ObjectUtil.defaultIfNull(ani.getOffset(), 0);
        if (reverseHit) offset = Math.addExact(offset, reverseSubgroupOffset(ani, item.getReverseMatchSubgroups().getFirst()));
        int season = ObjectUtil.defaultIfNull(ani.getSeason(), 1);
        String title = ani.getTitle();
        Boolean ova = Boolean.TRUE.equals(ani.getOva());

        if (ova) {
            title = renameDel(title);
            item.setReName(truncateFileName(title));
            return true;
        }

        Boolean customEpisode = Boolean.TRUE.equals(ani.getCustomEpisode());
        String customEpisodeStr = ani.getCustomEpisodeStr();
        Integer customEpisodeGroupIndex = ani.getCustomEpisodeGroupIndex();
        String renameTemplate = getRenameTemplate(ani);

        String subgroup = item.getSubgroup();
        subgroup = StrUtil.blankToDefault(subgroup, "未知字幕组");

        String itemTitle = item.getTitle();
        itemTitle = itemTitle.replace("\n", " ").trim();
        itemTitle = itemTitle.replace("\t", " ").trim();
        // 去除结尾的 8 位 Hash
        itemTitle = TRAILING_HASH.matcher(itemTitle).replaceAll("").trim();

        String e = null;
        int[] episodeRange = null;
        // 是否使用自定义剧规则
        if (customEpisode) {
            e = ReUtil.get(customEpisodeStr, itemTitle, customEpisodeGroupIndex);
            if (StrUtil.isBlank(e)) {
                episodeRange = parseEpisodeRange(itemTitle);
            }
        } else {
            // 合集条目优先按区间解析，单集标题再走原有规则。
            episodeRange = parseEpisodeRange(itemTitle);
            if (episodeRange == null) {
                e = ReUtil.get(REG_STR, itemTitle, 2);
                if (StrUtil.isBlank(e) && (reverseHit || StrUtil.isNotBlank(item.getTorrent()))) {
                    e = ReUtil.get(V2_EPISODE, itemTitle, 1);
                }
            }
        }

        if (episodeRange == null && StrUtil.isBlank(e)) {
            return false;
        }

        String episodeStr;
        if (episodeRange == null) {
            episodeStr = ReUtil.get("\\d+(\\.5)?", e, 0);
        } else {
            episodeStr = String.valueOf(episodeRange[0]);
        }
        if (StrUtil.isBlank(episodeStr)) {
            return false;
        }

        double episode = Double.parseDouble(episodeStr) + offset;
        double episodeEnd = episodeRange == null ? episode : episodeRange[1] + offset;
        item.setEpisode(episode);
        item.setEpisodeEnd(episodeEnd > episode ? episodeEnd : null);

        String seasonFormat = String.format("%02d", season);
        String episodeFormat;
        if (item.getEpisodeEnd() != null) {
            episodeFormat = String.format("%02d-%02d", (int) episode, (int) episodeEnd);
            episodeStr = (int) episode + "-" + (int) episodeEnd;
        } else {
            episodeFormat = String.format("%02d", (int) episode);
            episodeStr = String.valueOf((int) episode);
        }

        // x.5
        boolean is5 = ItemsUtil.is5(episode);

        boolean skip5 = Boolean.TRUE.equals(CONFIG.getSkip5());
        if (skip5 && is5) {
            return false;
        }

        if (is5) {
            episodeFormat = episodeFormat + ".5";
            episodeStr = episodeStr + ".5";
        }

        itemTitle = getName(itemTitle);

        String resolution = getResolution(itemTitle);

        renameTemplate = renameTemplate.replace("${episodeFormat}", episodeFormat);
        renameTemplate = renameTemplate.replace("${episode}", episodeStr);
        // 使用资源项的实时字幕组，可能来自反匹配规则而非订阅本身。
        renameTemplate = renameTemplate.replace("${subgroup}", subgroup);
        renameTemplate = renameTemplate.replace("${itemTitle}", itemTitle);
        renameTemplate = renameTemplate.replace("${resolution}", resolution);

        renameTemplate = replaceEpisodeTitle(renameTemplate, episode, ani);

        // 订阅字段、jpTitle、bgmId 与插件变量统一处理，避免各处重复拼接。
        renameTemplate = TemplateVariables.from(ani).apply(renameTemplate);

        List<Func1<Ani, Object>> list = List.of(
                Ani::getThemoviedbName
        );

        renameTemplate = replaceField(renameTemplate, ani, list);

        renameTemplate = renameDel(renameTemplate);

        String reName = getName(renameTemplate);

        item.setReName(truncateFileName(reName));
        return true;
    }

    public static boolean isV2Release(String title) {
        return title != null && RELEASE_V2.matcher(title).find();
    }

    /** 保留版本标记，避免旧任务占用同名目标。 */
    static String v2FileName(String name) {
        if (StrUtil.isBlank(name) || isV2Release(name)) return name;
        String suffix = " [V2]";
        int limit = ObjectUtil.defaultIfNull(CONFIG.getMaxFileNameBytes(), 0);
        if (limit <= 0) return name + suffix;
        if (limit <= suffix.length()) return truncateFileName("V2 " + name, limit);
        return truncateFileName(name, limit - suffix.length()) + suffix;
    }

    /**
     * 按 UTF-8 字节数截取主文件名，配置为空或小于等于 0 时不截断。
     */
    private static String truncateFileName(String name) {
        return truncateFileName(name, ObjectUtil.defaultIfNull(CONFIG.getMaxFileNameBytes(), 0));
    }

    private static String truncateFileName(String name, int limit) {
        if (limit <= 0 || name == null) {
            return name;
        }
        byte[] bytes = name.getBytes(StandardCharsets.UTF_8);
        if (bytes.length <= limit) {
            return name;
        }
        int end = Math.min(limit, bytes.length);
        // 若截断位置落在多字节字符中间，退到该字符首字节再截取。
        while (end > 0 && (bytes[end] & 0xC0) == 0x80) {
            end--;
        }
        return new String(bytes, 0, end, StandardCharsets.UTF_8).trim();
    }

    /**
     * 反匹配命中的字幕组可以有独立的集数偏移，叠加在订阅偏移之上。
     * <p>
     * 反匹配标记本身不是字幕组，也不应参与偏移，避免开关值被当成键。
     *
     * @param ani      订阅
     * @param subgroup 资源项字幕组
     * @return 该字幕组的额外偏移，未配置时为 0
     */
    static int reverseSubgroupOffset(Ani ani, String subgroup) {
        if (StrUtil.isBlank(subgroup) || MatchRuleUtil.isReverseMarker(subgroup)) {
            return 0;
        }
        Map<String, Integer> offsets = ani.getReverseMatchSubgroupOffsets();
        if (offsets == null || offsets.isEmpty()) {
            return 0;
        }
        Integer offset = offsets.get(subgroup.trim());
        return offset == null ? 0 : offset;
    }

    /**
     * 获取重命名模板
     *
     * @param ani 订阅
     * @return 重命名模版
     */
    public static String getRenameTemplate(Ani ani) {
        String renameTemplate = CONFIG.getRenameTemplate();

        Boolean customRenameTemplateEnable = ani.getCustomRenameTemplateEnable();
        String customRenameTemplate = ani.getCustomRenameTemplate();

        if (customRenameTemplateEnable) {
            renameTemplate = customRenameTemplate;
        }

        if (StrUtil.isBlank(renameTemplate)) {
            renameTemplate = "${title} S${seasonFormat}E${episodeFormat}";
        }
        return renameTemplate;
    }

    public static <T> String replaceField(String template, T object, List<Func1<T, Object>> list) {
        if (Objects.isNull(object)) {
            return template;
        }
        for (Func1<T, Object> func1 : list) {
            String placeholder = FIELD_PLACEHOLDERS.get(func1.getClass());
            if (placeholder == null) {
                try {
                    placeholder = StrFormatter.format("${{}}", LambdaUtil.getFieldName(func1));
                } catch (Exception ignored) {
                    continue;
                }
                FIELD_PLACEHOLDERS.put(func1.getClass(), placeholder);
            }
            try {
                if (!template.contains(placeholder)) {
                    continue;
                }
                Object value = func1.callWithRuntimeException(object);
                if (value != null) {
                    template = template.replace(placeholder, value.toString());
                }
            } catch (Exception ignored) {
            }
        }
        return template;
    }

    /**
     * 替换集标题
     *
     * @param template 模板
     * @param episode  集数
     * @param ani      订阅
     * @return 替换结果
     */
    public static String replaceEpisodeTitle(String template, Double episode, Ani ani) {
        boolean is5 = ItemsUtil.is5(episode);

        Map<Integer, TmdbEpisode> episodeTitleMap = new HashMap<>();
        Map<Integer, BgmEpisodes.BgmEpisode> bgmEpisodeTitleMap = new HashMap<>();

        if (template.contains("${episodeTitle}")) {
            episodeTitleMap = TmdbUtils.getEpisodeTitleMap(ani);
        }

        if (template.contains("${bgmEpisodeTitle}") || template.contains("${bgmJpEpisodeTitle}")) {
            bgmEpisodeTitleMap = BgmUtil.getEpisodeTitleMap(ani);
        }

        String defaultEpisodeTitle = "第" + NumberFormatUtils.format(episode, 1, 0) + "集";

        String episodeTitle = defaultEpisodeTitle,
                bgmEpisodeTitle = defaultEpisodeTitle,
                bgmJpEpisodeTitle = defaultEpisodeTitle;

        if (!is5) {
            int episodeInt = episode.intValue();
            if (episodeTitleMap.containsKey(episodeInt)) {
                episodeTitle = episodeTitleMap.get(episodeInt).getName();
            }

            if (bgmEpisodeTitleMap.containsKey(episodeInt)) {
                BgmEpisodes.BgmEpisode bgmEpisode = bgmEpisodeTitleMap.get(episodeInt);
                bgmEpisodeTitle = bgmEpisode.getNameCn();
                bgmJpEpisodeTitle = bgmEpisode.getName();
            }
        }

        template = template.replace("${episodeTitle}", episodeTitle);
        template = template.replace("${bgmEpisodeTitle}", bgmEpisodeTitle);
        template = template.replace("${bgmJpEpisodeTitle}", bgmJpEpisodeTitle);

        return template;
    }


    /**
     * 获取bgm日语标题
     *
     * @param ani 订阅
     * @return 日语标题
     */
    public static String getJpTitle(Ani ani) {
        return Opt.ofNullable(ani)
                .map(Ani::getJpTitle)
                .filter(StrUtil::isNotBlank)
                .orElseGet(() -> {
                    BgmInfo bgmInfo = BgmUtil.getBgmInfo(ani, true);
                    String name = bgmInfo.getName();
                    ani.setJpTitle(name);
                    return name;
                });
    }

    /**
     * 获取分辨率
     *
     * @param itemTitle 标题
     * @return 分辨率
     */
    private static String getResolution(String itemTitle) {
        Map<String, String> stringStringMap = Map.of(
                "1920x1080", "1080p",
                "3840x2160", "2160p",
                "1280x720", "720p"
        );
        for (String s : stringStringMap.keySet()) {
            itemTitle = itemTitle.replace(s, stringStringMap.get(s));
        }

        String resolutionReg = "(720|1080|2160)[Pp]";
        String resolution = "none";
        if (ReUtil.contains(resolutionReg, itemTitle)) {
            resolution = ReUtil.get(resolutionReg, itemTitle, 0).toLowerCase();
        }
        return resolution;
    }

    public static String getName(String s) {
        if (StrUtil.isBlank(s)) {
            return "";
        }

        s = HtmlUtil.unescape(s);
        s = s.replace("1/2", "½");

        Map<String, String> map = Map.of(
                "/", " ",
                "\\", " ",
                ":", "：",
                "?", "？",
                "|", "｜",
                "*", " ",
                "<", " ",
                ">", " ",
                "\"", " "
        );

        for (Map.Entry<String, String> entry : map.entrySet()) {
            String key = entry.getKey();
            String value = entry.getValue();
            s = s.replace(key, value);
        }
        while (s.contains("  ")) {
            s = s.replace("  ", " ");
        }
        return s.trim();
    }

    /**
     * 重命名剔除tmdbid与年份
     *
     * @param title 标题
     * @return 重命名后的标题
     */
    public static String renameDel(String title) {
        return renameDel(title, true);
    }

    /**
     * 重命名剔除tmdbid与年份
     *
     * @param title    标题
     * @param isConfig 遵守设置
     * @return 重命名后的标题
     */
    public static String renameDel(String title, Boolean isConfig) {
        if (StrUtil.isBlank(title)) {
            return "";
        }

        title = HtmlUtil.unescape(title);

        if (!isConfig) {
            title = ReUtil.replaceAll(title, StringEnum.TMDB_ID_REG, "")
                    .trim();
            title = ReUtil.replaceAll(title, StringEnum.YEAR_REG, "")
                    .trim();
            return title;
        }

        Boolean renameDelYear = CONFIG.getRenameDelYear();
        Boolean renameDelTmdbId = CONFIG.getRenameDelTmdbId();

        if (renameDelTmdbId) {
            title = ReUtil.replaceAll(title, StringEnum.TMDB_ID_REG, "")
                    .trim();
        }

        if (renameDelYear) {
            title = ReUtil.replaceAll(title, StringEnum.YEAR_REG, "")
                    .trim();
        }
        return title;
    }

}
