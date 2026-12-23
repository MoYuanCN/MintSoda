package mint.soda.service;

import mint.soda.auth.AuthUtil;
import mint.soda.cache.CacheUtils;
import mint.soda.entity.Config;
import mint.soda.entity.dto.PasskeyLoginVerifyDTO;
import mint.soda.entity.dto.PasskeyRegisterVerifyDTO;
import mint.soda.entity.passkey.PasskeyCredential;
import mint.soda.entity.passkey.PasskeyView;
import mint.soda.util.other.ConfigUtil;
import mint.soda.util.other.LoginBootstrapUtil;
import mint.soda.util.other.PasskeyUtil;
import cn.hutool.core.codec.Base64;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.lang.Assert;
import cn.hutool.core.lang.Validator;
import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.RandomUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.crypto.digest.DigestUtil;
import cn.hutool.http.useragent.Browser;
import cn.hutool.http.useragent.OS;
import cn.hutool.http.useragent.UserAgent;
import cn.hutool.http.useragent.UserAgentUtil;
import com.webauthn4j.WebAuthnManager;
import com.webauthn4j.converter.AttestedCredentialDataConverter;
import com.webauthn4j.converter.util.ObjectConverter;
import com.webauthn4j.credential.CredentialRecord;
import com.webauthn4j.credential.CredentialRecordImpl;
import com.webauthn4j.data.AuthenticationData;
import com.webauthn4j.data.AuthenticationParameters;
import com.webauthn4j.data.AuthenticationRequest;
import com.webauthn4j.data.AuthenticatorTransport;
import com.webauthn4j.data.RegistrationData;
import com.webauthn4j.data.RegistrationParameters;
import com.webauthn4j.data.RegistrationRequest;
import com.webauthn4j.data.attestation.AttestationObject;
import com.webauthn4j.data.attestation.authenticator.AttestedCredentialData;
import com.webauthn4j.data.attestation.authenticator.AuthenticatorData;
import com.webauthn4j.data.client.Origin;
import com.webauthn4j.data.client.challenge.DefaultChallenge;
import com.webauthn4j.server.ServerProperty;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
public class PasskeyService {

    private static final String RP_NAME = "MintSoda";
    private static final long CHALLENGE_TTL_MS = TimeUnit.MINUTES.toMillis(5);
    private static final String REG_CHALLENGE_PREFIX = "PasskeyChallenge#reg#";
    private static final String AUTH_CHALLENGE_PREFIX = "PasskeyChallenge#auth#";
    private static final int CHALLENGE_BYTES = 32;
    private static final long TIMEOUT_MS = 120_000L;
    private static final int MAX_NAME_LENGTH = 64;

    private final ObjectConverter objectConverter = new ObjectConverter();
    private final WebAuthnManager webAuthnManager = WebAuthnManager.createNonStrictWebAuthnManager(objectConverter);
    private final AttestedCredentialDataConverter attestedCredentialDataConverter =
            new AttestedCredentialDataConverter(objectConverter);

    public Map<String, Object> getStatus(HttpServletRequest request) {
        if (LoginBootstrapUtil.isSetupRequired()) {
            return Map.of("available", false, "hasPasskey", false);
        }
        OriginContext ctx = resolveOriginContext(request);
        if (Objects.isNull(ctx)) {
            return Map.of("available", false, "hasPasskey", false);
        }
        List<PasskeyCredential> matched = PasskeyUtil.listByRpId(ctx.rpId());
        return Map.of(
                "available", true,
                "hasPasskey", CollUtil.isNotEmpty(matched)
        );
    }

    public List<PasskeyView> listViews() {
        return PasskeyUtil.listViews();
    }

