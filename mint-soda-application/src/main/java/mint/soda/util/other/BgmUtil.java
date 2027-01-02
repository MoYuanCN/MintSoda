package mint.soda.util.other;

import mint.soda.cache.CacheUtils;
import mint.soda.commons.GsonStatic;
import mint.soda.entity.*;
import mint.soda.enums.OffsetTypeEnum;
import mint.soda.service.DownloadService;
import mint.soda.service.MikanService;
import mint.soda.util.basic.HttpReq;
import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.convert.Convert;
import cn.hutool.core.date.DateUtil;
import cn.hutool.core.lang.Assert;
import cn.hutool.core.net.url.UrlBuilder;
import cn.hutool.core.text.StrFormatter;
import cn.hutool.core.thread.ThreadUtil;
import cn.hutool.core.util.*;
import cn.hutool.extra.spring.SpringUtil;
import cn.hutool.http.HtmlUtil;
import cn.hutool.http.HttpRequest;
import cn.hutool.http.HttpResponse;
import cn.hutool.json.JSONUtil;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import lombok.extern.slf4j.Slf4j;
import wushuo.tmdb.api.entity.Tmdb;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

/**
 * BGM
 */
@Slf4j
public class BgmUtil {
    private static final Config CONFIG = ConfigUtil.CONFIG;
    private static final int SUBJECT_TIMEOUT_MS = 20_000;

    /**
     * 获取bgm名称
     *
     * @param bgmInfo bgm信息
     * @return 名称
     */
    public static String getFinalName(BgmInfo bgmInfo) {
        Boolean bgmJpName = CONFIG.getBgmJpName();

        String name = bgmInfo.getName();
        String nameCn = bgmInfo.getNameCn();
        String title = StrUtil.blankToDefault(nameCn, name);

        if (bgmJpName) {
            title = name;
        }

        if (StrUtil.isBlank(title)) {
            title = "无标题";
        }

        return title.trim();
    }

    /**
     * 获取bgm名称
     *
     * @param bgmInfo bgm信息
     * @param tmdb    tmdb信息
     * @return 名称
     */
    public static String getFinalName(BgmInfo bgmInfo, Tmdb tmdb) {
        Boolean titleYear = CONFIG.getTitleYear();

        String title = getFinalName(bgmInfo);

        Date date = bgmInfo.getDate();

        if (titleYear) {
            title = StrFormatter.format("{} ({})", title, DateUtil.year(date));
        }

        return TmdbUtils.getFinalName(title, tmdb);
    }

    /**
     * 搜索番剧
     *
     * @param name 名称
     * @return 番剧列表
     */
    public static List<BgmInfo> search(String name) {
        if (StrUtil.isBlank(name)) {
            return new ArrayList<>();
        }

        name = HtmlUtil.unescape(name);
        name = name.replace("1/2", "½");

        String bgmApi = CONFIG.getBgmApi();

        String url = UrlBuilder.of(bgmApi + "/search/subject/" + URLUtil.encodeAll(name, StandardCharsets.UTF_8))
                .addQuery("type", 2)
                .addQuery("max_results", 25)
                .addQuery("responseGroup", "small")
                .toString();

        HttpRequest httpRequest = HttpReq.get(url);

        return setToken(httpRequest)
                .thenFunction(res -> {
                    if (!res.isOk()) {
                        return new ArrayList<>();
                    }
                    String body = res.body();
                    if (!JSONUtil.isTypeJSON(body)) {
                        return new ArrayList<>();
                    }

                    JsonObject jsonObject = GsonStatic.fromJson(body, JsonObject.class);
                    JsonElement code = jsonObject.get("code");
                    if (Objects.nonNull(code)) {
                        if (code.getAsInt() == 404) {
                            return new ArrayList<>();
                        }
                    }
                    JsonArray list = jsonObject.getAsJsonArray("list");
                    List<BgmInfo> bgmInfos = GsonStatic.fromJsonList(list, BgmInfo.class);
                    for (BgmInfo bgmInfo : bgmInfos) {
                        bgmInfo.setName(HtmlUtil.unescape(bgmInfo.getName()))
                                .setNameCn(HtmlUtil.unescape(bgmInfo.getNameCn()));
                        Integer season = getSeasonByBgmInfo(bgmInfo);
                        bgmInfo.setSeason(season);
                    }
                    return bgmInfos;
                });
    }

