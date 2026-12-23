package mint.soda.entity.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.experimental.Accessors;

import java.io.Serializable;
import java.util.List;

@Data
@Accessors(chain = true)
@Schema(description = "Passkey 注册校验请求")
public class PasskeyRegisterVerifyDTO implements Serializable {

    @Schema(description = "注册会话 ID")
    private String challengeId;

    @Schema(description = "自定义名称")
    private String name;

    @Schema(description = "attestationObject (Base64URL)")
    private String attestationObject;

    @Schema(description = "clientDataJSON (Base64URL)")
    private String clientDataJSON;

    @Schema(description = "认证器传输方式")
    private List<String> transports;
}
