package com.matmuh.matmuhsite.core.security.oauth2;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

// Başarısız her Microsoft girişi başladığı sayfaya bir kodla döner. Gerçek filtre zinciri ve oturumla,
// Microsoft'un üç ucu (token, anahtar, Graph) yerel bir sunucudan.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "app.oauth2.allowed-tenant-id=school-tenant",
        "app.oauth2.token-timeout=1s",
        "app.frontend.callback-url=https://site.test/auth/callback"})
@ExtendWith(OutputCaptureExtension.class)
class OAuth2LoginFailureTest {

    private static final String START_PAGE = "https://site.test/en/personel?type=idari&auth=callback";
    private static final String DEFAULT_PAGE = "https://site.test/auth/callback";
    private static final String CODE = "secret-authorization-code";
    private static final String ACCESS_TOKEN = "secret-access-token";

    private static final RSAKey SIGNING_KEY = rsaKey();
    private static final RSAKey FOREIGN_KEY = rsaKey();
    private static final ExecutorService THREADS = Executors.newCachedThreadPool();
    private static final HttpServer MICROSOFT = microsoft();

    private static volatile Answer token;
    private static volatile Answer keys;
    private static volatile Answer graph;
    private static volatile CountDownLatch release;

    @LocalServerPort
    int port;

    @Autowired
    OAuth2LoginSuccessHandler successHandler;

    @Autowired
    JdbcTemplate jdbc;

    private final HttpClient client = HttpClient.newHttpClient();
    private final String email = "failure-" + UUID.randomUUID() + "@std.yildiz.edu.tr";

    private interface Answer {
        void to(HttpExchange exchange) throws IOException;
    }

    private record Login(String session, String state, String nonce) {}

