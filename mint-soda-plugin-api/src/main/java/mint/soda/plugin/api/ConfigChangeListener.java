package mint.soda.plugin.api;

import java.util.Map;

/**
 * 宿主配置分块变更监听。
 * <p>
 * 仅在用户保存配置分块后异步触发，载荷已脱敏；插件不能通过该回调修改宿主配置。
 */
@FunctionalInterface
public interface ConfigChangeListener {

    /**
     * 监听标识，用于日志与诊断。
     */
    default String id() {
        return getClass().getName();
    }

    /**
     * 配置分块保存完成后调用。
     *
     * @param section 分块标识，如 {@code appearance}、{@code security}
     * @param config  脱敏后的分块快照
     */
    void onChange(String section, Map<String, Object> config);
}
