package cn.net.rjnetwork.xianyu.manager.product.service;

import cn.net.rjnetwork.xianyu.manager.account.service.AccountService;
import cn.net.rjnetwork.xianyu.manager.product.mapper.ProductMapper;
import cn.net.rjnetwork.xianyu.manager.product.model.XianyuProduct;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ProductServiceSortTest {

    @BeforeAll
    static void initTableInfo() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "test"), XianyuProduct.class);
    }

    @Test
    void productsGroupOnSaleFirstAndOffSaleLast() {
        ProductMapper mapper = mock(ProductMapper.class);
        when(mapper.selectPage(any(), any())).thenAnswer(invocation -> invocation.getArgument(0));
        ProductService service = new ProductService(mapper, mock(AccountService.class), mock(SyncProgressService.class));

        service.listPage(1, 20, null, null, null);

        ArgumentCaptor<Wrapper<XianyuProduct>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(mapper).selectPage(any(), captor.capture());
        String sql = captor.getValue().getSqlSegment().replace(" ", "");
        assertTrue(sql.contains("ORDERBYCASEWHENstatus='ON_SALE'THEN0WHENstatus='OFF_SALE'THEN2ELSE1ENDASC,updated_atDESC"), sql);
    }
}