    private static RSAKey rsaKey() {
        try {
            return new RSAKeyGenerator(2048).keyID("test").generate();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static HttpServer microsoft() {
        try {
            var server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            server.setExecutor(THREADS);
            server.createContext("/token", exchange -> token.to(exchange));
            server.createContext("/keys", exchange -> keys.to(exchange));
            server.createContext("/me", exchange -> graph.to(exchange));
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String microsoftUrl(String path) {
        return "http://127.0.0.1:" + MICROSOFT.getAddress().getPort() + path;
    }

    @DynamicPropertySource
    static void useLocalMicrosoft(DynamicPropertyRegistry registry) {
        registry.add("spring.security.oauth2.client.provider.azure.token-uri", () -> microsoftUrl("/token"));
        registry.add("spring.security.oauth2.client.provider.azure.jwk-set-uri", () -> microsoftUrl("/keys"));
    }

    private static Answer json(int status, String body) {
        return exchange -> {
            var bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        };
    }

    private static Answer silence(boolean afterHeaders) {
        return exchange -> {
            if (afterHeaders) {
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, 1000);
                exchange.getResponseBody().write('{');
                exchange.getResponseBody().flush();
            }
            try {
                release.await(60, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            exchange.close();
        };
    }

    @BeforeEach
    void everythingAnswers() {
        release = new CountDownLatch(1);
        keys = json(200, new JWKSet(SIGNING_KEY.toPublicJWK()).toString());
        graph = json(200, "{\"department\":\"052\"}");
        ReflectionTestUtils.setField(successHandler, "graphDepartmentUrl", microsoftUrl("/me"));
    }

    @AfterEach
    void removeStudent() {
        release.countDown();
        for (var table : new String[]{"refresh_tokens", "authorities"}) {
            jdbc.update("DELETE FROM " + table + " WHERE user_id IN (SELECT id FROM users WHERE email = ?)", email);
        }
        jdbc.update("DELETE FROM users WHERE email = ?", email);
    }

    @AfterAll
    static void stopMicrosoft() {
        MICROSOFT.stop(0);
        THREADS.shutdownNow();
    }

    @Test
    void acceptedStudentReturnsWithoutAnError() throws Exception {
        var login = start(START_PAGE);
        token = tokens(login, "school-tenant", email, "Test Student", SIGNING_KEY);

        var response = finish(login);

        assertThat(location(response)).isEqualTo(START_PAGE);
        assertThat(response.headers().allValues("Set-Cookie")).anyMatch(cookie -> cookie.startsWith("access_token="));
    }

    @Test
    void accountOfAnotherTenant() throws Exception {
        var login = start(START_PAGE);
        token = tokens(login, "other-tenant", email, "Test Student", SIGNING_KEY);

        assertReturns(finish(login), START_PAGE + "&error=tenant");
    }

    @Test
    void addressThatIsNotAStudents() throws Exception {
        var login = start(START_PAGE);
        token = tokens(login, "school-tenant", "staff@yildiz.edu.tr", "Test Staff", SIGNING_KEY);

        assertReturns(finish(login), START_PAGE + "&error=email");
    }

    @Test
    void blockedStudentGetsNoTokensAndTheAccountStaysAsItWas() throws Exception {
        var first = start(START_PAGE);
        token = tokens(first, "school-tenant", email, "Test Student", SIGNING_KEY);
        assertThat(location(finish(first))).isEqualTo(START_PAGE);
        jdbc.update("UPDATE users SET blocked_at = now() WHERE email = ?", email);
        var before = account();
        graph = json(200, "{\"department\":\"058\"}");

        var second = start(START_PAGE);
        token = tokens(second, "school-tenant", email, "New Name", SIGNING_KEY);
        assertReturns(finish(second), START_PAGE + "&error=blocked");
        assertThat(account()).isEqualTo(before);

        jdbc.update("UPDATE users SET blocked_at = NULL WHERE email = ?", email);
        var third = start(START_PAGE);
        token = tokens(third, "school-tenant", email, "Test Student", SIGNING_KEY);
        assertThat(location(finish(third))).isEqualTo(START_PAGE);
    }

    private List<String> account() {
        return jdbc.queryForList("""
                SELECT to_jsonb(u)::text FROM users u WHERE u.email = ?
                UNION ALL SELECT to_jsonb(t)::text FROM refresh_tokens t JOIN users u ON u.id = t.user_id WHERE u.email = ?
                """, String.class, email, email);
    }

    // Spring Security kimliği, bölüm sorulmadan önce oturuma yazar; o arada oturum kimlik yerine geçmemeli.
    @Test
    void sessionOfALoginStillAskingForTheDepartmentIsNotAnIdentity() throws Exception {
        var asked = new CountDownLatch(1);
        graph = exchange -> {
            asked.countDown();
            silence(false).to(exchange);
        };
        var login = start(START_PAGE);
        token = tokens(login, "school-tenant", email, "Test Student", SIGNING_KEY);
        var pending = THREADS.submit(() -> finish(login));
        assertThat(asked.await(20, TimeUnit.SECONDS)).isTrue();

        assertThat(send("/api/users/me", login.session()).statusCode()).isEqualTo(401);

        release.countDown();
        pending.get(30, TimeUnit.SECONDS);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            200 | {"department":"011"}         | department
            200 | {"department":null}          | department
            200 | {}                           | department
            500 | {"error":{"code":"down"}}    | unavailable
            503 | {}                           | unavailable
            429 | {}                           | unavailable
            403 | {"error":{"code":"denied"}}  | failed
            """)
    void refusedDepartmentIsNotMistakenForAGraphFailure(int status, String body, String code) throws Exception {
        graph = json(status, body);
        var login = start(START_PAGE);
        token = tokens(login, "school-tenant", email, "Test Student", SIGNING_KEY);

        assertReturns(finish(login), START_PAGE + "&error=" + code);
    }

    @ParameterizedTest
    @CsvSource({
            "access_denied, incomplete",
            "consent_required, incomplete",
            "server_error, unavailable",
            "temporarily_unavailable, unavailable",
            "invalid_request, failed",
            "<script>alert(1)</script>, failed"})
    void microsoftSendsTheStudentBackWithAnError(String error, String code) throws Exception {
        var login = start(START_PAGE);

        var response = callback(login.session(), "error=" + encode(error) + "&state=" + login.state());

        assertReturns(response, START_PAGE + "&error=" + code);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            500 | <html>down</html>               | unavailable
            503 | {"error":"server_error"}        | unavailable
            429 | {}                              | unavailable
            400 | {"error":"server_error"}        | unavailable
            400 | {"error":"invalid_grant"}       | incomplete
            401 | {"error":"invalid_client"}      | failed
            200 | {"unexpected":true}             | failed
            """)
    void tokenEndpointThatRefusesOrFails(int status, String body, String code) throws Exception {
        token = json(status, body);

        assertReturns(finish(start(START_PAGE)), START_PAGE + "&error=" + code);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void tokenEndpointThatNeverFinishesDoesNotHoldTheLogin(boolean afterHeaders) throws Exception {
        token = silence(afterHeaders);
        var login = start(START_PAGE);
        var started = System.nanoTime();

        assertReturns(finish(login), START_PAGE + "&error=unavailable");
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(20));
    }

    @Test
    void signingKeysThatCannotBeFetched() throws Exception {
        keys = json(500, "{}");
        var login = start(START_PAGE);
        token = tokens(login, "school-tenant", email, "Test Student", SIGNING_KEY);

        assertReturns(finish(login), START_PAGE + "&error=unavailable");
    }

    @Test
    void idTokenSignedWithAnotherKey() throws Exception {
        var login = start(START_PAGE);
        token = tokens(login, "school-tenant", email, "Test Student", FOREIGN_KEY);

        assertReturns(finish(login), START_PAGE + "&error=failed");
    }

    @Test
    void accountThatCannotBeSaved(CapturedOutput output) throws Exception {
        var login = start(START_PAGE);
        token = tokens(login, "school-tenant", email, "x".repeat(300), SIGNING_KEY);

        assertReturns(finish(login), START_PAGE + "&error=failed");
        assertThat(output).contains("hesap adımında düştü");
    }

    @Test
    void expiredSessionFallsBackToTheDefaultPage() throws Exception {
        var login = start(START_PAGE);

        assertReturns(callback(null, "code=" + CODE + "&state=" + login.state()), DEFAULT_PAGE + "?error=incomplete");
        assertReturns(callback("JSESSIONID=gone", "code=" + CODE + "&state=" + login.state()),
                DEFAULT_PAGE + "?error=incomplete");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://evil.test/steal",
            "https://site.test.evil.test/",
            "https://site.test@evil.test/",
            "//evil.test/",
            "http://site.test/"})
    void foreignReturnAddressIsNeverUsed(String address) throws Exception {
        assertReturns(callback(start(address).session(), "error=access_denied&state=x"),
                DEFAULT_PAGE + "?error=incomplete");
    }

    @ParameterizedTest
    @CsvSource({
            "https://site.test/, https://site.test/?error=incomplete",
            "https://site.test/en/bolum/hakkinda#sss, https://site.test/en/bolum/hakkinda?error=incomplete#sss",
            "https://site.test/bolum?auth=callback#sss, https://site.test/bolum?auth=callback&error=incomplete#sss"})
    void codeIsAParameterWhereverTheLoginStarted(String address, String expected) throws Exception {
        assertReturns(callback(start(address).session(), "error=access_denied&state=x"), expected);
    }

    @Test
    void staleCallbackLeavesTheLoginOfAnotherTabAlone() throws Exception {
        var login = start(START_PAGE);
        token = tokens(login, "school-tenant", email, "Test Student", SIGNING_KEY);

        assertReturns(callback(login.session(), "code=" + CODE + "&state=older-tab"), START_PAGE + "&error=incomplete");

        assertThat(location(finish(login))).isEqualTo(START_PAGE);
    }

    @Test
    void logsSayWhyWithoutSecretsOrAddresses(CapturedOutput output) throws Exception {
        token = json(401, "{\"error\":\"invalid_client\",\"error_description\":\"AADSTS7000222: expired, " + email + "\"}");
        finish(start(START_PAGE));
        var login = start(START_PAGE);
        callback(login.session(), "error=" + encode("x\nFORGED LINE") + "&error_description=" + email
                + "&state=" + login.state());
        graph = json(500, "{\"error\":\"" + email + "\"}");
        login = start(START_PAGE);
        token = tokens(login, "school-tenant", email, "Test Student", SIGNING_KEY);
        finish(login);

        assertThat(output)
                .contains("invalid_token_response AADSTS7000222")
                .contains("Graph API'den bölüm alınamadı: InternalServerError")
                .doesNotContain(CODE, ACCESS_TOKEN, email, "FORGED LINE");
    }

    private Login start(String page) throws Exception {
        var response = send("/api/oauth2/microsoft/azure?redirect=" + encode(page), null);
        var query = UriComponentsBuilder.fromUriString(location(response)).build(true).getQueryParams();
        var session = response.headers().allValues("Set-Cookie").stream()
                .filter(cookie -> cookie.startsWith("JSESSIONID="))
                .map(cookie -> cookie.split(";", 2)[0])
                .findFirst().orElseThrow();
        return new Login(session, query.getFirst("state"), query.getFirst("nonce"));
    }

    private HttpResponse<String> finish(Login login) throws Exception {
        return callback(login.session(), "code=" + CODE + "&state=" + login.state());
    }

    private HttpResponse<String> callback(String session, String query) throws Exception {
        return send("/api/login/oauth2/code/azure?" + query, session);
    }

    private HttpResponse<String> send(String path, String cookie) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).timeout(Duration.ofSeconds(40));
        if (cookie != null) {
            request.header("Cookie", cookie);
        }
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static void assertReturns(HttpResponse<String> response, String expected) {
        assertThat(response.statusCode()).isEqualTo(302);
        assertThat(location(response)).isEqualTo(expected);
        assertThat(response.headers().allValues("Set-Cookie"))
                .noneMatch(cookie -> cookie.startsWith("access_token=") || cookie.startsWith("refresh_token="));
    }

    private static String location(HttpResponse<?> response) {
        return response.headers().firstValue("Location").orElseThrow();
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static Answer tokens(Login login, String tenant, String email, String name, RSAKey key) throws Exception {
        var now = Instant.now();
        var claims = new JWTClaimsSet.Builder()
                .issuer("https://login.example.test/" + tenant)
                .subject("student")
                .audience("test-client-id")
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(600)))
                .claim("nonce", login.nonce())
                .claim("tid", tenant)
                .claim("name", name)
                .claim("preferred_username", email)
                .claim("email", email)
                .build();
        var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("test").build(), claims);
        jwt.sign(new RSASSASigner(key));
        return json(200, "{\"access_token\":\"" + ACCESS_TOKEN + "\",\"token_type\":\"Bearer\",\"expires_in\":3600,"
                + "\"id_token\":\"" + jwt.serialize() + "\"}");
    }
}