    public Map<String, Object> createRegistrationOptions(HttpServletRequest request) {
        OriginContext ctx = requireOriginContext(request);
        String origin = ctx.origin();
        String rpId = ctx.rpId();

        byte[] challengeBytes = RandomUtil.randomBytes(CHALLENGE_BYTES);
        String challengeB64 = Base64.encodeUrlSafe(challengeBytes);
        String challengeId = IdUtil.fastSimpleUUID();

        ChallengeContext challengeContext = new ChallengeContext(challengeBytes, origin, rpId);
        CacheUtils.put(REG_CHALLENGE_PREFIX + challengeId, challengeContext, CHALLENGE_TTL_MS);

        String username = ConfigUtil.CONFIG.getLogin().getUsername();
        username = StrUtil.blankToDefault(username, "admin");
        String userId = Base64.encodeUrlSafe(DigestUtil.sha256("mint-soda-admin"));

        List<Map<String, Object>> excludeCredentials = toCredentialDescriptors(PasskeyUtil.listByRpId(rpId));

        List<Map<String, Object>> pubKeyCredParams = List.of(
                Map.of("type", "public-key", "alg", -7),
                Map.of("type", "public-key", "alg", -257),
                Map.of("type", "public-key", "alg", -8)
        );

        Map<String, Object> publicKey = new LinkedHashMap<>();
        publicKey.put("challenge", challengeB64);
        publicKey.put("rp", Map.of("id", rpId, "name", RP_NAME));
        publicKey.put("user", Map.of(
                "id", userId,
                "name", username,
                "displayName", username
        ));
        publicKey.put("pubKeyCredParams", pubKeyCredParams);
        publicKey.put("timeout", TIMEOUT_MS);
        publicKey.put("attestation", "none");
        publicKey.put("excludeCredentials", excludeCredentials);
        publicKey.put("authenticatorSelection", Map.of(
                "residentKey", "preferred",
                "userVerification", "preferred"
        ));

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("challengeId", challengeId);
        result.put("publicKey", publicKey);
        return result;
    }

    public PasskeyView verifyRegistration(PasskeyRegisterVerifyDTO req, HttpServletRequest request) {
        Assert.notNull(req, "注册参数不能为空");

        String challengeId = req.getChallengeId();
        String attestationObjectStr = req.getAttestationObject();
        String clientDataJSONStr = req.getClientDataJSON();

        Assert.notBlank(challengeId, "challengeId 不能为空");
        Assert.notBlank(attestationObjectStr, "attestationObject 不能为空");
        Assert.notBlank(clientDataJSONStr, "clientDataJSON 不能为空");

        String cacheKey = REG_CHALLENGE_PREFIX + challengeId;
        ChallengeContext challengeCtx = CacheUtils.get(cacheKey);
        CacheUtils.remove(cacheKey);
        Assert.notNull(challengeCtx, "注册会话已过期，请重试");

        String expectedOrigin = challengeCtx.origin();
        String expectedRpId = challengeCtx.rpId();

        OriginContext currentOrigin = resolveOriginContext(request);
        if (Objects.nonNull(currentOrigin)) {
            Assert.isTrue(expectedOrigin.equals(currentOrigin.origin()), "请求来源不匹配");
        }

        byte[] attestationObject = decodeBase64Url(attestationObjectStr);
        byte[] clientDataJSON = decodeBase64Url(clientDataJSONStr);
        Set<String> transports = sanitizeTransports(req.getTransports());

        ServerProperty serverProperty = ServerProperty.builder()
                .origin(new Origin(expectedOrigin))
                .rpId(expectedRpId)
                .challenge(new DefaultChallenge(challengeCtx.challenge()))
                .build();

        RegistrationRequest registrationRequest = new RegistrationRequest(
                attestationObject,
                clientDataJSON,
                null,
                transports
        );
        RegistrationParameters registrationParameters = new RegistrationParameters(
                serverProperty,
                null,
                false,
                true
        );

        RegistrationData registrationData;
        try {
            registrationData = webAuthnManager.verify(registrationRequest, registrationParameters);
        } catch (Exception e) {
            log.warn("Passkey 注册校验失败: {}", e.getMessage());
            throw new IllegalArgumentException("通行密钥校验失败，请重试");
        }

        AttestationObject attestationObj = registrationData.getAttestationObject();
        if (Objects.isNull(attestationObj)) {
            throw new IllegalArgumentException("未能解析到有效的认证对象");
        }
        AuthenticatorData<?> authData = attestationObj.getAuthenticatorData();
        AttestedCredentialData attestedCredentialData = authData.getAttestedCredentialData();
        if (Objects.isNull(attestedCredentialData)) {
            throw new IllegalArgumentException("未能解析到有效的公钥凭证");
        }

        String credentialId = Base64.encodeUrlSafe(attestedCredentialData.getCredentialId());
        Optional<PasskeyCredential> existingOpt = PasskeyUtil.findByCredentialIdAndRpId(credentialId, expectedRpId);
        Assert.isTrue(existingOpt.isEmpty(), "该通行密钥已经绑定过了");

        byte[] attestedBytes = attestedCredentialDataConverter.convert(attestedCredentialData);
        long now = System.currentTimeMillis();

        String displayName = StrUtil.trim(req.getName());
        if (StrUtil.isBlank(displayName)) {
            displayName = buildDefaultDeviceName(request.getHeader("User-Agent"));
        }
        displayName = StrUtil.subPre(displayName, MAX_NAME_LENGTH);

        String aaguid = attestedCredentialData.getAaguid() == null
                ? null
                : attestedCredentialData.getAaguid().toString();

        PasskeyCredential credential = new PasskeyCredential()
                .setId(IdUtil.fastSimpleUUID())
                .setName(displayName)
                .setCredentialId(credentialId)
                .setRpId(expectedRpId)
                .setAaguid(aaguid)
                .setAttestedCredentialData(Base64.encode(attestedBytes))
                .setSignCount(authData.getSignCount())
                .setTransports(new ArrayList<>(transports))
                .setBackupEligible(authData.isFlagBE())
                .setBackupState(authData.isFlagBS())
                .setCreatedAt(now)
                .setLastUsedAt(0L);

        PasskeyUtil.add(credential);
        log.info("已绑定新的 Passkey: {} (rpId={})", displayName, expectedRpId);
        return PasskeyView.from(credential);
    }

