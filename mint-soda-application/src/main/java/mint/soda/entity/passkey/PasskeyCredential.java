package mint.soda.entity.passkey;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.experimental.Accessors;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

@Data
@Accessors(chain = true)
@Schema(description = "Passkey 通行密钥凭证")
public class PasskeyCredential implements Serializable {

    @Schema(description = "本地唯一标识")
    private String id;

    @Schema(description = "备注名")
    private String name;

    @Schema(description = "Credential ID (Base64URL)")
    private String credentialId;

    @Schema(description = "绑定的 RP ID")
    private String rpId;

    @Schema(description = "认证器 AAGUID")
    private String aaguid;

    @Schema(description = "AttestedCredentialData (Base64)")
    private String attestedCredentialData;

    @Schema(description = "签名计数器")
    private long signCount;

    @Schema(description = "传输方式")
    private List<String> transports = new ArrayList<>();

    @Schema(description = "是否支持同步备份")
    private Boolean backupEligible;

    @Schema(description = "当前是否已同步备份")
    private Boolean backupState;

    @Schema(description = "创建时间戳")
    private Long createdAt;

    @Schema(description = "最后使用时间戳")
    private Long lastUsedAt;
}
