package mint.soda.entity.passkey;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.experimental.Accessors;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

@Data
@Accessors(chain = true)
@Schema(description = "Passkey 前端展示项")
public class PasskeyView implements Serializable {

    @Schema(description = "本地唯一标识")
    private String id;

    @Schema(description = "备注名")
    private String name;

    @Schema(description = "绑定的 RP ID")
    private String rpId;

    @Schema(description = "认证器 AAGUID")
    private String aaguid;

    @Schema(description = "传输方式")
    private List<String> transports;

    @Schema(description = "是否已同步备份")
    private Boolean backupState;

    @Schema(description = "创建时间戳")
    private Long createdAt;

    @Schema(description = "最后使用时间戳")
    private Long lastUsedAt;

    public static PasskeyView from(PasskeyCredential credential) {
        List<String> transports = credential.getTransports();
        return new PasskeyView()
                .setId(credential.getId())
                .setName(credential.getName())
                .setRpId(credential.getRpId())
                .setAaguid(credential.getAaguid())
                .setTransports(Objects.isNull(transports) ? List.of() : new ArrayList<>(transports))
                .setBackupState(Boolean.TRUE.equals(credential.getBackupState()))
                .setCreatedAt(credential.getCreatedAt())
                .setLastUsedAt(credential.getLastUsedAt());
    }
}
