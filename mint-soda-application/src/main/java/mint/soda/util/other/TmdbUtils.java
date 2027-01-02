package mint.soda.util.other;

import mint.soda.cache.CacheUtils;
import mint.soda.commons.ExceptionUtils;
import mint.soda.entity.Ani;
import mint.soda.entity.Config;
import mint.soda.entity.CustomTmdbConfig;
import cn.hutool.core.date.DateUtil;
import cn.hutool.core.text.StrFormatter;
import cn.hutool.core.util.StrUtil;
import lombok.extern.slf4j.Slf4j;
import wushuo.tmdb.api.TmdbUtil;
import wushuo.tmdb.api.entity.*;
import wushuo.tmdb.api.enums.TmdbTypeEnum;

import java.util.*;
import java.util.concurrent.TimeUnit;

/**
 * tmdb封装
 */
@Slf4j
public class TmdbUtils {
    private static final Config CONFIG = ConfigUtil.CONFIG;
    public final static TmdbUtil TMDB_UTIL = new TmdbUtil(new CustomTmdbConfig());

    /**
     * 获取番剧在tmdb的名称
     *
     * @param ani 订阅
     * @return 名称
     */
    public static String getFinalName(Ani ani) {
        Boolean ova = ani.getOva();
        String name = ani.getTitle();
        name = RenameUtil.renameDel(name, false);
        if (StrUtil.isBlank(name)) {
            return "";
        }

        Optional<Tmdb> tmdb;
        try {
            if (ova) {
                tmdb = getTmdbMovie(name);
            } else {
                tmdb = getTmdbTv(name);
            }
        } catch (Exception e) {
            String message = ExceptionUtils.getMessage(e);
            log.error(message, e);
            return "";
        }

        tmdb.ifPresent(ani::setTmdb);

        if (tmdb.isEmpty()) {
            return "";
        }
        return getFinalName(tmdb.get());
    }

    /**
     * 获取添加tmdbid与年份后的名称
     *
     * @param tmdb tmdb
     * @return 名称
     */
    public static String getFinalName(Tmdb tmdb) {
        boolean tmdbOriginalNameEnable = CONFIG.getTmdbOriginalName();

        String themoviedbName = tmdbOriginalNameEnable ?
                tmdb.getOriginalName() :
                tmdb.getName();
        return getFinalName(themoviedbName, tmdb);
    }

    /**
     * 获取添加tmdbid与年份后的名称
     *
     * @param title 标题
     * @param tmdb  tmdb
     * @return 名称
     */
    public static String getFinalName(String title, Tmdb tmdb) {
        if (Objects.isNull(tmdb)) {
            return title;
        }
        boolean titleYear = CONFIG.getTitleYear();
        if (titleYear) {
            title = RenameUtil.renameDel(title, false);
            title = StrFormatter.format("{} ({})", title, DateUtil.year(tmdb.getDate()));
        }

        boolean tmdbId = CONFIG.getTmdbId();
        boolean tmdbIdPlexMode = CONFIG.getTmdbIdPlexMode();
        if (tmdbId) {
            if (tmdbIdPlexMode) {
                title = StrFormatter.format("{} {tmdb-{}}", title, tmdb.getId());
            } else {
                title = StrFormatter.format("{} [tmdbid={}]", title, tmdb.getId());
            }
        }
        return RenameUtil.getName(title);
    }

    /**
     * 获取所有标题
     *
     * @param tmdb     tmdb
     * @param tmdbType 类型
     * @return 标题列表
     */
    public static List<TmdbTitle> getTitles(Tmdb tmdb, TmdbTypeEnum tmdbType) {
        return TMDB_UTIL.getTitles(tmdb, tmdbType);
    }

    /**
     * 获取罗马音
     *
     * @param tmdb     tmdb
     * @param tmdbType 类型
     */
    public static void getRomaji(Tmdb tmdb, TmdbTypeEnum tmdbType) {
        if (Objects.isNull(tmdb)) {
            return;
        }

        Boolean tmdbRomaji = CONFIG.getTmdbRomaji();
        if (!tmdbRomaji) {
            // 未开启罗马音
            return;
        }

        List<TmdbTitle> titles = getTitles(tmdb, tmdbType);

        for (TmdbTitle tmdbTitle : titles) {
            String iso31661 = tmdbTitle.getIso31661();
            String type = tmdbTitle.getType();
            String title = tmdbTitle.getTitle();
            if (!iso31661.equals("JP")) {
                continue;
            }
            if (List.of("romaji", "romanization").contains(type.toLowerCase())) {
                title = RenameUtil.getName(title);
                // 判断为罗马音
                tmdb.setName(title);
                return;
            }
        }

        String romaji = "";
        try {
            romaji = AniListUtil.getRomaji(tmdb.getName());
            romaji = RenameUtil.getName(romaji);
        } catch (Exception e) {
            log.error("通过AniList获取罗马音失败");
            log.error(e.getMessage(), e);
        }
        if (StrUtil.isNotBlank(romaji)) {
            tmdb.setName(romaji);
        }
    }

