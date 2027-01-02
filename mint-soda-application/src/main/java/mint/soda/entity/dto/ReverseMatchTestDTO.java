package mint.soda.entity.dto;

import mint.soda.entity.ReverseMatchRule;
import lombok.Data;
import lombok.experimental.Accessors;

import java.util.List;

@Data
@Accessors(chain = true)
public class ReverseMatchTestDTO {
    private List<String> titles;
    private List<ReverseMatchRule> rules;
    private boolean includeGlobal;
}
