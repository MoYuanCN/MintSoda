package mint.soda.plugin.api;

/**
 * 插件接口版本信息。
 * <p>
 * 宿主只加载 {@link #VERSION} 不大于自身支持版本的插件；破坏性变更时必须提升版本号。
 */
public final class PluginApi {

    /**
     * 当前插件接口版本。
     * <p>
     * 版本 3 新增界面页面（{@code registerPage}）与条目改写（{@code registerItemTransformer}）；
     * 版本 4 将接口包名迁移到 {@code mint.soda.plugin.api}，并为界面页面新增指标区块；
     * 版本 5 新增插件之间的消息联动与插件发现能力；
     * 版本 6 移除 manifest.json 兼容，仅接受 plugin.json；
     * 版本 7 新增配置分块只读查询与配置变更监听，并扩展订阅完结/停用事件。
     */
    public static final int VERSION = 7;

    /**
     * 插件描述文件名，安装时统一规范化为该名称
     */
    public static final String DESCRIPTOR_FILE = "plugin.json";

    private PluginApi() {
    }
}
