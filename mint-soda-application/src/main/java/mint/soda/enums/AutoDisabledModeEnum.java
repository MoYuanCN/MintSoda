package mint.soda.enums;

/**
 * 自动禁用订阅的触发条件。
 */
public enum AutoDisabledModeEnum {
    /**
     * 主 RSS 完结即禁用
     */
    MAIN,
    /**
     * 任意一条 RSS 完结即禁用
     */
    ANY,
    /**
     * 全部 RSS 均已完结再禁用
     */
    ALL
}
