package mint.soda.util.basic;

import mint.soda.commons.FileUtils;
import mint.soda.commons.GsonStatic;
import mint.soda.commons.MavenUtils;
import mint.soda.commons.URLUtils;
import cn.hutool.core.io.IoUtil;
import mint.soda.entity.Config;
import mint.soda.entity.web.Header;
import mint.soda.util.other.ConfigUtil;
import cn.hutool.core.lang.Assert;
import cn.hutool.core.net.url.UrlBuilder;
import cn.hutool.core.text.StrFormatter;
import cn.hutool.core.util.ReflectUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.core.util.URLUtil;
import cn.hutool.http.HttpConnection;
import cn.hutool.http.HttpRequest;
import cn.hutool.http.HttpResponse;
import cn.hutool.http.cookie.GlobalCookieManager;
import lombok.extern.slf4j.Slf4j;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.*;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;

@Slf4j
public class HttpReq {

    private static final int MAX_VERIFIED_REDIRECTS = 5;

    private record ProxyList(String raw, List<String> hosts) {
    }

    private static volatile ProxyList cachedProxyList;
    private static volatile String cachedUserAgent;
    private static volatile String cachedUserAgentSource;

    public static final CookieManager COOKIE_MANAGER;

    static {
        COOKIE_MANAGER = new CookieManager();
        COOKIE_MANAGER.setCookiePolicy(CookiePolicy.ACCEPT_ALL);

        Authenticator.setDefault(
                new Authenticator() {
                    @Override
                    public PasswordAuthentication getPasswordAuthentication() {
                        if (getRequestorType() == RequestorType.SERVER) {
                            return null;
                        }
                        Config config = ConfigUtil.CONFIG;
                        String proxyUsername = config.getProxyUsername();
                        String proxyPassword = config.getProxyPassword();

                        if (StrUtil.isAllNotBlank(proxyUsername, proxyPassword)) {
                            return new PasswordAuthentication(proxyUsername, proxyPassword.toCharArray());
                        }
                        return null;
                    }
                }
        );
    }

    private static void config(HttpRequest req) {
        GlobalCookieManager.setCookieManager(COOKIE_MANAGER);

        req.timeout(1000 * 20)
                .setFollowRedirects(true);

        String customUserAgent = StrUtil.trimToEmpty(ConfigUtil.CONFIG.getCustomUserAgent());
        String ua = cachedUserAgent;
        if (ua == null || !customUserAgent.equals(cachedUserAgentSource)) {
            ua = StrUtil.isBlank(customUserAgent)
                    ? StrUtil.format("MintSoda/{} (https://github.com/MoYuanCN/MintSoda)",
                    MavenUtils.getVersion())
                    : customUserAgent;
            cachedUserAgent = ua;
            cachedUserAgentSource = customUserAgent;
        }

        req.header(Header.USER_AGENT, ua);
    }

    public static HttpRequest post(String url) {
        HttpRequest req = HttpRequestPlus.post(url);
        config(req);
        setProxy(req);
        return req;
    }

    public static HttpRequest post(String url, Object body) {
        if (body instanceof String) {
            return post(url).body((String) body);
        }
        return post(url).body(GsonStatic.toJson(body));
    }

    public static HttpRequest get(String url) {
        HttpRequest req = HttpRequestPlus.get(url);
        config(req);
        setProxy(req);
        return req;
    }

    public static HttpRequest put(String url) {
        HttpRequest req = HttpRequestPlus.put(url);
        config(req);
        setProxy(req);
        return req;
    }

    public static HttpRequest delete(String url) {
        HttpRequest req = HttpRequestPlus.delete(url);
        config(req);
        setProxy(req);
        return req;
    }

    /**
     * 设置代理
     *
     * @param req HttpRequest
     */
    public static void setProxy(HttpRequest req) {
        setProxy(req, ConfigUtil.CONFIG);
    }

