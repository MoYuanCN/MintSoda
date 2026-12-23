package mint.soda.entity.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.experimental.Accessors;

import java.io.Serializable;

@Data
@Accessors(chain = true)
@Schema(description = "Passkey 删除请求")
public class PasskeyDeleteDTO implements Serializable {

    @Schema(description = "凭证 ID")
    private String id;
}