    public Map<String, Object> createAuthenticationOptions(HttpServletRequest request) {
        if (LoginBootstrapUtil.isSetupRequired()) {
            throw new IllegalStateException("请先完成首次启动的账号设置");
        }
        AuthUtil.limitLoginAttempts(false);

        OriginContext ctx = requireOriginContext(request);
        String origin = ctx.origin();
        String rpId = ctx.rpId();

        List<PasskeyCredential> credentials = PasskeyUtil.listByRpId(rpId);
        Assert.notEmpty(credentials, "当前域名尚未绑定通行密钥");

        byte[] challengeBytes = RandomUtil.randomBytes(CHALLENGE_BYTES);
        String challengeB64 = Base64.encodeUrlSafe(challengeBytes);
        String challengeId = IdUtil.fastSimpleUUID();

        ChallengeContext challengeContext = new ChallengeContext(challengeBytes, origin, rpId);
        CacheUtils.put(AUTH_CHALLENGE_PREFIX + challengeId, challengeContext, CHALLENGE_TTL_MS);

        List<Map<String, Object>> allowCredentials = toCredentialDescriptors(credentials);

        Map<String, Object> publicKey = new LinkedHashMap<>();
        publicKey.put("challenge", challengeB64);
        publicKey.put("rpId", rpId);
        publicKey.put("timeout", TIMEOUT_MS);
        publicKey.put("userVerification", "preferred");
        publicKey.put("allowCredentials", allowCredentials);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("challengeId", challengeId);
        result.put("publicKey", publicKey);
        return result;
    }

