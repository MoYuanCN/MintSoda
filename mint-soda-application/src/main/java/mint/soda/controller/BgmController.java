package mint.soda.controller;

import mint.soda.annotation.Auth;
import mint.soda.entity.Ani;
import mint.soda.entity.BgmInfo;
import mint.soda.entity.BgmMe;
import mint.soda.entity.web.Result;
import mint.soda.util.other.AniUtil;
import mint.soda.util.other.BgmUtil;
import mint.soda.util.other.BgmAuth;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import wushuo.tmdb.api.entity.Tmdb;

import java.util.List;

@RestController
public class BgmController extends BaseController {

    @Auth
    @Operation(summary = "搜索BGM条目")
    @PostMapping("/searchBgm")
    public Result<List<BgmInfo>> searchBgm(@RequestParam("name") String name) {
        List<BgmInfo> search = BgmUtil.search(name);
        return Result.success(search);
    }

    @Auth
    @Operation(summary = "将指定id的BGM番剧转换为订阅")
    @PostMapping("/getAniBySubjectId")
    public Result<Ani> getAniBySubjectId(@RequestParam("id") String id) {
        BgmInfo bgmInfo = BgmUtil.getBgmInfo(id, true);
        Ani ani = BgmUtil.toAni(bgmInfo, AniUtil.createAni());
        ani
                .setCustomDownloadPath(true);
        return Result.success(ani);
    }

    @Auth
    @Operation(summary = "获取BGM标题")
    @PostMapping("/getBgmTitle")
    public Result<String> getBgmTitle(@RequestBody Ani ani) {
        Tmdb tmdb = ani.getTmdb();
        BgmInfo bgmInfo = BgmUtil.getBgmInfo(ani);
        String finalName = BgmUtil.getFinalName(bgmInfo, tmdb);
        return Result.success(r -> r.setData(finalName));
    }

    @Auth
    @Operation(summary = "获取当前BGM账号信息")
    @PostMapping("/meBgm")
    public Result<BgmMe> meBgm() {
        int expiresDays = BgmUtil.getExpiresDays();
        BgmMe me = BgmUtil.me();
        me.setExpiresDays(expiresDays);
        return Result.success(me);
    }

    @Auth
    @Operation(summary = "BGM授权回调")
    @PostMapping("/bgm/oauth/callback")
    public Result<Void> callback(@RequestParam("code") String code) {
        BgmAuth.authorize(code);
        return Result.success("授权成功, 现在你可以关闭此窗口");
    }
}
