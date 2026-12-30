package cn.net.rjnetwork.xianyu.manager.product.service;

import cn.net.rjnetwork.xianyu.api.XianyuMtopApiClient;
import cn.net.rjnetwork.xianyu.api.XianyuProductApiService;
import cn.net.rjnetwork.xianyu.manager.account.model.XianyuAccount;
import cn.net.rjnetwork.xianyu.manager.account.service.AccountService;
import cn.net.rjnetwork.xianyu.manager.monitor.service.MonitorService;
import cn.net.rjnetwork.xianyu.manager.product.mapper.ProductMapper;
import cn.net.rjnetwork.xianyu.manager.product.model.XianyuProduct;
import cn.net.rjnetwork.xianyu.manager.sdk.XianyuMtopClientFactory;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.MockedConstruction;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ProductSyncConsistencyTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeAll
    static void initTableInfo() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "test"), XianyuProduct.class);
    }

    @Test
    void failedListResponseMustNotBeTreatedAsEmptySuccess() throws Exception {
        ProductService service = service(mock(ProductMapper.class));
        JsonNode response = objectMapper.readTree("{\"ret\":[\"FAIL_SYS_SESSION_EXPIRED::Session过期\"],\"data\":{}}");

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> service.validateProductListResponse(response));

        assertTrue(error.getMessage().contains("商品列表获取失败"));
    }

    @Test
    void malformedSuccessResponseMustFailClosed() throws Exception {
        ProductService service = service(mock(ProductMapper.class));
        JsonNode response = objectMapper.readTree("{\"ret\":[\"SUCCESS::ok\"],\"data\":{\"unexpected\":true}}");

        assertThrows(IllegalStateException.class, () -> service.validateProductListResponse(response));
    }

    @Test
    void validEmptyListIsAcceptedForFullReconciliation() throws Exception {
        ProductService service = service(mock(ProductMapper.class));
        JsonNode response = objectMapper.readTree("{\"ret\":[\"SUCCESS::ok\"],\"data\":{\"cardList\":[]}}");

        assertDoesNotThrow(() -> service.validateProductListResponse(response));
    }

    @Test
    void reconciliationIdsComeFromPlatformCardsNotDetailResults() throws Exception {
        JsonNode cards = objectMapper.readTree("[{\"cardData\":{\"id\":\"100\"}},{\"itemId\":\"200\"},{\"cardData\":{\"id\":\"\"}}]");

        ProductService service = service(mock(ProductMapper.class));
        Set<String> ids = service.extractItemIdsFromCards(List.of(cards.get(0), cards.get(1), cards.get(2)));

        assertEquals(Set.of("100", "200"), ids);
    }

    @Test
    void scheduledSyncAlsoMarksMissingProductOffSale() throws Exception {
        ProductMapper mapper = mock(ProductMapper.class);
        AccountService accountService = mock(AccountService.class);
        ProductService service = service(mapper, accountService);
        XianyuAccount account = new XianyuAccount();
        account.setId(2L);
        account.setAccountName("001");
        account.setCookieHeader("unb=123");
        when(accountService.getById(2L)).thenReturn(account);

        XianyuMtopClientFactory factory = mock(XianyuMtopClientFactory.class);
        when(factory.create(account)).thenReturn(mock(XianyuMtopApiClient.class));
        ReflectionTestUtils.setField(service, "xianyuMtopClientFactory", factory);

        XianyuProduct missing = new XianyuProduct();
        missing.setId(50L);
        missing.setAccountId(2L);
        missing.setItemId("missing");
        missing.setTitle("missing item");
        missing.setStatus("ON_SALE");
        when(mapper.selectList(any())).thenReturn(List.of(missing));

        JsonNode listResponse = objectMapper.readTree(
                "{\"ret\":[\"SUCCESS::ok\"],\"data\":{\"cardList\":[{\"cardData\":{\"id\":\"100\",\"title\":\"T\",\"itemStatus\":0}}]}}");
        JsonNode detailResponse = objectMapper.readTree(
                "{\"ret\":[\"SUCCESS::ok\"],\"data\":{\"itemDO\":{\"id\":\"100\",\"title\":\"T\",\"priceInCent\":\"100\",\"quantity\":\"1\",\"itemStatus\":\"0\"}}}");

        try (MockedConstruction<XianyuProductApiService> construction = mockConstruction(XianyuProductApiService.class,
                (mock, context) -> {
                    when(mock.getMyProducts(anyString(), anyString())).thenReturn(listResponse);
                    when(mock.getProductDetail(anyString())).thenReturn(detailResponse);
                })) {
            ProductService.SyncResult result = service.syncFromXianyu(2L);
            assertEquals(1, result.takenDown);
            verify(construction.constructed().get(0)).getMyProducts("1", "20");
        }

        verify(mapper).update(isNull(), any());
    }

    private ProductService service(ProductMapper mapper) {
        return service(mapper, mock(AccountService.class));
    }

    private ProductService service(ProductMapper mapper, AccountService accountService) {
        ProductService service = new ProductService(mapper, accountService, mock(SyncProgressService.class));
        ReflectionTestUtils.setField(service, "eventPublisher", mock(ApplicationEventPublisher.class));
        ReflectionTestUtils.setField(service, "monitorService", mock(MonitorService.class));
        return service;
    }
}
