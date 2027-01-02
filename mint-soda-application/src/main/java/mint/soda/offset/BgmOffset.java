package mint.soda.offset;

import mint.soda.entity.Ani;
import mint.soda.entity.BgmEpisodes;
import mint.soda.util.other.BgmUtil;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * 跟随 Bangumi 正篇编号的偏移策略，使用对应条目最小正篇集数作为目标首集。
 * <p>
 * 例如 Bangumi 正篇从第 13 集开始时，RSS 从第 1 集开始则偏移 +12，
 * RSS 从第 13 集开始则保持编号。
 */
public class BgmOffset implements BaseOffset {
    /**
     * 主备源计算偏移时会修改订阅的季和偏移量，只用稳定的条目 ID 作键。
     */
    private final Map<String, Integer> map = new HashMap<>();

    /**
     * 根据订阅的 Bangumi 链接获取最小正篇集数，优先读取当前实例的缓存。
     * <p>
     * 正篇列表为空时以第 1 集为起点；获取作品或剧集信息时的异常由调用方处理。
     *
     * @param ani 包含 Bangumi 作品链接的订阅
     * @return Bangumi 正篇最小集数，正篇列表为空时返回 1
     */
    @Override
    public Integer getMinEpisode(Ani ani) {
        String subjectId = BgmUtil.getSubjectId(ani);
        return map.computeIfAbsent(subjectId, id -> BgmUtil.getEpisodes(id, 0).stream()
                .map(BgmEpisodes.BgmEpisode::getSort)
                .filter(Objects::nonNull)
                .min(Integer::compareTo)
                .orElse(1));
    }
}
