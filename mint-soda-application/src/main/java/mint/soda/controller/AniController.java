package mint.soda.controller;

import mint.soda.annotation.Auth;
import mint.soda.commons.ExceptionUtils;
import mint.soda.entity.Ani;
import mint.soda.entity.ListAni;
import mint.soda.entity.RssStatus;
import mint.soda.entity.ReverseMatchAssignment;
import mint.soda.entity.dto.GlobalRuleSyncDTO;
import mint.soda.entity.dto.IdDTO;
import mint.soda.entity.dto.ImportAniDataDTO;
import mint.soda.entity.dto.RssToAniDTO;
import mint.soda.entity.dto.ReverseMatchTestDTO;
import mint.soda.entity.web.Result;
import mint.soda.service.AniService;
import mint.soda.task.RssTask;
import mint.soda.util.other.AniUtil;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@Slf4j
@RestController
public class AniController extends BaseController {
    @Resource
    private AniService aniService;

    @Auth
    @Operation(summary = "添加订阅")
    @PostMapping("/addAni")
    public Result<Void> addAni(@RequestBody Ani ani,
                               @RequestParam(value = "override", defaultValue = "false") Boolean override) {
        aniService.addAni(ani, override);
        return Result.success("添加订阅成功");
    }

    @Auth
    @Operation(summary = "修改订阅")
    @PostMapping("/setAni")
    public Result<Void> setAni(@RequestBody Ani ani) {
        aniService.setAni(ani);
        return Result.success("修改成功");
    }

    @Auth
    @Operation(summary = "删除订阅")
    @PostMapping("/deleteAni")
    public Result<Void> deleteAni(@RequestBody List<String> ids, @RequestParam("deleteFiles") Boolean deleteFiles) {
        aniService.deleteAni(ids, deleteFiles);
        return Result.success("删除订阅成功");
    }

    @Auth
    @Operation(summary = "仅修改指定订阅的反匹配规则、字幕组状态及偏移")
    @PostMapping("/setReverseMatch")
    public Result<List<ReverseMatchAssignment>> setReverseMatch(@RequestBody Ani patch) {
        return Result.success(aniService.setReverseMatch(patch)).setMessage("反匹配规则已保存");
    }

    @Auth
    @Operation(summary = "按标题测试反匹配，返回每个标题命中的所有字幕组")
    @PostMapping("/testReverseMatch")
    public Result<List<List<String>>> testReverseMatch(@RequestBody ReverseMatchTestDTO request) {
        return Result.success(aniService.testReverseMatch(request));
    }

    @Auth
    @Operation(summary = "同步全局规则到所有订阅")
    @PostMapping("/syncGlobalRules")
    public Result<Map<String, Object>> syncGlobalRules(@RequestBody GlobalRuleSyncDTO dto) {
        Map<String, Object> result = aniService.syncGlobalRules(dto);
        int updated = ((Number) result.getOrDefault("updated", 0)).intValue();
        return Result.success(r -> {
            r.setMessage("已同步 " + updated + " 条订阅");
            r.setData(result);
        });
    }

    @Auth
    @Operation(summary = "订阅列表")
    @PostMapping("/listAni")
    public Result<ListAni> listAni(@RequestParam(value = "sort", required = false) String sort) {
        ListAni listAni = aniService.listAni(sort);
        return Result.success(listAni);
    }

    @Auth
    @Operation(summary = "更新总集数")
    @PostMapping("/updateTotalEpisodeNumber")
    public Result<Void> updateTotalEpisodeNumber(@RequestParam("force") Boolean force, @RequestBody List<String> ids) {
        aniService.updateTotalEpisodeNumber(force, ids);
        return Result.success("已开始更新总集数");
    }

    @Auth
    @Operation(summary = "批量 启用/禁用 订阅")
    @PostMapping("/batchEnable")
    public Result<Void> batchEnable(@RequestParam("value") Boolean value, @RequestBody List<String> ids) {
        aniService.batchEnable(value, ids);
        return Result.success("修改完成");
    }

    @Auth
    @Operation(summary = "刷新全部订阅")
    @PostMapping("/refreshAll")
    public Result<Void> refreshAll() {
        aniService.refreshAll();
        return Result.success("已开始刷新RSS");
    }

    @Auth
    @Operation(summary = "刷新订阅")
    @PostMapping("/refreshAni")
    public Result<Void> refreshAni(@RequestBody IdDTO dto) {
        aniService.refreshAni(dto);
        return Result.success("已开始刷新RSS");
    }

    /**
     * 获取实时刷新进度，避免缓存给轮询返回旧状态。
     */
    @Auth
    @Operation(summary = "获取RSS刷新状态")
    @GetMapping("/rssStatus")
    public Result<RssStatus> rssStatus(HttpServletResponse response) {
        setCacheControl(response, 0);
        return Result.success(RssTask.RSS_STATUS);
    }

    @Auth
    @Operation(summary = "将RSS转换为订阅")
    @PostMapping("/rssToAni")
    public Result<Ani> rssToAni(@RequestBody RssToAniDTO dto) {
        try {
            Ani newAni = AniUtil.getAni(dto);
            return Result.success(newAni);
        } catch (Exception e) {
            String message = ExceptionUtils.getMessage(e);
            log.error(message, e);
            return Result.error("RSS解析失败 {}", message);
        }
    }

    @Auth
    @Operation(summary = "预览订阅")
    @PostMapping("/previewAni")
    public Result<Map<String, Object>> previewAni(@RequestBody Ani ani) {
        Map<String, Object> map = aniService.previewAni(ani);
        return Result.success(map);
    }

    @Auth
    @Operation(summary = "获取订阅的下载位置")
    @PostMapping("/downloadPath")
    public Result<Map<String, Object>> downloadPath(@RequestBody Ani ani) {
        Map<String, Object> map = aniService.downloadPath(ani);
        return Result.success(map);
    }

    @Auth
    @Operation(summary = "导入订阅")
    @PostMapping("/importAni")
    public Result<Void> importAni(@RequestBody ImportAniDataDTO dto) {
        aniService.importAni(dto);
        return Result.success("导入成功");
    }

    @Auth
    @Operation(summary = "刷新封面")
    @PostMapping("/refreshCover")
    public Result<String> refreshCover(@RequestBody Ani ani) {
        String s = AniUtil.saveCover(ani.getImage(), true);
        return Result.success(r -> r.setData(s));
    }

}