    public String verifyAuthentication(PasskeyLoginVerifyDTO req, HttpServletRequest request) {
        if (LoginBootstrapUtil.isSetupRequired()) {
            throw new IllegalStateException("请先完成首次启动的账号设置");
        }
        AuthUtil.limitLoginAttempts(false);

        Assert.notNull(req, "登录参数不能为空");

        String challengeId = req.getChallengeId();
        String credentialId = req.getCredentialId();
        String authenticatorDataStr = req.getAuthenticatorData();
        String clientDataJSONStr = req.getClientDataJSON();
        String signatureStr = req.getSignature();
        String userHandleStr = req.getUserHandle();

        Assert.notBlank(challengeId, "challengeId 不能为空");
        Assert.notBlank(credentialId, "credentialId 不能为空");
        Assert.notBlank(authenticatorDataStr, "authenticatorData 不能为空");
        Assert.notBlank(clientDataJSONStr, "clientDataJSON 不能为空");
        Assert.notBlank(signatureStr, "signature 不能为空");

        String cacheKey = AUTH_CHALLENGE_PREFIX + challengeId;
        ChallengeContext challengeCtx = CacheUtils.get(cacheKey);
        CacheUtils.remove(cacheKey);
        if (Objects.isNull(challengeCtx)) {
            AuthUtil.limitLoginAttempts(true);
            throw new IllegalArgumentException("登录验证已过期，请重试");
        }

        String expectedOrigin = challengeCtx.origin();
        String expectedRpId = challengeCtx.rpId();

        OriginContext currentOrigin = resolveOriginContext(request);
        if (Objects.nonNull(currentOrigin) && !expectedOrigin.equals(currentOrigin.origin())) {
            AuthUtil.limitLoginAttempts(true);
            throw new IllegalArgumentException("请求来源不匹配");
        }

        Optional<PasskeyCredential> opt = PasskeyUtil.findByCredentialIdAndRpId(credentialId, expectedRpId);
        if (opt.isEmpty()) {
            AuthUtil.limitLoginAttempts(true);
            throw new IllegalArgumentException("未找到匹配的通行密钥");
        }
        PasskeyCredential saved = opt.get();

        try {
            byte[] credentialIdBytes = decodeBase64Url(credentialId);
            byte[] authenticatorDataBytes = decodeBase64Url(authenticatorDataStr);
            byte[] clientDataJSONBytes = decodeBase64Url(clientDataJSONStr);
            byte[] signatureBytes = decodeBase64Url(signatureStr);
            byte[] userHandleBytes = StrUtil.isNotBlank(userHandleStr)
                    ? decodeBase64Url(userHandleStr)
                    : null;

            byte[] savedAttestedBytes = Base64.decode(saved.getAttestedCredentialData());
            AttestedCredentialData attestedCredentialData = attestedCredentialDataConverter.convert(savedAttestedBytes);
            Set<AuthenticatorTransport> transportSet = toTransports(saved.getTransports());

            CredentialRecord credentialRecord = new CredentialRecordImpl(
                    null,
                    null,
                    saved.getBackupEligible(),
                    saved.getBackupState(),
                    saved.getSignCount(),
                    attestedCredentialData,
                    null,
                    null,
                    null,
                    transportSet
            );

            ServerProperty serverProperty = ServerProperty.builder()
                    .origin(new Origin(expectedOrigin))
                    .rpId(expectedRpId)
                    .challenge(new DefaultChallenge(challengeCtx.challenge()))
                    .build();

            AuthenticationRequest authenticationRequest = new AuthenticationRequest(
                    credentialIdBytes,
                    userHandleBytes,
                    authenticatorDataBytes,
                    clientDataJSONBytes,
                    null,
                    signatureBytes
            );
            AuthenticationParameters authenticationParameters = new AuthenticationParameters(
                    serverProperty,
                    credentialRecord,
                    List.of(credentialIdBytes),
                    false,
                    true
            );

            AuthenticationData authenticationData = webAuthnManager.verify(
                    authenticationRequest,
                    authenticationParameters
            );

            AuthenticatorData<?> authData = authenticationData.getAuthenticatorData();
            if (Objects.isNull(authData)) {
                throw new IllegalArgumentException("未能解析到有效的认证数据");
            }
            long newSignCount = authData.getSignCount();
            boolean newBackupState = authData.isFlagBS();
            PasskeyUtil.updateAfterLogin(saved.getCredentialId(), expectedRpId, newSignCount, newBackupState);
        } catch (Exception e) {
            AuthUtil.limitLoginAttempts(true);
            log.warn("Passkey 登录校验失败 ip={} reason={}", AuthUtil.getIp(), e.getMessage());
            throw new IllegalArgumentException("通行密钥验证失败，请重试");
        }

        String ip = AuthUtil.getIp();
        CacheUtils.remove("LimitLoginAttempts#" + ip);
        String token = AuthUtil.getToken();
        log.info("Passkey 登录成功 [{}] ip: {}", saved.getName(), ip);
        return token;
    }

    public void rename(String id, String name) {
        Assert.notBlank(id, "凭证 ID 不能为空");
        String trimmed = StrUtil.trim(name);
        Assert.notBlank(trimmed, "名称不能为空");
        trimmed = StrUtil.subPre(trimmed, MAX_NAME_LENGTH);

        boolean updated = PasskeyUtil.rename(id, trimmed);
        Assert.isTrue(updated, "未找到对应的通行密钥");
    }

    public void delete(String id) {
        Assert.notBlank(id, "凭证 ID 不能为空");
        boolean removed = PasskeyUtil.delete(id);
        Assert.isTrue(removed, "未找到对应的通行密钥");
    }

