package mint.soda.service.support;

import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.StrUtil;
import lombok.extern.slf4j.Slf4j;
import mint.soda.commons.FileUtils;
import mint.soda.download.qBittorrent;
import mint.soda.entity.Ani;
import mint.soda.entity.Config;
import mint.soda.entity.Item;
import mint.soda.entity.torrent.TorrentsInfo;
import mint.soda.enums.StringEnum;
import mint.soda.enums.TorrentsTagEnum;
import mint.soda.util.other.ConfigUtil;
import mint.soda.util.other.ItemsUtil;
import mint.soda.util.other.RenameUtil;
import mint.soda.util.other.TorrentUtil;
import mint.soda.util.other.TorrentUtil.TorrentSnapshot;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.regex.Pattern;

/** 提交前只记录原有备用任务和文件，确认主任务后再按原身份核对并清理。 */
@Slf4j
public final class StandbyReplacement {
    private static final Config CONFIG = ConfigUtil.CONFIG;
    private static final Pattern RANGE = Pattern.compile(StringEnum.SEASON_REG + "\\s*[-~～至到]\\s*[Ee]?\\d");
    public static final StandbyReplacement NONE = new StandbyReplacement("", List.of(), Map.of());
    private static final StandbyReplacement WAIT = new StandbyReplacement("", List.of(), Map.of());

    private final String path;
    private final List<TorrentsInfo> tasks;
    private final Map<Path, BasicFileAttributes> files;

    private StandbyReplacement(String path, List<TorrentsInfo> tasks, Map<Path, BasicFileAttributes> files) {
        this.path = path;
        this.tasks = tasks;
        this.files = files;
    }

    public static boolean enabled() {
        return Boolean.TRUE.equals(CONFIG.getDelete()) && Boolean.TRUE.equals(CONFIG.getStandbyRss())
                && Boolean.TRUE.equals(CONFIG.getRename()) && !Boolean.TRUE.equals(CONFIG.getCoexist());
    }

    public static StandbyReplacement prepare(Ani ani, Item item, String path, TorrentSnapshot snapshot,
                                             List<Item> backups) {
        if (!enabled() || !Boolean.TRUE.equals(item.getMaster()) || Boolean.TRUE.equals(ani.getOva())
                || item.isRevisionV2() || ItemsUtil.isCollection(item)
                || !singleEpisode(ani, item, item.getReName())) return NONE;

        List<TorrentsInfo> tasks = new ArrayList<>();
        Set<String> names = new HashSet<>();
        for (TorrentsInfo task : snapshot.atPath(path)) {
            if (item.getReName().equalsIgnoreCase(task.getName()) && !standby(task)) return NONE;
            if (!standby(task) || !singleEpisode(ani, item, task.getName())
                    || snapshot.wasSubmitted(task.getHash())) continue;
            // 多部作品可能共用同一保存目录，不能仅凭季集号认领其他订阅的备用任务。
            if (backups.stream().noneMatch(backup -> task.getHash().equalsIgnoreCase(backup.getInfoHash())
                    || task.getName().equals(backup.getReName()))
                    && !TorrentUtil.hasTorrentRecord(ani, task.getHash())) continue;
            if (!ready(task)) return WAIT;
            tasks.add(task);
            names.add(task.getName());
        }
        // 常规自动删除可能已移除任务。仅保留同订阅有种子记录且本轮备用源仍能明确对应的文件名。
        if (!Boolean.TRUE.equals(CONFIG.getDeleteStandbyRSSOnly())) {
            for (Item backup : backups) {
                if (item.getInfoHash().equalsIgnoreCase(backup.getInfoHash())
                        || !singleEpisode(ani, item, backup.getReName())
                        || item.getReName().equalsIgnoreCase(backup.getReName())
                        || snapshot.containsHash(backup.getInfoHash()) || !snapshot.named(backup.getReName()).isEmpty()
                        || !TorrentUtil.getTorrent(ani, backup).isFile()) continue;
                names.add(backup.getReName());
            }
        }
        if (names.isEmpty()) return NONE;
        names.removeIf(name -> name.equalsIgnoreCase(item.getReName()));
        if (names.isEmpty()) return new StandbyReplacement(path, tasks, Map.of());
        Map<Path, BasicFileAttributes> files = new HashMap<>();
        Path root = Path.of(path).toAbsolutePath().normalize();
        for (File file : DownloadPass.listFiles(path)) {
            String name = file.getName();
            if (RenameUtil.isV2Release(name) || belongsTo(name, item.getReName())
                    || names.stream().noneMatch(base -> belongsTo(name, base))) continue;
            Path target = file.toPath().toAbsolutePath().normalize();
            if (!target.startsWith(root) || !root.equals(target.getParent())) continue;
            try {
                BasicFileAttributes attrs = attributes(target);
                if (attrs.isRegularFile() && attrs.fileKey() != null) files.put(target, attrs);
            } catch (IOException ignored) {
                // 无法确认文件身份时保留。
            }
        }
        return tasks.isEmpty() && files.isEmpty() ? NONE : new StandbyReplacement(path, tasks, files);
    }

