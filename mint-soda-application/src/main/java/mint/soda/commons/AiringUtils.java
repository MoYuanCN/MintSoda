package mint.soda.commons;

import java.time.Instant;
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
    private static final long TODAY_CACHE_MS = 30_000L;

    private static volatile LocalDate cachedToday;
    private static volatile long cachedTodayAt;

    /**
     * 当前的放送日，0-6 点归入前一天。
     * <p>
     * 排序与列表接口会频繁读取当天放送日，短暂缓存结果，减少每次调用创建时钟对象的开销。
     *
     * @return 放送日
     */
    public static LocalDate today() {
        long now = System.currentTimeMillis();
        LocalDate today = cachedToday;
        if (today == null || now < cachedTodayAt || now - cachedTodayAt >= TODAY_CACHE_MS) {
            today = LocalDateTime.now(ZONE).minusHours(DAY_OFFSET_HOURS).toLocalDate();
            cachedToday = today;
            cachedTodayAt = now;
        }
        return today;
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
        return Instant.ofEpochMilli(date.getTime()).atZone(ZoneId.systemDefault()).toLocalDate();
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
