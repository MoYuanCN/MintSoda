package mint.soda.controller;

import mint.soda.annotation.Auth;
import mint.soda.commons.StoragePaths;
import mint.soda.commons.URLUtils;
import mint.soda.entity.Global;
import mint.soda.util.basic.HttpReq;
import cn.hutool.core.codec.Base64;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.io.IoUtil;
import cn.hutool.core.lang.Assert;
import cn.hutool.core.util.StrUtil;
import cn.hutool.core.util.URLUtil;
import cn.hutool.crypto.SecureUtil;
import cn.hutool.http.HttpResponse;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.HttpServletResponse;
import lombok.Cleanup;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Path;
import java.util.function.Consumer;

@Slf4j
@RestController
public class ProxyImageController extends BaseController {

    /**
     * 单张缓存图片的大小上限，避免异常响应持续写入磁盘。
     */
    private static final long MAX_IMAGE_BYTES = 10L * 1024 * 1024;
    private static final int BUFFER_SIZE = 8192;

    @Auth
    @Operation(summary = "下载并缓存图片")
    @GetMapping("/proxyImage")
    public void proxyImage(@RequestParam("imgUrl") String imgUrl) {
        imgUrl = imgUrl.replace(" ", "+");
        imgUrl = Base64.decodeStr(imgUrl);
        URLUtils.verify(imgUrl);

        File imgFile = getImgFile(imgUrl);
        if (!imgFile.exists()) {
            getImg(imgUrl, res -> {
                HttpReq.assertStatus(res);

                long length = res.contentLength();
                Assert.isTrue(length <= MAX_IMAGE_BYTES, "图片过大");

                File tempFile = FileUtil.createTempFile();
                try {
                    long written;
                    try (InputStream inputStream = res.bodyStream();
                         OutputStream outputStream = FileUtil.getOutputStream(tempFile)) {
                        written = IoUtil.copy(inputStream, outputStream, BUFFER_SIZE, MAX_IMAGE_BYTES, null);
                    }
                    Assert.isTrue(written <= MAX_IMAGE_BYTES, "图片过大");
                    if (length > 0) {
                        Assert.isTrue(tempFile.length() == length, "图片下载失败 {}",
                                HttpReq.safeUrl(HttpReq.getUrl(res)));
                    }
                    FileUtil.move(tempFile, imgFile, true);
                } catch (IOException e) {
                    throw new IllegalStateException("图片下载失败", e);
                } finally {
                    FileUtil.del(tempFile);
                }
            });
        }

        try {
            HttpServletResponse response = Global.RESPONSE.get();

            // 30 天
            long maxAge = 86400 * 30;
            setCacheControl(response, maxAge);

            String contentType = getContentType(URLUtil.getPath(imgUrl));

            response.setContentType(contentType);
            response.setContentLengthLong(imgFile.length());

            @Cleanup
            InputStream inputStream = FileUtil.getInputStream(imgFile);
            @Cleanup
            OutputStream outputStream = response.getOutputStream();
            IoUtil.copy(inputStream, outputStream);
        } catch (Exception ignored) {
        }
    }

    public File getImgFile(String imgUrl) {
        Assert.notBlank(imgUrl, "imgUrl 不能为空");

        String path = URLUtil.getPath(imgUrl);
        String extName = FileUtil.extName(path);

        String md5 = SecureUtil.md5(imgUrl);
        String filename = StrUtil.format("{}.{}", md5, extName);
        String dir = String.valueOf(md5.charAt(0));

        File previewsRoot = StoragePaths.previewsDir();
        File target = Path.of(previewsRoot.toString(), dir, filename).toFile();
        cn.hutool.core.io.FileUtil.mkdir(target.getParentFile());
        return target;
    }

    public void getImg(String url, Consumer<HttpResponse> consumer) {
        HttpReq.get(url)
                .then(res -> {
                    // 跟随重定向后必须重新校验最终地址，防止通过外部跳转绕过 SSRF 限制。
                    URLUtils.verify(HttpReq.getUrl(res));
                    consumer.accept(res);
                });
    }
}
