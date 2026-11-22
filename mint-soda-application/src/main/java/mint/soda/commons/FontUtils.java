package mint.soda.commons;

import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.StrUtil;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Set;

/**
 * 字体文件校验。
 * <p>
 * 外观只接受 TrueType / OpenType 轮廓（含 WOFF/WOFF2 封装）字体，按文件头判断真实格式，
 * 不信任扩展名；同时限制体积并确认存在必要的字体表，避免任意二进制改名后通过校验。
 */
public final class FontUtils {

    /**
     * 允许上传的最大体积。
     */
    public static final long MAX_SIZE = 64L * 1024 * 1024;

    public static final Set<String> EXTENSIONS = Set.of("ttf", "otf", "woff", "woff2");

    private static final int TRUE_TYPE = 0x00010000;
    private static final int OPEN_TYPE = 0x4F54544F;
    private static final int TRUE_TYPE_APPLE = 0x74727565;
    private static final int WOFF = 0x774F4646;
    private static final int WOFF2 = 0x774F4632;
    private static final int COLLECTION = 0x74746366;

    private FontUtils() {
    }

    /**
     * 校验字体文件，返回可用于 CSS 的格式名。
     *
     * @param file 字体文件
     * @return 格式名，无法识别时返回 null
     */
    public static String format(File file) {
        if (file == null || !file.isFile() || file.length() < 12 || file.length() > MAX_SIZE) {
            return null;
        }
        int tag = readInt(file, 0);
        return switch (tag) {
            case TRUE_TYPE, TRUE_TYPE_APPLE -> hasTables(file, 4, 12) ? "truetype" : null;
            case OPEN_TYPE -> hasTables(file, 4, 12) ? "opentype" : null;
            // WOFF 头部固定 44 字节，表目录紧随其后且与 sfnt 结构一致。
            case WOFF -> hasTables(file, 12, 44) ? "woff" : null;
            // WOFF2 的表目录经过压缩，无法在不解码的前提下逐表校验，只认魔数。
            case WOFF2 -> "woff2";
            case COLLECTION -> hasCollectionFont(file) ? "truetype" : null;
            default -> null;
        };
    }

    /**
     * 扩展名是否在白名单内。
     *
     * @param filename 文件名
     * @return 是否允许
     */
    public static boolean allowedExtension(String filename) {
        return EXTENSIONS.contains(StrUtil.nullToEmpty(FileUtil.extName(filename)).toLowerCase());
    }

    private static int readInt(File file, long offset) {
        try (RandomAccessFile randomAccessFile = new RandomAccessFile(file, "r")) {
            if (randomAccessFile.length() < offset + 4) {
                return 0;
            }
            randomAccessFile.seek(offset);
            return ByteBuffer.wrap(readBytes(randomAccessFile, 4)).getInt();
        } catch (IOException e) {
            return 0;
        }
    }

    private static byte[] readBytes(RandomAccessFile file, int length) throws IOException {
        byte[] bytes = new byte[length];
        if (file.read(bytes) != length) {
            throw new IOException("读取字体失败");
        }
        return bytes;
    }

    /**
     * 读取表目录，确认存在 {@code head} 与任一轮廓表（TrueType 的 {@code maxp} 或 CFF 的 {@code CFF }）。
     *
     * @param file         字体文件
     * @param numTablesOff 表数量字段偏移
     * @param directoryOff 表目录起始偏移
     */
    private static boolean hasTables(File file, long numTablesOff, long directoryOff) {
        int count = readUnsignedShort(file, numTablesOff);
        if (count <= 0 || count > 512) {
            return false;
        }
        long directoryLength = 12L * count;
        if (file.length() < directoryOff + directoryLength) {
            return false;
        }
        boolean head = false;
        boolean outline = false;
        try (RandomAccessFile randomAccessFile = new RandomAccessFile(file, "r")) {
            randomAccessFile.seek(directoryOff);
            byte[] entries = readBytes(randomAccessFile, (int) directoryLength);
            for (int i = 0; i < count; i++) {
                String tag = new String(entries, i * 12, 4, StandardCharsets.ISO_8859_1);
                if ("head".equals(tag)) {
                    head = true;
                } else if ("maxp".equals(tag) || "CFF ".equals(tag) || "CFF2".equals(tag)) {
                    outline = true;
                }
            }
        } catch (IOException e) {
            return false;
        }
        return head && outline;
    }

    /**
     * TTC 只校验第一个字体，确认偏移与表目录都指向有效 sfnt。
     */
    private static boolean hasCollectionFont(File file) {
        int count = readInt(file, 8);
        if (count <= 0 || count > 64) {
            return false;
        }
        long offset = readInt(file, 12) & 0xFFFFFFFFL;
        return offset > 0 && offset + 12 <= file.length() && hasTables(file, offset + 4, offset + 12);
    }

    private static int readUnsignedShort(File file, long offset) {
        return readInt(file, offset) >>> 16 & 0xFFFF;
    }
}
