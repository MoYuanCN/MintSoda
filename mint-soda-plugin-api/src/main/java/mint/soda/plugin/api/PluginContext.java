package mint.soda.plugin.api;

import java.io.File;
import java.util.List;
import java.util.Map;

/**
 * 宿主提供给插件的上下文。
 * <p>
 * 只暴露稳定的、与内部实现解耦的能力；插件不得依赖宿主内部类。
 */
public interface PluginContext {

    PluginDescriptor descriptor();

    /**
     * 插件私有数据目录，已创建。
     * <p>
     * 目录在插件升级与重装时保留；卸载时随插件目录一起删除。
     * 需要 {@code DATA_READ} 或 {@code DATA_WRITE} 之一。直接使用该目录时请注意自行做路径校验，
     * 更推荐使用下面的按路径读写方法，它们会把路径限制在数据目录内。
     */
    File dataDir();

    /**
     * 列出数据目录下的文件，返回相对路径。
     *
     * @param dir 子目录，留空表示根目录
     * @return 相对路径列表
     */
    List<String> listDataFiles(String dir);

    /**
     * 读取数据目录下的文本文件。需要 {@code DATA_READ}。
     *
     * @param path 相对路径
     * @return 文件内容，不存在时返回空串
     */
    String readDataFile(String path);

    /**
     * 写入数据目录下的文本文件，自动创建父目录。需要 {@code DATA_WRITE}。
     *
     * @param path    相对路径
     * @param content 内容
     */
    void writeDataFile(String path, String content);

    /**
     * 删除数据目录下的文件。需要 {@code DATA_WRITE}。
     *
     * @param path 相对路径
     * @return 是否删除了文件
     */
    boolean deleteDataFile(String path);

    /**
     * 宿主张版本
     */
    String appVersion();

    /**
     * 读写插件自身配置（JSON 字符串），由宿主保存到插件数据目录。
     */
    String getConfig();

    void saveConfig(String json);

    /**
     * 记录日志，会带上插件标识
     */
    void log(String message);

    /**
     * 记录警告日志；默认按普通日志输出，便于旧宿主保持兼容
     */
    default void logWarn(String message) {
        log(message);
    }

    /**
     * 记录错误日志；默认按普通日志输出，便于旧宿主保持兼容
     */
    default void logError(String message) {
        log(message);
    }

    /**
     * 记录调试日志；默认按普通日志输出，便于旧宿主保持兼容
     */
    default void logDebug(String message) {
        log(message);
    }

    /**
     * 以当前启用状态查询能力
     */
    boolean enabled();

    /**
     * 用户是否授予了该权限；未授予时注册对应扩展点会被拒绝。
     */
    boolean hasPermission(PluginPermission permission);

    /**
     * 注册通知渠道
     */
    void registerNotificationChannel(NotificationChannel channel);

    /**
     * 注册订阅过滤器
     */
    void registerItemFilter(ItemFilter filter);

    /**
     * 注册订阅生命周期监听
     */
    void registerSubscriptionListener(SubscriptionListener listener);

    /**
     * 注册后台周期任务
     */
    void registerScheduledTask(ScheduledPluginTask task);

    /**
     * 注册设置页展示项
     */
    void registerSettingsSection(SettingsSection section);

    /**
     * 注册模板变量提供方，可为通知、重命名与下载路径模板追加占位符
     */
    void registerTemplateVariableProvider(TemplateVariableProvider provider);

    /**
     * 注册下载拦截器，可在种子提交给下载器之前调整或取消任务
     */
    void registerDownloadInterceptor(DownloadInterceptor interceptor);

    /**
     * 注册下载生命周期监听，可观察提交成功、完成与失败；不能修改任务。
     * <p>
     * 默认实现为空，保证只实现旧版接口的宿主不会因新增方法而编译失败。
     */
    default void registerDownloadListener(DownloadListener listener) {
    }

    /**
     * 注册插件自身的 HTTP 接口，路径挂载在 {@code /api/plugin/api/{pluginId}/} 下
     */
    void registerEndpoint(PluginEndpoint endpoint);

