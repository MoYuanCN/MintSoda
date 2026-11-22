package mint.soda.commons;

import cn.hutool.core.date.DateUtil;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Date;

/**
 * 放送日期计算。
 * <p>
 * 番剧采用 30 小时制：次日 00:00-06:00 仍算作前一天；时区固定为东八区，
 * 避免服务器时区不同导致「今天更新」与星期分组错位。
 */
public class AiringUtils {

    public static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private static final int DAY_OFFSET_HOURS = 6;

    /**
     * 当前的放送日，0-6 点归入前一天。
     *
     * @return 放送日
     */
    public static LocalDate today() {
        return LocalDateTime.now(ZONE).minusHours(DAY_OFFSET_HOURS).toLocalDate();
    }

    /**
     * 当前放送日对应的星期，0 表示周日。
     *
     * @return 星期序号
     */
    public static int todayWeek() {
        return weekOf(today());
    }

    /**
     * 订阅日期的星期，0 表示周日。
     *
     * @param date 订阅日期
     * @return 星期序号，日期为空时返回 -1
     */
    public static int weekOf(Date date) {
        LocalDate day = airingDate(date);
        return day == null ? -1 : weekOf(day);
    }

    /**
     * 订阅日期对应的放送日。订阅只保存到天，因此按保存时的日期文本还原，避免时区换算到相邻日期。
     *
     * @param date 订阅日期
     * @return 放送日
     */
    public static LocalDate airingDate(Date date) {
        if (date == null) {
            return null;
        }
        return LocalDate.parse(DateUtil.formatDate(date));
    }

    /**
     * 星期序号，0 表示周日。
     *
     * @param date 日期
     * @return 星期序号
     */
    public static int weekOf(LocalDate date) {
        return date.getDayOfWeek().getValue() % 7;
    }
}
