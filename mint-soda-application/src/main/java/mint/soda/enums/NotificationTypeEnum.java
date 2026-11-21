package mint.soda.enums;

import lombok.AllArgsConstructor;

@AllArgsConstructor
public enum NotificationTypeEnum {
    EMBY_REFRESH,
    TELEGRAM,
    CUSTOM_REQUEST,
    /** 由插件提供的通知渠道 */
    PLUGIN
}
