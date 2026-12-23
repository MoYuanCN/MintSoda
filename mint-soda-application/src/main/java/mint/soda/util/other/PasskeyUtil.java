package mint.soda.util.other;

import mint.soda.commons.GsonStatic;
import mint.soda.commons.StoragePaths;
import mint.soda.entity.passkey.PasskeyCredential;
import mint.soda.entity.passkey.PasskeyView;
import mint.soda.handle.JsonWriter;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import lombok.extern.slf4j.Slf4j;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

@Slf4j
public class PasskeyUtil {

    public static final List<PasskeyCredential> PASSKEY_LIST = new CopyOnWriteArrayList<>();

    public static File getPasskeyFile() {
        ConfigUtil.getConfigDir();
        return StoragePaths.passkeysFile();
    }

    public static synchronized void load() {
        File file = getPasskeyFile();
        PASSKEY_LIST.clear();
        if (!file.exists()) {
            log.debug("未找到 Passkey 文件，跳过加载: {}", file.getName());
            return;
        }
        try {
            List<PasskeyCredential> list = GsonStatic.fromJsonList(
                    FileUtil.readUtf8String(file), PasskeyCredential.class);
            if (list != null) {
                for (PasskeyCredential item : list) {
                    if (item != null && StrUtil.isNotBlank(item.getCredentialId())) {
                        PASSKEY_LIST.add(item);
                    }
                }
            }
            log.debug("加载 Passkey 凭证 {} 条", PASSKEY_LIST.size());
        } catch (Exception e) {
            log.error("加载 Passkey 文件失败: {}", e.getMessage(), e);
        }
    }

    public static synchronized void sync() {
        File file = getPasskeyFile();
        try {
            JsonWriter.getInstance(file).writer(new ArrayList<>(PASSKEY_LIST));
        } catch (Exception e) {
            log.error("保存 Passkey 文件失败: {}", e.getMessage(), e);
            throw new IllegalStateException("保存 Passkey 文件失败", e);
        }
    }

    public static List<PasskeyCredential> list() {
        return new ArrayList<>(PASSKEY_LIST);
    }

    public static List<PasskeyView> listViews() {
        return PASSKEY_LIST.stream()
                .map(PasskeyView::from)
                .toList();
    }

    public static List<PasskeyCredential> listByRpId(String rpId) {
        if (StrUtil.isBlank(rpId)) {
            return List.of();
        }
        return PASSKEY_LIST.stream()
                .filter(item -> rpId.equalsIgnoreCase(item.getRpId()))
                .toList();
    }

    public static Optional<PasskeyCredential> findByCredentialIdAndRpId(String credentialId, String rpId) {
        if (StrUtil.isBlank(credentialId) || StrUtil.isBlank(rpId)) {
            return Optional.empty();
        }
        return PASSKEY_LIST.stream()
                .filter(item -> credentialId.equals(item.getCredentialId()) && rpId.equalsIgnoreCase(item.getRpId()))
                .findFirst();
    }

    public static synchronized void add(PasskeyCredential credential) {
        PASSKEY_LIST.add(ObjectUtil.clone(credential));
        sync();
    }

    public static synchronized boolean rename(String id, String newName) {
        for (PasskeyCredential item : PASSKEY_LIST) {
            if (StrUtil.equals(item.getId(), id)) {
                item.setName(newName);
                sync();
                return true;
            }
        }
        return false;
    }

    public static synchronized boolean delete(String id) {
        boolean removed = PASSKEY_LIST.removeIf(item -> StrUtil.equals(item.getId(), id));
        if (removed) {
            sync();
        }
        return removed;
    }

    public static synchronized void updateAfterLogin(String credentialId, String rpId, long newSignCount, Boolean backupState) {
        long now = System.currentTimeMillis();
        for (PasskeyCredential item : PASSKEY_LIST) {
            if (StrUtil.equals(item.getCredentialId(), credentialId)
                    && StrUtil.equalsIgnoreCase(item.getRpId(), rpId)) {
                item.setSignCount(newSignCount);
                if (Objects.nonNull(backupState)) {
                    item.setBackupState(backupState);
                }
                item.setLastUsedAt(now);
                sync();
                return;
            }
        }
    }
}
