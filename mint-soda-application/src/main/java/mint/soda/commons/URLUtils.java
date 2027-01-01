package mint.soda.commons;

import cn.hutool.core.lang.Assert;
import cn.hutool.core.text.StrFormatter;
import cn.hutool.core.util.ReUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.core.util.URLUtil;

import java.net.InetAddress;
import java.net.URL;
import java.util.Locale;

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
                || normalized.endsWith(".local"), "禁止访问回环网络");

        if (isNumericHost(normalized)) {
            InetAddress address = resolveLiteral(normalized);
            Assert.isTrue(address != null, "错误的链接");
            Assert.isFalse(isBlockedAddress(address), "禁止访问内部网络");
        }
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