    /**
     * 注册在主程序界面展示的页面。需要 {@code CUSTOM_PAGE}。
     * <p>
     * 页面只包含白名单区块，宿主不会渲染插件提供的 HTML 或脚本；
     * 动态数据通过区块的 {@code source} 调用插件自己的接口。
     * <p>
     * 默认实现为空，保证只实现旧版接口的宿主不会因新增方法而编译失败。
     */
    default void registerPage(PluginPage page) {
    }

    /**
     * 注册条目改写器，可在过滤之后调整标题或字幕组。需要 {@code ITEM_TRANSFORM}。
     * <p>
     * 默认实现为空，保证只实现旧版接口的宿主不会因新增方法而编译失败。
     */
    default void registerItemTransformer(ItemTransformer transformer) {
    }

    List<NotificationChannel> notificationChannels();

    /**
     * 发布一条消息给订阅同一主题的其他插件。需要 {@code PLUGIN_MESSAGE_SEND}。
     * <p>
     * 发布是异步的：消息进入宿主队列后立即返回，接收方异常或过慢不会影响发送方。
     * 只有已启用且订阅该主题的插件会收到。
     *
     * @param topic   主题，仅允许小写字母、数字、点、下划线与连字符
     * @param payload 载荷文本，最长 64KB
     */
    default void publish(String topic, String payload) {
    }

    /**
     * 向订阅该主题的其他插件发起请求并等待应答。需要 {@code PLUGIN_MESSAGE_SEND}。
     * <p>
     * 请求只会送达通过 {@link #serve} 声明了应答处理器的插件；每个插件最多一条应答，
     * 结果按插件标识排序，超时后返回已收到的部分。
     *
     * @param topic   主题
     * @param payload 载荷文本
     * @return 各插件的应答
     */
    default List<PluginReply> request(String topic, String payload) {
        return List.of();
    }

    /**
     * 订阅一个主题，接收其他插件发布的消息。需要 {@code PLUGIN_MESSAGE_RECEIVE}。
     * <p>
     * 重复订阅同一主题时以最后一次为准；停用插件后订阅自动失效。
     *
     * @param topic    主题
     * @param listener 接收回调
     */
    default void subscribe(String topic, PluginMessageListener listener) {
    }

    /**
     * 为请求式消息登记应答处理器。需要 {@code PLUGIN_MESSAGE_RECEIVE}。
     * <p>
     * 与 {@link #subscribe} 相互独立：订阅只接收单向下发，应答处理器只响应请求。
     * 同一主题重复登记时以最后一次为准。
     *
     * @param topic   主题
     * @param handler 应答处理器
     */
    default void serve(String topic, PluginMessageHandler handler) {
    }

    /**
     * 取消订阅一个主题；未订阅时忽略。需要 {@code PLUGIN_MESSAGE_RECEIVE}。
     *
     * @param topic 主题
     */
    default void unsubscribe(String topic) {
    }

    /**
     * 列出其他插件，用于发现可联动的对象。需要 {@code PLUGIN_DISCOVERY}。
     *
     * @return 插件概要，按标识排序
     */
    default List<PluginSummary> plugins() {
        return List.of();
    }

    /**
     * 查询某个插件是否已启用。需要 {@code PLUGIN_DISCOVERY}。
     *
     * @param pluginId 插件标识
     * @return 是否启用，不存在时为 {@code false}
     */
    default boolean isPluginEnabled(String pluginId) {
        return false;
    }

    /**
     * 读取指定宿主配置分块的只读快照。需要 {@code CONFIG_READ}。
     * <p>
     * 密码、令牌与会话密钥一律清空；快照不会影响宿主配置，写配置仍须通过用户操作。
     *
     * @param section 分块标识，如 {@code appearance}、{@code security}
     * @return 脱敏后的分块快照；未知分块或缺少权限时返回空 Map
     */
    default Map<String, Object> appConfigSection(String section) {
        return Map.of();
    }

    /**
     * 注册配置分块变更监听。需要 {@code CONFIG_READ}。
     * <p>
     * 宿主在分块保存成功后异步通知，单个监听器异常不会影响其他监听器或配置保存；
     * 默认实现为空，保证只实现旧版接口的宿主不会因新增方法而编译失败。
     */
    default void registerConfigChangeListener(ConfigChangeListener listener) {
    }
}
