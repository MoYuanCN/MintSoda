package mint.soda.util.other;

import mint.soda.commons.AiringUtils;
import mint.soda.entity.Ani;
import mint.soda.plugin.PluginHooks;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import wushuo.tmdb.api.entity.Tmdb;

import java.time.LocalDate;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 模板占位符的统一替换。
 * <p>
 * 通知模板、重命名模板与下载路径模板都需要同一批字段，过去各写一份替换逻辑，
 * 容易在新增字段时遗漏其中一处。这里集中生成字段值，取值昂贵的字段按需解析。
 */
public final class TemplateVariables {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{([^}]+)}");

    private final Map<String, String> values = new LinkedHashMap<>();
    private final Map<String, Supplier<String>> lazy = new LinkedHashMap<>();
    private final Map<String, String> resolved = new LinkedHashMap<>();

    private TemplateVariables() {
    }

    /**
     * 从订阅生成常用字段：标题、TMDB 标题、字幕组、季、TMDB ID 与放送日期。
     * <p>
     * {@code ${jpTitle}} 与 {@code ${bgmId}} 需要联网解析，仅在模板真正引用时才计算。
     */
    public static TemplateVariables from(Ani ani) {
        return from(ani, ani == null ? Map.of() : PluginHooks.templateVariables(ani));
    }

    /** 路径缓存键与模板渲染共用同一份插件返回值。 */
    public static TemplateVariables from(Ani ani, Map<String, String> pluginVariables) {
        TemplateVariables variables = new TemplateVariables();
        if (ani == null) {
            return variables;
        }
        int season = ObjectUtil.defaultIfNull(ani.getSeason(), 0);
        variables.put("title", StrUtil.nullToEmpty(ani.getTitle()));
        variables.put("subgroup", StrUtil.nullToEmpty(ani.getSubgroup()));
        variables.put("season", String.valueOf(season));
        variables.put("seasonFormat", String.format("%02d", season));
        variables.put("themoviedbName", StrUtil.nullToEmpty(ani.getThemoviedbName()));
        variables.put("tmdbid", Optional.ofNullable(ani.getTmdb())
                .map(Tmdb::getId)
                .filter(StrUtil::isNotBlank)
                .orElse(""));

        LocalDate releaseDate = AiringUtils.airingDate(ani.getReleaseDate());
        if (releaseDate != null) {
            variables.put("year", String.valueOf(releaseDate.getYear()));
            variables.put("month", String.valueOf(releaseDate.getMonthValue()));
            variables.put("date", String.valueOf(releaseDate.getDayOfMonth()));
        }

        variables.lazy("jpTitle", () -> RenameUtil.getJpTitle(ani));
        variables.lazy("bgmId", () -> BgmUtil.getSubjectId(ani));

        // 插件可以追加或覆盖字段，供自定义模板使用。
        pluginVariables.forEach(variables::put);
        return variables;
    }

    /**
     * 设置固定字段值，会覆盖同名的自动字段。
     */
    public TemplateVariables put(String key, String value) {
        if (StrUtil.isNotBlank(key)) {
            values.put(key, StrUtil.nullToEmpty(value));
        }
        return this;
    }

    /**
     * 注册按需计算的字段。
     */
    public TemplateVariables lazy(String key, Supplier<String> supplier) {
        if (StrUtil.isNotBlank(key) && supplier != null) {
            lazy.put(key, supplier);
        }
        return this;
    }

    /**
     * 只替换模板中真实出现的占位符，未出现的字段不会被计算。
     */
    public String apply(String template) {
        if (StrUtil.isBlank(template)) {
            return StrUtil.nullToEmpty(template);
        }
        if (!template.contains("${")) {
            return template;
        }
        Matcher matcher = PLACEHOLDER.matcher(template);
        StringBuilder builder = new StringBuilder(template.length());
        while (matcher.find()) {
            String key = matcher.group(1);
            String value = values.get(key);
            if (value == null && lazy.containsKey(key)) {
                value = resolved.computeIfAbsent(key, k -> {
                    try {
                        return StrUtil.nullToEmpty(lazy.get(k).get());
                    } catch (Exception e) {
                        return "";
                    }
                });
            }
            if (value == null) {
                matcher.appendReplacement(builder, Matcher.quoteReplacement(matcher.group()));
            } else {
                matcher.appendReplacement(builder, Matcher.quoteReplacement(value));
            }
        }
        matcher.appendTail(builder);
        return builder.toString();
    }
}
