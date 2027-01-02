package mint.soda.cache;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import java.util.function.ToLongFunction;

/**
 * 进程内通用缓存。
 * <p>
 * 使用并发容器替代整表加锁：命中路径完全无锁，读取不再互相阻塞。
 * 容量固定，超出后按写入顺序淘汰；带过期时间的条目在读取、定时清理或淘汰时移除。
 * 提供按 key 合并的 {@link #computeIfAbsent}，避免缓存过期瞬间的并发穿透。
 */
public final class CacheUtils {

    private static final int MAX_SIZE = 1024 * 8;
    private static final long CLEANUP_INTERVAL_MS = 60_000L;
    private static final AtomicLong SEQUENCE = new AtomicLong();
    private static final AtomicLong LAST_CLEANUP = new AtomicLong();
    private static final Map<Object, Entry> CACHE = new ConcurrentHashMap<>();
    private static final Map<Object, CompletableFuture<Object>> IN_FLIGHT = new ConcurrentHashMap<>();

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
            evict(now);
        } else {
            cleanupIfDue(now);
        }
    }

    /**
     * 读取缓存，不存在或已过期时调用加载函数并缓存结果。
     * <p>
     * 同一 key 同时只有一个线程执行加载，其余线程等待同一结果；
     * 加载函数返回 {@code null} 或抛出异常时不写入缓存，避免缓存无效值。
     * 注意等待线程共享同一个返回值，调用方不要修改返回的集合或对象。
     *
     * @param key      缓存键
     * @param timeout  过期时间（毫秒），不大于 0 表示不过期
     * @param supplier 加载函数
     * @return 缓存值或加载结果，加载结果为 {@code null} 时返回 {@code null}
     */
    public static <V> V computeIfAbsent(Object key, long timeout, Supplier<V> supplier) {
        return computeIfAbsent(key, ignored -> timeout, supplier);
    }

    /** 合并同一键的并发请求，由加载结果决定有效期，避免空结果也被长期缓存。 */
    public static <V> V computeIfAbsent(Object key, ToLongFunction<? super V> timeout, Supplier<V> supplier) {
        if (key == null) {
            return supplier.get();
        }
        V cached = get(key);
        if (cached != null) {
            return cached;
        }
        CompletableFuture<Object> mine = new CompletableFuture<>();
        CompletableFuture<Object> existing = IN_FLIGHT.putIfAbsent(key, mine);
        if (existing != null) {
            return await(existing);
        }
        try {
            cached = get(key);
            if (cached != null) {
                mine.complete(cached);
                return cached;
            }
            V value = supplier.get();
            if (value != null) {
                put(key, value, timeout.applyAsLong(value));
            }
            mine.complete(value);
            return value;
        } catch (Throwable e) {
            mine.completeExceptionally(e);
            throw propagate(e);
        } finally {
            IN_FLIGHT.remove(key, mine);
        }
    }

    @SuppressWarnings("unchecked")
    private static <V> V await(CompletableFuture<Object> future) {
        try {
            return (V) future.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("缓存加载被中断", e);
        } catch (ExecutionException e) {
            throw propagate(e.getCause());
        }
    }

    private static RuntimeException propagate(Throwable e) {
        if (e instanceof RuntimeException runtime) {
            return runtime;
        }
        if (e instanceof Error error) {
            throw error;
        }
        return new CompletionException(e);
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
     * 清理所有已过期条目。
     *
     * @return 清理的条目数
     */
    public static int cleanup() {
        LAST_CLEANUP.set(System.currentTimeMillis());
        long now = System.currentTimeMillis();
        int before = CACHE.size();
        CACHE.entrySet().removeIf(entry -> entry.getValue().expired(now));
        return before - CACHE.size();
    }

    private static void cleanupIfDue(long now) {
        long last = LAST_CLEANUP.get();
        if (now - last < CLEANUP_INTERVAL_MS) {
            return;
        }
        if (LAST_CLEANUP.compareAndSet(last, now)) {
            CACHE.entrySet().removeIf(entry -> entry.getValue().expired(now));
        }
    }

    /**
     * 淘汰：先清理已过期条目，仍超出容量时一次移除最旧的一批条目，避免连续全表扫描。
     */
    private static void evict(long now) {
        LAST_CLEANUP.set(now);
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
