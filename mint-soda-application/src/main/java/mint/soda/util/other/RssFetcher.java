package mint.soda.util.other;

import mint.soda.entity.Config;
import mint.soda.util.basic.HttpReq;
import cn.hutool.core.collection.ConcurrentHashSet;
import cn.hutool.core.lang.Assert;
import cn.hutool.core.text.StrFormatter;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.http.Header;
import lombok.extern.slf4j.Slf4j;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicLong;

/**
 * RSS 响应获取与缓存。
 * <p>
 * 只负责“拿到 XML”这件事：本轮缓存、条件请求、失败退避、上轮内容兜底与同一地址的并发合并。
 * 解析、过滤与订阅判断留在 {@link ItemsUtil}，两者改动原因不同，拆开后可以独立调整。
 * <p>
 * 状态是静态的，因为整轮刷新是单线程驱动的批处理；并发预取与预览可能同时命中同一地址，
 * 通过单飞（single-flight）合并成一次请求，避免重复拉取同一 RSS。
 */
@Slf4j
public final class RssFetcher {

    private static final Config CONFIG = ConfigUtil.CONFIG;

    /**
     * 同一地址正在进行的请求，并发调用方等待同一个结果，避免重复 HTTP 请求。
     */
    private record RequestKey(String url, long batch, long generation) {}

    private static final Map<RequestKey, CompletableFuture<String>> IN_FLIGHT = new ConcurrentHashMap<>();
    private static volatile long generation;

    /**
     * 同一轮任务内复用响应；任务结束后缓存仅作为极短时间的去重，避免预览反复拉取。
     */
    private static volatile boolean batchActive = false;

    /**
     * 当前批次编号。批次结束后延迟完成的预取任务不会再写入新一轮的缓存。
     */
    private static final AtomicLong BATCH_SEQUENCE = new AtomicLong();
    private static volatile long currentBatch = 0L;

    /**
     * 非任务状态下的缓存有效期，避免预览界面展示过期内容。
     */
    private static final long PASSIVE_CACHE_TTL = 5_000L;

    /**
     * 各地址最近一次成功的响应，用于条件请求与请求失败时的兜底。
     */
    private static final LinkedHashMap<String, Fetch> LAST_GOOD = new LinkedHashMap<>(128, 0.75f, true);

    /**
     * 请求失败后的退避截止时间，避免短间隔轮询持续压垮异常站点。
     */
    private static final Map<String, Long> BACKOFF_UNTIL = new ConcurrentHashMap<>();

    /**
     * 记录已提示过失败退避的地址，避免高频轮询时刷屏。
     */
    private static final Set<String> BACKOFF_LOGGED = new ConcurrentHashSet<>();

    /**
     * 本轮已确认失败的地址（没有可用旧内容时），避免同一轮内反复重试。
     */
    private static final Set<String> FAILED_THIS_PASS = new ConcurrentHashSet<>();

    /**
     * 条件请求与退避记录的上限，超出时整体清理，避免长期运行后无界增长。
     */
    private static final int MAX_TRACKED_URLS = 4096;

    /**
     * 上次成功响应正文的堆内存预算。RSS 正文随订阅数累积，仅按条数限制仍可能占满堆。
     */
    private static final long MAX_LAST_GOOD_BYTES = 64L * 1024 * 1024;
    private static final int MAX_RSS_BYTES = 8 * 1024 * 1024;
    private static long lastGoodBytes;

    private RssFetcher() {
    }

    /**
     * 本轮复用与条件请求共用一份有界缓存，批次号 0 表示非任务预览。
     */
    private record Fetch(String xml, String etag, long fetchedAt, long batch) {
    }

    /**
     * 开始一轮任务，清理上一轮的响应缓存。
     */
    public static synchronized void beginBatch() {
        FAILED_THIS_PASS.clear();
        long now = System.currentTimeMillis();
        // 清理已过期的退避记录与对应提示标记
        BACKOFF_UNTIL.entrySet().removeIf(entry -> entry.getValue() == null || entry.getValue() <= now);
        BACKOFF_LOGGED.removeIf(url -> !BACKOFF_UNTIL.containsKey(url));
        if (BACKOFF_UNTIL.size() > MAX_TRACKED_URLS) {
            BACKOFF_UNTIL.clear();
            BACKOFF_LOGGED.clear();
        }
        currentBatch = BATCH_SEQUENCE.incrementAndGet();
        batchActive = true;
    }

