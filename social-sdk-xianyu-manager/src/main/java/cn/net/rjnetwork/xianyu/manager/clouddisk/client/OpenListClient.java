package cn.net.rjnetwork.xianyu.manager.clouddisk.client;

import cn.net.rjnetwork.xianyu.manager.config.OpenListProperties;
import org.springframework.stereotype.Component;

import java.io.*;
import java.net.*;
import java.util.*;

@Component
public class OpenListClient {

    private final OpenListProperties properties;
    private String token;
    private long tokenExpireTime = 0;

    public OpenListClient(OpenListProperties properties) {
        this.properties = properties;
    }

    /**
     * OpenList 的 Authorization 头要求<b>裸 token</b>。
     * 实测：{@code Authorization: <token>} 返回 200；
     * {@code Authorization: Bearer <token>} 返回 401 {"message":"token is invalidated"}。
     */
    private String getBaseUrl() {
        return stripTrailingSlash(properties.getUrl());
    }

    /** 暴露给 Service 使用 */
    /**
     * 去掉 URL 尾部斜杠。
     * <p>原先用 {@code replaceFirst("/$", "")}，在栈空间较小的线程上
     * Pattern 编译会抛 {@code Stack overflow during pattern compilation}，
     * 导致 OpenList 全部接口（含网盘文件列举）失败；此逻辑无需正则。</p>
     */
    private static String stripTrailingSlash(String url) {
        if (url == null || url.isEmpty()) {
            return url;
        }
        int end = url.length();
        while (end > 0 && url.charAt(end - 1) == '/') {
            end--;
        }
        return url.substring(0, end);
    }

    public String getBaseUrlPublic() {
        return getBaseUrl();
    }

    // ============== 认证 ==============

    /**
     * 对外分享链接使用的可访问基址。优先 openlist.public-url（如 http://192.168.1.252:5244），
     * 未配置则回落到 openlist.url（默认 127.0.0.1:5244，容器外不可达）。
     */
    public String getPublicBaseUrl() {
        String pub = properties.getPublicUrl();
        if (pub != null && !pub.isBlank()) {
            return stripTrailingSlash(pub);
        }
        return getBaseUrl();
    }

    public String login() throws IOException {
        Map<String, String> req = new LinkedHashMap<>();
        req.put("username", properties.getUsername());
        req.put("password", properties.getPassword());

        String resp = postJson("/api/auth/login", req);
        token = extractToken(resp);
        tokenExpireTime = System.currentTimeMillis() + 86400000;
        return token;
    }

    private String extractToken(String json) throws IOException {
        int idx = json.indexOf("\"data\"");
        if (idx < 0) throw new IOException("无法从响应中提取 token");
        int tokenIdx = json.indexOf("\"token\"", idx);
        if (tokenIdx < 0) throw new IOException("无 token 字段");
        int valueStart = json.indexOf("\"", tokenIdx + 7) + 1;
        int valueEnd = json.indexOf("\"", valueStart);
        return json.substring(valueStart, valueEnd);
    }

    private String requireToken() throws IOException {
        if (token == null || System.currentTimeMillis() > tokenExpireTime) {
            return login();
        }
        return token;
    }

    // ============== 文件操作 ==============

    public String listFiles(String path) throws IOException {
        return listFiles(path, null, null);
    }

