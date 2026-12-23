package mint.soda.cache;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 进程内通用缓存。
 * <p>
 * 使用并发容器替代整表加锁：命中路径完全无锁，读取不再互相阻塞。
 * 容量固定，超出后按写入顺序淘汰；带过期时间的条目在读取或淘汰时清理。
 */
public final class CacheUtils {

    private static final int MAX_SIZE = 1024 * 8;
    private static final AtomicLong SEQUENCE = new AtomicLong();
    private static final Map<Object, Entry> CACHE = new ConcurrentHashMap<>();

    private CacheUtils() {
    }

    private record Entry(Object value, long expireAt, long sequence) {
        boolean expired(long now) {
            return expireAt > 0 && expireAt <= now;
        }
    }

    @SuppressWarnings("unchecked")
    public static <V> V get(Object key) {
        if (key == null) {
            return null;
        }
        Entry entry = CACHE.get(key);
        if (entry == null) {
            return null;
        }
        if (entry.expired(System.currentTimeMillis())) {
            CACHE.remove(key, entry);
            return null;
        }
        return (V) entry.value();
    }

    public static void put(Object key, Object value) {
        put(key, value, 0L);
    }

    public static void put(Object key, Object value, long timeout) {
        if (key == null || value == null) {
            return;
        }
        long now = System.currentTimeMillis();
        long expireAt = timeout > 0 ? now + timeout : 0L;
        CACHE.put(key, new Entry(value, expireAt, SEQUENCE.incrementAndGet()));
        if (CACHE.size() > MAX_SIZE) {
            evict();
        }
    }

    public static boolean containsKey(Object key) {
        return get(key) != null;
    }

    public static void remove(Object key) {
        if (key == null) {
            return;
        }
        CACHE.remove(key);
    }

    /**
     * 淘汰：先清理已过期条目，仍超出容量时一次移除最旧的一批条目，避免连续全表扫描。
     */
    private static void evict() {
        long now = System.currentTimeMillis();
        CACHE.entrySet().removeIf(entry -> entry.getValue().expired(now));
        int overflow = CACHE.size() - MAX_SIZE;
        if (overflow <= 0) {
            return;
        }
        int targetSize = (int) (MAX_SIZE * 0.9);
        int removeCount = Math.max(overflow, CACHE.size() - targetSize);
        List<Map.Entry<Object, Entry>> entries = new ArrayList<>(CACHE.entrySet());
        entries.sort(Comparator.comparingLong(entry -> entry.getValue().sequence()));
        for (int i = 0; i < removeCount && i < entries.size(); i++) {
            Map.Entry<Object, Entry> entry = entries.get(i);
            CACHE.remove(entry.getKey(), entry.getValue());
        }
    }
}
