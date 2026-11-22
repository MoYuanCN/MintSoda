package mint.soda.entity;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

import java.io.Serializable;
import java.util.List;

@Data
@Accessors(chain = true)
public class ListAni implements Serializable {

    private List<String> releaseDateList;

    private List<WeekAni> weekList;

    private Integer total;

    /**
     * 当前放送日对应的星期标签（30 小时制，东八区）
     */
    private String todayWeekLabel;

    /**
     * 当前放送日的星期序号，0 表示周日
     */
    private Integer todayWeek;

    @Data
    @Accessors(chain = true)
    @AllArgsConstructor
    @NoArgsConstructor
    public static class WeekAni implements Serializable {
        private String weekLabel;
        private List<Ani> items;
    }
}
