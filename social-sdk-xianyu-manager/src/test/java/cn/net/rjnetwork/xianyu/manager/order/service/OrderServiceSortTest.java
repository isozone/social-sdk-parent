package cn.net.rjnetwork.xianyu.manager.order.service;

import cn.net.rjnetwork.xianyu.manager.order.mapper.OrderMapper;
import cn.net.rjnetwork.xianyu.manager.order.model.XianyuOrder;
import cn.net.rjnetwork.xianyu.manager.product.mapper.ProductMapper;
import cn.net.rjnetwork.xianyu.manager.virtual.mapper.VirtualShipTaskMapper;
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

class OrderServiceSortTest {

    @BeforeAll
    static void initTableInfo() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "test"), XianyuOrder.class);
    }

    @Test
    void soldOrdersSortByOrderCreationTimeDescending() {
        OrderMapper mapper = mock(OrderMapper.class);
        when(mapper.selectPage(any(), any())).thenAnswer(invocation -> invocation.getArgument(0));
        OrderService service = new OrderService(mapper, mock(VirtualShipTaskMapper.class), mock(ProductMapper.class));

        service.listPage(1, 20, null, "SOLD");

        ArgumentCaptor<Wrapper<XianyuOrder>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(mapper).selectPage(any(), captor.capture());
        String sql = captor.getValue().getSqlSegment().replace(" ", "");
        assertTrue(sql.contains("ORDERBYorder_timeDESC,created_atDESC,idDESC"), sql);
    }
}