    /**
     * 根据标题获得tmdb
     *
     * @param titleName 标题名
     * @return tmdb
     */
    public static Optional<Tmdb> getTmdbMovie(String titleName) {
        Optional<Tmdb> tmdb = getTmdb(titleName, TmdbTypeEnum.MOVIE);
        tmdb.ifPresent(it -> getRomaji(it, TmdbTypeEnum.MOVIE));
        return tmdb;
    }

    /**
     * 根据标题获得tmdb
     *
     * @param titleName 标题名
     * @return tmdb
     */
    public static Optional<Tmdb> getTmdbTv(String titleName) {
        Optional<Tmdb> tmdb = getTmdb(titleName, TmdbTypeEnum.TV);
        tmdb.ifPresent(it -> getRomaji(it, TmdbTypeEnum.TV));
        return tmdb;
    }

    /**
     * 根据名称获取tmdb信息
     *
     * @param titleName 标题名
     * @param tmdbType  类型
     * @return tmdb
     */
    public static Optional<Tmdb> getTmdb(String titleName, TmdbTypeEnum tmdbType) {
        return TMDB_UTIL.getTmdb(titleName, tmdbType);
    }

    /**
     * 获取季信息
     *
     * @param tmdb   tmdb
     * @param season 季
     * @return tmdb
     */
    public static Optional<TmdbSeason> getTmdbSeason(Tmdb tmdb, Integer season) {
        return TMDB_UTIL.getTmdbSeason(tmdb, season);
    }

    private record EpisodeTitleKey(String api, String language, Boolean anime, String id, String groupId, Integer season) {
        /** 只固定参与缓存的设置，查询期间切换全局语言或接口不会污染旧键。 */
        Map<Integer, TmdbEpisode> load() {
            TmdbUtil client = new TmdbUtil(new CustomTmdbConfig() {
                @Override
                public String getTmdbApi() { return api; }

                @Override
                public String getTmdbLanguage() { return language; }

                @Override
                public Boolean getTmdbAnime() { return anime; }
            });
            Tmdb subject = new Tmdb().setId(id).setTmdbGroupId(groupId);
            return client.getEpisodeTitleMap(subject, season);
        }
    }

    /**
     * 获取每集的标题
     *
     * @param ani 订阅
     * @return 每集的标题
     */
    public static Map<Integer, TmdbEpisode> getEpisodeTitleMap(Ani ani) {
        if (ani == null || Boolean.TRUE.equals(ani.getOva()) || ani.getTmdb() == null) return Map.of();
        Tmdb tmdb = ani.getTmdb();
        if (StrUtil.isBlank(tmdb.getId()) || ani.getSeason() == null) return Map.of();
        EpisodeTitleKey key = new EpisodeTitleKey(CONFIG.getTmdbApi(), CONFIG.getTmdbLanguage(),
                CONFIG.getTmdbAnime(), tmdb.getId(), tmdb.getTmdbGroupId(), ani.getSeason());
        return CacheUtils.computeIfAbsent(key,
                titles -> titles.isEmpty() ? TimeUnit.SECONDS.toMillis(30) : TimeUnit.MINUTES.toMillis(30),
                () -> {
                    try {
                        Map<Integer, TmdbEpisode> titles = key.load();
                        return titles == null ? Map.of() : Collections.unmodifiableMap(titles);
                    } catch (RuntimeException e) {
                        log.warn("获取 TMDB 集标题失败 {}", e.getClass().getSimpleName());
                        return Map.of();
                    }
                });
    }

    /**
     * 获取每集的标题
     *
     * @param tmdb   tmdb
     * @param season 季
     * @return 每集的标题
     */
    public static Map<Integer, TmdbEpisode> getEpisodeTitleMap(Tmdb tmdb, Integer season) {
        return TMDB_UTIL.getEpisodeTitleMap(tmdb, season);
    }

    /**
     * 获取剧集组
     *
     * @param tmdb tmdb
     * @return 剧集组列表
     */
    public static List<TmdbGroup> getTmdbGroup(Tmdb tmdb) {
        return TMDB_UTIL.getTmdbGroup(tmdb);
    }

    /**
     * 获取图片
     *
     * @param tmdb     tmdb
     * @param tmdbType 类型
     * @return 图片信息
     */
    public static TmdbImages getTmdbImages(Tmdb tmdb, TmdbTypeEnum tmdbType) {
        return TMDB_UTIL.getTmdbImages(tmdb, tmdbType);
    }

    public static Optional<Tmdb> getTmdb(Tmdb tmdb, TmdbTypeEnum tmdbTypeEnum) {
        return TMDB_UTIL.getTmdb(tmdb, tmdbTypeEnum);
    }
}
