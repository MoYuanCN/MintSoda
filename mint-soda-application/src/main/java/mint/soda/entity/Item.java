package mint.soda.entity;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.experimental.Accessors;
import org.jspecify.annotations.Nullable;

import java.io.Serializable;
import java.util.Date;
import java.util.List;

/**
 * 资源项
 */
@Data
@Accessors(chain = true)
@Schema(description = "资源项")
public class Item implements Serializable {
    /**
     * 标题
     */
    @Schema(description = "标题")
    private String title;

    /**
     * 重命名
     */
    @Schema(description = "重命名")
    private String reName;

    /**
     * 种子
     */
    @Schema(description = "种子")
    private String torrent;

    /**
     * infoHash
     */
    @Schema(description = "infoHash")
    private String infoHash;

    /** 下载器确认的任务哈希，RSS 的种子标识可能只是文件名或链接摘要。 */
    @Schema(hidden = true)
    private transient String downloadHash;

    /**
     * 集数
     */
    @Schema(description = "集数")
    private Double episode;

    /**
     * 合集条目的结束集数，单集条目为空
     */
    @Schema(description = "结束集数")
    private Double episodeEnd;

    /**
     * 大小
     */
    @Schema(description = "大小")
    private String formatSize;

    /**
     * 大小
     */
    @Schema(description = "大小")
    private Long length;

    /**
     * 已下载
     */
    @Schema(description = "已下载")
    private Boolean hasDownloaded;

    /**
     * 种子位置
     */
    @Schema(defaultValue = "种子位置")
    private String torrentPath;

    /**
     * 主 rss
     */
    @Schema(description = "主 rss")
    private Boolean master;

    /**
     * 字幕组
     */
    @Schema(description = "字幕组")
    private String subgroup;

    @Schema(description = "反匹配命中的全部字幕组，按本地、全局规则顺序去重")
    private List<String> reverseMatchSubgroups;

    /** RSS 单集修正版，下载判重时不得把普通版当成同一份文件。 */
    @Schema(hidden = true)
    private transient boolean revisionV2;

    /**
     * 发布该条目的 RSS 地址集合（主 RSS 与备用 RSS），仅用于按 RSS 判断完结。
     * 接口序列化走 Gson，transient 字段不会出现在预览结果中。
     */
    @Schema(hidden = true)
    private transient List<String> rssSources;

    /**
     * 发布时间
     */
    @Nullable
    @Schema(description = "发布时间")
    private Date pubDate;
}
