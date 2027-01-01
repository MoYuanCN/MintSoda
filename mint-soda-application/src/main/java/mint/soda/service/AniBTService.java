package mint.soda.service;

import mint.soda.commons.FileUtils;
import mint.soda.commons.GroupRegexUtils;
import mint.soda.commons.GsonStatic;
import mint.soda.comparator.WeekComparator;
import mint.soda.entity.Ani;
import mint.soda.entity.AniBT;
import mint.soda.entity.GroupRegex;
import mint.soda.entity.dto.AniBTQueryDTO;
import mint.soda.util.basic.HttpReq;
import mint.soda.util.other.AniUtil;
import mint.soda.util.other.BgmUtil;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.http.HtmlUtil;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
public class AniBTService {
    private static final String HOST = "https://anibt.net";
    private static final String COVER_VARIANT = "/v4/w360.webp";

    private static final Pattern SEASON = Pattern.compile("(\\d{4})[\\s-]*(\\p{L}+)");

    private static int seasonOrder(String value) {
        Matcher matcher = SEASON.matcher(StrUtil.trimToEmpty(value));
        if (!matcher.matches()) {
            return -1;
        }
        int quarter = switch (matcher.group(2).toLowerCase(Locale.ROOT)) {
            case "冬", "winter" -> 1;
            case "春", "spring" -> 2;
            case "夏", "summer" -> 3;
            case "秋", "fall", "autumn" -> 4;
            default -> 0;
        };
        return quarter == 0 ? -1 : Integer.parseInt(matcher.group(1)) * 10 + quarter;
    }

    public AniBT list(AniBTQueryDTO dto) {
        String rawTitle = dto.getTitle();
        String title = StrUtil.isNotBlank(rawTitle) ? HtmlUtil.unescape(rawTitle) : rawTitle;

        Set<String> bgmIds = AniUtil.ANI_LIST
                .stream()
                .map(Ani::getBgmUrl)
                .filter(StrUtil::isNotBlank)
                .map(BgmUtil::getSubjectId)
                .collect(Collectors.toSet());

        String bgmUrl = dto.getBgmUrl();
        String season = dto.getSeason();

        String bgmId = "";
        if (StrUtil.isNotBlank(bgmUrl)) {
            bgmId = BgmUtil.getSubjectId(bgmUrl);
        }

        if (StrUtil.isNotBlank(title)) {
            season = "";
            bgmId = "";
        }

        AniBT aniBT = HttpReq.verifiedGet(HttpReq.get(HOST + "/api/seasons/anime")
                .form("season", season)
                .form("bgmId", bgmId)
                .form("query", title), res -> {
                    HttpReq.assertStatus(res);
                    JsonObject jsonObject = GsonStatic.fromJson(HttpReq.readText(res, 8 * 1024 * 1024), JsonObject.class);
                    JsonObject data = jsonObject.getAsJsonObject("data");
                    return GsonStatic.fromJson(data, AniBT.class);
                });

        if (aniBT.getAvailableSeasons() != null) {
            aniBT.getAvailableSeasons().sort(Comparator.comparingInt(AniBTService::seasonOrder).reversed());
        }
        List<AniBT.ByWeekday> byWeekday = aniBT.getByWeekday();

        for (AniBT.ByWeekday weekday : byWeekday) {
            List<AniBT.Anime> animeList = weekday.getAnimes();
            animeList = animeList.stream()
                    .filter(anime -> {
                        if (StrUtil.isBlank(title)) {
                            return anime.getRssReleaseCount() > 0;
                        }
                        return true;
                    })
                    .sorted(Comparator.comparing(anime -> anime.getTitle().getPrimary(),
                            Comparator.nullsLast(String::compareToIgnoreCase)))
                    .peek(anime -> {
                        boolean exists = bgmIds.contains(anime.getBgmId());
                        anime.setExists(exists);
                        anime.setCover(coverUrl(anime.getCover()));
                    })
                    .toList();
            weekday.setAnimes(animeList);
        }

        WeekComparator weekComparator = new WeekComparator();
        byWeekday = byWeekday.stream()
                .filter(weekday -> CollUtil.isNotEmpty(weekday.getAnimes()))
                .sorted((a, b) ->
                        weekComparator.compare(a.getWeekdayLabel(), b.getWeekdayLabel())
                )
                .toList();
        aniBT.setByWeekday(byWeekday);

        return aniBT;
    }

    /**
     * 列表统一请求官网海报的缩略版本，原图过大导致缩小后断图并拖慢海报墙加载。
     */
    static String coverUrl(String cover) {
        if (StrUtil.isBlank(cover) || cover.endsWith(COVER_VARIANT)) {
            return cover;
        }
        String path = StrUtil.subBefore(cover, "?", false);
        String query = cover.substring(path.length());
        String fileName = StrUtil.subAfter(path, "/", true);
        if (StrUtil.isBlank(fileName)) {
            return cover;
        }
        String scaled = StrUtil.subBefore(fileName, ".", true) + COVER_VARIANT;
        return path.replace(fileName, scaled) + query;
    }

    public List<AniBT.Group> getGroups(String bgmId) {
        return HttpReq.verifiedGet(HttpReq.get(HOST + "/api/anime/groups")
                .form("bgmId", bgmId), res -> {
                    HttpReq.assertStatus(res);
                    JsonObject jsonObject = GsonStatic.fromJson(HttpReq.readText(res, 8 * 1024 * 1024), JsonObject.class);
                    JsonArray groups = jsonObject.getAsJsonObject("data")
                            .getAsJsonArray("groups");
                    List<AniBT.Group> groupList = GsonStatic.fromJsonList(groups, AniBT.Group.class);
                    for (AniBT.Group group : groupList) {
                        String slug = group.getSlug();
                        String rss = "https://anibt.net/rss/anime.xml?bgmId={}&groupSlug={}";
                        rss = StrUtil.format(rss, bgmId, slug);
                        group.setRss(rss);

                        List<AniBT.Item> items = group.getItems();
                        GroupRegex groupRegx = GroupRegexUtils.toGroupRegx(items, AniBT.Item::getTitle);

                        for (AniBT.Item item : items) {
                            Long size = item.getSize();
                            String formatSize = FileUtils.formatSize(size, true);
                            item.setFormatSize(formatSize);
                        }

                        group.setBgmId(bgmId)
                                .setGroupRegex(groupRegx);
                    }
                    return groupList;
                });
    }
}
