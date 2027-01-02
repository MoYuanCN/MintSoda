package mint.soda.entity.dto;

import mint.soda.entity.ReverseMatchRule;
import lombok.Data;
import lombok.experimental.Accessors;

import java.util.List;
import java.util.Set;

@Data
@Accessors(chain = true)
public class ReverseMatchTestDTO {
    private List<String> titles;
    private List<ReverseMatchRule> rules;
    private boolean includeGlobal;
    private Set<String> disabledReverseMatchSubgroups;
}
