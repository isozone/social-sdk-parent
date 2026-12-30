package cn.net.rjnetwork.xianyu.manager.product.service;

import cn.net.rjnetwork.xianyu.api.*;
import cn.net.rjnetwork.xianyu.manager.account.model.XianyuAccount;
import cn.net.rjnetwork.xianyu.manager.account.service.AccountService;
import cn.net.rjnetwork.xianyu.manager.config.AsyncConfig;
import cn.net.rjnetwork.xianyu.manager.notify.NotifyEvent;
import cn.net.rjnetwork.xianyu.manager.product.dto.ProductCreateRequest;
import cn.net.rjnetwork.xianyu.manager.product.dto.ProductUpdateRequest;
import cn.net.rjnetwork.xianyu.manager.product.mapper.ProductMapper;
import cn.net.rjnetwork.xianyu.manager.product.model.XianyuProduct;
import cn.net.rjnetwork.xianyu.manager.product.service.SyncProgressService;
import cn.net.rjnetwork.xianyu.manager.product.service.SyncProgressService.Progress;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileOutputStream;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class ProductService {

    private static final Logger logger = LoggerFactory.getLogger(ProductService.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    /** 兜底默认类目 ID（闲鱼 PC 发布页 p_publish-index.js 硬编码默认值，AI 推荐失效时用） */
    private static final String DEFAULT_FALLBACK_CAT_ID = "50023914";

    private final ProductMapper productMapper;
    private final AccountService accountService;
    private final SyncProgressService syncProgressService;
    @org.springframework.beans.factory.annotation.Autowired
    private cn.net.rjnetwork.xianyu.manager.sdk.XianyuMtopClientFactory xianyuMtopClientFactory;

    @org.springframework.beans.factory.annotation.Autowired
    private org.springframework.context.ApplicationEventPublisher eventPublisher;

    /** 商品数量/状态变化后立即失效运营看板缓存，避免继续展示旧的 52 在售。 */
    @org.springframework.beans.factory.annotation.Autowired
    private cn.net.rjnetwork.xianyu.manager.monitor.service.MonitorService monitorService;

    @Value("${file.upload-dir:./data/uploads}")
    private String uploadDir;

    @Value("${file.upload-url-prefix:/uploads}")
    private String uploadUrlPrefix;

    public ProductService(ProductMapper productMapper, AccountService accountService,
                          SyncProgressService syncProgressService) {
        this.productMapper = productMapper;
        this.accountService = accountService;
        this.syncProgressService = syncProgressService;
    }

    /**
     * 落盘上传文件并返回可访问 URL。
     * 真实场景可替换为 OSS / 网盘直传，当前实现为本地落盘 + 静态资源映射。
     */
    public String storeFile(MultipartFile file) throws Exception {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("file is empty");
        }
        String original = file.getOriginalFilename() != null ? file.getOriginalFilename() : "file";
        String ext = "";
        int dot = original.lastIndexOf('.');
        if (dot >= 0) ext = original.substring(dot).toLowerCase();
        List<String> imgExts = List.of(".jpg", ".jpeg", ".png", ".gif", ".webp", ".bmp");
        List<String> videoExts = List.of(".mp4", ".mov", ".avi", ".mkv", ".webm");
        if (!imgExts.contains(ext) && !videoExts.contains(ext)) {
            throw new IllegalArgumentException("unsupported file type: " + ext);
        }

        File dir = new File(uploadDir);
        if (!dir.exists()) dir.mkdirs();
        String storedName = UUID.randomUUID().toString().replace("-", "") + ext;
        File target = new File(dir, storedName);
        try (FileOutputStream fos = new FileOutputStream(target)) {
            fos.write(file.getBytes());
        }
        return uploadUrlPrefix + "/" + storedName;
    }

    public Page<XianyuProduct> listPage(int pageNum, int pageSize, Long accountId, String keyword, String status) {
        Page<XianyuProduct> page = new Page<>(pageNum, pageSize);
        LambdaQueryWrapper<XianyuProduct> wrapper = new LambdaQueryWrapper<>();
        if (accountId != null) {
            wrapper.eq(XianyuProduct::getAccountId, accountId);
        }
        if (keyword != null && !keyword.isBlank()) {
            wrapper.like(XianyuProduct::getTitle, keyword);
        }
        if (status != null && !status.isBlank()) {
            wrapper.eq(XianyuProduct::getStatus, status);
        }
        // 状态聚合：在售始终在前，草稿/其他状态居中，下架始终置底；组内按更新时间倒序。
        wrapper.last("ORDER BY CASE WHEN status = 'ON_SALE' THEN 0 "
                + "WHEN status = 'OFF_SALE' THEN 2 ELSE 1 END ASC, updated_at DESC");
        productMapper.selectPage(page, wrapper);
        return page;
    }

    public XianyuProduct getById(Long id) {
        return productMapper.selectById(id);
    }

    /**
     * 创建商品并真发布到闲鱼 — 完整闭环
     * <p>真实抓包来源：参考项目 /Users/vim/Desktop/codes/github/XianYuApis/goofish_apis.py 的 public() 方法，
     * 链上 4 个 mtop 接口：recommendCategory → getDefaultLocation → publishItem（图片上传走外部，此处跳过）。</p>
     *
     * <p><b>发布闭环</b>（参考 XianYuApis 真抓）：本地落 DRAFT → 调闲鱼发布链 → 拿闲鱼返回 →
     * 回写本地 status=ON_SALE + itemId → 调 syncFromXianyu 同步完整信息（浏览量/分类/图片等）。</p>
     *
     * <p><b>图片限制</b>：闲鱼平台硬性要求商品必须有图片，无图发布会被拒
     * （FAIL_BIZ_ITEM_NO_PICS）。本地 URL（/uploads/xxx.jpg）会先上传到闲鱼 CDN
     * （stream-upload.goofish.com）拿到 alicdn URL 再传给 publishItem；
     * 若调用方已通过其他方式拿到闲鱼 CDN 图片 URL，直接传进来即可。
     * 若最终 imageInfoList 为空（未传图或全部上传失败），create 提前抛
     * IllegalArgumentException 友好提示，不会调 publishItem。</p>
     *
     * <p><b>发布 ≠ 上架已下架商品</b>：发布会生成新 itemId，原商品的浏览量/收藏/历史成交清零。
     * 这是闲鱼平台设计，不是 SDK 限制。</p>
     */
    @Transactional
    public XianyuProduct create(ProductCreateRequest request) {
        // 1. 先校验账号（accountId 非空 + 存在 + cookie 有效），再落库，
        //    避免 null accountId 触发 NOT NULL 约束异常冒泡成 500。
        Long accountId = request.getAccountId();
        if (accountId == null) {
            throw new IllegalArgumentException("请选择闲鱼账号");
        }
        XianyuAccount account = accountService.getById(accountId);
        if (account == null) {
            throw new IllegalArgumentException("账号不存在: " + accountId);
        }
        if (account.getCookieHeader() == null || account.getCookieHeader().isBlank()) {
            throw new IllegalStateException("账号未登录或 Cookie 已过期，请重新扫码登录: " + accountId);
        }

        // 2. 本地先落 DRAFT 记录（保留请求痕迹，万一发布失败也有本地草稿可查）
        XianyuProduct product = new XianyuProduct();
        product.setAccountId(accountId);
        product.setTitle(request.getTitle());
        product.setPrice(request.getPrice());
        product.setOriginalPrice(request.getOriginalPrice());
        product.setStock(request.getStock());
        product.setCategoryId(request.getCategoryId());
        product.setDescription(request.getDescription());
        product.setImages(toJsonArray(request.getImages()));
        product.setVideos(toJsonArray(request.getVideos()));
        // 虚拟商品字段回写，否则落库默认 PHYSICAL、发货信息丢失
        product.setGoodsType(request.getGoodsType() != null ? request.getGoodsType() : "PHYSICAL");
        product.setDeliverType(request.getDeliverType());
        product.setDeliverContentTemplate(request.getDeliverContentTemplate());
        product.setStatus("DRAFT");
        product.setViewCount(0);
        product.setFavoriteCount(0);
        product.setCreatedAt(LocalDateTime.now());
        product.setUpdatedAt(LocalDateTime.now());
        productMapper.insert(product);

        // 3. 构造 SDK：MtopApiClient + PublishApiService
        XianyuMtopApiClient mtopClient = xianyuMtopClientFactory.create(account);
        XianyuPublishApiService publishApi = new XianyuPublishApiService(mtopClient);

        // 4. 步骤 A：AI 推荐分类（title + 图片信息；图片信息从本地 images URL 拼不出闲鱼 CDN 的 url/height/width，传空让 AI 只按标题推荐）
        // 真接口：mtop.taobao.idle.kgraph.property.recommend v2.0（闲鱼 PC 发布页 p_publish-index.js 真抓验证）
        // 响应路径：data.categoryPredictResult，含 catId/catName/channelCatId/tbCatId（部分版本带 leafId）
        JsonNode catResp = publishApi.recommendCategory(
                request.getTitle() != null ? request.getTitle() : "",
                new ArrayList<>()
        );
        if (logger.isDebugEnabled()) {
            logger.debug("[PUBLISH] recommendCategory resp: {}", catResp);
        }
        Map<String, String> catDTO = buildItemCatDTO(catResp, request.getCategoryId());
        // buildItemCatDTO 内已用默认类目兜底（DEFAULT_FALLBACK_CAT_ID=50023914），
        // 这里只剩 informational 日志，不再直接抛错——闲鱼 AI 推荐偶发失效时用默认类目让发布先通
        if (logger.isDebugEnabled()) {
            logger.debug("[PUBLISH] final itemCatDTO: {}", catDTO);
        }

        // 5. 步骤 B：拿默认所在地（itemAddrDTO 必填）
        JsonNode locResp = publishApi.getDefaultLocation();
        Map<String, Object> addrDTO = new LinkedHashMap<>();
        JsonNode addrNode = locResp != null ? locResp.path("data").path("commonAddresses") : null;
        if (addrNode != null && addrNode.isArray() && addrNode.size() > 0) {
            JsonNode first = addrNode.get(0);
            addrDTO.put("area", pickText(first, "area"));
            addrDTO.put("city", pickText(first, "city"));
            addrDTO.put("divisionId", pickText(first, "divisionId"));
            // gps = "经度,纬度"（逗号拼接）
            String longitude = pickText(first, "longitude");
            String latitude = pickText(first, "latitude");
            if (!longitude.isEmpty() && !latitude.isEmpty()) {
                addrDTO.put("gps", longitude + "," + latitude);
            }
            addrDTO.put("poiId", pickText(first, "poiId"));
            addrDTO.put("poi", pickText(first, "poi"));
        }

        // 6. 步骤 C：图片真上传闲鱼 CDN（stream-upload.goofish.com），拿 url+pix → 拼 imageInfoList
        // 前端传的 images 是本地上传后的 URL（/uploads/xxx.jpg），闲鱼 publish 不认本地 URL，
        // 必须先把二进制传到闲鱼 CDN（alicdn.com），拿到的 URL 才能传给 publishItem。
        // 兼容：若前端直接传了闲鱼 CDN URL（alicdn.com），跳过本地上传直接用。
        List<Map<String, Object>> imageInfoList = new ArrayList<>();
        if (request.getImages() != null) {
            for (String imgUrl : request.getImages()) {
                if (imgUrl == null || imgUrl.isBlank()) continue;
                Map<String, Object> img = new LinkedHashMap<>();
                if (imgUrl.contains("alicdn.com")) {
                    // 已经是闲鱼 CDN URL，直接用（宽高未知传 0）
                    img.put("url", imgUrl);
                    img.put("width", 0);
                    img.put("height", 0);
                } else {
                    // 本地 URL（/uploads/xxx.jpg）→ 读文件二进制 → 调 uploadImage 真上传闲鱼 CDN
                    try {
                        XianyuPublishApiService.UploadResult ur = uploadLocalFileToXianyu(publishApi, imgUrl, true);
                        img.put("url", ur.url);
                        img.put("width", ur.width);
                        img.put("height", ur.height);
                    } catch (Exception uploadErr) {
                        // 单张图上传失败不阻塞其余图片，跳过这张继续；
                        // 若全部失败导致 imageInfoList 为空，下方校验会抛友好错误
                        continue;
                    }
                }
                imageInfoList.add(img);
            }
        }

        // 闲鱼平台硬性要求商品必须有图片（无图会返回 FAIL_BIZ_ITEM_NO_PICS）。
        // 若调用方未传图片、或所传图片全部上传闲鱼 CDN 失败，提前给出友好业务错误，
        // 不再往下走视频上传 / publishItem（否则闲鱼抛 NO_PICS 堆栈到前端，体验差）。
        if (imageInfoList.isEmpty()) {
            throw new IllegalArgumentException("闲鱼发布必须有图片，请至少上传一张图片");
        }

        // 视频同理：本地 URL → 调 uploadVideo 真上传闲鱼 CDN → 拿 url
        // 注意：publishItem 的 imageInfoDOList 闲鱼只接图片，视频走单独字段
        // 但 publishItem 当前 data 结构里没有视频字段（XianYuApis public 真抓里也没有），
        // 视频在闲鱼网页版发布页根本无入口，只在闲鱼 App。所以视频先上传到 CDN 拿 url 落本地，
        // 等 publishItem 后续补视频字段（或闲鱼 App 抓包定位真接口）才能传给闲鱼。
        List<String> xianyuVideoUrls = new ArrayList<>();
        if (request.getVideos() != null) {
            for (String videoUrl : request.getVideos()) {
                if (videoUrl == null || videoUrl.isBlank()) continue;
                if (videoUrl.contains("alicdn.com")) {
                    xianyuVideoUrls.add(videoUrl);
                } else {
                    try {
                        XianyuPublishApiService.UploadResult ur = uploadLocalFileToXianyu(publishApi, videoUrl, false);
                        xianyuVideoUrls.add(ur.url);
                    } catch (Exception uploadErr) {
                        // 视频上传失败不阻塞发布，跳过
                        continue;
                    }
                }
            }
        }
        // 把闲鱼 CDN 视频 URL 回写本地 product.videos，方便后续 syncFromXianyu 不丢
        if (!xianyuVideoUrls.isEmpty()) {
            product.setVideos(toJsonArray(xianyuVideoUrls));
        }

        // 7. 步骤 D：运费设置（由前端透传 shippingMode 决定，默认 NONE=无需邮寄）
        // NONE  = 无需邮寄（supportFreight=false + canFreeShipping=true，不传 templateId）
        // FREE  = 包邮（supportFreight=true + canFreeShipping=true + postPriceInCent=0 固定 0 元运费。
        //         不能只传 templateId=-100（按距离计费模板）：闲鱼端会按距离算出真实运费（实测 8 元），
        //         canFreeShipping=true 不生效 → 必须显式 0 元固定运费）
        // DISTANCE = 按距离计费（supportFreight=true + canFreeShipping=false，templateId=-100）
        Map<String, Object> deliverySettings = new LinkedHashMap<>();
        String mode = request.getShippingMode() != null ? request.getShippingMode() : "NONE";
        boolean supportFreight = !"NONE".equalsIgnoreCase(mode);
        boolean canFreeShipping = !"DISTANCE".equalsIgnoreCase(mode);
        deliverySettings.put("supportFreight", supportFreight);
        deliverySettings.put("canFreeShipping", canFreeShipping);
        deliverySettings.put("onlyTakeSelf", false);
        if ("FREE".equalsIgnoreCase(mode)) {
            // 包邮：显式 0 元固定运费，不传距离模板
            deliverySettings.put("postPriceInCent", "0");
        } else if (supportFreight) {
            deliverySettings.put("templateId", "-100");  // 按距离计费模板
        }

        // 8. 步骤 E：价格转分（元 → 分）
        String priceInCent = null;
        if (request.getPrice() != null) {
            priceInCent = String.valueOf(request.getPrice().multiply(java.math.BigDecimal.valueOf(100)).longValue());
        }
        String origPriceInCent = null;
        if (request.getOriginalPrice() != null) {
            origPriceInCent = String.valueOf(request.getOriginalPrice().multiply(java.math.BigDecimal.valueOf(100)).longValue());
        }

        // 9. 步骤 F：真调 publishItem 提交发布（11 参重载，库存真实透传）
        // 原 9 参重载内部写死 quantity="1"：本地商品设 100 库存发布后闲鱼端仍是 1，
        // 买家下单 1 件库存归零自动下架 → 表现为"下单后商品消失"。改用 11 参重载透传 stock。
        JsonNode pubResp = publishApi.publishItem(
                null,   // itemId=null → 发新商品
                request.getTitle() != null ? request.getTitle() : "",
                request.getDescription() != null ? request.getDescription() : "",
                priceInCent, origPriceInCent,
                String.valueOf(request.getStock() != null && request.getStock() > 0 ? request.getStock() : 1),
                imageInfoList, catDTO, new ArrayList<>(), addrDTO, deliverySettings
        );

        // 10. 检查发布结果：ret[0] 应含 SUCCESS
        if (!isMtopSuccess(pubResp)) {
            throw new IllegalStateException("Xianyu publish failed: " + safeMtopMsg(pubResp));
        }

        // 11. 回写本地：status=ON_SALE，尝试解析 itemId（部分版本返回，部分不返回需 syncFromXianyu 拉回）
        product.setStatus("ON_SALE");
        String publishedItemId = parseItemIdFromPublishResp(pubResp);
        if (publishedItemId != null && !publishedItemId.isEmpty()) {
            product.setItemId(publishedItemId);
        }
        product.setUpdatedAt(LocalDateTime.now());
        productMapper.updateById(product);

        // 12. 调 syncFromXianyu 同步完整信息（浏览量/收藏/真实 itemId/图片 URL/分类等）
        // 发布后闲鱼商品列表会立即出现新商品，syncFromXianyu 按 accountId + itemId upsert
        try {
            syncFromXianyu(accountId);
        } catch (Exception syncErr) {
            // sync 失败不回滚发布（发布已经成功了），只记录日志
            // 同步可后续手动触发
        }

        evictDashboardCache();
        return product;
    }

    /**
     * 同步单个商品到本地（通过 itemId 拉详情 → upsert）。
     * 用于改价/改库存后，将新发布的商品信息同步回本地 DB。
     *
     * @param accountId 账号 id
     * @param itemId    闲鱼商品 id
     */
    private void syncSingleItem(Long accountId, String itemId) {
        if (accountId == null || itemId == null || itemId.isBlank()) return;
        XianyuAccount account = accountService.getById(accountId);
        if (account == null || account.getCookieHeader() == null || account.getCookieHeader().isBlank()) return;

        XianyuMtopApiClient mtopClient = xianyuMtopClientFactory.create(account);
        XianyuProductApiService productApi = new XianyuProductApiService(mtopClient);

        try {
            JsonNode detailResp = productApi.getProductDetail(itemId);
            if (!isMtopSuccess(detailResp)) return;

            JsonNode detailData = detailResp.path("data");
            JsonNode b2cItem = detailData.path("b2cItemDO");
            JsonNode picDetail = detailData.path("picDetailDO");
            JsonNode itemDO = detailData.path("itemDO");

            // 真抓验证（2026-08-04 调 mtop.taobao.idle.pc.detail）：标题/价格/库存/描述真值在 data.itemDO，
            // b2cItemDO 仅 b2c 模式存在。旧版主走 b2cItemDO 导致非 b2c 账号全取空 → syncSingleItem 标题/价格为空。
            String title = pickText(itemDO, "title");
            if (title.isEmpty()) title = pickText(b2cItem, "title");
            if (title.isEmpty()) title = pickText(detailData, "title");
            BigDecimal price = pickBigDecimal(itemDO, "priceInCent", "soldPrice", "price");
            if (price == null) price = pickBigDecimal(b2cItem, "priceInCent", "soldPrice");
            if (price == null) price = pickBigDecimal(detailData, "priceInfo.price", "soldPrice", "price");
            BigDecimal orig = pickBigDecimal(itemDO, "oriPriceInCent", "originalPrice");
            if (orig == null) orig = pickBigDecimal(b2cItem, "oriPriceInCent", "originalPrice");
            Integer stock = pickInt(itemDO, "quantity");
            if (stock == null) stock = pickInt(b2cItem, "quantity");
            String description = pickText(itemDO, "desc");
            if (description.isEmpty()) description = pickText(b2cItem, "desc");
            if (description.isEmpty()) description = pickText(detailData, "desc");
            // 图片真抓在 data.itemDO.imageInfos[]（前面真抓验证过），picDetailDO.picUrlList 是兜底
            String images = extractImagesJson(itemDO.path("imageInfos"));
            if (images == null) images = extractImagesJson(picDetail.path("picUrlList"));
            if (images == null) images = extractImagesJson(b2cItem.path("picUrlList"));
            String mainImageUrl = firstPicUrl(itemDO.path("imageInfos"));
            if (mainImageUrl == null) mainImageUrl = firstPicUrl(picDetail.path("picUrlList"));
            if (mainImageUrl == null) mainImageUrl = firstPicUrl(b2cItem.path("picUrlList"));
            // 兜底 trackParams.mainPic（真抓验证过）
            if (mainImageUrl == null) mainImageUrl = pickText(detailData.path("trackParams"), "mainPic");
            String rawStatus = pickString(itemDO, "itemStatus");
            if (rawStatus == null || rawStatus.isEmpty()) rawStatus = pickString(detailData, "itemStatus");
            String status = mapStatus(rawStatus);

            XianyuProduct p = new XianyuProduct();
            p.setAccountId(accountId);
            p.setItemId(itemId);
            p.setTitle(title);
            if (price != null) p.setPrice(price);
            if (orig != null) p.setOriginalPrice(orig);
            if (stock != null) p.setStock(stock);
            p.setImageUrl(mainImageUrl);
            p.setImages(images);
            if (description != null) p.setDescription(description);
            if (status != null) p.setStatus(status);
            p.setUpdatedAt(LocalDateTime.now());

            // upsert by accountId + itemId
            LambdaQueryWrapper<XianyuProduct> qw = new LambdaQueryWrapper<>();
            qw.eq(XianyuProduct::getAccountId, accountId).eq(XianyuProduct::getItemId, itemId);
            XianyuProduct existing = productMapper.selectOne(qw);
            if (existing != null) {
                p.setId(existing.getId());
                p.setCreatedAt(existing.getCreatedAt());
                productMapper.updateById(p);
            } else {
                p.setCreatedAt(LocalDateTime.now());
                productMapper.insert(p);
            }
        } catch (Exception e) {
            logger.warn("syncSingleItem: failed for account={} item={}: {}", accountId, itemId, e.getMessage());
        }
    }

    /** 从 publish 接口返回里解析 itemId（部分版本返回 data.itemId，部分不返回需 syncFromXianyu 拉） */
    private String parseItemIdFromPublishResp(JsonNode resp) {
        if (resp == null) return null;
        JsonNode data = resp.path("data");
        if (data.isMissingNode() || data.isNull()) return null;
        // 候选字段名：itemId / id / itemDO.itemId
        String[] candidates = {"itemId", "id", "itemDO.itemId"};
        for (String key : candidates) {
            if (key.contains(".")) {
                // 嵌套：itemDO.itemId
                String[] parts = key.split("\\.");
                JsonNode node = data;
                for (String p : parts) {
                    node = node.path(p);
                    if (node.isMissingNode() || node.isNull()) break;
                }
                if (!node.isMissingNode() && !node.isNull()) {
                    String v = node.asText("");
                    if (!v.isEmpty()) return v;
                }
            } else {
                JsonNode node = data.get(key);
                if (node != null && !node.isNull()) {
                    String v = node.asText("");
                    if (!v.isEmpty()) return v;
                }
            }
        }
        return null;
    }

    /**
     * 从 AI 推荐分类响应构造 itemCatDTO（闲鱼 PC 发布页 p_publish-index.js 真抓验证）。
     * itemCatDTO 必填 5 字段：catId/catName/channelCatId/leafId/tbCatId。
     * 缺 channelCatId 闲鱼端必报 FAIL_BIZ_CHANNEL_CAT_ID_PATH_QUERY_ERROR。
     *
     * @param catResp recommendCategory 响应（data.categoryPredictResult 或 data.result.categoryPredictResult）
     * @param userCategoryId 用户显式指定的 catId（可空，非空时覆盖 AI 推荐的 catId）
     * @return catDTO map（可能含空值，调用方负责校验）
     */
    /**
     * 从 AI 推荐分类响应构造 itemCatDTO（闲鱼 PC 发布页真抓验证，2026-08-04 真实响应结构）。
     * itemCatDTO 必填 5 字段：catId/catName/channelCatId/leafId/tbCatId。
     * 缺 channelCatId 闲鱼端必报 FAIL_BIZ_CHANNEL_CAT_ID_PATH_QUERY_ERROR。
     *
     * <p><b>真实响应结构</b>（真抓 mtop.taobao.idle.kgraph.property.recommend v2.0）：
     * <pre>
     * data.cardList[].cardData.valuesList[]
     *   ├─ catId / catName / channelCatId / leafId / tbCatId
     *   ├─ isClicked: "1"=用户已选中, "0"=候选
     *   └ 每张 card 含多个 valuesList 候选，取 isClicked=1 的；都没有取 score 最高的
     * </pre>
     * 之前注释里写的 "data.categoryPredictResult" 是错误猜测，真实接口没有这字段。</p>
     *
     * <p><b>fallback 默认类目</b>：闲鱼端 AI 推荐 API 偶发返回空（账号状态/标题命中弱），
     * 此时不直接抛错，用闲鱼 bundle 硬编码默认 catId=50023914 兜底，让发布先通；
     * 用户可在前端手动改类目。（真抓来源：p_publish-index.js defaultCategoryId）</p>
     *
     * @param catResp recommendCategory 响应
     * @param userCategoryId 用户显式指定的 catId（可空，非空时覆盖 AI 推荐的 catId）
     * @return catDTO map（必有 channelCatId/catId 非空，最坏降级到默认类目）
     */
    Map<String, String> buildItemCatDTO(JsonNode catResp, String userCategoryId) {
        Map<String, String> catDTO = new LinkedHashMap<>();
        // 真抓响应路径：data.cardList[].cardData.valuesList[]，取 isClicked=1 或 score 最高的
        JsonNode picked = pickClickedCategory(catResp);
        if (picked != null) {
            catDTO.put("catId", pickText(picked, "catId", "cid", "categoryId"));
            catDTO.put("catName", pickText(picked, "catName", "cname", "categoryName"));
            catDTO.put("channelCatId", pickText(picked, "channelCatId", "channelCatIdPath", "channelCid"));
            catDTO.put("leafId", pickText(picked, "leafId", "leafIdPath", "leafCid"));
            catDTO.put("tbCatId", pickText(picked, "tbCatId", "tbCid", "taobaoCatId"));
        }
        // 用户显式传 categoryId 时覆盖 catId（用户指定优先）
        if (userCategoryId != null && !userCategoryId.isBlank()) {
            catDTO.put("catId", userCategoryId);
        }

        // 兜底默认类目：闲鱼 bundle 硬编码默认值（p_publish-index.js defaultCategoryId）
        // 闲鱼 AI 推荐 API 偶发返回空 channelCatId（账号状态/标题命中弱），用默认值让发布先通
        if (isBlank(catDTO.get("channelCatId"))) {
            catDTO.put("channelCatId", DEFAULT_FALLBACK_CAT_ID);
            logger.warn("[PUBLISH] channelCatId 缺失，用默认值 {} 兜底", DEFAULT_FALLBACK_CAT_ID);
        }
        if (isBlank(catDTO.get("catId"))) {
            catDTO.put("catId", DEFAULT_FALLBACK_CAT_ID);
            logger.warn("[PUBLISH] catId 缺失，用默认值 {} 兜底", DEFAULT_FALLBACK_CAT_ID);
        }
        if (isBlank(catDTO.get("catName"))) {
            catDTO.put("catName", "其他");
        }
        if (isBlank(catDTO.get("tbCatId"))) {
            catDTO.put("tbCatId", catDTO.get("catId"));
        }
        if (isBlank(catDTO.get("leafId"))) {
            catDTO.put("leafId", catDTO.get("catId"));
        }
        return catDTO;
    }

    /**
     * 从推荐响应里挑出用户已选中的类目节点（valuesList 里 isClicked=1 的），
     * 没有已选中的取 score 最高的兜底。
     * 真抓响应路径：data.cardList[].cardData.valuesList[]
     */
    private JsonNode pickClickedCategory(JsonNode catResp) {
        if (catResp == null) return null;
        JsonNode cardList = catResp.path("data").path("cardList");
        if (!cardList.isArray() || cardList.size() == 0) {
            // 兜底：极个别账号响应不带 cardList，旧字段名 categoryPredictResult 也试一下
            JsonNode legacy = catResp.path("data").path("categoryPredictResult");
            if (!isMissingOrNull(legacy)) return legacy;
            return null;
        }
        JsonNode best = null;
        double bestScore = -1;
        for (JsonNode card : cardList) {
            JsonNode valuesList = card.path("cardData").path("valuesList");
            if (!valuesList.isArray()) continue;
            for (JsonNode v : valuesList) {
                // 优先取 isClicked=1（用户已选中）
                String clicked = pickText(v, "isClicked");
                if ("1".equals(clicked)) {
                    return v;
                }
                // 否则记 score 最高的做兜底
                String scoreStr = pickText(v, "score");
                try {
                    double score = scoreStr.isBlank() ? 0 : Double.parseDouble(scoreStr);
                    if (score > bestScore) {
                        bestScore = score;
                        best = v;
                    }
                } catch (NumberFormatException ignored) { }
            }
        }
        return best;
    }

    /** 判断 JsonNode 是否缺失或 null */
    private boolean isMissingOrNull(JsonNode node) {
        return node == null || node.isMissingNode() || node.isNull();
    }

    /** 判断字符串是否空白（null/空/纯空白） */
    private boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    /** 从 JsonNode 拿指定字段文本值，缺失返空串 */
    private String pickText(JsonNode node, String fieldName) {
        if (node == null) return "";
        JsonNode v = node.path(fieldName);
        if (v.isMissingNode() || v.isNull()) return "";
        return v.asText("");
    }

    /** 多字段名兜底取文本，命中任一即返，全缺失返空串 */
    private String pickText(JsonNode node, String... keys) {
        if (node == null) return "";
        for (String k : keys) {
            JsonNode v = node.path(k);
            if (!v.isMissingNode() && !v.isNull()) return v.asText("");
        }
        return "";
    }

    /**
     * 读本地文件二进制 → 调闲鱼 CDN 上传 → 拿 url+pix。
     * @param publishApi 闲鱼发布服务（含 uploadImage/uploadVideo）
     * @param localUrl   本地 URL（如 /uploads/xxx.jpg 或 http://localhost:8080/uploads/xxx.jpg）
     * @param isImage    true=图片走 uploadImage，false=视频走 uploadVideo
     * @return 闲鱼 CDN 上传结果（url + width + height）
     */
    private XianyuPublishApiService.UploadResult uploadLocalFileToXianyu(
            XianyuPublishApiService publishApi, String localUrl, boolean isImage) throws Exception {
        // 把本地 URL 解析成本地文件路径：
        //   /uploads/xxx.jpg → uploadDir/xxx.jpg
        //   http://localhost:8080/uploads/xxx.jpg → uploadDir/xxx.jpg
        String filePath = localUrl;
        // 剥 host 部分（若前端传了完整 URL）
        if (filePath.startsWith("http://") || filePath.startsWith("https://")) {
            int idx = filePath.indexOf("/uploads/");
            if (idx >= 0) filePath = filePath.substring(idx + "/uploads/".length() - 1); // 保留开头的 /
        }
        // 去 uploadUrlPrefix 前缀（默认 /uploads）
        String prefix = uploadUrlPrefix != null ? uploadUrlPrefix : "/uploads";
        if (filePath.startsWith(prefix)) {
            filePath = filePath.substring(prefix.length());
        }
        // 拼 uploadDir + filePath → 真实本地文件
        String fullLocalPath = (uploadDir != null ? uploadDir : "./data/uploads") + filePath;
        java.io.File localFile = new java.io.File(fullLocalPath);
        if (!localFile.exists() || !localFile.isFile()) {
            throw new IllegalStateException("本地文件不存在：" + fullLocalPath);
        }
        byte[] bytes = java.nio.file.Files.readAllBytes(localFile.toPath());
        String filename = localFile.getName();
        if (isImage) {
            return publishApi.uploadImage(bytes, filename);
        } else {
            return publishApi.uploadVideo(bytes, filename);
        }
    }

    @Transactional
    public XianyuProduct update(ProductUpdateRequest request) {
        XianyuProduct product = productMapper.selectById(request.getId());
        if (product == null) {
            throw new IllegalArgumentException("Product not found: " + request.getId());
        }
        if (request.getTitle() != null) product.setTitle(request.getTitle());
        if (request.getPrice() != null) product.setPrice(request.getPrice());
        if (request.getOriginalPrice() != null) product.setOriginalPrice(request.getOriginalPrice());
        if (request.getStock() != 0) product.setStock(request.getStock());
        if (request.getCategoryId() != null) product.setCategoryId(request.getCategoryId());
        if (request.getDescription() != null) product.setDescription(request.getDescription());
        if (request.getImages() != null) product.setImages(toJsonArray(request.getImages()));
        if (request.getVideos() != null) product.setVideos(toJsonArray(request.getVideos()));
        product.setUpdatedAt(LocalDateTime.now());
        productMapper.updateById(product);
        evictDashboardCache();
        return product;
    }

    /**
     * 保存商品级虚拟发货配置（deliver_type + deliver_content_template + goods_type）。
     * <p>供"虚拟发货页 → 商品列表 → 配置弹窗"调用，把商品串进虚拟发货链路。</p>
     */
    @Transactional
    public XianyuProduct saveVirtualShipConfig(Long productId,
                                                String goodsType,
                                                String deliverType,
                                                String deliverContentTemplate) {
        XianyuProduct product = productMapper.selectById(productId);
        if (product == null) {
            throw new IllegalArgumentException("Product not found: " + productId);
        }
        if (goodsType != null) product.setGoodsType(goodsType);
        if (deliverType != null) product.setDeliverType(deliverType);
        // 模板允许清空（传 null 不动，传空串清空）
        if (deliverContentTemplate != null) product.setDeliverContentTemplate(deliverContentTemplate);
        product.setUpdatedAt(LocalDateTime.now());
        productMapper.updateById(product);
        return product;
    }

    /**
     * 查询全部商品，供虚拟发货页商品列表展示。
     * 列表展示全部商品（虚拟+实物），运营可在配置弹窗里把实物标记为虚拟。
     */
    public List<XianyuProduct> listAllProducts(Long accountId) {
        LambdaQueryWrapper<XianyuProduct> wrapper = new LambdaQueryWrapper<>();
        if (accountId != null) {
            wrapper.eq(XianyuProduct::getAccountId, accountId);
        }
        wrapper.orderByDesc(XianyuProduct::getUpdatedAt);
        return productMapper.selectList(wrapper);
    }

    @Transactional
    public void delete(Long id) {
        XianyuProduct product = productMapper.selectById(id);
        if (product == null) return;
        // 先调闲鱼商品删除接口，闲鱼侧真正下架并标记为"已删除"；成功后再删本地记录
        try {
            XianyuAccount account = accountService.getById(product.getAccountId());
            if (account != null && account.getCookieHeader() != null && !account.getCookieHeader().isBlank()) {
                String itemId = product.getItemId();
                if (itemId != null && !itemId.isBlank()) {
                    XianyuMtopApiClient mtopClient = xianyuMtopClientFactory.create(account);
                    XianyuProductEditApiService editApi = new XianyuProductEditApiService(mtopClient);
                    JsonNode resp = editApi.deleteProduct(itemId);
                    // 闲鱼删除失败不阻塞本地删除（只 warn），否则用户无法清理本地脏数据
                    if (!isMtopSuccess(resp)) {
                        logger.warn("Xianyu item delete failed, locally deleted anyway: {} — {}", product.getId(), safeMtopMsg(resp));
                    }
                } else {
                    logger.warn("No itemId for local product {}, skip xianyu delete", product.getId());
                }
            } else {
                logger.warn("No cookie for account {}, skip xianyu delete", product.getAccountId());
            }
        } catch (Exception delErr) {
            logger.warn("Xianyu item delete threw, locally deleted anyway: {}", delErr.getMessage());
        }
        productMapper.deleteById(id);
        evictDashboardCache();
    }

    /**
     * 拉闲鱼商品分类树 — 真调 SDK XianyuPublishFormApiService.getCategoryTree
     * <p>前端创建商品表单的分类下拉选择用这个，不让用户手输 catId。
     * 闲鱼分类树接口：mtop.idle.web.publish.category.tree，返回分类树节点列表，
     * 每节点含 catId/catName/channelCatId/tbCatId/children[]（嵌套子分类）。</p>
     *
     * @param accountId 账号 id（按账号 cookie 调闲鱼接口）
     * @return 闲鱼返回的 JSON 分类树，前端按 children[] 嵌套渲染下拉
     */
    public JsonNode getCategoryTree(Long accountId) {
        XianyuAccount account = accountService.getById(accountId);
        if (account == null) throw new IllegalArgumentException("Account not found: " + accountId);
        if (account.getCookieHeader() == null || account.getCookieHeader().isBlank()) {
            throw new IllegalStateException("Account has no cookie, please re-login: " + accountId);
        }
        XianyuMtopApiClient mtopClient = xianyuMtopClientFactory.create(account);
        XianyuPublishFormApiService formApi = new XianyuPublishFormApiService(mtopClient);
        return formApi.getCategoryTree("1");
    }

    /**
     * 商品上架 — 真实调用闲鱼 mtop.taobao.idle.item.upshelf v2.0
     * <p>商品是从闲鱼同步来的（持有 itemId），所以上下架必须真打闲鱼接口，
     * 不能只改本地 DB 状态。流程：
     * <ol>
     *   <li>按 productId 取本地商品 → 拿到 itemId 和 accountId</li>
     *   <li>按 accountId 取账号 cookie，校验非空</li>
     *   <li>构造 SDK：XianyuMtopApiClient + XianyuProductEditApiService</li>
     *   <li>调 shelfOn(itemId) 真打闲鱼上架接口</li>
     *   <li>闲鱼返回成功后再把本地 status 改为 ON_SALE</li>
     * </ol>
     * 若闲鱼接口失败，抛 IllegalStateException 带上闲鱼返回的 msg，本地状态不动。</p>
     */
    @Transactional
    public XianyuProduct shelfOn(Long id) {
        XianyuProduct product = productMapper.selectById(id);
        if (product == null) throw new IllegalArgumentException("Product not found");

        XianyuAccount account = accountService.getById(product.getAccountId());
        if (account == null) throw new IllegalStateException("Account not found: " + product.getAccountId());
        if (account.getCookieHeader() == null || account.getCookieHeader().isBlank()) {
            throw new IllegalStateException("Account has no cookie, please re-login: " + product.getAccountId());
        }
        String itemId = product.getItemId();
        if (itemId == null || itemId.isBlank()) {
            throw new IllegalStateException("Product has no itemId, can not call Xianyu shelf-on API");
        }

        // 真打闲鱼上架接口
        XianyuMtopApiClient mtopClient = xianyuMtopClientFactory.create(account);
        XianyuProductEditApiService editApi = new XianyuProductEditApiService(mtopClient);
        JsonNode resp = editApi.shelfOn(itemId);
        if (!isMtopSuccess(resp)) {
            throw new IllegalStateException("Xianyu shelf-on failed: " + safeMtopMsg(resp));
        }

        // 闲鱼确认成功后再改本地状态
        product.setStatus("ON_SALE");
        product.setUpdatedAt(LocalDateTime.now());
        productMapper.updateById(product);
        evictDashboardCache();
        return product;
    }

    /**
     * 商品下架 — 真实调用闲鱼 mtop.taobao.idle.item.downshelf v2.0
     * <p>下架接口已 CDP 真抓验证（2026-07-19 详情页下架按钮 onClick）。</p>
     */
    @Transactional
    public XianyuProduct shelfOff(Long id) {
        XianyuProduct product = productMapper.selectById(id);
        if (product == null) throw new IllegalArgumentException("Product not found");

        XianyuAccount account = accountService.getById(product.getAccountId());
        if (account == null) throw new IllegalStateException("Account not found: " + product.getAccountId());
        if (account.getCookieHeader() == null || account.getCookieHeader().isBlank()) {
            throw new IllegalStateException("Account has no cookie, please re-login: " + product.getAccountId());
        }
        String itemId = product.getItemId();
        if (itemId == null || itemId.isBlank()) {
            throw new IllegalStateException("Product has no itemId, can not call Xianyu shelf-off API");
        }

        XianyuMtopApiClient mtopClient = xianyuMtopClientFactory.create(account);
        XianyuProductEditApiService editApi = new XianyuProductEditApiService(mtopClient);
        JsonNode resp = editApi.shelfOff(itemId);
        if (!isMtopSuccess(resp)) {
            throw new IllegalStateException(friendlyShelfOffMessage(safeMtopMsg(resp)));
        }

        product.setStatus("OFF_SALE");
        product.setUpdatedAt(LocalDateTime.now());
        productMapper.updateById(product);
        evictDashboardCache();
        return product;
    }

    /** 将闲鱼下架错误转成运营可执行的中文提示；包级可见便于回归测试。 */
    static String friendlyShelfOffMessage(String rawMessage) {
        String raw = rawMessage == null ? "" : rawMessage;
        if (raw.contains("无忧卖") || raw.contains("DOWN_SHELF_FAIL")) {
            return "该商品正在参加「无忧卖」推广，闲鱼暂不允许直接下架。请前往闲鱼 App → 无忧卖 → 售卖中，先修改价格/库存或退出推广，然后再回来下架。";
        }
        return raw.isBlank() ? "下架失败，请稍后重试。" : "下架失败：" + raw;
    }

    /**
     * 判断 mtop 返回是否成功。
     * <p>闲鱼 mtop 返回结构：ret[0] 形如 "FAIL_SYS_API_NOT_FOUNDED::api not found" 或
     * "SUCCESS::xxx"。SUCCESS 或 ret 为空都算成功（部分接口无 ret 字段但 data 非空也算成功）。</p>
     */
    private boolean isMtopSuccess(JsonNode resp) {
        if (resp == null) return false;
        JsonNode ret = resp.path("ret");
        if (ret.isArray() && ret.size() > 0) {
            String first = ret.get(0).asText("");
            // SUCCESS::xxx / FAIL_SYS_XXX::xxx → 看 :: 前段
            String code = first.contains("::") ? first.substring(0, first.indexOf("::")) : first;
            return "SUCCESS".equalsIgnoreCase(code);
        }
        // 没有 ret 字段，看 data 是否非空
        JsonNode data = resp.path("data");
        return data != null && !data.isMissingNode() && !data.isNull();
    }

    private String safeMtopMsg(JsonNode resp) {
        if (resp == null) return "no response";
        JsonNode ret = resp.path("ret");
        if (ret.isArray() && ret.size() > 0) {
            return ret.get(0).asText("unknown");
        }
        return resp.toString().length() > 300 ? resp.toString().substring(0, 300) : resp.toString();
    }

    /**
     * 改价 — 走「新建替代」完整流程：获取原商品信息 → 改价格 → 发布新商品 → 下架原商品
     * <p>闲鱼 PC 无独立改价接口，SDK 的 XianyuProductEditApiService.updatePrice 已封装完整逻辑：
     * getProductDetail(itemId) → 提取原商品字段 → 改价格 → publishItem(null, ...) 发布新商品 → shelfOff(itemId) 下架原商品。</p>
     *
     * <p>本方法负责：校验 → 调 SDK → 解析新 itemId → 更新本地 DB（原商品标记下架，新商品 upsert）。</p>
     */
    @Transactional
    public XianyuProduct updatePrice(Long id, java.math.BigDecimal price) {
        XianyuProduct product = productMapper.selectById(id);
        if (product == null) throw new IllegalArgumentException("Product not found");
        if (price == null) throw new IllegalArgumentException("price is required");

        // 1. 校验账号 cookie + itemId
        XianyuAccount account = accountService.getById(product.getAccountId());
        if (account == null) throw new IllegalStateException("Account not found: " + product.getAccountId());
        if (account.getCookieHeader() == null || account.getCookieHeader().isBlank()) {
            throw new IllegalStateException("Account has no cookie, please re-login: " + product.getAccountId());
        }
        String itemId = product.getItemId();
        if (itemId == null || itemId.isBlank()) {
            throw new IllegalStateException("Product has no itemId, can not update price");
        }

        // 2. 构造 SDK（三参数构造函数，支持改价改库存）
        XianyuMtopApiClient mtopClient = xianyuMtopClientFactory.create(account);
        XianyuProductApiService productApi = new XianyuProductApiService(mtopClient);
        XianyuPublishApiService publishApi = new XianyuPublishApiService(mtopClient);
        XianyuProductEditApiService editApi = new XianyuProductEditApiService(mtopClient, productApi, publishApi);

        // 3. 绕开详情接口，直接用本地 DB 字段发新商品（避免闲鱼风控拦详情 + 字段提取错）
        //    本地 DB 在发布时已存了正确字段，直接用即可
        List<String> imageUrls = extractImageUrlsFromLocal(product);
        String newPriceCent = String.valueOf(price.movePointRight(2).longValue());  // 元→分
        String origPriceCent = product.getOriginalPrice() != null
                ? String.valueOf(product.getOriginalPrice().movePointRight(2).longValue()) : "0";
        String stock = product.getStock() != null ? String.valueOf(product.getStock()) : "1";

        JsonNode pubResp;
        try {
            pubResp = editApi.republishWithLocalFields(
                product.getTitle(), product.getDescription(),
                newPriceCent, origPriceCent, stock,
                imageUrls,
                product.getCategoryId(), product.getGoodsType(),
                product.getDeliverType(), product.getDeliverContentTemplate(),
                product.getShippingMode());
        } catch (IllegalStateException e) {
            // 风控拦或必填字段缺，抛清晰错误给用户
            throw new IllegalStateException(e.getMessage());
        }
        if (!isMtopSuccess(pubResp)) {
            throw new IllegalStateException("Xianyu updatePrice (republish new) failed: " + safeMtopMsg(pubResp));
        }

        // 4. 下架原商品（发新成功后才下架，避免丢失在售）
        try {
            editApi.shelfOff(itemId);
        } catch (Exception e) {
            // 下架失败不阻塞新商品，但必须留痕：否则同店同品双挂在售且无人感知
            logger.error("[Product] updatePrice 换品流程：原商品 {} 下架失败，平台侧新旧双挂在售，需人工处理: {}",
                    itemId, e.getMessage());
        }

        // 5. 解析新商品 itemId
        String newItemId = parseItemIdFromPublishResp(pubResp);

        // 6. 更新本地 DB：原商品标记下架（闲鱼已自动下架，本地同步状态）
        product.setStatus("OFF_SALE");
        product.setPrice(price);
        product.setUpdatedAt(LocalDateTime.now());
        productMapper.updateById(product);

        // 7. 同步新商品信息到本地（如果有新 itemId 则 upsert 新记录，否则通过 syncFromXianyu 拉回）
        if (newItemId != null && !newItemId.isEmpty()) {
            syncSingleItem(account.getId(), newItemId);
        } else {
            try { syncFromXianyu(account.getId()); } catch (Exception e) { /* 不影响主流程 */ }
        }

        evictDashboardCache();
        return product;
    }

    /** 从本地 DB 提取图片 URL 列表：images（JSON array）优先，兜底 imageUrl（主图） */
    private List<String> extractImageUrlsFromLocal(XianyuProduct product) {
        List<String> urls = new ArrayList<>();
        if (product.getImages() != null && !product.getImages().isBlank()) {
            try {
                JsonNode arr = MAPPER.readTree(product.getImages());
                if (arr.isArray()) {
                    for (JsonNode n : arr) {
                        String u = n.asText("");
                        if (!u.isBlank()) urls.add(u);
                    }
                }
            } catch (Exception ignored) { }
        }
        if (urls.isEmpty() && product.getImageUrl() != null && !product.getImageUrl().isBlank()) {
            urls.add(product.getImageUrl());
        }
        return urls;
    }

    /** 从 JsonNode 拿指定字段 int 值，缺失返 0 */
    private int pickInt(JsonNode node, String fieldName) {
        if (node == null) return 0;
        JsonNode v = node.path(fieldName);
        if (v.isMissingNode() || v.isNull()) return 0;
        try { return v.asInt(0); } catch (Exception e) { return 0; }
    }

    /**
     * 改库存 — 走「新建替代」完整流程：获取原商品信息 → 改库存 → 发布新商品 → 下架原商品
     * <p>闲鱼 PC 无独立改库存接口，SDK 的 XianyuProductEditApiService.updateStock 已封装完整逻辑：
     * getProductDetail(itemId) → 提取原商品字段 → 改库存 → publishItem(null, ...) 发布新商品 → shelfOff(itemId) 下架原商品。</p>
     *
     * <p>本方法负责：校验 → 调 SDK → 解析新 itemId → 更新本地 DB（原商品标记下架，新商品 upsert）。</p>
     */
    @Transactional
    public XianyuProduct updateStock(Long id, Integer stock) {
        XianyuProduct product = productMapper.selectById(id);
        if (product == null) throw new IllegalArgumentException("Product not found");
        if (stock == null) throw new IllegalArgumentException("stock is required");

        // 1. 校验账号 cookie + itemId
        XianyuAccount account = accountService.getById(product.getAccountId());
        if (account == null) throw new IllegalStateException("Account not found: " + product.getAccountId());
        if (account.getCookieHeader() == null || account.getCookieHeader().isBlank()) {
            throw new IllegalStateException("Account has no cookie, please re-login: " + product.getAccountId());
        }
        String itemId = product.getItemId();
        if (itemId == null || itemId.isBlank()) {
            throw new IllegalStateException("Product has no itemId, can not update stock");
        }

        // 2. 构造 SDK（三参数构造函数，支持改价改库存）
        XianyuMtopApiClient mtopClient = xianyuMtopClientFactory.create(account);
        XianyuProductApiService productApi = new XianyuProductApiService(mtopClient);
        XianyuPublishApiService publishApi = new XianyuPublishApiService(mtopClient);
        XianyuProductEditApiService editApi = new XianyuProductEditApiService(mtopClient, productApi, publishApi);

        // 3. 绕开详情接口，直接用本地 DB 字段发新商品（避免闲鱼风控拦详情 + 字段提取错）
        //    售价/原价直接用本地 DB 值（发布时写入的正确值）
        List<String> imageUrls = extractImageUrlsFromLocal(product);
        String priceCent = product.getPrice() != null
                ? String.valueOf(product.getPrice().movePointRight(2).longValue()) : "0";
        String origPriceCent = product.getOriginalPrice() != null
                ? String.valueOf(product.getOriginalPrice().movePointRight(2).longValue()) : "0";

        JsonNode pubResp;
        try {
            pubResp = editApi.republishWithLocalFields(
                product.getTitle(), product.getDescription(),
                priceCent, origPriceCent, String.valueOf(stock),
                imageUrls,
                product.getCategoryId(), product.getGoodsType(),
                product.getDeliverType(), product.getDeliverContentTemplate(),
                product.getShippingMode());
        } catch (IllegalStateException e) {
            throw new IllegalStateException(e.getMessage());
        }
        if (!isMtopSuccess(pubResp)) {
            throw new IllegalStateException("Xianyu updateStock (republish new) failed: " + safeMtopMsg(pubResp));
        }

        // 4. 下架原商品（发新成功后才下架，避免丢失在售）
        try { editApi.shelfOff(itemId); } catch (Exception e) { /* 下架失败不影响主流程 */ }

        // 5. 解析新商品 itemId
        String newItemId = parseItemIdFromPublishResp(pubResp);

        // 6. 更新本地 DB：原商品标记下架（闲鱼已自动下架，本地同步状态）
        product.setStatus("OFF_SALE");
        product.setStock(stock);
        product.setUpdatedAt(LocalDateTime.now());
        productMapper.updateById(product);

        // 7. 同步新商品信息到本地（如果有新 itemId 则 upsert 新记录，否则通过 syncFromXianyu 拉回）
        if (newItemId != null && !newItemId.isEmpty()) {
            syncSingleItem(account.getId(), newItemId);
        } else {
            try { syncFromXianyu(account.getId()); } catch (Exception e) { /* 不影响主流程 */ }
        }

        evictDashboardCache();
        return product;
    }

    public List<XianyuProduct> listByAccountId(Long accountId) {
        LambdaQueryWrapper<XianyuProduct> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(XianyuProduct::getAccountId, accountId);
        wrapper.orderByDesc(XianyuProduct::getUpdatedAt);
        return productMapper.selectList(wrapper);
    }

    /**
     * 从闲鱼同步指定账号的商品到本地。
     * 拉在线商品列表（默认每页 20 条），每条约一次详情接口补齐 description / 库存 / 多图 / 真实状态，
     * 按 accountId + itemId 做 upsert，并将平台列表中消失的本地在售商品标记为 OFF_SALE。
     *
     * <p>注意：本方法每条商品会多调一次详情接口（HTTP），同步 N 件商品 ≈ N+1 次闲鱼请求，
     * 建议在异步任务里调用（前端进度条 / 定时任务），不要阻塞请求线程。</p>
     *
     * @param accountId 账号 id
     * @return 同步结果统计 {synced, inserted, updated}
     */
    public SyncResult syncFromXianyu(Long accountId) {
        // 闲鱼 mygoods 列表接口最大每页 20；传 100 会被 FAIL_BIZ_FORBIDDEN 拒绝。
        return syncFromXianyu(accountId, 20);
    }

    /**
     * 从闲鱼同步指定账号的商品到本地（可指定每页条数）。
     *
     * @param accountId 账号 id
     * @param pageSize  列表接口每页条数（上限 20）
     * @return 同步结果统计 {synced, inserted, updated}
     */
    public SyncResult syncFromXianyu(Long accountId, int pageSize) {
        if (accountId == null) {
            throw new IllegalArgumentException("accountId is required");
        }
        XianyuAccount account = accountService.getById(accountId);
        if (account == null) {
            throw new IllegalArgumentException("Account not found: " + accountId);
        }
        if (account.getCookieHeader() == null || account.getCookieHeader().isBlank()) {
            throw new IllegalStateException("Account has no cookie, please re-login: " + accountId);
        }

        XianyuMtopApiClient mtopClient = xianyuMtopClientFactory.create(account);
        XianyuProductApiService productApi = new XianyuProductApiService(mtopClient);
        List<JsonNode> cards = fetchAllProductCards(productApi, pageSize, null);
        List<XianyuProduct> toUpsert = collectFromDetail(accountId, productApi, cards, null, cards.size());

        int inserted = 0;
        int updated = 0;
        int failed = 0;
        for (XianyuProduct p : toUpsert) {
            try {
                LambdaQueryWrapper<XianyuProduct> qw = new LambdaQueryWrapper<>();
                qw.eq(XianyuProduct::getAccountId, accountId)
                        .eq(XianyuProduct::getItemId, p.getItemId());
                XianyuProduct existing = productMapper.selectOne(qw);
                if (existing != null) {
                    p.setId(existing.getId());
                    p.setCreatedAt(existing.getCreatedAt());
                    productMapper.updateById(p);
                    updated++;
                } else {
                    p.setCreatedAt(LocalDateTime.now());
                    productMapper.insert(p);
                    inserted++;
                }
            } catch (Exception e) {
                logger.error("syncFromXianyu: upsert failed for item {}: {}", p.getItemId(), e.getMessage());
                failed++;
            }
        }
        // 对账：平台列表中消失的商品 → 本地标记 OFF_SALE。定时同步与手动同步必须保持一致。
        // 注意使用平台列表 itemId，而不是详情成功列表，避免某条详情失败导致误下架。
        Set<String> fetchedItemIds = extractItemIdsFromCards(cards);
        int takenDown = reconcilePlatformMissing(accountId, fetchedItemIds);
        if (takenDown > 0) {
            logger.warn("syncFromXianyu: {} products taken down/deleted on platform, account {}", takenDown, accountId);
        }
        logger.info("syncFromXianyu: account {} done. fetched={} synced={} inserted={} updated={} failed={} takenDown={}",
                accountId, cards.size(), inserted + updated, inserted, updated, failed, takenDown);
        evictDashboardCache();
        return new SyncResult(inserted + updated, inserted, updated, takenDown);
    }

    /**
     * 执行商品同步（供 controller 手动提交到线程池调用，本方法不再加 @Async 注解，
     * 避免与手动线程池提交混在一起导致静默失败）。
     */
    public void syncFromXianyuAsync(Long accountId, String syncId) {
        syncProgressService.update(Progress.listing(syncId));
        try {
            XianyuAccount account = accountService.getById(accountId);
            if (account == null) {
                syncProgressService.update(Progress.failed(syncId, "账号不存在: " + accountId));
                syncProgressService.finish(accountId, syncId);
                return;
            }
            if (account.getCookieHeader() == null || account.getCookieHeader().isBlank()) {
                syncProgressService.update(Progress.failed(syncId, "账号 Cookie 过期或未设置，请重新扫码登录"));
                syncProgressService.finish(accountId, syncId);
                return;
            }

            XianyuMtopApiClient mtopClient = xianyuMtopClientFactory.create(account);
            XianyuProductApiService productApi = new XianyuProductApiService(mtopClient);
            List<JsonNode> cards = fetchAllProductCards(productApi, 20, syncId);
            int total = cards.size();
            syncProgressService.update(Progress.detailing(syncId, 0, total));

            List<XianyuProduct> toUpsert = collectFromDetail(accountId, productApi, cards, syncId, total);

            int inserted = 0, updated = 0, failed = 0;
            for (XianyuProduct p : toUpsert) {
                try {
                    LambdaQueryWrapper<XianyuProduct> qw = new LambdaQueryWrapper<>();
                    qw.eq(XianyuProduct::getAccountId, accountId)
                            .eq(XianyuProduct::getItemId, p.getItemId());
                    XianyuProduct existing = productMapper.selectOne(qw);
                    if (existing != null) {
                        p.setId(existing.getId());
                        p.setCreatedAt(existing.getCreatedAt());
                        productMapper.updateById(p);
                        updated++;
                    } else {
                        p.setCreatedAt(LocalDateTime.now());
                        productMapper.insert(p);
                        inserted++;
                    }
                } catch (Exception e) {
                    logger.error("sync: upsert failed item {}", p.getItemId(), e);
                    failed++;
                }
            }

            // 对账：平台商品列表中消失的商品 → 本地标记 OFF_SALE（违规下架/删除检测）。
            // 依据平台列表 itemId；详情失败不能导致误判。真实空列表也会把全部在售商品对账为下架。
            int takenDown = reconcilePlatformMissing(accountId, extractItemIdsFromCards(cards));
            if (takenDown > 0) {
                logger.warn("sync: {} products taken down/deleted on platform, account {}", takenDown, accountId);
            }

            evictDashboardCache();
            syncProgressService.update(Progress.completed(syncId, inserted, updated, failed));
            syncProgressService.finish(accountId, syncId);
        } catch (Exception e) {
            logger.error("sync: fatal error account {}", accountId, e);
            syncProgressService.update(Progress.failed(syncId, e.getMessage()));
            syncProgressService.finish(accountId, syncId);
        }
    }

    /**
     * 拉详情、列出待 upsert 的 XianyuProduct 列表（在独立事务外调，避免长事务）。
     * 每处理一条就更新进度。
     */
    private List<XianyuProduct> collectFromDetail(Long accountId, XianyuProductApiService productApi,
                                                    List<JsonNode> cards, String syncId, int total) {
        List<XianyuProduct> list = new ArrayList<>();
        int current = 0;
        for (JsonNode card : cards) {
            current++;
            JsonNode item = card.has("cardData") ? card.get("cardData") : card;
            String itemId = pickString(item, "id", "itemId", "item_id");
            if (itemId == null || itemId.isBlank()) continue;

            String title = pickString(item, "title", "name", "itemTitle");
            BigDecimal price = pickBigDecimal(item, "priceInfo.price", "detailParams.soldPrice",
                    "soldPrice", "price", "itemPrice");
            BigDecimal orig = pickBigDecimal(item, "originalPrice", "oriPrice", "marketPrice");
            String rawStatus = pickString(item, "itemStatus", "status");
            String mainImageUrl = pickString(item, "picInfo.picUrl", "detailParams.picUrl", "picUrl");

            // 详情接口补齐
            String description = null;
            Integer stock = null;
            String images = null;
            String detailStatus = null;
            try {
                JsonNode detailResp = productApi.getProductDetail(itemId);
                if (isMtopSuccess(detailResp)) {
                    JsonNode detailData = detailResp.path("data");
                    JsonNode b2cItem = detailData.path("b2cItemDO");
                    JsonNode picDetail = detailData.path("picDetailDO");
                    JsonNode itemDO = detailData.path("itemDO");
                    description = pickText(b2cItem, "desc");
                    if (description.isEmpty()) description = pickText(detailData, "desc");
                    Integer q = pickInt(itemDO, "quantity");
                    if (q == null) q = pickInt(b2cItem, "quantity");
                    if (q != null) stock = q;
                    images = extractImagesJson(picDetail.path("picUrlList"));
                    if (images == null) images = extractImagesJson(b2cItem.path("picUrlList"));
                    if (images == null) images = extractImagesJson(detailData.path("picUrlList"));
                    detailStatus = pickString(itemDO, "itemStatus");
                    if (detailStatus == null || detailStatus.isEmpty()) detailStatus = pickString(detailData, "itemStatus");
                    // 主图兜底：取详情第一张
                    String detailMain = firstPicUrl(picDetail.path("picUrlList"));
                    if (detailMain == null) detailMain = firstPicUrl(b2cItem.path("picUrlList"));
                    if (detailMain != null) mainImageUrl = detailMain;
                }
            } catch (Exception e) {
                logger.warn("sync: detail failed item {}: {}", itemId, e.getMessage());
            }

            if (rawStatus == null || rawStatus.isEmpty()) rawStatus = detailStatus;
            String status = mapStatus(rawStatus);
            if (images == null) images = extractImagesFromImageInfos(pickString(item, "detailParams.imageInfos"));
            if (mainImageUrl == null || mainImageUrl.isBlank()) mainImageUrl = firstImageFromJsonArray(images);
            if (orig == null) orig = extractOriginalPriceFromLabels(item);

            XianyuProduct p = new XianyuProduct();
            p.setAccountId(accountId);
            p.setItemId(itemId);
            p.setTitle(title);
            if (price != null) p.setPrice(price);
            if (orig != null) p.setOriginalPrice(orig);
            if (stock != null) p.setStock(stock);
            p.setImageUrl(mainImageUrl);
            p.setImages(images);
            if (description != null) p.setDescription(description);
            if (status != null) p.setStatus(status);
            applyListFields(p, item, card, rawStatus);
            p.setUpdatedAt(LocalDateTime.now());
            list.add(p);

            // 诊断：每 10 条记录一次字段写入情况，定位同步是否拿到数据
            if (syncId != null && (current % 10 == 0 || current == total)) {
                logger.info("sync: detail item {} descLen={} imgLen={} imgUrl={}",
                        itemId,
                        description == null ? "null" : String.valueOf(description.length()),
                        images == null ? "null" : String.valueOf(images.length()),
                        mainImageUrl == null ? "null" : mainImageUrl.substring(0, Math.min(60, mainImageUrl.length())));
                syncProgressService.update(Progress.detailing(syncId, current, total));
            }
        }
        return list;
    }

    /**
     * 把图片节点（数组）序列化为 JSON 数组字符串（["url1","url2",...]）。
     * 每项支持：纯字符串 / 对象取 url 或 picUrl。空则返回 null。
     */
    private String extractImagesJson(JsonNode picList) {
        if (picList == null || !picList.isArray() || picList.size() == 0) return null;
        List<String> urls = new ArrayList<>();
        for (JsonNode pic : picList) {
            if (pic.isTextual()) {
                String s = pic.asText();
                if (s != null && !s.isBlank()) urls.add(s);
            } else {
                String u = pickText(pic, "url", "picUrl", "cdnUrl", "imageUrl");
                if (!u.isEmpty()) urls.add(u);
            }
        }
        if (urls.isEmpty()) return null;
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < urls.size(); i++) {
            if (i > 0) sb.append(",");
            sb.append("\"").append(urls.get(i).replace("\"", "\\\"")).append("\"");
        }
        return sb.append("]").toString();
    }

    /**
     * 取图片节点（数组）里第一个 URL，无则 null。
     */
    private String firstPicUrl(JsonNode picList) {
        if (picList == null || !picList.isArray() || picList.size() == 0) return null;
        for (JsonNode pic : picList) {
            if (pic.isTextual()) {
                String s = pic.asText();
                if (s != null && !s.isBlank()) return s;
            } else {
                String u = pickText(pic, "url", "picUrl", "cdnUrl", "imageUrl");
                if (!u.isEmpty()) return u;
            }
        }
        return null;
    }

    /**
     * 从商品详情接口取真库存。真验结论（2026-07-21 dump）：
     * 真库存字段是 data.itemDO.quantity；商品列表接口不返回库存，故必须拉详情。
     * 拉失败返回 null（调用方回退到列表字段）。
     */
    private Integer resolveStockFromDetail(XianyuProductApiService productApi, String itemId) {
        try {
            JsonNode resp = productApi.getProductDetail(itemId);
            if (resp == null) return null;
            JsonNode itemDO = resp.path("data").path("itemDO").path("quantity");
            if (itemDO.isMissingNode() || itemDO.isNull()) return null;
            return itemDO.asInt();
        } catch (Exception e) {
            return null;
        }
    }

    private List<JsonNode> fetchAllProductCards(XianyuProductApiService productApi, int pageSize, String syncId) {
        int size = Math.min(20, Math.max(1, pageSize));
        List<JsonNode> cards = new ArrayList<>();
        for (int page = 1; page <= 100; page++) {
            JsonNode resp = productApi.getMyProducts(String.valueOf(page), String.valueOf(size));
            validateProductListResponse(resp);
            JsonNode listNode = resolveProductList(resp);
            int count = 0;
            for (JsonNode card : listNode) {
                cards.add(card);
                count++;
            }
            boolean nextPage = hasNextProductPage(resp);
            logger.info("sync products page {} size={} count={} nextPage={} totalFetched={}", page, size, count, nextPage, cards.size());
            if (syncId != null) {
                syncProgressService.update(Progress.listing(syncId));
            }
            if (!nextPage) break;
            if (count == 0) {
                throw new IllegalStateException("闲鱼商品分页异常：nextPage=true 但当前页为空，已停止同步以避免部分对齐");
            }
        }
        return cards;
    }

    /** 列表失败/结构异常必须显式失败，不能返回空列表让调用方误判为“账号已无商品”。 */
    void validateProductListResponse(JsonNode resp) {
        if (!isMtopSuccess(resp)) {
            throw new IllegalStateException("闲鱼商品列表获取失败：" + safeMtopMsg(resp));
        }
        if (resolveProductList(resp) == null) {
            throw new IllegalStateException("闲鱼商品列表响应格式异常，已停止同步以避免误判商品下架");
        }
    }

    private boolean hasNextProductPage(JsonNode resp) {
        JsonNode data = resp != null && resp.has("data") ? resp.path("data") : resp;
        return data != null && data.path("nextPage").asBoolean(false);
    }

    private void applyListFields(XianyuProduct p, JsonNode item, JsonNode card, String rawStatus) {
        p.setCategoryId(pickString(item, "categoryId", "detailParams.categoryId"));
        p.setDetailUrl(pickString(item, "detailUrl"));
        p.setAuctionType(pickString(item, "auctionType"));
        p.setItemStatusRaw(rawStatus);
        p.setPostInfo(pickString(item, "detailParams.postInfo", "postInfo"));
        p.setImageInfos(pickString(item, "detailParams.imageInfos"));
        p.setPicWidth(pickInt(item, "picInfo.width", "detailParams.picWidth"));
        p.setPicHeight(pickInt(item, "picInfo.height", "detailParams.picHeight"));
        JsonNode hasVideo = navigate(item, "picInfo.hasVideo");
        if (hasVideo != null && !hasVideo.isMissingNode() && !hasVideo.isNull()) {
            p.setHasVideo(hasVideo.asBoolean(false));
        }
        p.setRawData(serializeJson(item != null && !item.isMissingNode() ? item : card));
    }

    private String serializeJson(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) return null;
        try {
            return MAPPER.writeValueAsString(node);
        } catch (Exception e) {
            return node.toString();
        }
    }

    private String extractImagesFromImageInfos(String imageInfos) {
        if (imageInfos == null || imageInfos.isBlank()) return null;
        try {
            JsonNode arr = MAPPER.readTree(imageInfos);
            return extractImagesJson(arr);
        } catch (Exception e) {
            return null;
        }
    }

    private String firstImageFromJsonArray(String imagesJson) {
        if (imagesJson == null || imagesJson.isBlank()) return null;
        try {
            JsonNode arr = MAPPER.readTree(imagesJson);
            if (arr.isArray() && arr.size() > 0) return arr.get(0).asText(null);
        } catch (Exception ignored) {}
        return null;
    }

    private BigDecimal extractOriginalPriceFromLabels(JsonNode item) {
        JsonNode tagList = item.path("itemLabelDataVO").path("labelData").path("r3").path("tagList");
        if (!tagList.isArray()) return null;
        for (JsonNode tag : tagList) {
            String content = pickString(tag, "data.content");
            if (content == null || !content.startsWith("¥")) continue;
            try {
                return new BigDecimal(content.substring(1).trim());
            } catch (NumberFormatException ignored) {}
        }
        return null;
    }

    /** 闲鱼返回结构多变，按优先级探若干路径名。真实结构为 data.cardList[] */
    private JsonNode resolveProductList(JsonNode resp) {
        if (resp == null) return null;
        // resp 本身可能就是 data 节点，也可能要进 data
        JsonNode data = resp.has("data") ? resp.get("data") : resp;
        String[] candidates = {"cardList", "mygoodsList", "list", "items", "itemList", "result"};
        for (String key : candidates) {
            JsonNode n = data != null ? data.get(key) : null;
            if (n != null && n.isArray()) return n;
        }
        // 顶层也试一次
        for (String key : candidates) {
            JsonNode n = resp.get(key);
            if (n != null && n.isArray()) return n;
        }
        return null;
    }

    private String pickString(JsonNode node, String... keys) {
        if (node == null) return null;
        for (String k : keys) {
            JsonNode n = navigate(node, k);
            if (n != null && !n.isNull() && !n.asText("").isBlank()) return n.asText();
        }
        return null;
    }

    /** 按点分路径（如 priceInfo.price）向下导航到目标节点 */
    private JsonNode navigate(JsonNode root, String path) {
        if (root == null || path == null) return null;
        JsonNode cur = root;
        for (String seg : path.split("\\.")) {
            if (cur == null || !cur.isObject()) return null;
            cur = cur.get(seg);
        }
        return cur;
    }

    private BigDecimal pickBigDecimal(JsonNode node, String... keys) {
        String s = pickString(node, keys);
        if (s == null) return null;
        try { return new BigDecimal(s); } catch (NumberFormatException e) { return null; }
    }

    private Integer pickInt(JsonNode node, String... keys) {
        String s = pickString(node, keys);
        if (s == null) return null;
        try { return Integer.parseInt(s); } catch (NumberFormatException e) { return null; }
    }

    /** 闲鱼图片字段可能是单 url、数组、或对象内 url，统一规整为 JSON 数组字符串 */
    private String pickImages(JsonNode item) {
        String[] keys = {"picUrl", "image", "imageUrl", "mainPic", "pictures"};
        for (String k : keys) {
            JsonNode n = item.get(k);
            if (n == null || n.isNull()) continue;
            if (n.isTextual()) return "[\"" + n.asText().replace("\"", "\\\"") + "\"]";
            if (n.isArray() && n.size() > 0) {
                List<String> urls = new ArrayList<>();
                for (JsonNode img : n) {
                    if (img.isTextual()) urls.add(img.asText());
                    else if (img.has("url")) urls.add(img.get("url").asText());
                }
                if (!urls.isEmpty()) {
                    StringBuilder sb = new StringBuilder("[");
                    for (int i = 0; i < urls.size(); i++) {
                        if (i > 0) sb.append(",");
                        sb.append("\"").append(urls.get(i).replace("\"", "\\\"")).append("\"");
                    }
                    return sb.append("]").toString();
                }
            }
        }
        return null;
    }

    /** 闲鱼商品状态映射到本地枚举。真实 itemStatus 是数字：0=在售，1=下架，2=草稿 */
    private String mapStatus(String raw) {
        if (raw == null) return null;
        String s = raw.trim();
        // 数字形式
        if ("0".equals(s)) return "ON_SALE";
        if ("1".equals(s)) return "OFF_SALE";
        if ("2".equals(s)) return "DRAFT";
        // 字符串形式兜底
        String sl = s.toLowerCase();
        if (sl.contains("onsale") || sl.contains("on_sale") || sl.contains("selling")) return "ON_SALE";
        // 注意不要用 contains("off")：会把 offer/soft 等无关词误判为下架
        if (sl.contains("offsale") || sl.contains("off_sale") || sl.contains("soldout") || sl.startsWith("off")) return "OFF_SALE";
        if (sl.contains("draft") || sl.contains("wait")) return "DRAFT";
        // 违规下架/删除/屏蔽类状态一律按 OFF_SALE 处理（原始值仍保留在 item_status_raw 供前端展示）
        if (s.contains("违规") || s.contains("审核") || s.contains("删除") || s.contains("屏蔽") || s.contains("禁")
                || sl.contains("violation") || sl.contains("deleted") || sl.contains("banned")
                || sl.contains("forbid") || sl.contains("punish") || sl.contains("audit") || sl.contains("shield")) {
            return "OFF_SALE";
        }
        return "ON_SALE"; // 默认按在售处理
    }

    /** 从平台列表卡片提取 itemId；对账只认平台列表，不认详情拉取结果。 */
    Set<String> extractItemIdsFromCards(List<JsonNode> cards) {
        Set<String> ids = new LinkedHashSet<>();
        if (cards == null) return ids;
        for (JsonNode card : cards) {
            if (card == null) continue;
            JsonNode item = card.has("cardData") && card.get("cardData") != null ? card.get("cardData") : card;
            String id = pickString(item, "id", "itemId", "item_id");
            if (id != null && !id.isBlank()) ids.add(id);
        }
        return ids;
    }

    /**
     * 平台对账：把「本地 ON_SALE 但平台商品列表已不存在」的商品标记为 OFF_SALE。
     * <p>闲鱼违规下架/删除的商品会从 getMyProducts 列表消失（或带违规状态），
     * 旧同步逻辑只 upsert 列表内商品，对消失商品永不感知 —— 本方法补上该缺口。
     * 仅更新 status/item_status_raw/updated_at 三个字段，不覆盖商品其他信息；
     * 有实际转下架时发布 PRODUCT_TAKE_DOWN 通知（含商品标题清单）。</p>
     *
     * @param fetchedItemIds 本次同步从平台拉到的全部商品 itemId
     * @return 本次实际转 OFF_SALE 的商品数
     */
    private int reconcilePlatformMissing(Long accountId, Set<String> fetchedItemIds) {
        LambdaQueryWrapper<XianyuProduct> qw = new LambdaQueryWrapper<>();
        qw.eq(XianyuProduct::getAccountId, accountId)
                .eq(XianyuProduct::getStatus, "ON_SALE")
                .isNotNull(XianyuProduct::getItemId);
        List<XianyuProduct> onSale = productMapper.selectList(qw);
        if (onSale.isEmpty()) return 0;

        List<String> missingTitles = new ArrayList<>();
        for (XianyuProduct p : onSale) {
            String itemId = p.getItemId();
            if (itemId == null || itemId.isBlank() || fetchedItemIds.contains(itemId)) continue;
            LambdaUpdateWrapper<XianyuProduct> uw = new LambdaUpdateWrapper<>();
            uw.eq(XianyuProduct::getId, p.getId())
                    .set(XianyuProduct::getStatus, "OFF_SALE")
                    .set(XianyuProduct::getItemStatusRaw, "PLATFORM_MISSING")
                    .set(XianyuProduct::getUpdatedAt, LocalDateTime.now());
            productMapper.update(null, uw);
            missingTitles.add(p.getTitle() != null ? p.getTitle() : itemId);
        }
        if (!missingTitles.isEmpty()) {
            try {
                XianyuAccount account = accountService.getById(accountId);
                String accountName = account != null && account.getAccountName() != null
                        ? account.getAccountName() : String.valueOf(accountId);
                Map<String, Object> vars = new LinkedHashMap<>();
                // 模板渲染只从 vars 取值（accountName 是事件独立字段，不会自动合并），必须显式放入
                vars.put("accountName", accountName);
                vars.put("items", String.join("、", missingTitles));
                eventPublisher.publishEvent(new NotifyEvent("PRODUCT_TAKE_DOWN", accountId, accountName, vars));
            } catch (Exception e) {
                logger.warn("sync: publish PRODUCT_TAKE_DOWN notify failed: {}", e.getMessage());
            }
        }
        return missingTitles.size();
    }

    /** 同步结果统计 */
    public static class SyncResult {
        public final int synced;
        public final int inserted;
        public final int updated;
        public final int takenDown;
        public SyncResult(int synced, int inserted, int updated) {
            this(synced, inserted, updated, 0);
        }
        public SyncResult(int synced, int inserted, int updated, int takenDown) {
            this.synced = synced;
            this.inserted = inserted;
            this.updated = updated;
            this.takenDown = takenDown;
        }
    }



    /** 商品同步或 mutation 后清看板缓存；缓存失败不阻断商品主流程。 */
    private void evictDashboardCache() {
        if (monitorService == null) return;
        try {
            monitorService.invalidateCache();
        } catch (Exception e) {
            logger.warn("[Product] invalidate dashboard cache failed: {}", e.getMessage());
        }
    }

    /** 将 URL 列表序列化为 JSON 数组字符串，null/空列表返回 null */
    private String toJsonArray(List<String> urls) {
        if (urls == null || urls.isEmpty()) return null;
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < urls.size(); i++) {
            if (i > 0) sb.append(",");
            sb.append("\"").append(urls.get(i).replace("\"", "\\\"")).append("\"");
        }
        return sb.append("]").toString();
    }
}
