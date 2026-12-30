package cn.net.rjnetwork.xianyu.manager.account.service;

import cn.net.rjnetwork.xianyu.manager.account.controller.AccountController;
import cn.net.rjnetwork.xianyu.manager.account.dto.QrLoginResponse;
import cn.net.rjnetwork.xianyu.manager.account.mapper.AccountMapper;
import cn.net.rjnetwork.xianyu.manager.account.model.XianyuAccount;
import cn.net.rjnetwork.xianyu.manager.auth.model.AdminUser;
import cn.net.rjnetwork.xianyu.manager.auth.service.AuthService;
import cn.net.rjnetwork.xianyu.manager.auth.filter.JwtAuthenticationFilter;
import cn.net.rjnetwork.xianyu.manager.auth.security.JwtUtils;
import cn.net.rjnetwork.xianyu.manager.config.SecurityConfig;
import cn.net.rjnetwork.xianyu.manager.virtual.model.VirtualShipTask;
import cn.net.rjnetwork.xianyu.manager.virtual.service.RedeliveryService;
import cn.net.rjnetwork.xianyu.manager.virtual.service.AutoShipService;
import cn.net.rjnetwork.xianyu.manager.virtual.service.VirtualShipService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.web.MockServletContext;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class DeliveryRecoveryTest {
    @TempDir Path tmp;
    private JdbcTemplate db;
    private DeliveryRecovery gate;
    private final String owner = "Bearer LOCAL_FIXTURE_A", viewer = "Bearer LOCAL_FIXTURE_B";
    private final String root = "/api/accounts/qr-login", recovery = "/api/accounts/recovery/status";
    private final String header = "X-Sdk-Dialog-Generation";

    @BeforeEach void before() throws Exception {
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(
                new org.apache.ibatis.builder.MapperBuilderAssistant(
                        new com.baomidou.mybatisplus.core.MybatisConfiguration(), "local-fixture"), XianyuAccount.class);
        db = new JdbcTemplate(new DriverManagerDataSource("jdbc:sqlite:" + tmp.resolve("synthetic.sqlite")));
        String schema;
        try (var in=getClass().getResourceAsStream("/db/schema-sqlite.sql")) {
            schema = new String(Objects.requireNonNull(in).readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
        }
        for (String table:List.of("xianyu_account","xianyu_product","xianyu_order","virtual_ship_config",
                                 "virtual_ship_task","delivery_log","delivery_finalization","ship_card","virtual_card_pool")) {
            int i=schema.indexOf("CREATE TABLE IF NOT EXISTS "+table+" (");
            assertTrue(i>=0);
            db.execute(schema.substring(i,schema.indexOf("\n);",i)+3));
        }
        db.update("INSERT INTO xianyu_account(id,account_name,user_id,status,last_login_at) VALUES(51,'fixture','original','ACTIVE',11),(52,'control','other','ACTIVE',22)");
        db.update("INSERT INTO xianyu_product(id,account_id,title,goods_type) VALUES(3,51,'fixture','VIRTUAL')");
        db.update("INSERT INTO virtual_ship_config(id,account_id,enabled) VALUES(1,51,1)");
        db.update("INSERT INTO xianyu_order(id,account_id,type,status,order_status,trade_status_enum,order_id,is_seller,product_id,require_virtual_ship) VALUES(7,51,'SOLD','PAID','PAID','trade_paid','local-order',1,3,1)");
        db.update("INSERT INTO virtual_ship_task(id,account_id,order_id,product_id,status,retry_count) VALUES(9,51,7,3,'AUTH_WAIT',0)");
        gate=new DeliveryRecovery(db,true,"51");
    }

    private VirtualShipTask task() {
        var t=new VirtualShipTask();
        t.setAccountId(51L); t.setOrderId(7L); t.setProductId(3L); t.setId(9L);
        t.setStatus(DeliveryRecovery.WAIT); t.setRetryCount(0);
        return t;
    }
    private String state() { return gate.summaries().get(0).state(); }

    @Test void disabledByDefaultAndBounded() {
        assertTrue(DeliveryRecovery.disabled().scope().isEmpty());
        assertThrows(IllegalArgumentException.class,()->new DeliveryRecovery(db,false,"51"));
        assertThrows(IllegalArgumentException.class,()->new DeliveryRecovery(db,true,"0"));
        assertThrows(IllegalArgumentException.class,()->new DeliveryRecovery(db,true,"51,51"));
        assertFalse(gate.scoped(52L));
        var unguarded=task(); unguarded.setAccountId(52L);unguarded.setStatus("PENDING");
        assertFalse(gate.protectedTask(unguarded));
        assertFalse(gate.claim(unguarded));
    }

    @Test void restartAndOfflineDoNotInventAuthorization() {
        assertEquals("REAUTH",state());
        assertFalse(gate.claim(task()));
        gate.accepted(51,"other");
        assertFalse(gate.claim(task()));
        gate.accepted(51,"original");
        assertEquals("READY",state());
        db.update("UPDATE xianyu_account SET status='OFFLINE' WHERE id=51");
        assertFalse(gate.claim(task()));
        assertEquals("UNKNOWN",state());
        db.update("UPDATE xianyu_account SET status='ACTIVE' WHERE id=51");
        assertEquals("READY",state());
        db.update("UPDATE xianyu_account SET status='COOKIE_EXPIRED' WHERE id=51");
        assertEquals("REAUTH",state());
        db.update("UPDATE xianyu_account SET status='ACTIVE' WHERE id=51");
        assertFalse(gate.claim(task()));
        gate.accepted(51,"original");
        db.update("UPDATE xianyu_account SET last_login_at=12 WHERE id=51");
        assertFalse(gate.claim(task()));
        gate.accepted(51,"original");
        gate = new DeliveryRecovery(db,true,"51");
        assertFalse(gate.claim(task()));
        assertEquals(1,gate.summaries().get(0).waiting());
        gate.accepted(51,"original");
        assertTrue(gate.claim(task()));
        gate = new DeliveryRecovery(db,true,"51");
        gate.accepted(51,"original");
        assertFalse(gate.claim(task()));
        assertEquals(1,gate.summaries().get(0).review());
    }

    @Test void oneDurableClaimFromCompetingReadersEvenWhenRestarted() throws Exception {
        var other=new DeliveryRecovery(db,true,"51");
        gate.accepted(51,"original"); other.accepted(51,"original");
        var start=new CountDownLatch(1);
        var pool=Executors.newFixedThreadPool(2);
        try {
            var a=pool.submit(()->{start.await();return gate.claim(task());});
            var b=pool.submit(()->{start.await();return other.claim(task());});
            start.countDown();
            assertNotEquals(a.get(5,TimeUnit.SECONDS), b.get(5,TimeUnit.SECONDS));
            assertEquals("PROCESSING",db.queryForObject("SELECT status FROM virtual_ship_task WHERE id=9",String.class));
            assertThrows(org.springframework.dao.DataAccessException.class,()->db.update(
                    "INSERT INTO virtual_ship_task(account_id,order_id,product_id,status) VALUES(51,7,3,'AUTH_WAIT')"));
        } finally { pool.shutdownNow(); }
    }

    @Test void ambiguousDeliveryAndTimeoutCannotReplayOrClearEvidence() {
        gate.accepted(51,"original");
        var auto=mock(AutoShipService.class, CALLS_REAL_METHODS);
        var service=mock(VirtualShipService.class,CALLS_REAL_METHODS);
        var retry=mock(RedeliveryService.class,CALLS_REAL_METHODS);
        for (var obj:List.of(auto,service,retry)) ReflectionTestUtils.setField(obj,"recovery",gate);
        for (String st:List.of("PENDING","PROCESSING","SENT_PENDING_ACK","FAILED","SKIPPED","RETRY_EXHAUSTED","SUCCESS")) {
            db.update("UPDATE virtual_ship_task SET status=? WHERE id=9",st);
            var row=task(); row.setStatus(st);
            assertFalse(gate.claim(task()));
            assertThrows(IllegalStateException.class,()->auto.processShipTask(row));
            assertThrows(IllegalStateException.class,()->retry.retryOne(row));
            assertThrows(IllegalStateException.class,()->service.resetTaskForRetry(row));
            assertEquals(st,row.getStatus());
        }
        for (String evidence:List.of("sent_at=22","processed_at=22","error_message='result unknown'","message_id='delivered'","retry_count=1")) {
            db.update("UPDATE virtual_ship_task SET status='AUTH_WAIT',"+evidence+" WHERE id=9");
            assertFalse(gate.claim(task()));
            assertEquals(1,gate.summaries().get(0).review());
            db.update("UPDATE virtual_ship_task SET sent_at=NULL,processed_at=NULL,error_message=NULL,message_id=NULL,retry_count=0");
        }
    }

    @Test void wrongOrderAccountProductRefundDuplicateOrHistoryBlocksRelease() {
        gate.accepted(51,"original");
        for (String mismatch:List.of("status='REFUNDED'","order_status='REFUNDING'","account_id=52","product_id=99",
                "trade_status_enum='buyer_to_confirm'","trade_status_enum=NULL","type='BOUGHT'","is_seller=0","virtual_shipped_at=55","deliver_content='synthetic'","deleted=1")) {
            db.update("UPDATE xianyu_order SET "+mismatch+" WHERE id=7");
            assertFalse(gate.claim(task()));
            db.update("UPDATE xianyu_order SET status='PAID',order_status='PAID',trade_status_enum='trade_paid',account_id=51,product_id=3,type='SOLD',is_seller=1,virtual_shipped_at=NULL,deliver_content=NULL,deleted=0 WHERE id=7");
        }
        db.update("UPDATE virtual_ship_config SET enabled=0");
        assertFalse(gate.claim(task()));
        db.update("UPDATE virtual_ship_config SET enabled=1");
        db.update("INSERT INTO xianyu_order(id,account_id,order_id) VALUES(8,51,'local-order')");
        assertFalse(gate.claim(task()));
        db.update("UPDATE xianyu_order SET order_id='other' WHERE id=8");
        db.update("INSERT INTO delivery_log(order_id,status) VALUES(7,'FAILED')");
        assertFalse(gate.claim(task()));
        db.update("UPDATE delivery_log SET order_id=8");
        db.update("INSERT INTO ship_card(card_type,used_order_id) VALUES('synthetic',7)");
        assertFalse(gate.claim(task()));
        db.update("UPDATE ship_card SET used_order_id=8");
        db.update("INSERT INTO delivery_finalization(order_id,unit_index) VALUES(7,0)");
        assertFalse(gate.claim(task()));
    }

    @org.springframework.boot.test.context.TestConfiguration @EnableWebMvc @Import(SecurityConfig.class)
    static class Fixture {
        @Bean JwtAuthenticationFilter filter() {
            var jwt=mock(JwtUtils.class);
            for (var person:List.of("A","B")) {
                when(jwt.validateToken("LOCAL_FIXTURE_"+person)).thenReturn(true);
                when(jwt.getUsernameFromToken("LOCAL_FIXTURE_"+person)).thenReturn("operator-"+person);
            }
            return new JwtAuthenticationFilter(jwt);
        }
        static AuthService identities() {
            var service=mock(AuthService.class);
            for (int n=1;n<=2;n++) {
                var user = new AdminUser(); user.setRoleLevel(n==1?9:1); user.setDeleted(0);user.setId((long)n);
                when(service.findByUsername(n==1?"operator-A":"operator-B")).thenReturn(Optional.of(user));
            }
            return service;
        }
        @Bean OwnedQrAttempts attempts(AccountService accounts, AccountMapper rows, AuthService identities) {
            return new OwnedQrAttempts(accounts,rows,identities,true);
        }
        @Bean AccountController controller(AccountService accounts,OwnedQrAttempts attempts) {
            return new AccountController(accounts,mock(AccountProfileService.class),attempts);
        }
    }

    private void register(AnnotationConfigWebApplicationContext ctx) {
        ctx.register(Fixture.class);
        ctx.addBeanFactoryPostProcessor(f->{
            f.registerSingleton("recovery",gate);
            f.registerSingleton("accounts",mock(AccountService.class));
            f.registerSingleton("rows",mock(AccountMapper.class));
            f.registerSingleton("identities",Fixture.identities());
        });
    }

    @Test void managerSecurityAndVerifiedOriginalAccountControlScheduler() throws Exception {
        try (var ctx=new AnnotationConfigWebApplicationContext()) {
            ctx.setServletContext(new MockServletContext());
            register(ctx);
            ctx.refresh();
            MockMvc api=MockMvcBuilders.webAppContextSetup(ctx)
                    .addFilters((jakarta.servlet.Filter)ctx.getBean("springSecurityFilterChain")).build();
            var accounts=ctx.getBean(AccountService.class);
            var row = new XianyuAccount(); row.setId(51L);row.setUserId("original");row.setStatus("ACTIVE");
            when(ctx.getBean(AccountMapper.class).selectOne(any())).thenReturn(row);
            var created=new QrLoginResponse(); created.setSessionId("synthetic");created.setQrCodeDataUrl("local");
            when(accounts.createQrLoginSession(any())).thenReturn(created);
            when(accounts.pollOwnedQrLoginStatus(eq("synthetic"),any())).thenAnswer(call->{
                call.getArgument(1,OwnedQrAttempts.CommitCheck.class).claim(51L,"original");
                var complete=new QrLoginResponse();complete.setSessionId("synthetic");complete.setSuccess(true);complete.setStatus("SUCCESS");
                var info=new QrLoginResponse.AccountInfo();info.setId(51L);info.setStatus("ACTIVE");info.setUserId("original");
                complete.setAccount(info);return complete;
            });
            api.perform(get(recovery)).andExpect(status().is4xxClientError());
            api.perform(get(recovery).header("Authorization",viewer)).andExpect(jsonPath("$.data").isEmpty());
            api.perform(get(recovery).header("Authorization",owner)).andExpect(jsonPath("$.data[0].state").value("REAUTH"));
            String id=UUID.randomUUID().toString();
            String body=api.perform(post(root).header("Authorization",owner).header(header,id)
                            .contentType("application/json").content("{\"accountName\":\"fixture\",\"accountId\":51}"))
                    .andExpect(jsonPath("$.data.owned").value(true)).andReturn().getResponse().getContentAsString();
            String sid=new ObjectMapper().readTree(body).get("data").get("sessionId").asText();
            api.perform(get(root+"/status").param("sessionId",sid).header("Authorization",viewer).header(header,id))
                    .andExpect(jsonPath("$.success").value(false));
            assertFalse(gate.claim(task()));
            api.perform(get(root+"/status").param("sessionId",sid).header("Authorization",owner).header(header,id))
                    .andExpect(jsonPath("$.data.status").value("SUCCESS"));
            api.perform(get(root+"/status").param("sessionId",sid).header("Authorization",owner).header(header,id))
                    .andExpect(jsonPath("$.success").value(false));
            api.perform(get(recovery).header("Authorization",owner)).andExpect(jsonPath("$.data[0].state").value("READY"));
            assertTrue(gate.claim(task()));
            assertFalse(gate.claim(task()));
        }
    }

    // No application scan, schedules, real identity provider or personal profile.
    // Uses embedded Spring/Tomcat, real security filter chain, SQLite schema, production
    // main.js + hash router + manager layout; only provider and identity are synthetic.
    @Test
    @org.junit.jupiter.api.condition.EnabledIfSystemProperty(named="sdk.owned.browser",matches="true")
    void serverRouteAndOriginalAccountReverification() throws Exception {
        var web=Path.of("../social-sdk-xianyu-manager-web").toRealPath();
        var site=tmp.resolve("site");
        var build=new ProcessBuilder("node","tests/build-server-recovery.mjs",site.toString())
                .directory(web.toFile()).redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD).start();
        try {
            assertTrue(build.waitFor(70,TimeUnit.SECONDS));
            assertEquals(0,build.exitValue(),"production route build");
        } finally { if(build.isAlive()) build.destroyForcibly(); }

        db.update("INSERT INTO virtual_ship_task(account_id,order_id,product_id,status) VALUES(51,8,3,'SENT_PENDING_ACK'),(51,9,3,'FAILED')");
        db.update("UPDATE xianyu_account SET status='COOKIE_EXPIRED' WHERE id=51");
        var done=new CompletableFuture<String>();
        var serverFactory=new org.springframework.boot.web.embedded.tomcat.TomcatServletWebServerFactory(0);
        serverFactory.setAddress(java.net.InetAddress.getByName("127.0.0.1"));
        serverFactory.setBaseDirectory(tmp.resolve("tomcat").toFile());
        try (var ctx=new AnnotationConfigWebApplicationContext()) {
            register(ctx);
            var server=serverFactory.getWebServer(sc->{
                ctx.setServletContext(sc);
                ctx.refresh();
                var dispatcher=sc.addServlet("fixture-mvc",new org.springframework.web.servlet.DispatcherServlet(ctx));
                dispatcher.setLoadOnStartup(1);
                dispatcher.addMapping("/");
                var security=sc.addFilter("fixture-security",(jakarta.servlet.Filter)ctx.getBean("springSecurityFilterChain"));
                security.addMappingForUrlPatterns(null,false,"/api/*");
                var shell=sc.addServlet("fixture-ui",new jakarta.servlet.http.HttpServlet(){
                    @Override protected void service(jakarta.servlet.http.HttpServletRequest req,
                                                     jakarta.servlet.http.HttpServletResponse res) throws java.io.IOException {
                        String path=req.getRequestURI();
                        if (!("127.0.0.1:"+req.getLocalPort()).equals(req.getHeader("Host"))) {res.sendError(403);return;}
                        res.setHeader("Content-Security-Policy","default-src 'none'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'");
                        res.setHeader("Cache-Control","no-store");
                        if(path.equals("/fixture.html")){
                            res.setContentType("text/html;charset=UTF-8");
                            res.getWriter().write("<!doctype html><html><body><div id='app'></div><script type='module' src='/assets/test.js'></script></body></html>");
                        } else if(path.matches("/assets/[a-zA-Z0-9_-]+\\.(js|css)")){
                            res.setContentType(path.endsWith(".js")?"text/javascript":"text/css");
                            java.nio.file.Files.copy(site.resolve(path.substring(1)),res.getOutputStream());
                        } else if (path.matches("/smoke/[a-z]{1,16}") && "POST".equals(req.getMethod())
                                && "same-origin".equals(req.getHeader("Sec-Fetch-Site"))) {
                            done.complete(path.substring(7)); res.setStatus(204);
                        } else if (path.startsWith("/api/notify/")) {
                            res.setContentType("application/json");
                            res.getWriter().write("{\"success\":true,\"data\":[]}");
                        } else res.sendError(404);
                    }
                });
                shell.addMapping("/fixture.html","/assets/*","/smoke/*","/api/notify/*");
            });
            try {
                var accounts=ctx.getBean(AccountService.class);
                var row=new XianyuAccount();row.setId(51L);row.setAccountName("Synthetic fixture");
                row.setUserId("original");row.setStatus("COOKIE_EXPIRED");
                when(ctx.getBean(AccountMapper.class).selectOne(any())).thenReturn(row);
                when(accounts.listAll()).thenReturn(List.of(row));
                var created=new QrLoginResponse();created.setSessionId("local");
                created.setQrCodeDataUrl("data:image/gif;base64,R0lGODlhAQABAIAAAAAAAP///ywAAAAAAQABAAACAUwAOw==");
                when(accounts.createQrLoginSession(any())).thenReturn(created);
                var scanned=new QrLoginResponse();scanned.setSessionId("local");scanned.setStatus("SCANNED");
                when(accounts.pollOwnedQrLoginStatus(eq("local"),any())).thenReturn(scanned).thenAnswer(call->{
                    call.getArgument(1,OwnedQrAttempts.CommitCheck.class).claim(51L,"original");
                    db.update("UPDATE xianyu_account SET status='ACTIVE',last_login_at=13 WHERE id=51");
                    row.setStatus("ACTIVE");
                    var complete=new QrLoginResponse();complete.setSessionId("local");complete.setSuccess(true);complete.setStatus("SUCCESS");
                    var info=new QrLoginResponse.AccountInfo();info.setId(51L);info.setStatus("ACTIVE");info.setUserId("original");
                    complete.setAccount(info);return complete;
                });
                server.start();
                var base="http://127.0.0.1:"+server.getPort();
                var req=java.net.http.HttpRequest.newBuilder(java.net.URI.create(base+recovery)).GET().build();
                int denied=java.net.http.HttpClient.newHttpClient().send(req,java.net.http.HttpResponse.BodyHandlers.discarding()).statusCode();
                assertTrue(denied==401 || denied==403);
                var chrome = System.getProperty("sdk.browser.path","/Applications/Google Chrome.app/Contents/MacOS/Google Chrome");
                var browser = new ProcessBuilder(chrome, "--headless", "--disable-background-networking",
                        "--disable-sync","--no-first-run","--disable-extensions","--disable-component-update",
                        "--no-default-browser-check","--no-proxy-server","--host-resolver-rules=MAP * ~NOTFOUND, EXCLUDE 127.0.0.1",
                        "--user-data-dir=" + tmp.resolve("isolated"),base+"/fixture.html#/app/accounts")
                        .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start();
                try {
                    assertEquals("passed",done.get(45,TimeUnit.SECONDS),"server route");
                    assertTrue(gate.claim(task()));
                    assertFalse(gate.claim(task()));
                    assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM virtual_ship_task WHERE status='SENT_PENDING_ACK'",Integer.class));
                    assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM virtual_ship_task WHERE status='FAILED'",Integer.class));
                    verify(accounts,times(2)).pollOwnedQrLoginStatus(eq("local"),any());
                } finally {
                    browser.destroy();
                    if(!browser.waitFor(6,TimeUnit.SECONDS)) browser.destroyForcibly().waitFor(5,TimeUnit.SECONDS);
                }
            } finally { server.stop(); server.destroy(); }
        }
    }

    @Test void realBatchAndRealSqliteMapperRunBusinessRulesOnlyOnceAfterVerification() throws Exception {
        db.update("INSERT INTO virtual_ship_task(account_id,order_id,product_id,status,execute_at) VALUES(51,8,3,'SENT_PENDING_ACK',null),(51,9,3,'FAILED',null),(51,10,3,'SKIPPED',null)");
        var cfg=new com.baomidou.mybatisplus.core.MybatisConfiguration();
        cfg.setMapUnderscoreToCamelCase(true);
        cfg.setEnvironment(new org.apache.ibatis.mapping.Environment("test",
                new org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory(),db.getDataSource()));
        cfg.addMapper(cn.net.rjnetwork.xianyu.manager.virtual.mapper.VirtualShipTaskMapper.class);
        var factory = new com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder().build(cfg);
        try (var sql=factory.openSession(true)) {
            var tasks=sql.getMapper(cn.net.rjnetwork.xianyu.manager.virtual.mapper.VirtualShipTaskMapper.class);
            var rules=mock(cn.net.rjnetwork.xianyu.manager.order.ship.service.DeliveryRuleEngine.class);
            var orders=mock(cn.net.rjnetwork.xianyu.manager.order.mapper.OrderMapper.class);
            var order=new cn.net.rjnetwork.xianyu.manager.order.model.XianyuOrder();
            order.setId(7L);
            order.setAccountId(51L);
            order.setProductId(3L);
            order.setStatus("PAID");
            when(orders.selectById(7L)).thenReturn(order);
            var jobs=mock(cn.net.rjnetwork.xianyu.manager.batch.service.BatchJobService.class);
            var job=new cn.net.rjnetwork.xianyu.manager.batch.model.BatchJob();job.setId(1L);
            when(jobs.startBatch(anyString(), anyString(), anyString(), anyInt())).thenReturn(job);
            var messages=mock(cn.net.rjnetwork.xianyu.manager.message.service.MessageService.class);
            cn.net.rjnetwork.xianyu.manager.virtual.service.AutoShipService shipping=new cn.net.rjnetwork.xianyu.manager.virtual.service.AutoShipService(orders,null,null,
                    mock(cn.net.rjnetwork.xianyu.manager.virtual.mapper.DeliveryLogMapper.class),
                    tasks,mock(AccountMapper.class),null,rules,messages,jobs,mock(org.springframework.context.ApplicationEventPublisher.class),
                    mock(cn.net.rjnetwork.xianyu.manager.clouddisk.service.ShipMaterialService.class));
            ReflectionTestUtils.setField(shipping,"recovery",gate);
            when(rules.shouldBlock(any())).thenReturn(
                    new cn.net.rjnetwork.xianyu.manager.order.ship.service.DeliveryRuleEngine.BlockDecision(true,"BLOCK","fixture","synthetic policy"));
            shipping.runBatch("SCHEDULE");
            verifyNoInteractions(rules);
            gate.accepted(51,"original");
            sql.clearCache();
            shipping.runBatch("SCHEDULE");
            verify(rules,times(1)).shouldBlock(any());
            assertEquals("SKIPPED",db.queryForObject("SELECT status FROM virtual_ship_task WHERE id=9",String.class));
            // A repeated scan, legacy retry and redelivery must not re-enter.
            sql.clearCache();
            shipping.runBatch("SCHEDULE");
            var retry=new RedeliveryService(tasks,shipping,jobs);
            ReflectionTestUtils.setField(retry,"recovery",gate);
            retry.runBatch("SCHEDULE");
            verify(rules,times(1)).shouldBlock(any());
            verifyNoInteractions(messages);
            assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM virtual_ship_task WHERE status='SENT_PENDING_ACK'",Integer.class));
            assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM virtual_ship_task WHERE status='FAILED'",Integer.class));
        }
    }
}
