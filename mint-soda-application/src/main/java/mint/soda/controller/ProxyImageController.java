package mint.soda.controller;

import mint.soda.annotation.Auth;
import mint.soda.commons.FileUtils;
import mint.soda.commons.StoragePaths;
import mint.soda.commons.URLUtils;
import mint.soda.entity.Global;
import mint.soda.util.basic.HttpReq;
import cn.hutool.core.codec.Base64;
import cn.hutool.core.lang.Assert;
import cn.hutool.crypto.SecureUtil;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

@RestController
public class ProxyImageController extends BaseController {

    @Auth
    @Operation(summary = "下载并缓存图片")
    @GetMapping("/proxyImage")
    public void proxyImage(@RequestParam("imgUrl") String imgUrl) throws IOException {
        String url = Base64.decodeStr(imgUrl.replace(" ", "+"));
        URLUtils.verify(url);
        String digest = SecureUtil.md5(url);
        File image = StoragePaths.resolveInside(StoragePaths.previewsDir(), digest.charAt(0) + "/" + digest + ".img");
        Assert.notNull(image, "图片路径无效");
        if (!image.isFile()) {
            HttpReq.downloadImage(url, image);
        }
        String type = Assert.notBlank(FileUtils.imageType(image), "不支持的图片格式");
        HttpServletResponse response = Global.RESPONSE.get();
        response.setHeader("X-Content-Type-Options", "nosniff");
        setCacheControl(response, 86400L * 30);
        response.setContentType("image/" + type);
        response.setContentLengthLong(image.length());
        Files.copy(image.toPath(), response.getOutputStream());
    }
}