    @Nullable
    OriginContext resolveOriginContext(HttpServletRequest request) {
        try {
            return requireOriginContext(request);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    @NonNull
    OriginContext requireOriginContext(HttpServletRequest request) {
        String rawOrigin = request.getHeader("Origin");
        if (StrUtil.isBlank(rawOrigin)) {
            boolean trustProxy = isTrustedReverseProxy(request);
            String scheme = trustProxy
                    ? StrUtil.trim(StrUtil.subBefore(request.getHeader("X-Forwarded-Proto"), ',', false))
                    : "";
            if (StrUtil.isBlank(scheme)) {
                scheme = request.getScheme();
            }
            String host = trustProxy
                    ? StrUtil.trim(StrUtil.subBefore(request.getHeader("X-Forwarded-Host"), ',', false))
                    : "";
            if (StrUtil.isBlank(host)) {
                host = request.getHeader("Host");
            }
            if (StrUtil.isNotBlank(host)) {
                rawOrigin = StrUtil.format("{}://{}", scheme, host);
            }
        }

        if (StrUtil.isBlank(rawOrigin)) {
            throw new IllegalArgumentException("无法识别请求来源 Origin");
        }

        URI uri;
        try {
            uri = URI.create(rawOrigin.trim());
        } catch (Exception e) {
            throw new IllegalArgumentException("无效的请求来源 Origin");
        }

        String scheme = StrUtil.nullToEmpty(uri.getScheme()).toLowerCase(Locale.ROOT);
        String host = StrUtil.nullToEmpty(uri.getHost()).toLowerCase(Locale.ROOT);
        if (StrUtil.isBlank(host)) {
            throw new IllegalArgumentException("无效的请求来源主机名");
        }

        boolean isLocalhost = "localhost".equals(host) || host.endsWith(".localhost");
        boolean isHttps = "https".equals(scheme);
        boolean isHttpLocalhost = "http".equals(scheme) && isLocalhost;

        boolean invalidOrigin = (!isHttps && !isHttpLocalhost) || isIpAddress(host);
        if (invalidOrigin) {
            throw new IllegalArgumentException("Passkey 仅支持通过 HTTPS 域名或 localhost 访问，不支持纯 IP 或 HTTP");
        }

        int port = uri.getPort();
        String normalizedOrigin = StrUtil.format("{}://{}", scheme, host);
        boolean isDefaultPort = (isHttps && port == 443) || ("http".equals(scheme) && port == 80);
        if (port > 0 && !isDefaultPort) {
            normalizedOrigin = StrUtil.format("{}:{}", normalizedOrigin, port);
        }
        return new OriginContext(normalizedOrigin, host);
    }

    private static boolean isTrustedReverseProxy(HttpServletRequest request) {
        Config config = ConfigUtil.CONFIG;
        if (!Boolean.TRUE.equals(config.getReverseProxyTrustIpListEnabled())) {
            return false;
        }
        List<String> trustList = config.getReverseProxyTrustIpList();
        return CollUtil.isNotEmpty(trustList) && trustList.contains(request.getRemoteAddr());
    }

    private static boolean isIpAddress(String host) {
        String unwrapped = StrUtil.strip(host, "[", "]");
        return Validator.isIpv4(unwrapped) || Validator.isIpv6(unwrapped);
    }

    /**
     * 浏览器返回的 Base64URL 可能缺少填充，统一补齐后再解码。
     */
    private static byte[] decodeBase64Url(String value) {
        String normalized = value.trim().replace('-', '+').replace('_', '/');
        int remainder = normalized.length() % 4;
        if (remainder == 2) {
            normalized += "==";
        } else if (remainder == 3) {
            normalized += "=";
        }
        return Base64.decode(normalized);
    }

    private static Set<String> sanitizeTransports(List<String> transports) {
        Set<String> result = new LinkedHashSet<>();
        if (transports == null) {
            return result;
        }
        for (String transport : transports) {
            if (StrUtil.isBlank(transport)) {
                continue;
            }
            String value = transport.trim().toLowerCase(Locale.ROOT);
            if ("internal".equals(value) || "hybrid".equals(value) || "usb".equals(value)
                    || "nfc".equals(value) || "ble".equals(value) || "smart-card".equals(value)) {
                result.add(value);
            }
        }
        return result;
    }

    private static List<Map<String, Object>> toCredentialDescriptors(List<PasskeyCredential> credentials) {
        List<Map<String, Object>> descriptors = new ArrayList<>();
        for (PasskeyCredential item : credentials) {
            Map<String, Object> cred = new LinkedHashMap<>();
            cred.put("type", "public-key");
            cred.put("id", item.getCredentialId());
            List<String> transports = item.getTransports();
            if (CollUtil.isNotEmpty(transports)) {
                cred.put("transports", transports);
            }
            descriptors.add(cred);
        }
        return descriptors;
    }

    private static Set<AuthenticatorTransport> toTransports(List<String> transports) {
        if (CollUtil.isEmpty(transports)) {
            return Set.of();
        }
        Set<AuthenticatorTransport> set = new LinkedHashSet<>();
        for (String t : transports) {
            try {
                set.add(AuthenticatorTransport.create(t));
            } catch (Exception ignored) {
            }
        }
        return set;
    }

    /**
     * 按 User-Agent 生成默认设备名，兼容 Windows Hello、Android 密码管理器与桌面浏览器。
     */
    private static String buildDefaultDeviceName(String userAgent) {
        if (StrUtil.isBlank(userAgent)) {
            return "通行密钥";
        }
        String osName = detectOsName(userAgent);
        String clientName = detectClientName(userAgent);
        if (StrUtil.isAllNotBlank(osName, clientName)) {
            return StrUtil.format("{} · {}", osName, clientName);
        }
        if (StrUtil.isNotBlank(osName)) {
            return osName + " 通行密钥";
        }
        if (StrUtil.isNotBlank(clientName)) {
            return clientName + " 通行密钥";
        }
        return "通行密钥";
    }

    private static String detectOsName(String userAgent) {
        String ua = userAgent.toLowerCase(Locale.ROOT);
        if (ua.contains("harmonyos") || ua.contains("openharmony")) {
            return "HarmonyOS";
        }
        if (ua.contains("android")) {
            return "Android";
        }
        if (ua.contains("iphone") || ua.contains("ipad") || ua.contains("ipod")) {
            return "iOS";
        }
        if (ua.contains("windows")) {
            return "Windows";
        }
        if (ua.contains("mac os x") || ua.contains("macintosh")) {
            return "macOS";
        }
        if (ua.contains("linux")) {
            return "Linux";
        }
        UserAgent uaInfo = UserAgentUtil.parse(userAgent);
        if (Objects.nonNull(uaInfo)) {
            OS os = uaInfo.getOs();
            if (Objects.nonNull(os) && !os.isUnknown()) {
                return os.getName();
            }
        }
        return "";
    }

    private static String detectClientName(String userAgent) {
        String ua = userAgent.toLowerCase(Locale.ROOT);
        if (ua.contains("samsungbrowser")) {
            return "Samsung Internet";
        }
        if (ua.contains("miuibrowser")) {
            return "小米浏览器";
        }
        if (ua.contains("huaweibrowser")) {
            return "华为浏览器";
        }
        if (ua.contains("heytapbrowser")) {
            return "OPPO 浏览器";
        }
        if (ua.contains("vivobrowser")) {
            return "vivo 浏览器";
        }
        if (ua.contains("quark")) {
            return "夸克";
        }
        if (ua.contains("ucbrowser") || ua.contains(" ucwv")) {
            return "UC 浏览器";
        }
        if (ua.contains("edg/") || ua.contains("edga/") || ua.contains("edgios/")) {
            return "Edge";
        }
        if (ua.contains("firefox/") || ua.contains("fxios/")) {
            return "Firefox";
        }
        if (ua.contains("chrome/") || ua.contains("crios/")) {
            return "Chrome";
        }
        if (ua.contains("safari/")) {
            return "Safari";
        }
        UserAgent uaInfo = UserAgentUtil.parse(userAgent);
        if (Objects.nonNull(uaInfo)) {
            Browser browser = uaInfo.getBrowser();
            if (Objects.nonNull(browser) && !browser.isUnknown()) {
                return browser.getName();
            }
        }
        return "";
    }

    record OriginContext(String origin, String rpId) {
    }

    record ChallengeContext(byte[] challenge, String origin, String rpId) {
    }
}