    private static boolean singleEpisode(Ani ani, Item item, String name) {
        return StrUtil.isNotBlank(name) && !RenameUtil.isV2Release(name) && !RANGE.matcher(name).find()
                && item.getEpisode().equals(DownloadPass.parseSeasonEpisode(ani.getSeason(), name));
    }

    private static boolean standby(TorrentsInfo task) {
        return StrUtil.isNotBlank(task.getHash())
                && task.getTagList().contains(TorrentsTagEnum.STANDBY_RSS.getValue())
                && !task.getTagList().contains(TorrentsTagEnum.COLLECTION.getValue());
    }

    private static boolean ready(TorrentsInfo task) {
        return task.getTagList().contains(TorrentsTagEnum.RENAME.getValue())
                && task.finished() && TorrentUtil.allowDelete(task);
    }

    public boolean ready() {
        return this != WAIT;
    }

    public void cleanup(Item item) {
        if (this == NONE || this == WAIT || !enabled() || StrUtil.isBlank(item.getDownloadHash())) return;
        TorrentSnapshot snapshot = TorrentUtil.currentSnapshot();
        TorrentsInfo added = snapshot.byHash(item.getDownloadHash());
        if (!snapshot.hasTaskEvidence() || added == null || !path.equals(added.getSavePath())
                || !item.getReName().equals(added.getName())
                || added.getTagList().contains(TorrentsTagEnum.STANDBY_RSS.getValue())) return;

        // 新任务可能仍使用种子原名。缺少元数据时无法排除共用文件，保留备用版本。
        Set<String> protectedNames = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (var file : qBittorrent.files(added, false)) {
            protectedNames.add(FileUtil.getName(file.getName()));
        }
        if (protectedNames.isEmpty()) return;
        List<TorrentsInfo> confirmed = new ArrayList<>();
        for (TorrentsInfo old : tasks) {
            TorrentsInfo task = snapshot.byHash(old.getHash());
            if (task == null || added.getHash().equalsIgnoreCase(task.getHash())
                    || !path.equals(task.getSavePath()) || !old.getName().equals(task.getName())
                    || !standby(task) || !ready(task)) return;
            confirmed.add(task);
        }
        for (TorrentsInfo task : confirmed) {
            boolean shared = snapshot.named(task.getName()).stream()
                    .anyMatch(other -> other != task && path.equals(other.getSavePath()));
            boolean deleteFiles = !shared && ownsFiles(task, added, protectedNames);
            if (!TorrentUtil.delete(task, false, deleteFiles)) return;
        }
        for (var entry : files.entrySet()) {
            Path target = entry.getKey();
            String name = target.getFileName().toString();
            if (protectedNames.contains(name)
                    || snapshot.atPath(path).stream().anyMatch(task -> belongsTo(name, task.getName()))) continue;
            try {
                BasicFileAttributes before = entry.getValue();
                BasicFileAttributes now = attributes(target);
                if (!now.isRegularFile() || !Objects.equals(before.fileKey(), now.fileKey())
                        || before.size() != now.size() || !before.lastModifiedTime().equals(now.lastModifiedTime())) continue;
                if (Files.deleteIfExists(target)) DownloadPass.invalidate(path);
            } catch (NoSuchFileException ignored) {
                // 下载器可能已同时移除该文件。
            } catch (IOException e) {
                log.warn("清理备用 RSS 文件失败 {}", e.getClass().getSimpleName());
            }
        }
    }

    private static BasicFileAttributes attributes(Path path) throws IOException {
        return Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
    }

    private static boolean ownsFiles(TorrentsInfo task, TorrentsInfo added, Set<String> protectedNames) {
        var files = qBittorrent.files(task, false);
        if (files.isEmpty()) return false;
        for (var file : files) {
            String name = FileUtil.getName(file.getName());
            if (!belongsTo(name, task.getName()) || belongsTo(name, added.getName())
                    || RenameUtil.isV2Release(name) || protectedNames.contains(name)) return false;
        }
        return true;
    }

    private static boolean belongsTo(String name, String base) {
        if (StrUtil.hasBlank(name, base)) return false;
        if (name.equalsIgnoreCase(base + "-thumb.jpg")) return true;
        if (!StrUtil.startWithIgnoreCase(name, base + ".")) return false;
        String ext = name.substring(base.length() + 1);
        if (FileUtils.isSubtitleFormat(ext)) return ext.indexOf('.') == ext.lastIndexOf('.');
        return !ext.contains(".") && (FileUtils.isVideoFormat(ext)
                || "nfo".equalsIgnoreCase(ext) || "bif".equalsIgnoreCase(ext));
    }
}
