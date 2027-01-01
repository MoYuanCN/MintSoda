package mint.soda.controller;

import mint.soda.annotation.Auth;
import mint.soda.entity.web.Result;
import mint.soda.commons.FileUtils;
import mint.soda.commons.StoragePaths;
import cn.hutool.core.codec.Base64;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.io.IoUtil;
import cn.hutool.crypto.SecureUtil;
import io.swagger.v3.oas.annotations.Operation;
import lombok.Cleanup;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.Locale;

@RestController
public class UploadController extends BaseController {
    @Auth
    @Operation(summary = "上传 WebUI 外观图片")
    @PostMapping(value = "/uiAsset/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<String> uploadUiAsset(@RequestParam("file") MultipartFile file) throws IOException {
        return saveImage(file, StoragePaths.assetsDir(), false);
    }

    @Auth
    @Operation(summary = "上传封面图片")
    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<String> upload(@RequestParam("file") MultipartFile file) throws IOException {
        return saveImage(file, StoragePaths.coversDir(), true);
    }

    private static Result<String> saveImage(MultipartFile file, File root, boolean shard) throws IOException {
        String filename = file.getOriginalFilename();
        if (!FileUtils.isRasterImage(filename)) {
            throw new IllegalArgumentException("仅支持 PNG、JPG、WEBP 或 GIF 图片");
        }
        String extension = FileUtil.extName(filename).toLowerCase(Locale.ROOT);
        Files.createDirectories(root.toPath());
        File temp = Files.createTempFile(root.toPath(), "image-", ".tmp").toFile();
        try {
            try (InputStream input = file.getInputStream()) {
                FileUtil.writeFromStream(input, temp);
            }
            String expected = "jpg".equals(extension) ? "jpeg" : extension;
            if (!expected.equals(FileUtils.imageType(temp))) {
                throw new IllegalArgumentException("图片内容与文件格式不匹配");
            }
            String digest = SecureUtil.md5(temp);
            String name = (shard ? digest.charAt(0) + "/" : "") + digest + "." + extension;
            File target = StoragePaths.resolveInside(root, name);
            if (target == null) throw new IllegalArgumentException("图片路径无效");
            Files.createDirectories(target.toPath().getParent());
            FileUtils.move(temp.toPath(), target.toPath());
            return Result.<String>success("上传完成").setData(name);
        } finally {
            FileUtil.del(temp);
        }
    }

    @Auth
    @Operation(summary = "上传并读取为 base64")
    @PostMapping(value = "/uploadAndReadToBase64", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<String> uploadAndReadToBase64(@RequestParam("file") MultipartFile file) throws IOException {
        @Cleanup
        InputStream inputStream = file.getInputStream();

        String base64 = Base64.encode(inputStream);

        return new Result<String>().setData(base64);
    }

    @Auth
    @Operation(summary = "上传并读取")
    @PostMapping(value = "/uploadAndRead", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<String> uploadAndRead(@RequestParam("file") MultipartFile file) throws IOException {
        @Cleanup
        InputStream inputStream = file.getInputStream();

        String string = IoUtil.readUtf8(inputStream);

        return new Result<String>().setData(string);
    }
}