    /**
     * 列举目录，支持 OpenList 服务端分页。
     * <p>实测（本实例 /localhost）：{@code POST /api/fs/list} 携带
     * {@code page/per_page/natural_page/refresh} 时按页返回，且响应 data 内含
     * {@code total} 字段，可用于前端真实总数；GET 方式不带分页。</p>
     *
     * @param page    页码，从 1 开始；null 表示不分页（沿用旧的 GET 行为）
     * @param perPage 每页条数；null 表示不分页
     */
    public String listFiles(String path, Integer page, Integer perPage) throws IOException {
        if (page == null || perPage == null || page <= 0 || perPage <= 0) {
            return get("/api/fs/list?path=" + URLEncoder.encode(path, "UTF-8"));
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("path", path);
        body.put("page", page);
        body.put("per_page", perPage);
        body.put("natural_page", false);
        body.put("refresh", false);
        return postJson("/api/fs/list", body);
    }

    public String getFile(String path) throws IOException {
        return get("/api/fs/get?path=" + URLEncoder.encode(path, "UTF-8"));
    }

    public void mkdir(String path) throws IOException {
        Map<String, String> req = new LinkedHashMap<>();
        req.put("path", path);
        postJson("/api/fs/mkdir", req);
    }

    public void rename(String path, String newName) throws IOException {
        Map<String, Object> req = new LinkedHashMap<>();
        req.put("path", path);
        req.put("name", newName);
        putJson("/api/fs/rename", req);
    }

    public void move(List<String> paths, String targetDir) throws IOException {
        Map<String, Object> req = new LinkedHashMap<>();
        req.put("paths", paths);
        req.put("target_dir", targetDir);
        putJson("/api/fs/move", req);
    }

    public void copy(List<String> paths, String targetDir) throws IOException {
        Map<String, Object> req = new LinkedHashMap<>();
        req.put("paths", paths);
        req.put("target_dir", targetDir);
        putJson("/api/fs/copy", req);
    }

    public void delete(List<String> paths) throws IOException {
        Map<String, Object> req = new LinkedHashMap<>();
        req.put("paths", paths);
        deleteJson("/api/fs/remove", req);
    }

    /**
     * 判断 OpenList 某文件/目录是否存在。
     * <p>OpenList 对不存在的对象常返回 HTTP 200 + body {@code code!=200}，
     * 故除 HTTP 异常外还需校验 body 中的 code 字段。</p>
     */
    public boolean fileExists(String path) {
        try {
            String json = getFile(path);
            com.fasterxml.jackson.databind.JsonNode root = new com.fasterxml.jackson.databind.ObjectMapper().readTree(json);
            int code = root.path("code").asInt(200);
            return code == 200 && !root.path("data").isNull() && !root.path("data").isMissingNode();
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * 判断某目录是否可列（父目录不存在时 OpenList 会报错 → false）。
     */
    public boolean dirListable(String path) {
        try {
            String json = listFiles(path);
            com.fasterxml.jackson.databind.JsonNode root = new com.fasterxml.jackson.databind.ObjectMapper().readTree(json);
            int code = root.path("code").asInt(200);
            return code == 200;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * 下载文件 - 返回原始字节
     */
    public byte[] downloadFile(String path) throws IOException {
        String url = getBaseUrl() + "/api/fs/download?path=" + URLEncoder.encode(path, "UTF-8");
        URL u = new URL(url);
        HttpURLConnection conn = (HttpURLConnection) u.openConnection();
        conn.setRequestProperty("Authorization", requireToken());
        conn.setRequestMethod("GET");
        conn.setConnectTimeout(30000);
        conn.setReadTimeout(120000);
        int status = conn.getResponseCode();
        if (status != 200) {
            throw new IOException("下载失败: HTTP " + status);
        }
        try (InputStream in = conn.getInputStream();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int n;
            while ((n = in.read(buffer)) != -1) {
                out.write(buffer, 0, n);
            }
            return out.toByteArray();
        }
    }

    /**
     * 上传文件到 OpenList - 使用 /api/fs/put
     */
    public String uploadFile(String path, String filename, byte[] content) throws IOException {
        String fullPath = path + "/" + filename;
        String url = getBaseUrl() + "/api/fs/put?path=" + URLEncoder.encode(fullPath, "UTF-8");
        URL u = new URL(url);
        HttpURLConnection conn = (HttpURLConnection) u.openConnection();
        conn.setRequestMethod("PUT");
        conn.setDoOutput(true);
        conn.setRequestProperty("Authorization", requireToken());
        conn.setRequestProperty("Content-Type", "application/octet-stream");
        conn.setConnectTimeout(30000);
        conn.setReadTimeout(120000);

        try (OutputStream os = conn.getOutputStream()) {
            os.write(content);
        }

        return readResponse(conn);
    }

    /**
     * 上传文件到 OpenList - 接受 MultipartFile
     */
    public String uploadFile(String path, org.springframework.web.multipart.MultipartFile file) throws IOException {
        return uploadFile(path, file.getOriginalFilename(), file.getBytes());
    }

    // ============== 存储管理 (Admin API) ==============

    /**
     * GET /api/admin/storage/list — 列出所有存储挂载
     */
    public String listStorages() throws IOException {
        return get("/api/admin/storage/list");
    }

    /**
     * POST /api/admin/storage/create — 添加存储挂载
     */
    public String createStorage(Map<String, Object> storage) throws IOException {
        // OpenList API expects `config` field to be a JSON string, not nested object
        Object config = storage.get("config");
        if (config instanceof Map) {
            storage = new LinkedHashMap<>(storage);
            storage.put("config", new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(config));
        }
        return postJson("/api/admin/storage/create", storage);
    }

    /**
     * POST /api/admin/storage/update — 更新存储挂载
     */
    public String updateStorage(Map<String, Object> storage) throws IOException {
        Object config = storage.get("config");
        if (config instanceof Map) {
            storage = new LinkedHashMap<>(storage);
            storage.put("config", new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(config));
        }
        return postJson("/api/admin/storage/update", storage);
    }

    /**
     * POST /api/admin/storage/delete?id=xxx — 删除存储挂载
     */
    public String deleteStorage(long id) throws IOException {
        return post("/api/admin/storage/delete?id=" + id);
    }

    /**
     * POST /api/admin/storage/enable?id=xxx — 启用存储挂载
     */
    public String enableStorage(long id) throws IOException {
        return post("/api/admin/storage/enable?id=" + id);
    }

    /**
     * POST /api/admin/storage/disable?id=xxx — 禁用存储挂载
     */
    public String disableStorage(long id) throws IOException {
        return post("/api/admin/storage/disable?id=" + id);
    }

    /**
     * GET /api/admin/driver/info?driver=xxx — 获取驱动配置 schema
     */
    public String getDriverInfo(String driverName) throws IOException {
        return get("/api/admin/driver/info?driver=" + URLEncoder.encode(driverName, "UTF-8"));
    }

    // ============== 存储挂载（分页 / 详情 / 重载 / 全量驱动） ==============

    /**
     * GET /api/admin/storage/list — 分页获取挂载，保留 OpenList 的 total 便于后台翻页
     */
    public String listStoragesPaged(int page, int perPage, String orderby,
                                    String orderDirection, String searchName,
                                    String searchDriver) throws IOException {
        StringBuilder q = new StringBuilder("/api/admin/storage/list?page=").append(page)
            .append("&per_page=").append(perPage);
        q.append("&orderby=").append(enc(orderby == null || orderby.isEmpty() ? "order" : orderby));
        q.append("&order_direction=").append(enc(orderDirection == null || orderDirection.isEmpty() ? "ASC" : orderDirection));
        q.append("&search_name=").append(enc(searchName == null ? "" : searchName));
        q.append("&search_driver=").append(enc(searchDriver == null ? "" : searchDriver));
        return get(q.toString());
    }

    /**
     * GET /api/admin/storage/get?id=xxx — 单个挂载详情（编辑前取原始 config/other）
     */
    public String getStorage(long id) throws IOException {
        return get("/api/admin/storage/get?id=" + id);
    }

    /**
     * POST /api/admin/storage/load_all — 重新加载全部存储挂载
     */
    public String loadAllStorages() throws IOException {
        return post("/api/admin/storage/load_all");
    }

    /**
     * GET /api/admin/driver/list — OpenList 实际支持的全部驱动名
     */
    public String listAllDrivers() throws IOException {
        return get("/api/admin/driver/list");
    }

    /** POST /api/admin/storage/enable_all — 全部启用挂载 */
    public String enableAllStorages() throws IOException {
        return post("/api/admin/storage/enable_all");
    }

    /** POST /api/admin/storage/disable_all — 全部停用挂载 */
    public String disableAllStorages() throws IOException {
        return post("/api/admin/storage/disable_all");
    }

    private static String enc(String v) {
        try {
            return URLEncoder.encode(v, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            return "";
        }
    }

    // ============== 站点设置 / 用户管理（OpenList v4.2.9 实测路由） ==============

    /** GET /api/admin/setting/list?sgid=-1 — 全部分组设置项（含 type/options/help/group 元数据） */
    public String listSettings(int sgid) throws IOException {
        return get("/api/admin/setting/list?sgid=" + sgid);
    }

    /**
     * POST /api/admin/setting/save — 批量保存设置
     * <p>该版本 body 必须是 SettingItem <b>数组</b>；实测传对象会报
     * {@code []model.SettingItem: decode slice}。list 返回的 flag 字段名在此保留原样。</p>
     */
    public String saveSettings(java.util.List<java.util.Map<String, Object>> items) throws IOException {
        return postJsonBody("/api/admin/setting/save", items);
    }

    /** POST /api/admin/setting/delete — 删除自定义设置项（body {"key":...}） */
    public String deleteSetting(String key) throws IOException {
        java.util.Map<String, Object> req = new java.util.LinkedHashMap<>();
        req.put("key", key);
        return postJson("/api/admin/setting/delete", req);
    }

    /** GET /api/admin/user/list — 用户分页列表 */
    public String listUsers(int page, int perPage) throws IOException {
        return get("/api/admin/user/list?page=" + page + "&per_page=" + perPage);
    }

    /** GET /api/admin/user/get?id= — 单个用户（响应含 password 哈希，出口需过滤） */
    public String getUser(long id) throws IOException {
        return get("/api/admin/user/get?id=" + id);
    }

    /** POST /api/admin/user/create */
    public String createUser(java.util.Map<String, Object> user) throws IOException {
        return postJson("/api/admin/user/create", user);
    }

    /** POST /api/admin/user/update */
    public String updateUser(java.util.Map<String, Object> user) throws IOException {
        return postJson("/api/admin/user/update", user);
    }

    /**
     * POST /api/admin/user/delete?id= — 删除用户
     * <p>实测 id 走 query，body 里的 id 会被忽略并报 {@code strconv.Atoi parsing ""}。</p>
     */
    public String deleteUser(long id) throws IOException {
        return post("/api/admin/user/delete?id=" + id);
    }

    // ============== HTTP 底层 ==============

    private String get(String endpoint) throws IOException {
        URL u = new URL(getBaseUrl() + endpoint);
        HttpURLConnection conn = (HttpURLConnection) u.openConnection();
        conn.setRequestMethod("GET");
        conn.setRequestProperty("Authorization", requireToken());
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(30000);
        return readResponse(conn);
    }

    private String post(String endpoint) throws IOException {
        URL u = new URL(getBaseUrl() + endpoint);
        HttpURLConnection conn = (HttpURLConnection) u.openConnection();
        conn.setRequestMethod("POST");
        conn.setRequestProperty("Authorization", requireToken());
        conn.setDoOutput(true);
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(30000);
        return readResponse(conn);
    }

    private String postJson(String endpoint, Map<String, ?> body) throws IOException {
        return postJsonBody(endpoint, body);
    }

    /** 可发送对象或数组的 JSON POST（setting/save 需要数组体） */
    private String postJsonBody(String endpoint, Object body) throws IOException {
        URL u = new URL(getBaseUrl() + endpoint);
        HttpURLConnection conn = (HttpURLConnection) u.openConnection();
        conn.setRequestMethod("POST");
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", "application/json");
        // 关键修复：登录接口自身不能触发 requireToken()，否则形成
        // login() -> postJson() -> requireToken() -> login() 无限递归，
        // 表现为 java.lang.StackOverflowError（Handler dispatch failed），
        // OpenList 所有文件/存储接口因此从未可用。
        if (!endpoint.startsWith("/api/auth/")) {
            conn.setRequestProperty("Authorization", requireToken());
        }
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(30000);

        String json = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(body);
        try (OutputStream os = conn.getOutputStream()) {
            os.write(json.getBytes("UTF-8"));
        }

        return readResponse(conn);
    }

    private String putJson(String endpoint, Map<String, ?> body) throws IOException {
        URL u = new URL(getBaseUrl() + endpoint);
        HttpURLConnection conn = (HttpURLConnection) u.openConnection();
        conn.setRequestMethod("PUT");
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", "application/json");
        conn.setRequestProperty("Authorization", requireToken());
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(30000);

        String json = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(body);
        try (OutputStream os = conn.getOutputStream()) {
            os.write(json.getBytes("UTF-8"));
        }

        return readResponse(conn);
    }

    private void deleteJson(String endpoint, Map<String, ?> body) throws IOException {
        URL u = new URL(getBaseUrl() + endpoint);
        HttpURLConnection conn = (HttpURLConnection) u.openConnection();
        conn.setRequestMethod("DELETE");
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", "application/json");
        conn.setRequestProperty("Authorization", requireToken());
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(30000);

        String json = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(body);
        try (OutputStream os = conn.getOutputStream()) {
            os.write(json.getBytes("UTF-8"));
        }

        readResponse(conn);
    }

    private String readResponse(HttpURLConnection conn) throws IOException {
        int status = conn.getResponseCode();
        InputStream is = (status >= 200 && status < 300) ? conn.getInputStream() : conn.getErrorStream();
        if (is == null) throw new IOException("未知错误");

        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(is))) {
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line);
            }
        }
        if (status >= 400) {
            throw new IOException("HTTP " + status + ": " + sb.toString());
        }
        return sb.toString();
    }
}
