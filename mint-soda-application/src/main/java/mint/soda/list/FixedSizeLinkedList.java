package mint.soda.list;

import mint.soda.entity.Config;
import mint.soda.util.other.ConfigUtil;

import java.util.LinkedList;

/**
 * 用于存放日志
 *
 * @param <T>
 */
public class FixedSizeLinkedList<T> extends LinkedList<T> {

    public FixedSizeLinkedList() {
        super();
    }

    @Override
    public boolean add(T t) {
        boolean r = super.add(t);
        Config config = ConfigUtil.CONFIG;
        Integer value = config.getLogsMax();
        // 日志条数允许 16-100000，超出范围的旧配置按边界修正。
        int logsMax = value == null ? 128 : Math.max(16, Math.min(100000, value));
        if (!Integer.valueOf(logsMax).equals(value)) {
            config.setLogsMax(logsMax);
        }

        if (size() > logsMax) {
            removeRange(0, size() - logsMax);
        }
        return r;
    }
}
