package cn.net.rjnetwork.xianyu.manager.clouddisk.service;

import cn.net.rjnetwork.xianyu.manager.clouddisk.client.OpenListClient;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 虚拟发货「网盘素材池」服务 —— 衔接 虚拟发货/网盘文件 与 网盘存储(OpenList)。
 *
 * <p>设计：素材池 = OpenList 实例内的固定目录 /xianyu-virtual-ship。
 * 所有发货文件直接落在这棵 OpenList 树上（真数据），本地 cloud_storage_account/
 * cloud_storage_file 表降级为历史审计，不再是发货链路的必经路由。</p>
 *
 * <p>发货链路（AutoShipService / VirtualShipService 的 FILE 类型）：
 * 商品配置的文件路径若已在素材池 → 直接生成外链；若是本地文件 → 上传进素材池再外链。</p>
 */
@Service
public class ShipMaterialService {

    /** 素材池固定目录（OpenList 内路径）。 */
    public static final String MATERIAL_ROOT = "/xianyu-virtual-ship";

    private final OpenListClient openListClient;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public ShipMaterialService(OpenListClient openListClient) {
        this.openListClient = openListClient;
    }

    // ============== 素材池列表 ==============

    /**
     * 列出素材池目录下的全部条目（文件 + 子目录）。
     * 目录不存在时先尝试自动创建，保证「虚拟发货→网盘文件」tab 永远有可用池子。
     */
    public Map<String, Object> listMaterial() throws IOException {
        // 首次使用素材池目录可能尚不存在：OpenList 对不存在的目录可能抛 HTTP 异常，也可能 HTTP200 + body code!=200
        String json = tryListPool();
        JsonNode root = objectMapper.readTree(json);
        int code = root.path("code").asInt(200);
        if (code != 200) {
            try {
                openListClient.mkdir(MATERIAL_ROOT);
            } catch (Exception ignored) {
            }
            json = openListClient.listFiles(MATERIAL_ROOT);
            root = objectMapper.readTree(json);
            code = root.path("code").asInt(200);
            if (code != 200) {
                throw new IOException("列出素材池失败: " + root.path("message").asText("未知错误"));
            }
        }
        JsonNode data = root.path("data");
        List<Map<String, Object>> entries = new ArrayList<>();
        JsonNode content = data.path("content");
        if (content.isArray()) {
            for (JsonNode item : content) {
                Map<String, Object> m = new LinkedHashMap<>();
                String name = item.path("name").asText("");
                boolean isDir = item.path("is_dir").asBoolean(false);
                String full = MATERIAL_ROOT + "/" + name;
                m.put("name", name);
                m.put("path", full);
                m.put("isDir", isDir);
                m.put("size", item.path("size").asLong(0));
                m.put("modified", item.path("modified").asLong(0));
                m.put("type", item.path("type").asInt(0));
                entries.add(m);
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("root", MATERIAL_ROOT);
        result.put("files", entries);
        result.put("total", data.path("total").asInt(entries.size()));
        result.put("provider", data.path("provider").asText(""));
        return result;
    }

    // ============== 上传 / 分享 ==============

    /** 上传单个文件到素材池（自动建目录），返回落盘后的信息。 */
    public Map<String, Object> upload(MultipartFile file) throws IOException {
        if (file == null || file.isEmpty()) {
            throw new IOException("上传文件为空");
        }
        String safeName = safeName(file.getOriginalFilename());
        try {
            openListClient.mkdir(MATERIAL_ROOT);
        } catch (Exception ignored) {
            // 目录已存在
        }
        String json = openListClient.uploadFile(MATERIAL_ROOT, safeName, file.getBytes());
        JsonNode root = objectMapper.readTree(json);
        int code = root.path("code").asInt(200);
        if (code != 200) {
            throw new IOException("上传失败: " + root.path("message").asText("未知错误"));
        }
        String full = MATERIAL_ROOT + "/" + safeName;
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", safeName);
        m.put("path", full);
        m.put("size", file.getSize());
        m.put("link", buildLink(full));
        return m;
    }

    /** 生成某素材池文件的外链（/d/ 直链，逐段 URL 编码）。 */
    public String buildLink(String path) {
        String p = path.startsWith("/") ? path : "/" + path;
        StringBuilder sb = new StringBuilder(openListClient.getPublicBaseUrl());
        sb.append("/d");
        for (String seg : p.split("/")) {
            if (seg.isEmpty()) continue;
            sb.append("/").append(URLEncoder.encode(seg, StandardCharsets.UTF_8).replace("+", "%20"));
        }
        return sb.toString();
    }

    /** 对素材池内某文件生成分享信息（OpenList /d/ 直链无提取码，extractCode 恒为空串）。 */
    public Map<String, Object> share(String path) throws IOException {
        String p = normalizePoolPath(path);
        if (!openListClient.fileExists(p)) {
            throw new IOException("素材池内未找到文件: " + p);
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("path", p);
        m.put("name", p.substring(p.lastIndexOf("/") + 1));
        m.put("link", buildLink(p));
        m.put("extractCode", "");
        return m;
    }

    /** 删除素材池内某文件/目录。 */
    public void delete(String path) throws IOException {
        String p = normalizePoolPath(path);
        openListClient.delete(List.of(p));
    }

    // ============== 发货链路接入 ==============

    /**
     * FILE 发货统一入口：把商品配置的文件路径解析为「素材池内文件的外链」。
     *
     * 解析顺序：
     * 1. 路径已在素材池内（含子目录）且存在 → 直接外链；
     * 2. 相对文件名 / 其他绝对路径 → 素材池根下找同名文件，存在则外链（同名复用，避免每单重传）；
     * 3. 本地磁盘文件存在 → 上传进素材池根目录后外链；
     * 4. 都没有 → 抛异常，提示先上传素材。
     */
    public Map<String, String> resolveDeliveryLink(String filePath) throws IOException {
        if (filePath == null || filePath.isBlank()) {
            throw new IllegalStateException("FILE 发货失败: 商品文件路径为空");
        }
        String configured = filePath.trim();

        // 1) 已经是素材池路径（含子目录）
        if (configured.startsWith(MATERIAL_ROOT + "/") && openListClient.fileExists(configured)) {
            return linkResult(configured);
        }
        // 2) 相对文件名 / 其他绝对路径 → 素材池根下找同名
        String baseName = safeName(configured.substring(configured.lastIndexOf("/") + 1));
        String poolPath = MATERIAL_ROOT + "/" + baseName;
        if (openListClient.fileExists(poolPath)) {
            return linkResult(poolPath);
        }
        // 3) 本地文件 → 上传进素材池
        java.io.File local = new java.io.File(configured);
        if (local.isFile()) {
            byte[] bytes = java.nio.file.Files.readAllBytes(local.toPath());
            try {
                openListClient.mkdir(MATERIAL_ROOT);
            } catch (Exception ignored) {
            }
            String json = openListClient.uploadFile(MATERIAL_ROOT, baseName, bytes);
            JsonNode root = objectMapper.readTree(json);
            int code = root.path("code").asInt(200);
            if (code != 200) {
                throw new IOException("FILE 发货失败: 上传素材到 OpenList 失败: " + root.path("message").asText("未知错误"));
            }
            return linkResult(poolPath);
        }
        throw new IllegalStateException("FILE 发货失败: 素材池内未找到「" + configured + "」，且本地文件不存在；"
                + "请先到 虚拟发货→网盘文件 上传素材，或在商品发货配置中改为素材池内已有文件");
    }

    private String tryListPool() throws IOException {
        try {
            return openListClient.listFiles(MATERIAL_ROOT);
        } catch (IOException e) {
            try {
                openListClient.mkdir(MATERIAL_ROOT);
            } catch (Exception ignored) {
            }
            return openListClient.listFiles(MATERIAL_ROOT);
        }
    }

    private Map<String, String> linkResult(String path) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("path", path);
        m.put("name", path.substring(path.lastIndexOf("/") + 1));
        m.put("link", buildLink(path));
        m.put("extractCode", "");
        return m;
    }

    /** 素材池内路径安全校验：只允许 MATERIAL_ROOT 下的路径，防目录穿越。 */
    public String normalizePoolPath(String path) {
        String p = (path == null ? "" : path.trim());
        if (p.isEmpty()) {
            throw new IllegalArgumentException("路径为空");
        }
        if (p.startsWith(MATERIAL_ROOT)) {
            p = p.substring(MATERIAL_ROOT.length());
            if (p.startsWith("/")) p = p.substring(1);
        } else if (p.startsWith("/")) {
            p = p.substring(1);
        }
        if (p.isEmpty() || p.contains("..")) {
            throw new IllegalArgumentException("非法素材池路径: " + path);
        }
        return MATERIAL_ROOT + "/" + p;
    }

    private String safeName(String raw) {
        String n = raw == null ? "" : raw.trim();
        int i = n.lastIndexOf('/');
        if (i >= 0) n = n.substring(i + 1);
        i = n.lastIndexOf((char) 92);
        if (i >= 0) n = n.substring(i + 1);
        return n.isBlank() ? "unnamed" : n;
    }
}