    /**
     * 设置代理
     *
     * @param req    HttpRequest
     * @param config 设置
     */
    public static void setProxy(HttpRequest req, Config config) {
        String url = req.getUrl();
        boolean proxy = Boolean.TRUE.equals(config.getProxy());
        if (!proxy) {
            req.setProxy(Proxy.NO_PROXY);
            return;
        }

        if (!isProxy(url, config)) {
            // 不进行代理，显式清除可能已设置的旧代理
            req.setProxy(Proxy.NO_PROXY);
            return;
        }

        String proxyHost = config.getProxyHost();
        Integer proxyPort = config.getProxyPort();
        Proxy.Type proxyType = config.getProxyType() == null ? Proxy.Type.HTTP : config.getProxyType();
        if (StrUtil.isBlank(proxyHost) || Objects.isNull(proxyPort)) {
            req.setProxy(Proxy.NO_PROXY);
            log.debug("代理参数不全");
            return;
        }
        try {
            req.setProxy(new Proxy(proxyType, new InetSocketAddress(proxyHost, proxyPort)));
            log.debug("使用代理 ({})", proxyType);
        } catch (Exception e) {
            log.error("设置代理出现问题 {}", e.getClass().getSimpleName());
        }
    }

    public static String getUrl(HttpResponse response) {
        URL url = ((HttpConnection) ReflectUtil.getFieldValue(response, "httpConnection")).getUrl();
        return url.toString();
    }

