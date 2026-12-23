package mint.soda.commons;

import cn.hutool.core.util.StrUtil;
import cn.hutool.extra.pinyin.PinyinEngine;
import cn.hutool.extra.pinyin.engine.tinypinyin.TinyPinyinEngine;
import com.github.promeg.pinyinhelper.Pinyin;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

public class PinyinUtils {

    public static final PinyinEngine ENGINE;

    static {
        Pinyin.Config pinyinConfig = Pinyin.newConfig();
        pinyinConfig.with(new CustomPinyinMapDict());
        ENGINE = new TinyPinyinEngine(pinyinConfig);
    }

    public static PinyinEngine getEngine() {
        return ENGINE;
    }

    public static String getPinyin(String str) {
        return getPinyin(str, StrUtil.SPACE);
    }

    /**
     * 订阅列表每次请求都会重算拼音，标题通常不变，缓存最近的结果避免重复转换。
     * <p>
     * 超出容量时按写入顺序淘汰最旧的四分之一，避免整表清空导致列表刷新时反复重算。
     */
    private record CacheKey(String scope, String separator, String text) {
    }

    private record CacheEntry(String value, long sequence) {
    }

    private static final Map<CacheKey, CacheEntry> CACHE = new ConcurrentHashMap<>();
    private static final AtomicLong SEQUENCE = new AtomicLong();
    private static final int CACHE_LIMIT = 4096;

    public static String getPinyin(String str, String separator) {
        if (StrUtil.isBlank(str)) {
            return str;
        }
        return cached("pinyin", str, separator, () -> getEngine().getPinyin(str, separator));
    }

    public static String getFirstLetter(String str, String separator) {
        if (StrUtil.isBlank(str)) {
            return str;
        }
        return cached("first", str, separator, () -> getEngine().getFirstLetter(str, separator));
    }

    private static String cached(String scope, String text, String separator, Supplier<String> supplier) {
        CacheKey key = new CacheKey(scope, separator, text);
        CacheEntry entry = CACHE.get(key);
        if (entry != null) {
            return entry.value();
        }
        String value = supplier.get();
        CACHE.put(key, new CacheEntry(value, SEQUENCE.incrementAndGet()));
        if (CACHE.size() > CACHE_LIMIT) {
            evict();
        }
        return value;
    }

    private static void evict() {
        int target = CACHE_LIMIT * 3 / 4;
        int removeCount = CACHE.size() - target;
        if (removeCount <= 0) {
            return;
        }
        List<Map.Entry<CacheKey, CacheEntry>> entries = new ArrayList<>(CACHE.entrySet());
        entries.sort(Comparator.comparingLong(entry -> entry.getValue().sequence()));
        for (int i = 0; i < removeCount && i < entries.size(); i++) {
            Map.Entry<CacheKey, CacheEntry> entry = entries.get(i);
            CACHE.remove(entry.getKey(), entry.getValue());
        }
    }


    /**
     * 拼音首字母
     *
     * @param str 文字
     * @return 首字母
     */
    public static String getPinyinInitialLetters(String str) {
        if (StrUtil.isBlank(str)) {
            return "0";
        }
        // 只需要首字母，转换整段标题没有意义。
        char c = Character.toUpperCase(getEngine().getFirstLetter(str.charAt(0)));
        if (c >= '0' && c <= '9') {
            return "0";
        }
        if (c >= 'A' && c <= 'Z') {
            return String.valueOf(c);
        }
        return "#";
    }
}
