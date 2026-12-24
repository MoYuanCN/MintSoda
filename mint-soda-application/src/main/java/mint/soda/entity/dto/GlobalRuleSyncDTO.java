package mint.soda.entity.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.experimental.Accessors;

import java.io.Serializable;

@Data
@Accessors(chain = true)
@Schema(description = "同步全局规则到所有订阅")
public class GlobalRuleSyncDTO implements Serializable {
    @Schema(description = "同步全局排除")
    private Boolean exclude;

    @Schema(description = "同步全局匹配")
    private Boolean match;

    @Schema(description = "同步全局反匹配")
    private Boolean reverseMatch;

    @Schema(description = "同步方式 REFERENCE 引用 / IMPORT 导入，默认 IMPORT")
    private String mode;
}