    /** 路径、用户信息与参数都可能包含凭据，只保留来源站点。 */
    public static String safeUrl(String url) {
        if (StrUtil.isBlank(url)) {
            return "";
        }
        try {
            URI uri = URI.create(url);
            if (uri.getHost() != null && ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))) {
                return uri.getScheme() + "://" + uri.getHost() + (uri.getPort() < 0 ? "" : ":" + uri.getPort());
            }
        } catch (IllegalArgumentException ignored) {
            // 解析失败也不能回显原始地址。
        }
        return "[URL]";
    }

    /** 外部资源逐跳校验后再连接。跳转时重新选择代理，不转发原始参数、Cookie 与请求头。 */
    public static <T> T verifiedGet(HttpRequest request, Function<HttpResponse, T> reader) {
        return verifiedGet(request, null, reader);
    }

    public static <T> T verifiedGet(HttpRequest request, Consumer<HttpRequest> configure, Function<HttpResponse, T> reader) {
        return verifiedGet(request, configure, URLUtils::verify, MAX_VERIFIED_REDIRECTS, reader);
    }

    public static <T> T rssGet(String source, int timeout, String etag, Function<HttpResponse, T> reader) {
        String allowed = ConfigUtil.CONFIG.getLoopbackRssUrls();
        boolean loopback = StrUtil.isNotBlank(allowed) && allowed.lines().anyMatch(source::equals);
        HttpRequest request;
        Consumer<String> verify;
        if (loopback) {
            URLUtils.verifyLoopbackRss(source);
            // 保留完整地址中的百分号编码，避免先解码再重组查询参数。
            request = HttpRequestPlus.of(UrlBuilder.ofHttpWithoutEncode(source).setCharset(StandardCharsets.UTF_8));
            config(request);
            request.setProxy(Proxy.NO_PROXY);
            // 请求构造时可能重写路径或查询参数，发送前再次核对。
            verify = target -> Assert.isTrue(source.equals(target), "本机 RSS 仅允许直连白名单中的原始地址");
        } else {
            verify = URLUtils.rssValidator(source);
            request = get(source);
        }
        if (StrUtil.isNotBlank(etag)) request.header("If-None-Match", etag);
        return verifiedGet(request, req -> req.timeout(timeout), verify, loopback ? 0 : MAX_VERIFIED_REDIRECTS, reader);
    }

    private static <T> T verifiedGet(HttpRequest request, Consumer<HttpRequest> configure,
                                     Consumer<String> verify, int maxRedirects, Function<HttpResponse, T> reader) {
        for (int redirects = 0; ; redirects++) {
            verify.accept(request.getUrl());
            if (configure != null) configure.accept(request);
            // Hutool 5.8 的 setFollowRedirects(false) 不会清除已设置的正数跳转上限。
            try (HttpResponse response = request.setMaxRedirectCount(0).disableCookie().executeAsync()) {
                int status = response.getStatus();
                if (status != 301 && status != 302 && status != 303 && status != 307 && status != 308) {
                    return reader.apply(response);
                }
                Assert.isTrue(maxRedirects > 0, "本机 RSS 不允许重定向，请填写最终地址");
                Assert.isTrue(redirects < maxRedirects, "重定向次数过多");
                String location = Assert.notBlank(response.header("Location"), "重定向地址为空");
                String next;
                try {
                    next = URI.create(getUrl(response)).resolve(location).toString();
                } catch (IllegalArgumentException e) {
                    throw new IllegalArgumentException("重定向地址无效");
                }
                verify.accept(next);
                request = get(next);
            }
        }
    }

    /** 限制解压后的实际字节数，不能只依赖响应头声明的大小。 */
    public static String readText(HttpResponse response, int limit) {
        Assert.isTrue(response.contentLength() <= limit, "响应内容过大");
        try {
            byte[] bytes = response.bodyStream().readNBytes(limit + 1);
            Assert.isTrue(bytes.length <= limit, "响应内容过大");
            return new String(bytes, Charset.forName(response.charset()));
        } catch (IOException e) {
            throw new IllegalStateException("读取响应失败");
        }
    }

    public static void saveLimited(HttpResponse response, File target, long limit) {
        long length = response.contentLength();
        Assert.isTrue(length <= limit, "下载文件过大");
        try (OutputStream output = Files.newOutputStream(target.toPath())) {
            long written = IoUtil.copy(response.bodyStream(), output, 8192, limit + 1, null);
            Assert.isTrue(written > 0 && written <= limit, "下载文件大小异常");
            if (length >= 0 && !response.isGzip() && !response.isDeflate()) {
                Assert.isTrue(written == length, "下载文件不完整");
            }
        } catch (IOException e) {
            throw new IllegalStateException("文件下载失败");
        }
    }

    /** 预览与订阅封面统一限量写入同目录临时文件；验证失败时保留旧缓存。 */
    public static void downloadImage(String url, File target) throws IOException {
        URLUtils.verify(url);
        var dir = Files.createDirectories(target.toPath().getParent());
        var temp = Files.createTempFile(dir, "image-", ".tmp");
        try {
            verifiedGet(get(url), response -> {
                assertStatus(response);
                saveLimited(response, temp.toFile(), 10L * 1024 * 1024);
                return null;
            });
            Assert.notBlank(FileUtils.imageType(temp.toFile()), "不支持的图片格式");
            FileUtils.move(temp, target.toPath());
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    public static void assertStatus(HttpResponse response) {
        if (!response.isOk()) {
            throw new IllegalStateException(StrUtil.format("url: {}, status: {}", safeUrl(getUrl(response)), response.getStatus()));
        }
    }

    public static void assertXml(HttpResponse response) {
        String url = safeUrl(getUrl(response));
        String contentType = response.header(Header.CONTENT_TYPE);
        Assert.notBlank(contentType, "ContentType 为空, {}", url);

        boolean isXML = contentType.startsWith("application/xml") ||
                contentType.startsWith("application/rss+xml") ||
                contentType.startsWith("text/xml");

        Assert.isTrue(isXML, "非 XML 链接, {}", url);
    }

    /**
     * 是否代理
     *
     * @param url 链接
     * @return 是否使用代理
     */
    public static Boolean isProxy(String url) {
        return isProxy(url, ConfigUtil.CONFIG);
    }

    /**
     * 判断指定链接是否命中配置中的代理域名列表
     *
     * @param url    链接
     * @param config 代理配置
     * @return 是否使用代理
     */
    public static Boolean isProxy(String url, Config config) {
        String host = URLUtil.url(url).getHost();
        if (StrUtil.isBlank(host)) {
            return false;
        }

        String proxyList = StrUtil.blankToDefault(config.getProxyList(), "");
        if (StrUtil.isBlank(proxyList)) {
            return false;
        }

        // 代理列表在配置变化前保持不变，按原始文本缓存拆分结果，避免每次请求计算摘要。
        ProxyList cached = cachedProxyList;
        if (cached == null || !proxyList.equals(cached.raw())) {
            cached = new ProxyList(proxyList, StrUtil.split(proxyList, "\n", true, true));
            cachedProxyList = cached;
        }
        List<String> split = cached.hosts();

        if (split.isEmpty()) {
            return false;
        }

        if (split.contains(host)) {
            return true;
        }

        for (String s : split) {
            if (host.endsWith("." + s)) {
                return true;
            }
        }
        return false;
    }

}
