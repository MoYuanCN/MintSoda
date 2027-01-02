package mint.soda.commons;

import cn.hutool.core.lang.Assert;
import cn.hutool.core.text.StrFormatter;
import cn.hutool.core.util.ReUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.core.util.URLUtil;

import java.net.InetAddress;
import java.net.URI;
import java.net.URL;
import java.util.Locale;
import java.util.function.Consumer;

public class URLUtils {
    /**
     * 自动添加http协议
     *
     * @param urlStr 链接
     * @return 处理后的链接
     */
    public static String getUrlStr(String urlStr) {
        if (StrUtil.isBlank(urlStr)) {
            return "";
        }

        if (!ReUtil.contains("^https?://", urlStr)) {
            urlStr = StrFormatter.format("http://{}", urlStr);
        }

        if (urlStr.endsWith("/")) {
            urlStr = urlStr.substring(0, urlStr.length() - 1);
        }

        return urlStr;
    }

    /**
     * 校验url安全性：仅允许 http/https，拒绝回环、内网、链路本地与通配地址字面量。
     */
    public static void verify(String s) {
        verify(s, false);
    }

    /** 本机 RSS 只接受明确的回环 IP，配置保存和请求前都校验，不解析域名。 */
    public static String verifyLoopbackRss(String source) {
        URI uri;
        try {
            uri = URI.create(source);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("本机 RSS 地址格式错误");
        }
        Assert.isTrue(("http".equals(uri.getScheme()) || "https".equals(uri.getScheme()))
                        && ("127.0.0.1".equals(uri.getHost()) || "[::1]".equals(uri.getHost()))
                        && uri.getRawUserInfo() == null && uri.getRawFragment() == null
                        && uri.getPort() != 0 && uri.getPort() <= 65535
                        && !uri.getRawAuthority().endsWith(":"),
                "本机 RSS 仅支持 127.0.0.1 或 [::1] 的完整 HTTP/HTTPS 地址，不能包含认证信息或片段");
        return source;
    }

    /** 仅显式配置的 RSS 源及其同源跳转允许局域网地址。 */
    public static Consumer<String> rssValidator(String source) {
        URL original = verify(source, true);
        return target -> {
            if (source.equals(target)) return;
            URL next = verify(target, true);
            if (!original.getHost().equalsIgnoreCase(next.getHost())
                    || !original.getProtocol().equalsIgnoreCase(next.getProtocol())
                    || effectivePort(original) != effectivePort(next)) {
                verify(target);
            }
        };
    }

    private static int effectivePort(URL url) {
        return url.getPort() < 0 ? url.getDefaultPort() : url.getPort();
    }

    private static URL verify(String s, boolean allowLan) {
        Assert.notBlank(s, "URL 为空");

        String regex = "^https?://";

        Assert.isTrue(ReUtil.contains(regex, s), "错误的链接");

        URL url;
        try {
            url = URLUtil.url(s);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("错误的链接");
        }
        Assert.isTrue(url.getUserInfo() == null, "链接不能包含认证信息");

        String host = url.getHost();
        Assert.notBlank(host, "错误的链接");

        String normalized = host.trim().toLowerCase(Locale.ROOT);
        if (normalized.startsWith("[") && normalized.endsWith("]")) {
            normalized = normalized.substring(1, normalized.length() - 1);
        }
        while (normalized.endsWith(".")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        Assert.notBlank(normalized, "错误的链接");

        Assert.isFalse(normalized.equals("localhost") || normalized.endsWith(".localhost")
                || (!allowLan && normalized.endsWith(".local")), "禁止访问回环网络");

        if (isNumericHost(normalized)) {
            InetAddress address = resolveLiteral(normalized);
            Assert.isTrue(address != null, "错误的链接");
            byte[] bytes = address.getAddress();
            boolean privateLan = bytes.length == 4 ? address.isSiteLocalAddress() : (bytes[0] & 0xFE) == 0xFC;
            Assert.isTrue((allowLan && privateLan) || !isBlockedAddress(address), "禁止访问内部网络");
        }
        return url;
    }

    /**
     * 仅对 IPv4/IPv6 字面量或纯数字主机名做解析，避免对普通域名发起 DNS 查询。
     */
    private static boolean isNumericHost(String host) {
        if (host.contains(":")) {
            return true;
        }
        for (int i = 0; i < host.length(); i++) {
            char c = host.charAt(i);
            if (c != '.' && !Character.isDigit(c)) {
                return false;
            }
        }
        return !host.isEmpty();
    }

    private static InetAddress resolveLiteral(String host) {
        try {
            int zone = host.indexOf('%');
            if (zone >= 0) {
                host = host.substring(0, zone);
            }
            return InetAddress.getByName(host);
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean isBlockedAddress(InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLoopbackAddress()
                || address.isLinkLocalAddress() || address.isSiteLocalAddress()
                || address.isMulticastAddress()) {
            return true;
        }
        byte[] bytes = address.getAddress();
        if (bytes.length == 4) {
            int first = bytes[0] & 0xFF;
            int second = bytes[1] & 0xFF;
            // 0.0.0.0/8、127.0.0.0/8、169.254.0.0/16、100.64.0.0/10、198.18.0.0/15
            if (first == 0 || first == 127) {
                return true;
            }
            if (first == 169 && second == 254) {
                return true;
            }
            if (first == 100 && second >= 64 && second <= 127) {
                return true;
            }
            if (first == 198 && (second == 18 || second == 19)) {
                return true;
            }
        } else if (bytes.length == 16) {
            // fc00::/7 唯一本地地址与 fe80::/10 链路本地地址
            return (bytes[0] & 0xFE) == 0xFC || (bytes[0] & 0xFF) == 0xFE && (bytes[1] & 0xC0) == 0x80;
        }
        return false;
    }
}