    /**
     * 当前批次编号，预取任务凭此判断是否仍属于同一轮刷新。
     *
     * @return 批次编号
     */
    public static long currentBatchId() {
        return batchActive ? currentBatch : 0L;
    }

    private static synchronized Fetch lastGood(String url) {
        return LAST_GOOD.get(url);
    }

    /** 仅在更新缓存与计数时加锁，网络请求不占用锁。 */
    private static synchronized void remember(RequestKey key, Fetch fetch) {
        if (!current(key)) return;
        String url = key.url();
        long batch = key.batch();
        Fetch previous = LAST_GOOD.put(url, new Fetch(fetch.xml(), fetch.etag(), System.currentTimeMillis(), batch));
        lastGoodBytes += sizeOf(fetch) - sizeOf(previous);
        while (LAST_GOOD.size() > MAX_TRACKED_URLS || lastGoodBytes > MAX_LAST_GOOD_BYTES) {
            Map.Entry<String, Fetch> oldest = LAST_GOOD.pollFirstEntry();
            lastGoodBytes -= sizeOf(oldest.getValue());
            BACKOFF_UNTIL.remove(oldest.getKey());
            BACKOFF_LOGGED.remove(oldest.getKey());
        }
    }

    private static boolean current(RequestKey key) {
        return generation == key.generation() && key.batch() == (batchActive ? currentBatch : 0L);
    }

    /** 清理不取消调用方正在读取的请求，但过期响应不能重新写入缓存。 */
    public static synchronized void clear() {
        generation++;
        LAST_GOOD.clear();
        lastGoodBytes = 0;
        BACKOFF_UNTIL.clear();
        BACKOFF_LOGGED.clear();
        FAILED_THIS_PASS.clear();
    }

    private static long sizeOf(Fetch fetch) {
        return fetch == null ? 0L : (long) fetch.xml().length() * 2L;
    }

    /**
     * 结束一轮任务。
     */
    public static synchronized void endBatch() {
        FAILED_THIS_PASS.clear();
        batchActive = false;
    }

    /**
     * 本轮缓存中是否已有该地址，供预取去重。
     *
     * @param url RSS 地址
     * @return 是否已缓存
     */
    public static boolean cached(String url) {
        return validCached(StrUtil.trim(url)) != null;
    }

    /**
     * 获取 RSS 内容，优先命中本轮缓存。
     *
     * @param url RSS 链接
     * @return XML
     */
    public static String get(String url) {
        long batch = batchActive ? currentBatch : 0L;
        return fetchShared(url, batch);
    }

    /**
     * 预取任务按启动时的批次获取 RSS，批次结束后不再写入缓存。
     *
     * @param url   RSS 链接
     * @param batch 批次编号，0 表示非批次请求
     * @return XML
     */
    public static String getForBatch(String url, long batch) {
        return fetchShared(url, batch);
    }

    private static synchronized Fetch validCached(String url) {
        Fetch cached = LAST_GOOD.get(url);
        if (cached == null) return null;
        // 预览可复用刚结束的刷新结果，新一轮定时任务仍须重新校验 ETag。
        if (batchActive ? cached.batch() == currentBatch
                : System.currentTimeMillis() - cached.fetchedAt() < PASSIVE_CACHE_TTL) {
            return cached;
        }
        return null;
    }

    /**
     * 同一地址的并发请求合并成一次：首个线程发起请求，其余线程等待结果。
     * <p>
     * 预取线程与主流程同时访问同一地址时不会重复下载；等待方与发起方拿到同样的异常。
     */
    private static String fetchShared(String url, long batch) {
        url = StrUtil.trim(url);
        Fetch cached = validCached(url);
        if (cached != null) {
            return cached.xml();
        }
        RequestKey key = new RequestKey(url, batch, generation);
        CompletableFuture<String> mine = new CompletableFuture<>();
        CompletableFuture<String> existing = IN_FLIGHT.putIfAbsent(key, mine);
        if (existing != null) {
            return await(url, existing);
        }
        try {
            // 取得请求槽位后再次检查缓存，可能刚有另一方写入。
            cached = validCached(url);
            if (cached != null) {
                mine.complete(cached.xml());
                return cached.xml();
            }
            Fetch result = fetch(key);
            remember(key, result);
            String xml = result.xml();
            mine.complete(xml);
            return xml;
        } catch (Throwable e) {
            mine.completeExceptionally(e);
            throw propagate(e);
        } finally {
            IN_FLIGHT.remove(key, mine);
        }
    }

