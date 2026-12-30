package cn.net.rjnetwork.xianyu.manager.product.service;

import cn.net.rjnetwork.xianyu.manager.account.service.AccountService;
import cn.net.rjnetwork.xianyu.manager.monitor.service.MonitorService;
import cn.net.rjnetwork.xianyu.manager.product.dto.ProductUpdateRequest;
import cn.net.rjnetwork.xianyu.manager.product.mapper.ProductMapper;
import cn.net.rjnetwork.xianyu.manager.product.model.XianyuProduct;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ProductServiceCacheEvictionTest {

    private ProductMapper productMapper;
    private MonitorService monitorService;
    private ProductService productService;

    @BeforeEach
    void setUp() {
        productMapper = mock(ProductMapper.class);
        monitorService = mock(MonitorService.class);
        productService = new ProductService(productMapper, mock(AccountService.class), mock(SyncProgressService.class));
        ReflectionTestUtils.setField(productService, "monitorService", monitorService);
    }

    @Test
    void productMutationInvalidatesDashboardCache() {
        XianyuProduct product = new XianyuProduct();
        product.setId(10L);
        product.setTitle("old");
        when(productMapper.selectById(10L)).thenReturn(product);

        ProductUpdateRequest request = new ProductUpdateRequest();
        request.setId(10L);
        request.setTitle("new");
        request.setStock(1);
        productService.update(request);

        verify(productMapper).updateById(product);
        verify(monitorService).invalidateCache();
    }
}