    /**
     * 查找番剧id
     *
     * @param bgmName 名称
     * @param s       季度
     * @return 番剧id
     */
    public static String getSubjectId(String bgmName, Integer s) {
        if (StrUtil.isBlank(bgmName)) {
            return "";
        }

        List<BgmInfo> list = search(bgmName);

        // 仅保留季数一致
        list = list.stream()
                .filter(bgmInfo -> bgmInfo.getSeason() == s.intValue())
                .toList();

        if (list.isEmpty()) {
            return "";
        }

        String id = "";
        // 优先使用名称与季完全匹配的
        for (BgmInfo bgmInfo : list) {
            String name = bgmInfo.getName();
            String nameCn = bgmInfo.getNameCn();

            if (List.of(name, nameCn).contains(bgmName)) {
                id = bgmInfo.getId();
                break;
            }
        }
        // 次之使用第一个
        if (StrUtil.isBlank(id)) {
            id = list.getFirst().getId();
        }
        ThreadUtil.sleep(1000);
        return id;
    }

    /** 从蜜柑补全后读取 Bangumi 链接，RSS 地址本身不含 Bangumi 条目编号。 */
    public static String getSubjectId(Ani ani) {
        String bgmUrl = ani.getBgmUrl();
        if (StrUtil.isBlank(bgmUrl) && "mikan".equals(ani.getType())) {
            MikanService.getMikanInfo(ani, "");
            bgmUrl = ani.getBgmUrl();
        }
        return getSubjectId(bgmUrl);
    }

    /**
     * 获取番剧id
     *
     * @param bgmUrl bangmui链接
     * @return 番剧id
     */
    public static String getSubjectId(String bgmUrl) {
        Assert.notBlank(bgmUrl, "bgmUrl 不能为空");
        String regStr = "^http(s)?://.+\\/(\\d+)(\\/)?$";
        Assert.isTrue(ReUtil.contains(regStr, bgmUrl));
        return ReUtil.get(regStr, bgmUrl, 2);
    }

    private record SubjectKey(String api, String subjectId) {}
    private record EpisodeKey(String api, String subjectId, Integer type) {}

    /** 集标题按编号方式延迟建立，随原始剧集列表一起过期。 */
    private static final class CachedEpisodes {
        private final List<BgmEpisodes.BgmEpisode> data;
        private final Map<Boolean, Map<Integer, BgmEpisodes.BgmEpisode>> titles = new ConcurrentHashMap<>();

        private CachedEpisodes(List<BgmEpisodes.BgmEpisode> data) {
            this.data = data;
        }

        private Map<Integer, BgmEpisodes.BgmEpisode> titles(boolean bySort) {
            return titles.computeIfAbsent(bySort, sort -> {
                Map<Integer, BgmEpisodes.BgmEpisode> result = new HashMap<>();
                for (BgmEpisodes.BgmEpisode episode : data) {
                    Integer ep = sort ? episode.getSort() : episode.getEp();
                    if (ep == null) continue;
                    String fallback = "第" + ep + "集";
                    String name = RenameUtil.getName(episode.getName());
                    String nameCn = RenameUtil.getName(StrUtil.blankToDefault(episode.getNameCn(), episode.getName()));
                    // 不改动偏移和总集数共用的原始数据，避免不同编号互相污染默认标题。
                    result.put(ep, BeanUtil.copyProperties(episode, BgmEpisodes.BgmEpisode.class)
                            .setName(StrUtil.blankToDefault(name, fallback))
                            .setNameCn(StrUtil.blankToDefault(nameCn, fallback)));
                }
                return Map.copyOf(result);
            });
        }
    }

    /**
     * 获取视频列表
     *
     * @param subjectId 番剧id
     * @param type      0正常 1番外
     * @return 视频列表
     */
    public static List<BgmEpisodes.BgmEpisode> getEpisodes(String subjectId, Integer type) {
        return cachedEpisodes(subjectId, type)
                .orElseThrow(() -> new IllegalStateException("获取 Bangumi 剧集列表失败")).data;
    }