    private static String await(String url, CompletableFuture<String> future) {
        try {
            return future.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(StrFormatter.format("RSS 请求被中断 {}", HttpReq.safeUrl(url)));
        } catch (ExecutionException e) {
            throw propagate(e.getCause());
        }
    }

    private static RuntimeException propagate(Throwable throwable) {
        if (throwable instanceof RuntimeException runtime) {
            return runtime;
        }
        if (throwable instanceof Error error) {
            throw error;
        }
        return new IllegalStateException(StrFormatter.format("RSS 请求失败 {}", throwable.getMessage()), throwable);
    }

    /**
     * 请求 RSS，支持条件请求与失败兜底。
     * <p>
     * 命中 ETag 时服务端返回 304，直接复用上次内容；请求异常时若存在上次成功的响应，
     * 会在退避期内继续使用旧内容，避免短间隔轮询反复失败并中断下载流程。
     */
    private static Fetch fetch(RequestKey key) {
        String url = key.url();
        long batch = key.batch();
        long now = System.currentTimeMillis();
        Long backoffUntil = BACKOFF_UNTIL.get(url);
        Fetch lastGood = lastGood(url);
        if (lastGood != null && backoffUntil != null && backoffUntil > now) return lastGood;

        boolean duringBatch = batchActive && batch != 0L && batch == currentBatch;
        if (duringBatch && FAILED_THIS_PASS.contains(url)) {
            throw new IllegalStateException(StrFormatter.format("RSS 本轮已失败，跳过 {}", HttpReq.safeUrl(url)));
        }

        int timeout = (int) Math.min(Integer.MAX_VALUE, Math.max(1, ObjectUtil.defaultIfNull(CONFIG.getRssTimeout(), 20)) * 1000L);
        try {
            String etag = lastGood == null ? null : lastGood.etag();
            Fetch result = HttpReq.rssGet(url, timeout, etag, res -> {
                if (res.getStatus() == 304 && lastGood != null) {
                    return lastGood;
                }
                HttpReq.assertStatus(res);
                HttpReq.assertXml(res);
                String body = HttpReq.readText(res, MAX_RSS_BYTES);
                Assert.notBlank(body, "xml is blank");
                Assert.isFalse(body.contains("<!DOCTYPE"), "RSS 不支持文档类型声明");
                Assert.isTrue(StrUtil.startWith(StrUtil.trim(body), '<'), "xml error");
                return new Fetch(body, res.header(Header.ETAG), System.currentTimeMillis(), batch);
            });
            synchronized (RssFetcher.class) {
                if (current(key)) {
                    BACKOFF_UNTIL.remove(url);
                    BACKOFF_LOGGED.remove(url);
                    FAILED_THIS_PASS.remove(url);
                }
            }
            return result;
        } catch (Exception e) {
            if (lastGood != null) {
                long backoff = Math.max(30_000L, Math.min(300_000L,
                        Math.max(1, ObjectUtil.defaultIfNull(CONFIG.getRssSleepSeconds(), 900)) * 3_000L));
                boolean firstFailure;
                synchronized (RssFetcher.class) {
                    if (!current(key) || !LAST_GOOD.containsKey(url)) return lastGood;
                    BACKOFF_UNTIL.put(url, System.currentTimeMillis() + backoff);
                    firstFailure = BACKOFF_LOGGED.add(url);
                }
                if (firstFailure) {
                    log.warn("RSS 请求失败，暂时使用上次内容 {} {}", HttpReq.safeUrl(url), e.getClass().getSimpleName());
                }
                return lastGood;
            }
            synchronized (RssFetcher.class) {
                if (duringBatch && current(key) && FAILED_THIS_PASS.size() < MAX_TRACKED_URLS) FAILED_THIS_PASS.add(url);
            }
            throw e;
        }
    }
}
