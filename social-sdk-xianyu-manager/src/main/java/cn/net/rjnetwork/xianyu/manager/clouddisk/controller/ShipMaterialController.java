package cn.net.rjnetwork.xianyu.manager.clouddisk.controller;

import cn.net.rjnetwork.xianyu.manager.clouddisk.service.ShipMaterialService;
import cn.net.rjnetwork.xianyu.manager.common.ApiResponse;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Map;

/**
 * 虚拟发货「网盘素材池」接口 —— 素材池 = OpenList 内固定目录 /xianyu-virtual-ship。
 *
 * <p>本控制器把 虚拟发货/网盘文件 tab 与 网盘存储(OpenList 实例) 真正衔接起来：
 * 列表/上传/分享/删除 全部直接作用于 OpenList 实例（真数据），
 * 不再依赖本地 cloud_storage_account / cloud_storage_file 表。</p>
 */
@RestController
@RequestMapping("/api/cloud-storage/openlist/ship-material")
public class ShipMaterialController {

    private final ShipMaterialService shipMaterialService;

    public ShipMaterialController(ShipMaterialService shipMaterialService) {
        this.shipMaterialService = shipMaterialService;
    }

    /** GET /api/cloud-storage/openlist/ship-material — 列出素材池全部条目 */
    @GetMapping
    public ApiResponse<Map<String, Object>> list() {
        try {
            return ApiResponse.ok(shipMaterialService.listMaterial());
        } catch (IOException e) {
            return ApiResponse.error("列出素材池失败: " + e.getMessage());
        }
    }

    /** POST /api/cloud-storage/openlist/ship-material/upload — 上传文件到素材池 */
    @PostMapping("/upload")
    public ApiResponse<Map<String, Object>> upload(@RequestParam MultipartFile file) {
        try {
            return ApiResponse.ok(shipMaterialService.upload(file));
        } catch (IOException e) {
            return ApiResponse.error("上传失败: " + e.getMessage());
        }
    }

    /** POST /api/cloud-storage/openlist/ship-material/share {path} — 生成素材池文件的外链 */
    @PostMapping("/share")
    public ApiResponse<Map<String, Object>> share(@RequestBody Map<String, String> params) {
        try {
            String path = params.get("path") != null ? params.get("path") : params.get("name");
            return ApiResponse.ok(shipMaterialService.share(path));
        } catch (Exception e) {
            return ApiResponse.error("生成外链失败: " + e.getMessage());
        }
    }

    /** POST /api/cloud-storage/openlist/ship-material/delete {path} — 删除素材池内文件 */
    @PostMapping("/delete")
    public ApiResponse<String> delete(@RequestBody Map<String, String> params) {
        try {
            shipMaterialService.delete(params.get("path"));
            return ApiResponse.ok("删除成功");
        } catch (Exception e) {
            return ApiResponse.error("删除失败: " + e.getMessage());
        }
    }
}
