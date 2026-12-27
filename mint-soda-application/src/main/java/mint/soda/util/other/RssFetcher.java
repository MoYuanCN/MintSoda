package mint.soda.util.other;

import mint.soda.entity.Config;
import mint.soda.util.basic.HttpReq;
import cn.hutool.core.collection.ConcurrentHashSet;
import cn.hutool.core.lang.Assert;
import cn.hutool.core.text.StrFormatter;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.http.Header;
import cn.hutool.http.HttpRequest;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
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
     * RSS 地址到最近一次响应体的缓存，用于同一轮任务中复用相同地址的结果。
     */
    private static final Map<String, Fetch> CACHE = new ConcurrentHashMap<>();

    /**
     * 同一地址正在进行的请求，并发调用方等待同一个结果，避免重复 HTTP 请求。
     */
    private static final Map<String, CompletableFuture<String>> IN_FLIGHT = new ConcurrentHashMap<>();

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
    private static final Map<String, Fetch> LAST_GOOD = new ConcurrentHashMap<>();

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
    private static final AtomicLong LAST_GOOD_BYTES = new AtomicLong();

    private RssFetcher() {
    }

    /**
     * 一次响应：正文、ETag 与获取时间。
     */
    private record Fetch(String xml, String etag, long fetchedAt) {
    }

    /**
     * 开始一轮任务，清理上一轮的响应缓存。
     */
    public static void beginBatch() {
        CACHE.clear();
        FAILED_THIS_PASS.clear();
        long now = System.currentTimeMillis();
        // 清理已过期的退避记录与对应提示标记
        BACKOFF_UNTIL.entrySet().removeIf(entry -> entry.getValue() == null || entry.getValue() <= now);
        BACKOFF_LOGGED.removeIf(url -> !BACKOFF_UNTIL.containsKey(url));
        // 订阅被删除后 ETag 与退避记录没有入口清理，超过阈值时按时间淘汰最旧的一部分。
        if (LAST_GOOD.size() > MAX_TRACKED_URLS || LAST_GOOD_BYTES.get() > MAX_LAST_GOOD_BYTES) {
            evictLastGood();
        }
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
        return currentBatch;
    }

    private static void putLastGood(String url, Fetch fetch) {
        Fetch previous = LAST_GOOD.put(url, fetch);
        LAST_GOOD_BYTES.addAndGet(sizeOf(fetch) - sizeOf(previous));
        if (LAST_GOOD.size() > MAX_TRACKED_URLS || LAST_GOOD_BYTES.get() > MAX_LAST_GOOD_BYTES) {
            evictLastGood();
        }
    }

    private static long sizeOf(Fetch fetch) {
        return fetch == null ? 0L : (long) fetch.xml().length() * 2L;
    }

    /**
     * 按获取时间淘汰最旧的条目，直到条数与正文堆占用同时回落到预算内。
     */
    private static void evictLastGood() {
        List<Map.Entry<String, Fetch>> entries = new ArrayList<>(LAST_GOOD.entrySet());
        entries.sort(Comparator.comparingLong(entry ->
                entry.getValue() == null ? 0L : entry.getValue().fetchedAt()));
        int size = LAST_GOOD.size();
        long bytes = LAST_GOOD_BYTES.get();
        int targetSize = MAX_TRACKED_URLS * 3 / 4;
        long targetBytes = MAX_LAST_GOOD_BYTES * 3 / 4;
        for (Map.Entry<String, Fetch> entry : entries) {
            if (size <= targetSize && bytes <= targetBytes) {
                break;
            }
            if (LAST_GOOD.remove(entry.getKey(), entry.getValue())) {
                size--;
                bytes = Math.max(0L, bytes - sizeOf(entry.getValue()));
            }
        }
        LAST_GOOD_BYTES.set(bytes);
    }

    /**
     * 结束一轮任务。
     */
    public static void endBatch() {
        CACHE.clear();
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
        return validCached(url) != null;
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

    private static Fetch validCached(String url) {
        Fetch cached = CACHE.get(url);
        if (cached == null) {
            return null;
        }
        if (batchActive || System.currentTimeMillis() - cached.fetchedAt() < PASSIVE_CACHE_TTL) {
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
        Fetch cached = validCached(url);
        if (cached != null) {
            return cached.xml();
        }
        CompletableFuture<String> mine = new CompletableFuture<>();
        CompletableFuture<String> existing = IN_FLIGHT.putIfAbsent(url, mine);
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
            String xml = fetch(url, batch);
            boolean duringBatch = batchActive && (batch == 0L ? currentBatch : batch) == currentBatch;
            if (duringBatch || (!batchActive && batch == 0L)) {
                CACHE.put(url, new Fetch(xml, null, System.currentTimeMillis()));
            }
            mine.complete(xml);
            return xml;
        } catch (Throwable e) {
            mine.completeExceptionally(e);
            throw propagate(e);
        } finally {
            IN_FLIGHT.remove(url, mine);
        }
    }

    private static String await(String url, CompletableFuture<String> future) {
        try {
            return future.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(StrFormatter.format("RSS 请求被中断 {}", url));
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
    private static String fetch(String url, long batch) {
        long now = System.currentTimeMillis();
        Long backoffUntil = BACKOFF_UNTIL.get(url);
        Fetch lastGood = LAST_GOOD.get(url);
        if (backoffUntil != null && backoffUntil > now) {
            if (lastGood != null) {
                return lastGood.xml();
            }
            throw new IllegalStateException(StrFormatter.format("RSS 请求处于退避期 {}", url));
        }

        boolean duringBatch = batchActive && batch != 0L && batch == currentBatch;
        if (duringBatch && FAILED_THIS_PASS.contains(url)) {
            throw new IllegalStateException(StrFormatter.format("RSS 本轮已失败，跳过 {}", url));
        }

        int timeout = Math.max(1, ObjectUtil.defaultIfNull(CONFIG.getRssTimeout(), 20)) * 1000;
        try {
            HttpRequest request = HttpReq.get(url).timeout(timeout);
            if (lastGood != null && StrUtil.isNotBlank(lastGood.etag())) {
                request.header("If-None-Match", lastGood.etag());
            }
            String xml = request.thenFunction(res -> {
                if (res.getStatus() == 304 && lastGood != null) {
                    return lastGood.xml();
                }
                HttpReq.assertStatus(res);
                HttpReq.assertXml(res);
                String body = res.body();
                Assert.notBlank(body, "xml is blank");
                Assert.isTrue(StrUtil.startWith(StrUtil.trim(body), '<'), "xml error");
                putLastGood(url, new Fetch(body, res.header(Header.ETAG), System.currentTimeMillis()));
                return body;
            });

            Assert.notBlank(xml, "xml is blank");
            Assert.isTrue(StrUtil.startWith(StrUtil.trim(xml), '<'), "xml error");
            BACKOFF_UNTIL.remove(url);
            BACKOFF_LOGGED.remove(url);
            FAILED_THIS_PASS.remove(url);
            return xml;
        } catch (Exception e) {
            if (lastGood != null) {
                long backoff = Math.max(30_000L, Math.min(300_000L,
                        Math.max(1, ObjectUtil.defaultIfNull(CONFIG.getRssSleepSeconds(), 900)) * 3_000L));
                BACKOFF_UNTIL.put(url, System.currentTimeMillis() + backoff);
                if (BACKOFF_LOGGED.add(url)) {
                    log.warn("RSS 请求失败，暂时使用上次内容 {} {}", url, e.getMessage());
                }
                return lastGood.xml();
            }
            if (duringBatch) {
                FAILED_THIS_PASS.add(url);
            }
            throw e;
        }
    }
}