    private static Optional<CachedEpisodes> cachedEpisodes(String subjectId, Integer type) {
        EpisodeKey key = new EpisodeKey(CONFIG.getBgmApi(), Objects.requireNonNull(subjectId), type);
        return CacheUtils.computeIfAbsent(key,
                result -> result.isEmpty() || result.get().data.isEmpty()
                        ? TimeUnit.SECONDS.toMillis(30) : TimeUnit.MINUTES.toMillis(30),
                () -> {
                    try {
                        return Optional.of(new CachedEpisodes(loadEpisodes(key)));
                    } catch (RuntimeException e) {
                        log.warn("获取 Bangumi 剧集列表失败 {}", e.getClass().getSimpleName());
                        return Optional.empty();
                    }
                });
    }

    private static List<BgmEpisodes.BgmEpisode> loadEpisodes(EpisodeKey key) {
        ThreadUtil.sleep(500);
        HttpRequest request = setToken(HttpReq.get(key.api() + "/v0/episodes"));
        if (key.type() != null) request.form("type", key.type());
        return request
                .form("subject_id", key.subjectId())
                .form("limit", 1000)
                .form("offset", 0)
                .thenFunction(res -> {
                    if (!res.isOk()) return List.of();
                    String body = res.body();
                    if (!JSONUtil.isTypeJSON(body)) return List.of();
                    return GsonStatic.fromJson(body, BgmEpisodes.class).getData().stream()
                            .filter(episode -> key.type() == null || key.type().equals(episode.getType()))
                            .toList();
                });
    }

    /**
     * 当前账号信息。账号与 Token 逻辑见 {@link BgmAuth}。
     */
    public static BgmMe me() {
        return BgmAuth.me();
    }

    /**
     * 获取用户名
     *
     * @return 用户名
     */
    public static String username() {
        return BgmAuth.username();
    }

    /**
     * 获取对应的bgm信息
     *
     * @param ani     订阅
     * @param isCache 是否使用缓存
     * @return bgm信息
     */
    public static BgmInfo getBgmInfo(Ani ani, Boolean isCache) {
        String subjectId = getSubjectId(ani);
        Assert.notBlank(subjectId, "无法取得 subjectId, {}", ani.getTitle());
        return getBgmInfo(subjectId, isCache);
    }

    /**
     * 获取对应的bgm信息
     *
     * @param ani 订阅
     * @return bgm信息
     */
    public static BgmInfo getBgmInfo(Ani ani) {
        String subjectId = getSubjectId(ani);
        return getBgmInfo(subjectId);
    }

    /**
     * 获取对应的bgm信息
     *
     * @param subjectId 番剧id
     * @return bgm信息
     */
    public static BgmInfo getBgmInfo(String subjectId) {
        return getBgmInfo(subjectId, false);
    }

