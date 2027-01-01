package mint.soda.util.other;

import mint.soda.commons.GsonStatic;
import mint.soda.entity.BgmMe;
import mint.soda.entity.Config;
import mint.soda.enums.BgmTokenTypeEnum;
import mint.soda.util.basic.HttpReq;
import cn.hutool.core.lang.Assert;
import cn.hutool.core.lang.Opt;
import cn.hutool.core.thread.ThreadUtil;
import cn.hutool.core.util.RandomUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.http.Header;
import cn.hutool.http.HttpRequest;
import com.google.gson.JsonObject;
import lombok.extern.slf4j.Slf4j;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Bangumi 账号与 Token 管理。
 * <p>
 * 从 {@link BgmUtil} 拆出的认证部分：注入认证头、查询有效期、自动刷新与读取当前用户。
 * 只处理“凭据生命周期”，与作品、剧集、季度的查询逻辑分开，便于独立测试与调整刷新策略。
 * <p>
 * 日志中不得输出 token 或 refresh token，只记录刷新结果与剩余天数。
 */
@Slf4j
public final class BgmAuth {

    private static final Config CONFIG = ConfigUtil.CONFIG;

    private BgmAuth() {
    }

    /**
     * 为请求注入 Bearer Token。
     *
     * @param httpRequest 请求
     * @return 同一请求
     */
    public static HttpRequest setToken(HttpRequest httpRequest) {
        String bgmToken = CONFIG.getBgmToken();
        if (StrUtil.isNotBlank(bgmToken)) {
            httpRequest.header(Header.AUTHORIZATION, "Bearer " + bgmToken);
        }
        // Bangumi 对短时间内的高频请求有限制，统一在此做轻微抖动。
        ThreadUtil.sleep(RandomUtil.randomInt(500, 1000));
        return httpRequest;
    }

    /**
     * 当前账号信息。
     *
     * @return 账号信息
     */
    public static BgmMe me() {
        String bgmToken = CONFIG.getBgmToken();
        Assert.notBlank(bgmToken, "BgmToken 未填写");
        return setToken(HttpReq.get(CONFIG.getBgmApi() + "/v0/me"))
                .thenFunction(res -> {
                    HttpReq.assertStatus(res);
                    return GsonStatic.fromJson(res.body(), BgmMe.class);
                });
    }

    /**
     * 当前账号名称，缺失时退化为数字 ID。
     *
     * @return 用户名
     */
    public static String username() {
        BgmMe me = me();
        return Opt.of(me)
                .map(BgmMe::getUsername)
                .filter(Objects::nonNull)
                .filter(StrUtil::isNotBlank)
                .orElse(String.valueOf(me.getId()));
    }

    /**
     * Token 剩余有效期（天）。
     *
     * @return 天数，未配置时为 0
     */
    public static Integer getExpiresDays() {
        String bgmToken = CONFIG.getBgmToken();
        if (StrUtil.isBlank(bgmToken)) {
            return 0;
        }
        long expires = HttpReq.post("https://bgm.tv/oauth/token_status")
                .setFollowRedirects(false)
                .form("access_token", bgmToken)
                .thenFunction(res -> {
                    HttpReq.assertStatus(res);
                    JsonObject jsonObject = GsonStatic.fromJson(res.body(), JsonObject.class);
                    return jsonObject.get("expires").getAsLong() * 1000L;
                });

        long now = System.currentTimeMillis();
        if (expires <= now) {
            return 0;
        }
        return Math.toIntExact(TimeUnit.MILLISECONDS.toDays(expires - now));
    }

    /**
     * 自动刷新 Token。
     * <p>
     * 仅在模式为 AUTO、剩余不足 3 天且 App 凭据齐全时刷新，避免无意义请求。
     */
    public static void refreshToken() {
        exchange(null);
    }

    public static void authorize(String code) {
        exchange(Assert.notBlank(code, "缺少 Bangumi 授权码"));
    }

    private static void exchange(String code) {
        boolean refresh = code == null;
        String appId, appSecret, redirectUri, refreshToken;
        synchronized (ConfigUtil.class) {
            appId = CONFIG.getBgmAppID();
            appSecret = CONFIG.getBgmAppSecret();
            redirectUri = CONFIG.getBgmRedirectUri();
            refreshToken = CONFIG.getBgmRefreshToken();
            if (CONFIG.getBgmTokenType() != BgmTokenTypeEnum.AUTO || StrUtil.hasBlank(appId, appSecret, redirectUri)) {
                if (refresh) return;
                throw new IllegalStateException("请先保存 Bangumi 自动授权设置");
            }
            if (refresh && StrUtil.hasBlank(CONFIG.getBgmToken(), refreshToken)) return;
        }
        if (refresh && getExpiresDays() >= 3) return;

        Map<String, String> body = Map.of(
                "grant_type", refresh ? "refresh_token" : "authorization_code",
                "client_id", appId,
                "client_secret", appSecret,
                refresh ? "refresh_token" : "code", refresh ? refreshToken : code,
                "redirect_uri", redirectUri
        );
        JsonObject result = HttpReq.post("https://bgm.tv/oauth/access_token", body)
                .setFollowRedirects(false).thenFunction(res -> {
                    HttpReq.assertStatus(res);
                    return GsonStatic.fromJson(res.body(), JsonObject.class);
                });
        if (result == null || !result.has("access_token") || !result.has("refresh_token")
                || !result.get("access_token").isJsonPrimitive() || !result.get("refresh_token").isJsonPrimitive()) {
            throw new IllegalStateException("Bangumi 授权响应不完整");
        }
        String access = Assert.notBlank(result.get("access_token").getAsString(), "未获取到 Bangumi 令牌");
        String nextRefresh = Assert.notBlank(result.get("refresh_token").getAsString(), "未获取到 Bangumi 刷新令牌");
        // 网络请求期间可能已切换模式、应用或重新授权，过期的续期结果不得写回。
        synchronized (ConfigUtil.class) {
            Assert.isTrue(CONFIG.getBgmTokenType() == BgmTokenTypeEnum.AUTO
                    && appId.equals(CONFIG.getBgmAppID()) && appSecret.equals(CONFIG.getBgmAppSecret())
                    && redirectUri.equals(CONFIG.getBgmRedirectUri()), "Bangumi 授权设置已变更，请重新授权");
            if (refresh && !Objects.equals(refreshToken, CONFIG.getBgmRefreshToken())) return;
            CONFIG.setBgmToken(access).setBgmRefreshToken(nextRefresh);
            ConfigUtil.sync();
        }
        if (refresh) log.info("BgmToken 已自动刷新");
    }
}
