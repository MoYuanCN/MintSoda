package mint.soda.entity.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.experimental.Accessors;

import java.io.Serializable;

@Data
@Accessors(chain = true)
@Schema(description = "Passkey 重命名请求")
public class PasskeyRenameDTO implements Serializable {

    @Schema(description = "凭证 ID")
    private String id;

    @Schema(description = "新名称")
    private String name;
}
