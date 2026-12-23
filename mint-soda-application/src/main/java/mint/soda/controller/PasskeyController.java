package mint.soda.controller;

import mint.soda.annotation.Auth;
import mint.soda.entity.Global;
import mint.soda.entity.dto.PasskeyDeleteDTO;
import mint.soda.entity.dto.PasskeyLoginVerifyDTO;
import mint.soda.entity.dto.PasskeyRegisterVerifyDTO;
import mint.soda.entity.dto.PasskeyRenameDTO;
import mint.soda.entity.passkey.PasskeyView;
import mint.soda.entity.web.Result;
import mint.soda.entity.web.ResultCode;
import mint.soda.service.PasskeyService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/passkey")
public class PasskeyController extends BaseController {

    @Resource
    private PasskeyService passkeyService;

    /**
     * 登录页需要判断当前域名是否可用 Passkey；只返回布尔状态，不包含凭证信息。
     */
    @Operation(summary = "查询当前域名 Passkey 可用状态")
    @PostMapping("/status")
    public Result<Map<String, Object>> status() {
        HttpServletRequest request = Global.REQUEST.get();
        return Result.success(passkeyService.getStatus(request));
    }

    @Operation(summary = "获取 Passkey 登录选项")
    @PostMapping("/login/options")
    public Result<Map<String, Object>> loginOptions() {
        HttpServletRequest request = Global.REQUEST.get();
        return Result.success(passkeyService.createAuthenticationOptions(request));
    }

    @Operation(summary = "校验 Passkey 登录断言")
    @PostMapping("/login/verify")
    public Result<String> loginVerify(@RequestBody PasskeyLoginVerifyDTO req) {
        HttpServletRequest request = Global.REQUEST.get();
        String token = passkeyService.verifyAuthentication(req, request);
        return new Result<String>()
                .setCode(ResultCode.HTTP_OK)
                .setMessage("登录成功")
                .setData(token);
    }

    @Auth
    @Operation(summary = "获取已绑定的 Passkey 列表")
    @PostMapping("/list")
    public Result<List<PasskeyView>> list() {
        return Result.success(passkeyService.listViews());
    }

    @Auth
    @Operation(summary = "获取 Passkey 注册选项")
    @PostMapping("/register/options")
    public Result<Map<String, Object>> registerOptions() {
        HttpServletRequest request = Global.REQUEST.get();
        return Result.success(passkeyService.createRegistrationOptions(request));
    }

    @Auth
    @Operation(summary = "校验并保存新的 Passkey")
    @PostMapping("/register/verify")
    public Result<PasskeyView> registerVerify(@RequestBody PasskeyRegisterVerifyDTO req) {
        HttpServletRequest request = Global.REQUEST.get();
        PasskeyView view = passkeyService.verifyRegistration(req, request);
        return new Result<PasskeyView>()
                .setCode(ResultCode.HTTP_OK)
                .setMessage("通行密钥绑定成功")
                .setData(view);
    }

    @Auth
    @Operation(summary = "重命名 Passkey")
    @PostMapping("/rename")
    public Result<Void> rename(@RequestBody PasskeyRenameDTO req) {
        passkeyService.rename(req.getId(), req.getName());
        return Result.success("重命名成功");
    }

    @Auth
    @Operation(summary = "删除 Passkey")
    @PostMapping("/delete")
    public Result<Void> delete(@RequestBody PasskeyDeleteDTO req) {
        passkeyService.delete(req.getId());
        return Result.success("删除成功");
    }
}