    /**
     * 获取对应的bgm信息
     *
     * @param subjectId 番剧id
     * @param isCache   是否使用缓存
     * @return bgm信息
     */
    public static BgmInfo getBgmInfo(String subjectId, Boolean isCache) {
        String bgmApi = CONFIG.getBgmApi();

        Function<HttpResponse, BgmInfo> fun = res -> {
            HttpReq.assertStatus(res);
            String body = res.body();
            Assert.isTrue(JSONUtil.isTypeJSON(body), "no json");
            BgmInfo bgmInfo = GsonStatic.fromJson(body, BgmInfo.class);
            Assert.notBlank(bgmInfo.getId(), "Bangumi 作品信息缺少条目编号");

            String name = bgmInfo.getName();
            String nameCn = bgmInfo.getNameCn();

            name = RenameUtil.getName(name);
            nameCn = RenameUtil.getName(nameCn);

            int season = getSeasonByBgmInfo(bgmInfo);

            Date date = bgmInfo.getDate();
            date = ObjectUtil.defaultIfNull(date, new Date());

            return bgmInfo
                    .setName(name)
                    .setNameCn(nameCn)
                    .setSeason(season)
                    .setDate(date);
        };

        if (!isCache) {
            // 不使用缓存
            HttpRequest httpRequest = HttpReq.get(bgmApi + "/v0/subjects/" + subjectId);
            return setToken(httpRequest).thenFunction(fun);
        }

        // 作品基本信息短时间内不会变化，重命名、总集数与通知会反复读取，命中缓存避免重复请求。
        SubjectKey cacheKey = new SubjectKey(bgmApi, subjectId);
        Optional<BgmInfo> result = CacheUtils.computeIfAbsent(cacheKey,
                value -> value.isPresent() ? TimeUnit.MINUTES.toMillis(10) : TimeUnit.SECONDS.toMillis(30),
                () -> {
                    // 给备用来源预留时间，不让两个慢站点各自用完一次默认超时。
                    long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(SUBJECT_TIMEOUT_MS);
                    try {
                        return Optional.of(setToken(HttpReq.get(bgmApi + "/v0/subjects/" + subjectId))
                                .timeout(SUBJECT_TIMEOUT_MS / 2).thenFunction(fun));
                    } catch (RuntimeException e) {
                        log.debug("Bangumi 作品查询失败，尝试备用来源 {}", e.getClass().getSimpleName());
                    }
                    long remaining = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
                    if (remaining <= 0 || Thread.currentThread().isInterrupted()) return Optional.empty();
                    try {
                        return Optional.of(HttpReq.get("https://cache.wushuo.top/bgm/subjects/" + subjectId)
                                .timeout((int) remaining).thenFunction(fun));
                    } catch (RuntimeException e) {
                        return Optional.empty();
                    }
                });
        return result.orElseThrow(() -> new IllegalStateException("获取 bgmInfo 失败!"));
    }

    public static Integer getSeasonByBgmInfo(BgmInfo bgmInfo) {
        String name = bgmInfo.getName();
        String nameCn = bgmInfo.getNameCn();
        List<BgmInfo.Tag> tags = bgmInfo.getTags();
        tags = ObjectUtil.defaultIfNull(tags, new ArrayList<>());
        List<JsonObject> infobox = bgmInfo.getInfobox();
        infobox = ObjectUtil.defaultIfNull(infobox, new ArrayList<>());

        // 从标签获取季
        for (BgmInfo.Tag tag : tags) {
            String tagName = tag.getName();
            int season = getSeasonByName(tagName);
            if (season > 1) {
                return season;
            }
        }

        // 从中文标题获取季
        if (StrUtil.isNotBlank(nameCn)) {
            int season = getSeasonByName(nameCn);
            if (season > 1) {
                return season;
            }
        }

        // 从原标题获取季
        if (StrUtil.isNotBlank(name)) {
            int season = getSeasonByName(name);
            if (season > 1) {
                return season;
            }
        }

        // 从别名获取
        for (JsonObject jsonObject : infobox) {
            String key = jsonObject.get("key").getAsString();
            if (!key.equals("别名")) {
                continue;
            }
            JsonArray value = jsonObject.getAsJsonArray("value");
            for (JsonElement jsonElement : value.asList()) {
                JsonObject item = jsonElement.getAsJsonObject();
                String v = item.get("v").getAsString();
                int season = getSeasonByName(v);
                if (season > 1) {
                    return season;
                }
            }
        }

        // 都未匹配到 返回季度1
        return 1;
    }

    public static Integer getSeasonByName(String name) {
        int season = 1;

        List<String> regexList = List.of(
                // 第一季 第一期
                "第 ?([一二三四五六七八九十百千]+) ?[季期]",
                // Season 1
                "[Ss]eason ?(\\d+)",
                // 1st Season
                "(\\d+)(st|nd|rd|th) ?[Ss]eason",
                // S1 S01
                "[Ss](\\d+)$"
        );

        for (String regex : regexList) {
            if (!ReUtil.contains(regex, name)) {
                continue;
            }

            try {
                String s = ReUtil.get(regex, name, 1);
                if (NumberUtil.isInteger(s)) {
                    season = Integer.parseInt(s);
                } else {
                    season = Convert.chineseToNumber(s);
                }
            } catch (Exception ignored) {
            }
        }
        return season;
    }

