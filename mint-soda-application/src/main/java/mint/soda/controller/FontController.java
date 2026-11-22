package mint.soda.controller;

import mint.soda.annotation.Auth;
import mint.soda.commons.FontUtils;
import mint.soda.commons.StoragePaths;
import mint.soda.entity.Global;
import mint.soda.entity.web.Result;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.IdUtil;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 用户上传的字体。
 * <p>
 * 文件落在 {@code data/fonts/}，保留原始名称并追加随机后缀，避免重名与路径注入；
 * 上传前按文件头校验真实格式并限制体积，读取时再次校验路径与格式。
 */
@Slf4j
@RestController
public class FontController extends BaseController {

    @Auth
    @Operation(summary = "上传字体")
    @PostMapping(value = "/font/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<Map<String, Object>> upload(@RequestParam("file") MultipartFile file) throws Exception {
        String originalFilename = FileUtil.getName(file.getOriginalFilename());
        if (!FontUtils.allowedExtension(originalFilename)) {
            throw new IllegalArgumentException("仅支持 TTF、OTF、WOFF 或 WOFF2 字体");
        }
        if (file.getSize() <= 0 || file.getSize() > FontUtils.MAX_SIZE) {
            throw new IllegalArgumentException("字体文件不能超过 64MB");
        }

        File tempFile = FileUtil.createTempFile();
        try (InputStream inputStream = file.getInputStream()) {
            FileUtil.writeFromStream(inputStream, tempFile, true);
        }
        String format = FontUtils.format(tempFile);
        if (format == null) {
            FileUtil.del(tempFile);
            throw new IllegalArgumentException("字体内容与文件格式不匹配");
        }
        String baseName = sanitizeName(FileUtil.mainName(originalFilename));
        // 以真实格式为准重命名，扩展名与实际内容始终一致，避免 @font-face 格式提示错位。
        String saveName = baseName + "-" + IdUtil.fastSimpleUUID().substring(0, 8) + "." + extensionOf(format);
        File fontDir = StoragePaths.fontsDir();
        FileUtil.mkdir(fontDir);
        File target = new File(fontDir, saveName);
        FileUtil.move(tempFile, target, true);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("filename", saveName);
        data.put("name", baseName);
        data.put("format", format);
        data.put("size", target.length());
        return Result.<Map<String, Object>>success("字体上传完成").setData(data);
    }

    @Auth
    @Operation(summary = "字体列表")
    @PostMapping("/font/list")
    public Result<List<Map<String, Object>>> list() {
        List<Map<String, Object>> fonts = new ArrayList<>();
        File dir = StoragePaths.fontsDir();
        if (!dir.isDirectory()) {
            return Result.success(fonts);
        }
        for (File file : FileUtil.ls(dir.getAbsolutePath())) {
            if (!file.isFile()) {
                continue;
            }
            String format = FontUtils.format(file);
            if (format == null) {
                continue;
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("filename", file.getName());
            item.put("name", displayName(FileUtil.mainName(file)));
            item.put("format", format);
            item.put("size", file.length());
            fonts.add(item);
        }
        fonts.sort(java.util.Comparator.comparing(item -> String.valueOf(item.get("name"))));
        return Result.success(fonts);
    }

    @Auth
    @Operation(summary = "获取字体文件")
    @GetMapping("/font/file")
    public void file(@RequestParam("filename") String filename) {
        HttpServletResponse response = Global.RESPONSE.get();
        try {
            File target = StoragePaths.resolveInside(StoragePaths.fontsDir(), filename);
            if (target == null || !target.isFile() || !FontUtils.allowedExtension(target.getName())) {
                response.setStatus(404);
                return;
            }
            String format = FontUtils.format(target);
            if (format == null) {
                response.setStatus(404);
                return;
            }
            response.setContentType(switch (format) {
                case "truetype" -> "font/ttf";
                case "opentype" -> "font/otf";
                case "woff" -> "font/woff";
                default -> "font/woff2";
            });
            response.setHeader("X-Content-Type-Options", "nosniff");
            response.setHeader("Cache-Control", "private, max-age=86400");
            response.setContentLengthLong(target.length());
            Files.copy(target.toPath(), response.getOutputStream());
        } catch (Exception e) {
            response.setStatus(404);
        }
    }

    @Auth
    @Operation(summary = "删除字体")
    @PostMapping("/font/delete")
    public Result<Void> delete(@RequestParam("filename") String filename) {
        File target = StoragePaths.resolveInside(StoragePaths.fontsDir(), filename);
        if (target == null || !target.isFile() || !FontUtils.allowedExtension(target.getName())) {
            throw new IllegalArgumentException("字体不存在");
        }
        FileUtil.del(target);
        return Result.<Void>success().setMessage("已删除字体");
    }

    private static String extensionOf(String format) {
        return switch (format) {
            case "truetype" -> "ttf";
            case "opentype" -> "otf";
            case "woff" -> "woff";
            default -> "woff2";
        };
    }

    /**
     * 仅保留安全字符，避免文件名携带路径或控制字符。
     */
    private static String sanitizeName(String name) {
        String cleaned = FileUtil.cleanInvalid(FileUtil.getName(name))
                .replaceAll("[\\/:*?\"<>|]", "")
                .trim();
        if (cleaned.isEmpty()) {
            cleaned = "font";
        }
        return cleaned.substring(0, Math.min(cleaned.length(), 48));
    }

    /**
     * 展示名去掉随机后缀，保留用户可读的原始名称。
     */
    private static String displayName(String mainName) {
        return mainName.replaceFirst("-[0-9a-f]{8}$", "");
    }
}
