package mint.soda.entity.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.experimental.Accessors;

import java.io.Serializable;

@Data
@Accessors(chain = true)
@Schema(description = "Passkey 登录校验请求")
public class PasskeyLoginVerifyDTO implements Serializable {

    @Schema(description = "登录会话 ID")
    private String challengeId;

    @Schema(description = "Credential ID (Base64URL)")
    private String credentialId;

    @Schema(description = "authenticatorData (Base64URL)")
    private String authenticatorData;

    @Schema(description = "clientDataJSON (Base64URL)")
    private String clientDataJSON;

    @Schema(description = "signature (Base64URL)")
    private String signature;

    @Schema(description = "userHandle (Base64URL)")
    private String userHandle;
}
