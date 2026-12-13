package cn.net.rjnetwork.xianyu.manager.account.service;

import cn.net.rjnetwork.xianyu.manager.account.controller.AccountController;
import cn.net.rjnetwork.xianyu.manager.account.dto.QrLoginRequest;
import cn.net.rjnetwork.xianyu.manager.account.dto.QrLoginResponse;
import cn.net.rjnetwork.xianyu.manager.account.mapper.AccountMapper;
import cn.net.rjnetwork.xianyu.manager.account.model.XianyuAccount;
import cn.net.rjnetwork.xianyu.manager.auth.model.AdminUser;
import cn.net.rjnetwork.xianyu.manager.auth.service.AuthService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class OwnedQrAttemptsTest {
    private static final String ROOT = "/api/accounts/qr-login", HEADER = "X-Sdk-Dialog-Generation";
    private final AccountMapper rows = mock(AccountMapper.class);
    private final AccountService accounts = mock(AccountService.class);
    private final AuthService identities = mock(AuthService.class);
    private final AtomicLong now = new AtomicLong();
    private final Authentication owner = new UsernamePasswordAuthenticationToken("operator-a", null, List.of());
    private final Authentication other = new UsernamePasswordAuthenticationToken("operator-b", null, List.of());
    private final String generation = UUID.randomUUID().toString();
    private final XianyuAccount row = new XianyuAccount();
    private OwnedQrAttempts service;
    private MockMvc http;

    private AdminUser admin(long id, int role) {
        AdminUser value = new AdminUser();
        value.setId(id);
        value.setDeleted(0);
        value.setRoleLevel(role);
        return value;
    }

    @BeforeEach void setup() {
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(
                new org.apache.ibatis.builder.MapperBuilderAssistant(
                        new com.baomidou.mybatisplus.core.MybatisConfiguration(), "local-fixture"), XianyuAccount.class);
        when(identities.findByUsername("operator-a")).thenReturn(Optional.of(admin(1L, 9)));
        when(identities.findByUsername("operator-b")).thenReturn(Optional.of(admin(2L, 1)));
        row.setId(51L);
        row.setUserId("subject-a");
        row.setStatus("OFFLINE");
        when(rows.selectOne(any())).thenReturn(row);
        var created = new QrLoginResponse();
        created.setSessionId("internal-demo");
        created.setQrCodeDataUrl("synthetic-image-only");
        created.setMessage("do-not-forward");
        when(accounts.createQrLoginSession(any())).thenReturn(created);
        service = new OwnedQrAttempts(accounts, rows, identities, true, now::get);
        http = MockMvcBuilders.standaloneSetup(new AccountController(accounts, mock(AccountProfileService.class), service)).build();
    }

    private QrLoginRequest request(Long id) {
        var r = new QrLoginRequest();
        r.setAccountId(id);
        r.setAccountName("test");
        return r;
    }

    private QrLoginResponse completed(long id) {
        var result = new QrLoginResponse();
        result.setSessionId("internal-demo");
        result.setSuccess(true);
        result.setStatus("SUCCESS");
        var account = new QrLoginResponse.AccountInfo();
        account.setId(id);
        account.setUserId("subject-a");
        account.setStatus("ACTIVE");
        result.setAccount(account);
        return result;
    }

    private String begin() throws Exception {
        String json = http.perform(post(ROOT).principal(owner).header(HEADER,generation)
                .contentType("application/json").content("{\"accountName\":\"fixture\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.owned").value(true))
                .andExpect(jsonPath("$.data.status").value("WAITING"))
                .andReturn().getResponse().getContentAsString();
        assertFalse(json.contains("internal-demo"));
        assertFalse(json.contains("do-not-forward"));
        return new ObjectMapper().readTree(json).path("data").path("sessionId").asText();
    }

    @Test void realRoutesEnforcePrincipalWindowAndConsumeOnlyOnce() throws Exception {
        String id = begin();
        http.perform(get(ROOT+"/status").principal(other).param("sessionId",id).header(HEADER,generation))
                .andExpect(jsonPath("$.success").value(false));
        http.perform(get(ROOT+"/status").principal(owner).param("sessionId",id).header(HEADER,UUID.randomUUID().toString()))
                .andExpect(jsonPath("$.success").value(false));
        when(accounts.pollOwnedQrLoginStatus(eq("internal-demo"),any())).thenAnswer(call -> {
            call.getArgument(1, OwnedQrAttempts.CommitCheck.class).claim(null, "subject-a");
            return completed(27);
        });
        String response = http.perform(get(ROOT+"/status").principal(owner).param("sessionId",id).header(HEADER,generation))
                .andExpect(jsonPath("$.data.status").value("SUCCESS")).andReturn().getResponse().getContentAsString();
        assertFalse(response.contains("subject-a"));
        assertFalse(response.contains("internal-demo"));
        http.perform(get(ROOT+"/status").principal(owner).param("sessionId",id).header(HEADER,generation))
                .andExpect(jsonPath("$.success").value(false));
        assertFalse(service.begin(owner,generation,request(null)).isSuccess());
        verify(accounts).pollOwnedQrLoginStatus(eq("internal-demo"),any());
        verify(accounts,never()).pollQrLoginStatus(any());
    }

    @Test void cancelAndExpiryDoNotContactProvider() throws Exception {
        String id=begin();
        http.perform(delete(ROOT+"/attempt").principal(other).param("sessionId",id).header(HEADER,generation))
                .andExpect(jsonPath("$.success").value(false));
        http.perform(delete(ROOT+"/attempt").principal(owner).param("sessionId",id).header(HEADER,generation))
                .andExpect(jsonPath("$.data.status").value("CANCELLED"));
        assertFalse(service.poll(owner,generation,id,false).isSuccess());
        String next=UUID.randomUUID().toString();
        id=service.begin(owner,next,request(null)).getData().sessionId();
        now.set(TimeUnit.MINUTES.toNanos(2));
        assertFalse(service.poll(owner,next,id,false).isSuccess());
        service.reap();
        verify(accounts,never()).pollOwnedQrLoginStatus(any(),any());
        verify(accounts,times(2)).forgetQrSession("internal-demo");
    }

    @Test void changedOrFrozenAccountCannotBeWritten() {
        assertFalse(service.begin(other,generation,request(51L)).isSuccess());
        String id=service.begin(owner,generation,request(51L)).getData().sessionId();
        row.setStatus("FROZEN");
        assertFalse(service.poll(owner,generation,id,false).isSuccess());
        assertFalse(service.begin(owner,UUID.randomUUID().toString(),request(51L)).isSuccess());
        verify(accounts,never()).pollOwnedQrLoginStatus(any(),any());
    }

    @Test void verifiedSubjectMustMatchExistingAccount() {
        String id=service.begin(owner,generation,request(51L)).getData().sessionId();
        when(accounts.pollOwnedQrLoginStatus(any(),any())).thenAnswer(call -> {
            call.getArgument(1, OwnedQrAttempts.CommitCheck.class).claim(51L,"subject-b");
            fail("unreachable: no write permitted");
            return null;
        });
        assertFalse(service.poll(owner,generation,id,false).isSuccess());
        assertFalse(service.poll(owner,generation,id,false).isSuccess());
        verify(accounts).pollOwnedQrLoginStatus(any(),any());
    }

    @Test void matchedExistingAccountCanBeConfirmed() {
        String id=service.begin(owner,generation,request(51L)).getData().sessionId();
        when(accounts.pollOwnedQrLoginStatus(any(),any())).thenAnswer(call -> {
            call.getArgument(1, OwnedQrAttempts.CommitCheck.class).claim(51L,"subject-a");
            return completed(51);
        });
        assertEquals("SUCCESS",service.poll(owner,generation,id,false).getData().status());
    }

    @Test void browserOrUncommittedSuccessIsNeverAnSdkReceipt() throws Exception {
        String id=begin();
        when(accounts.pollOwnedQrLoginStatus(any(),any())).thenReturn(completed(33));
        assertFalse(service.poll(owner,generation,id,false).isSuccess());
    }

    @Test void concurrentPollIsSingleFlightAndCancellationWinsBeforeCommit() throws Exception {
        String id=begin();
        var started = new CountDownLatch(1);
        var resume = new CountDownLatch(1);
        when(accounts.pollOwnedQrLoginStatus(any(),any())).thenAnswer(call -> {
            started.countDown();
            assertTrue(resume.await(5,TimeUnit.SECONDS));
            call.getArgument(1, OwnedQrAttempts.CommitCheck.class).claim(null,"subject-a");
            fail("cancelled operation reached the write boundary");
            return null;
        });
        var first=CompletableFuture.supplyAsync(()->service.poll(owner,generation,id,false));
        assertTrue(started.await(5,TimeUnit.SECONDS));
        try {
            assertEquals("WAITING",service.poll(owner,generation,id,false).getData().status());
            assertTrue(service.poll(owner,generation,id,true).isSuccess());
        } finally { resume.countDown(); }
        assertFalse(first.get(5,TimeUnit.SECONDS).isSuccess());
        verify(accounts).pollOwnedQrLoginStatus(any(),any());
    }

    @Test void timedOutDuringPollCannotCommit() throws Exception {
        String id=begin();
        when(accounts.pollOwnedQrLoginStatus(any(),any())).thenAnswer(call -> {
            now.set(TimeUnit.MINUTES.toNanos(3));
            call.getArgument(1, OwnedQrAttempts.CommitCheck.class).claim(null,"subject-a");
            fail("expired operation reached write");
            return null;
        });
        assertFalse(service.poll(owner,generation,id,false).isSuccess());
    }

    @Test void revokedActorAndReplacedWindowAreNotOwners() throws Exception {
        String old=begin();
        String next=UUID.randomUUID().toString();
        String current=service.begin(owner,next,request(null)).getData().sessionId();
        assertFalse(service.poll(owner,generation,old,false).isSuccess());
        when(identities.findByUsername("operator-a")).thenReturn(Optional.empty());
        assertFalse(service.poll(owner,next,current,false).isSuccess());
        verify(accounts,never()).pollOwnedQrLoginStatus(any(),any());
    }

    @Test void addingExistingIdentityIsNotAnAccountMerge() throws Exception {
        String id=begin();
        when(rows.selectCount(any())).thenReturn(1L);
        when(accounts.pollOwnedQrLoginStatus(any(),any())).thenAnswer(call -> {
            call.getArgument(1, OwnedQrAttempts.CommitCheck.class).claim(null,"subject-a");
            fail("duplicate subject reached account insertion");
            return null;
        });
        assertFalse(service.poll(owner,generation,id,false).isSuccess());
        verify(rows).selectCount(any());
    }

    @Test void oneExistingAccountCannotHaveTwoConcurrentOperators() {
        when(identities.findByUsername("operator-b")).thenReturn(Optional.of(admin(2L,9)));
        assertTrue(service.begin(owner,generation,request(51L)).isSuccess());
        assertFalse(service.begin(other,UUID.randomUUID().toString(),request(51L)).isSuccess());
        verify(accounts,times(1)).createQrLoginSession(any());
    }

    @Test void restartDoesNotRestoreAbandonedOrUnauthenticatedProof() throws Exception {
        String id=begin();
        var restarted = new OwnedQrAttempts(accounts, rows, identities, true, now::get);
        assertFalse(restarted.poll(owner,generation,id,false).isSuccess());
        verify(accounts,never()).pollOwnedQrLoginStatus(any(),any());
    }

    @Test void missingIdentityDisabledOrDatabaseFailureDoNotCreateSessions() {
        var disabled=new OwnedQrAttempts(accounts,rows,identities,false,now::get);
        assertFalse(disabled.begin(owner,generation,request(null)).isSuccess());
        assertFalse(service.begin(null,generation,request(null)).isSuccess());
        assertFalse(service.begin(owner,"",request(null)).isSuccess());
        when(rows.selectOne(any())).thenThrow(new IllegalStateException());
        assertFalse(service.begin(owner,generation,request(51L)).isSuccess());
        verifyNoInteractions(accounts);
    }

    // Explicit opt-in only. Real Vue + Axios + HTTP routes + transaction state,
    // synthetic administrator, storage and provider; no external service.
    @Test
    @org.junit.jupiter.api.condition.EnabledIfSystemProperty(named="sdk.owned.browser",matches="true")
    void renderedManagerCanCancelThenRestart(@org.junit.jupiter.api.io.TempDir java.nio.file.Path temp) throws Exception {
        var front = java.nio.file.Path.of("../social-sdk-xianyu-manager-web").toRealPath();
        var dest = temp.resolve("site");
        var build = new ProcessBuilder("node", "tests/build-owned-qr-browser.mjs", dest.toString())
                .directory(front.toFile()).redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD).start();
        try {
            assertTrue(build.waitFor(60, TimeUnit.SECONDS));
            assertEquals(0, build.exitValue(), "test-only Vite build");
        } finally { if (build.isAlive()) build.destroyForcibly(); }

        var created = new QrLoginResponse();
        created.setSessionId("local-only");
        created.setQrCodeDataUrl("data:image/gif;base64,R0lGODlhAQABAIAAAAAAAP///ywAAAAAAQABAAACAUwAOw==");
        when(accounts.createQrLoginSession(any())).thenReturn(created);
        var scanned = new QrLoginResponse();
        scanned.setSessionId("local-only");
        scanned.setStatus("SCANNED");
        var saved = new XianyuAccount();
        saved.setId(27L);
        saved.setAccountName("Synthetic local account");
        saved.setStatus("ACTIVE");
        when(accounts.listAll()).thenReturn(List.of()).thenReturn(List.of(saved));
        when(accounts.pollOwnedQrLoginStatus(eq("local-only"), any())).thenReturn(scanned).thenAnswer(call -> {
            call.getArgument(1, OwnedQrAttempts.CommitCheck.class).claim(null, "subject-a");
            var complete = completed(27);
            complete.setSessionId("local-only");
            return complete;
        });

        var done = new CompletableFuture<String>();
        var routes = new java.util.concurrent.CopyOnWriteArrayList<String>();
        var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 4);
        var host = "127.0.0.1:" + server.getAddress().getPort();
        var origin = "http://" + host;
        var mapper = new ObjectMapper();
        server.createContext("/", exchange -> {
            try (exchange) {
                var headers = exchange.getRequestHeaders();
                String path = exchange.getRequestURI().getPath(), method = exchange.getRequestMethod();
                if (!host.equals(headers.getFirst("Host"))) { exchange.sendResponseHeaders(403,-1); return; }
                var response = exchange.getResponseHeaders();
                response.set("Content-Security-Policy", "default-src 'none'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src data:; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'");
                response.set("Cache-Control", "no-store");
                byte[] body;
                String type;
                if (path.equals("/")) {
                    type = "text/html; charset=utf-8";
                    body = "<!doctype html><html><head><link href='/test.css' rel='stylesheet'></head><body><div id='app'></div><script type='module' src='/test.js'></script></body></html>".getBytes(java.nio.charset.StandardCharsets.UTF_8);
                } else if (path.equals("/test.js") || path.equals("/test.css")) {
                    body = java.nio.file.Files.readAllBytes(dest.resolve(path.substring(1)));
                    type = path.endsWith(".js") ? "text/javascript" : "text/css";
                } else {
                    if (!"same-origin".equals(headers.getFirst("Sec-Fetch-Site")) ||
                            (!method.equals("GET") && !origin.equals(headers.getFirst("Origin")))) {
                        exchange.sendResponseHeaders(403,-1); return;
                    }
                    if (path.matches("/smoke/[a-z]{1,16}") && method.equals("POST")) {
                        exchange.sendResponseHeaders(204,-1);
                        done.complete(path.substring(7));
                        return;
                    }
                    String action = method + " " + path;
                    var request = switch(action) {
                        case "GET /api/accounts", "GET /api/accounts/recovery/status", "GET /api/accounts/qr-login/status" -> get(exchange.getRequestURI());
                        case "POST /api/accounts/qr-login" -> post(path).contentType("application/json").content(exchange.getRequestBody().readNBytes(512));
                        case "DELETE /api/accounts/qr-login/attempt" -> delete(exchange.getRequestURI());
                        default -> null;
                    };
                    if (request == null) { exchange.sendResponseHeaders(404,-1); return; }
                    request.principal(owner);
                    if (path.startsWith(ROOT)) request.header(HEADER, headers.getFirst(HEADER));
                    var result = http.perform(request).andReturn().getResponse();
                    body = result.getContentAsByteArray();
                    var data = mapper.readTree(body);
                    if (result.getStatus() != 200 || !data.path("success").asBoolean()) throw new IllegalStateException();
                    routes.add(path.equals("/api/accounts") ? "LIST" : path.equals("/api/accounts/recovery/status")
                            ? "RECOVERY" : data.path("data").path("status").asText());
                    type = "application/json";
                }
                response.set("Content-Type", type);
                exchange.sendResponseHeaders(200,body.length);
                exchange.getResponseBody().write(body);
            } catch (Exception unexpected) { done.complete("bridge-error"); }
        });
        var chrome = System.getProperty("sdk.browser.path","/Applications/Google Chrome.app/Contents/MacOS/Google Chrome");
        server.start();
        try {
            var browser = new ProcessBuilder(chrome, "--headless", "--disable-background-networking",
                    "--disable-sync","--no-first-run","--disable-extensions","--disable-component-update",
                    "--no-default-browser-check","--no-proxy-server","--host-resolver-rules=MAP * ~NOTFOUND, EXCLUDE 127.0.0.1",
                    "--user-data-dir=" + temp.resolve("isolated"), origin + "/")
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            try {
                String state = done.get(45,TimeUnit.SECONDS);
                assertEquals("passed",state, "Local manager actions: " + routes);
                assertEquals(List.of("LIST","RECOVERY","WAITING","CANCELLED","WAITING","SCANNED","SUCCESS","LIST","RECOVERY"), routes);
                verify(accounts,times(2)).createQrLoginSession(any());
                verify(accounts,times(2)).forgetQrSession("local-only");
                verify(accounts,times(2)).pollOwnedQrLoginStatus(eq("local-only"),any());
                verify(accounts,never()).pollQrLoginStatus(any());
            } finally {
                browser.destroy();
                if (!browser.waitFor(8,TimeUnit.SECONDS)) browser.destroyForcibly().waitFor(5,TimeUnit.SECONDS);
            }
        } finally { server.stop(0); }
    }
}
