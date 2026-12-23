package mint.soda.service;

import mint.soda.commons.GsonStatic;
import mint.soda.commons.MavenUtils;
import mint.soda.entity.EmbyViews;
import mint.soda.entity.NotificationConfig;
import mint.soda.util.basic.HttpReq;
import cn.hutool.core.lang.Assert;
import cn.hutool.core.util.StrUtil;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.Objects;

@Slf4j
@Service
public class EmbyRefreshService {
    /**
     * 扫描媒体库
     */
    public void refresh(NotificationConfig notificationConfig) {
        List<String> viewIds = notificationConfig.getEmbyRefreshViewIds();
        List<EmbyViews> views = getViews(notificationConfig);

        boolean jellyfin = false;
        try {
            jellyfin = isJellyfin(notificationConfig);
        } catch (Exception e) {
            log.debug("无法判断媒体服务器类型，按 Emby 处理: {}", e.getMessage());
        }
        final boolean isJellyfin = jellyfin;

        List<String> newViewIds = views
                .stream()
                .filter(view -> viewIds.contains(view.getId()))
                .peek(view -> refresh(view, notificationConfig, isJellyfin))
                .map(EmbyViews::getId)
                .toList();

        notificationConfig.setEmbyRefreshViewIds(newViewIds);
    }

    /**
     * 扫描媒体库
     *
     * @param embyViews 媒体库
     */
    public void refresh(EmbyViews embyViews, NotificationConfig notificationConfig, Boolean isJellyfin) {
        String embyHost = notificationConfig.getEmbyHost();
        Assert.notBlank(embyHost, "embyHost 为空");

        String id = embyViews.getId();
        String s = "Recursive=true&ImageRefreshMode=Default&MetadataRefreshMode=Default&ReplaceAllImages=false&ReplaceAllMetadata=false";

        // Emby 的刷新接口带 /emby 前缀，Jellyfin 使用 /Items 路径。
        String url = embyHost + "/emby/Items/" + id + "/Refresh?" + s;
        if (Boolean.TRUE.equals(isJellyfin)) {
            url = embyHost + "/Items/" + id + "/Refresh?" + s;
        }

        HttpReq.post(url)
                .headerMap(toHeaderMap(notificationConfig), true)
                .then(res -> {
                    if (res.isOk()) {
                        log.info("正在扫描媒体库 id: {} name: {}", embyViews.getId(), embyViews.getName());
                    } else {
                        int status = res.getStatus();
                        log.error("扫描媒体库出错 id: {} name: {} status: {}", embyViews.getId(), embyViews.getName(), status);
                    }
                });
    }

    /**
     * 获取媒体库列表
     *
     * @return 媒体库列表
     */
    public List<EmbyViews> getViews(NotificationConfig notificationConfig) {
        String embyHost = notificationConfig.getEmbyHost();
        Assert.notBlank(embyHost, "embyHost 为空");

        JsonArray items = HttpReq.get(embyHost + "/Library/MediaFolders")
                .headerMap(toHeaderMap(notificationConfig), true)
                .thenFunction(res -> {
                    HttpReq.assertStatus(res);
                    JsonObject body = GsonStatic.fromJson(res.body(), JsonObject.class);
                    return body.get("Items").getAsJsonArray();
                });
        return GsonStatic.fromJsonList(items, EmbyViews.class);
    }

    /**
     * 查询公开的系统信息，根据产品名称判断服务端是否为 Jellyfin。
     */
    public Boolean isJellyfin(NotificationConfig notificationConfig) {
        String embyHost = notificationConfig.getEmbyHost();
        Assert.notBlank(embyHost, "embyHost 为空");

        JsonObject jsonObject = HttpReq.get(embyHost + "/System/Info/Public")
                .headerMap(toHeaderMap(notificationConfig), true)
                .thenFunction(res -> {
                    HttpReq.assertStatus(res);
                    return GsonStatic.fromJson(res.body(), JsonObject.class);
                });

        JsonElement productName = jsonObject.get("ProductName");
        // 产品名称缺失或为 JSON null 时，请求沿用 Emby 路径。
        if (Objects.isNull(productName) || productName.isJsonNull()) {
            return false;
        }
        return "Jellyfin Server".equals(productName.getAsString());
    }

    /**
     * 构造 MediaBrowser 认证头。
     */
    private Map<String, String> toHeaderMap(NotificationConfig notificationConfig) {
        String embyApiKey = notificationConfig.getEmbyApiKey();
        Assert.notBlank(embyApiKey, "embyApiKey 为空");

        String header = StrUtil.format("MediaBrowser Token=\"{}\", Client=\"MintSoda\", Version=\"{}\"",
                embyApiKey, MavenUtils.getVersion());
        return Map.of("Authorization", header);
    }
}
