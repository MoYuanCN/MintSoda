package mint.soda.comparator;

import mint.soda.commons.AiringUtils;
import mint.soda.entity.Ani;

/**
 * 按更新星期排序，从当前放送日开始向后排列（0-6 点算作前一天）。
 */
public class AniUpdateWeekComparator implements AniComparator {
    @Override
    public int compare(Ani o1, Ani o2) {
        return Integer.compare(weekOffset(o1), weekOffset(o2));
    }

    private int weekOffset(Ani ani) {
        int week = AiringUtils.weekOf(ani.getReleaseDate());
        if (week < 0) {
            return Integer.MAX_VALUE;
        }
        return (week - AiringUtils.todayWeek() + 7) % 7;
    }
}
