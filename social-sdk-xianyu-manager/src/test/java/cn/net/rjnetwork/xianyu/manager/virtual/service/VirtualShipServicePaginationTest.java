package cn.net.rjnetwork.xianyu.manager.virtual.service;

import cn.net.rjnetwork.xianyu.manager.account.mapper.AccountMapper;
import cn.net.rjnetwork.xianyu.manager.clouddisk.service.ShipMaterialService;
import cn.net.rjnetwork.xianyu.manager.order.mapper.OrderMapper;
import cn.net.rjnetwork.xianyu.manager.product.mapper.ProductMapper;
import cn.net.rjnetwork.xianyu.manager.virtual.mapper.ShipCardMapper;
import cn.net.rjnetwork.xianyu.manager.virtual.mapper.VirtualCardPoolMapper;
import cn.net.rjnetwork.xianyu.manager.virtual.mapper.VirtualShipConfigMapper;
import cn.net.rjnetwork.xianyu.manager.virtual.mapper.VirtualShipTaskMapper;
import cn.net.rjnetwork.xianyu.manager.virtual.model.ShipCard;
import cn.net.rjnetwork.xianyu.manager.virtual.model.VirtualShipTask;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class VirtualShipServicePaginationTest {

    @Test
    void pageTasksKeepsTotalAndPagingMetadata() {
        VirtualShipTaskMapper mapper = mock(VirtualShipTaskMapper.class);
        VirtualShipService service = new VirtualShipService(
                mapper,
                mock(VirtualCardPoolMapper.class),
                mock(VirtualShipConfigMapper.class),
                mock(ProductMapper.class),
                mock(OrderMapper.class),
                mock(AccountMapper.class),
                mock(VirtualMessageSender.class),
                mock(ShipMaterialService.class),
                mock(ApplicationEventPublisher.class));

        Page<VirtualShipTask> page = new Page<>(2, 20, 45);
        page.setRecords(List.of(new VirtualShipTask()));
        when(mapper.selectPage(any(), any())).thenReturn(page);

        Page<VirtualShipTask> result = service.pageTasks("PENDING", 2, 20);

        assertSame(page, result);
        assertEquals(45, result.getTotal());
        assertEquals(2, result.getCurrent());
        assertEquals(20, result.getSize());
    }

    @Test
    void pageCardsKeepsTotalAndPagingMetadata() {
        VirtualShipTaskMapper taskMapper = mock(VirtualShipTaskMapper.class);
        ShipCardMapper shipCardMapper = mock(ShipCardMapper.class);
        VirtualShipService service = new VirtualShipService(
                taskMapper,
                mock(VirtualCardPoolMapper.class),
                mock(VirtualShipConfigMapper.class),
                mock(ProductMapper.class),
                mock(OrderMapper.class),
                mock(AccountMapper.class),
                mock(VirtualMessageSender.class),
                mock(ShipMaterialService.class),
                mock(ApplicationEventPublisher.class));
        service.setShipCardMapper(shipCardMapper);

        Page<ShipCard> page = new Page<>(3, 50, 120);
        page.setRecords(List.of(new ShipCard()));
        when(shipCardMapper.selectPage(any(), any())).thenReturn(page);

        Page<ShipCard> result = service.pageCards(null, "AVAILABLE", 3, 50);

        assertSame(page, result);
        assertEquals(120, result.getTotal());
        assertEquals(3, result.getCurrent());
        assertEquals(50, result.getSize());
    }
}