    /**
     * 设置token
     *
     * @param httpRequest HttpRequest
     * @return HttpRequest
     */
    public static HttpRequest setToken(HttpRequest httpRequest) {
        return BgmAuth.setToken(httpRequest);
    }

    /**
     * 获取剩余过期时间 单位: 天
     *
     * @return 天数
     */
    public static Integer getExpiresDays() {
        return BgmAuth.getExpiresDays();
    }

    /**
     * 刷新token
     */
    public static void refreshToken() {
        BgmAuth.refreshToken();
    }

    /**
     * 获取每集的标题
     *
     * @param ani 订阅
     * @return 每集标题
     */
    public static Map<Integer, BgmEpisodes.BgmEpisode> getEpisodeTitleMap(Ani ani) {
        if (ani == null || Boolean.TRUE.equals(ani.getOva())) return Map.of();
        String subjectId;
        try {
            subjectId = getSubjectId(ani);
        } catch (RuntimeException e) {
            // 手动订阅可能没有有效的 Bangumi 链接，集标题回落到默认集名。
            return Map.of();
        }
        if (StrUtil.isBlank(subjectId)) return Map.of();
        boolean bySort = CONFIG.getOffsetType() == OffsetTypeEnum.BGM_OFFSET;
        return cachedEpisodes(subjectId, 0)
                .map(episodes -> episodes.titles(bySort))
                .orElseGet(Map::of);
    }

    /**
     * 获取集数 排除ova
     *
     * @param bgmInfo bgm信息
     * @return 集数
     */
    public static Integer getEps(BgmInfo bgmInfo) {
        int eps = bgmInfo.getEps();
        String subjectId = bgmInfo.getId();
        if (eps < 1) {
            return 0;
        }
        try {
            int size = BgmUtil.getEpisodes(subjectId, 0).size();
            if (size > 0) {
                // 获取集数不为零
                eps = size;
            }
        } catch (Exception e) {
            log.error(e.getMessage(), e);
        }
        return eps;
    }

    /**
     * bgm转ani
     *
     * @param bgmInfo bgm信息
     * @param ani     订阅
     * @return 订阅
     */
    public static Ani toAni(BgmInfo bgmInfo, Ani ani) {
        String bgmImageSize = CONFIG.getBgmImageSize();
        // 使用tmdb标题
        Boolean tmdb = CONFIG.getTmdb();

        String title = BgmUtil.getFinalName(bgmInfo);

        int eps = getEps(bgmInfo);

        BgmInfo.Images images = bgmInfo.getImages();

        String image = (String) ReflectUtil.getFieldValue(images, bgmImageSize);

        String platform = bgmInfo.getPlatform();

        boolean ova = List.of("OVA", "剧场版").contains(platform.toUpperCase());

        Date date = bgmInfo.getDate();

        ani
                .setBgmUrl("https://bgm.tv/subject/" + bgmInfo.getId())
                // 标题
                .setTitle(title)
                .setJpTitle(bgmInfo.getName())
                // 季
                .setSeason(bgmInfo.getSeason())
                // 总集数
                .setTotalEpisodeNumber(eps)
                // 剧场版
                .setOva(ova)
                // 发布日期"
                .setReleaseDate(date)
                // 图片http地址
                .setImage(image)
                // 本地图片地址
                .setCover(AniUtil.saveCover(image));

        // 获取tmdb标题
        String themoviedbName = TmdbUtils.getFinalName(ani);

        // 是否使用tmdb标题
        if (StrUtil.isNotBlank(themoviedbName) && tmdb) {
            ani
                    .setTitle(themoviedbName);
        } else {
            title = BgmUtil.getFinalName(bgmInfo, ani.getTmdb());
            ani.setTitle(title);
        }

        // 下载位置
        DownloadService downloadService = SpringUtil.getBean(DownloadService.class);
        String downloadPath = downloadService.getDownloadPath(ani);

        String completedPathTemplate = CONFIG.getCompletedPathTemplate();

        return ani
                // tmdb 标题
                .setThemoviedbName(themoviedbName)
                .setCustomDownloadPathTemplate(downloadPath)
                .setCustomCompletedPathTemplate(completedPathTemplate);
    }


}
