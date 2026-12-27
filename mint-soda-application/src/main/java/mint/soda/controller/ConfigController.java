package mint.soda.controller;

import mint.soda.annotation.Auth;
import mint.soda.config.ConfigSections;
import mint.soda.entity.Config;
import mint.soda.entity.Global;
import mint.soda.entity.ProxyTest;
import mint.soda.entity.web.ContentType;
import mint.soda.entity.web.Result;
import mint.soda.service.ConfigService;
import mint.soda.util.other.ConfigUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.core.util.ObjectUtil;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

@Slf4j
@RestController
public class ConfigController extends BaseController {

    @Resource
    private ConfigService configService;

    @Auth
    @Operation(summary = "获取设置")
    @PostMapping("/config")
    public Result<Config> config() {
        Config config = configService.config();
        return Result.success(config);
    }

    /** Public, non-sensitive appearance settings used to render the login screen. */
    @Operation(summary = "获取公开的外观设置")
    @PostMapping("/publicSettings")
    public Result<java.util.Map<String, Object>> publicSettings() {
        Config config = ConfigUtil.CONFIG;
        java.util.Map<String, Object> settings = new java.util.LinkedHashMap<>();
        settings.put("appBackgroundImage", StrUtil.nullToEmpty(config.getAppBackgroundImage()));
        settings.put("loginBackgroundImage", StrUtil.nullToEmpty(config.getLoginBackgroundImage()));
        settings.put("appBackgroundImageDark", StrUtil.nullToEmpty(config.getAppBackgroundImageDark()));
        settings.put("loginBackgroundImageDark", StrUtil.nullToEmpty(config.getLoginBackgroundImageDark()));
        settings.put("backgroundBlur", ObjectUtil.defaultIfNull(config.getBackgroundBlur(), 10));
        settings.put("backgroundOpacity", ObjectUtil.defaultIfNull(config.getBackgroundOpacity(), 100));
        settings.put("loginLogoImage", StrUtil.nullToEmpty(config.getLoginLogoImage()));
        settings.put("appLogoImage", StrUtil.nullToEmpty(config.getAppLogoImage()));
        settings.put("cardOpacity", ObjectUtil.defaultIfNull(config.getCardOpacity(), 80));
        settings.put("cardBlur", ObjectUtil.defaultIfNull(config.getCardBlur(), 14));
        settings.put("appCornerRadius", ObjectUtil.defaultIfNull(config.getAppCornerRadius(), 12));
        settings.put("appFontFamily", StrUtil.nullToEmpty(config.getAppFontFamily()));
        settings.put("appFontBuiltin", StrUtil.nullToEmpty(config.getAppFontBuiltin()));
        settings.put("appFontFile", StrUtil.nullToEmpty(config.getAppFontFile()));
        settings.put("appFontSize", ObjectUtil.defaultIfNull(config.getAppFontSize(), 14));
        settings.put("appTextColor", StrUtil.nullToEmpty(config.getAppTextColor()));
        settings.put("appFontBold", ObjectUtil.defaultIfNull(config.getAppFontBold(), false));
        return Result.success(settings);
    }

    @Auth
    @Operation(summary = "开发者网络自检")
    @PostMapping("/devNetworkCheck")
    public Result<java.util.Map<String, Object>> devNetworkCheck() {
        java.util.Map<String, Object> result = new java.util.LinkedHashMap<>();
        try {
            long start = System.currentTimeMillis();
            int status = mint.soda.util.basic.HttpReq.get("https://bgm.tv/")
                    .timeout(8000)
                    .execute()
                    .getStatus();
            long cost = System.currentTimeMillis() - start;
            result.put("ok", status >= 200 && status < 400);
            result.put("message", StrUtil.format("bgm.tv 返回 {}，耗时 {}ms", status, cost));
        } catch (Exception e) {
            // 只回显异常原因，不返回请求头或完整响应，避免泄露凭据。
            result.put("ok", false);
            result.put("message", "请求失败: " + e.getMessage());
        }
        return Result.success(result);
    }

    @Auth
    @Operation(summary = "获取配置分块清单")
    @PostMapping("/config/sections")
    public Result<java.util.List<ConfigSections.SectionInfo>> configSections() {
        return Result.success(ConfigSections.infos());
    }

    @Auth
    @Operation(summary = "获取指定配置分块")
    @PostMapping("/config/section")
    public Result<java.util.Map<String, Object>> configSection(@RequestParam("section") String section) {
        return Result.success(configService.configSection(section));
    }

    @Auth
    @Operation(summary = "修改指定配置分块")
    @PostMapping("/setConfig/section")
    public Result<java.util.Map<String, Object>> setConfigSection(@RequestParam("section") String section,
                                                                 @RequestBody Config patch) {
        return Result.success(configService.setConfigSection(section, patch)).setMessage("修改成功");
    }

    @Auth
    @Operation(summary = "修改设置")
    @PostMapping("/setConfig")
    public Result<Void> setConfig(@RequestBody Config newConfig) {
        configService.setConfig(newConfig);
        return Result.success("修改成功");
    }

    @Auth
    @Operation(summary = "清理缓存")
    @PostMapping("/clearCache")
    public Result<Void> clearCache() {
        String formatSize = configService.clearCache();
        return Result.success("清理完成, 共清理 {}", formatSize);
    }

    @Auth
    @Operation(summary = "代理测试")
    @PostMapping("/testProxy")
    public Result<ProxyTest> testProxy(@RequestParam("url") String url, @RequestBody Config config) {
        return Result.success(configService.testProxy(url, config));
    }

    @Auth
    @Operation(summary = "下载器测试")
    @PostMapping("/downloadLoginTest")
    public Result<Void> downloadLoginTest(@RequestBody Config config) {
        Boolean login = configService.downloadLoginTest(config);
        if (login) {
            return Result.success("登录成功");
        }
        return Result.error("登录失败");
    }

    private static final String INSTANCE_ID = java.util.UUID.randomUUID().toString();

    @Operation(summary = "存活测试")
    @RequestMapping("/ping")
    public Result<String> ping() {
        return Result.success(INSTANCE_ID);
    }

    @Operation(summary = "自定义JS")
    @GetMapping("/custom.js")
    public void customJs() {
        HttpServletResponse response = Global.RESPONSE.get();
        setCacheControl(response, 0);

        String customJs = ConfigUtil.CONFIG.getCustomJs();
        customJs = StrUtil.blankToDefault(customJs, "// empty js");

        write(200, ContentType.JAVASCRIPT, customJs);
    }

    @Operation(summary = "自定义CSS")
    @GetMapping("/custom.css")
    public void customCss() {
        HttpServletResponse response = Global.RESPONSE.get();
        setCacheControl(response, 0);

        String customCss = ConfigUtil.CONFIG.getCustomCss();
        customCss = StrUtil.blankToDefault(customCss, "/* empty css */");

        write(200, ContentType.TEXT_CSS, customCss);
    }
}
