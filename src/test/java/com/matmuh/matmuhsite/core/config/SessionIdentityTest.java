package com.matmuh.matmuhsite.core.config;

import com.matmuh.matmuhsite.business.abstracts.ServiceKeyService;
import com.matmuh.matmuhsite.business.abstracts.UserService;
import com.matmuh.matmuhsite.core.dtos.serviceKey.request.CreateServiceKeyRequestDto;
import com.matmuh.matmuhsite.core.security.JwtService;
import com.matmuh.matmuhsite.dataAccess.abstracts.UserDao;
import com.matmuh.matmuhsite.entities.Role;
import com.matmuh.matmuhsite.entities.ServiceKeyCapability;
import com.matmuh.matmuhsite.entities.User;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

// Kimlik oturuma yazılırsa JSESSIONID tek başına yetkilendirir: alınan rol ve iptal edilen servis
// anahtarı oturum düşene kadar çalışmaya devam eder. Oturumu yalnız Microsoft girişi kullanır
// (state, nonce, dönüş adresi). Gerçek sunucu ve gerçek çerezlerle.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "app.oauth2.allowed-tenant-id=school-tenant")
class SessionIdentityTest {

    private static final String CLIENT_ID = "test-client-id";
    private static final RSAKey SIGNING_KEY = signingKey();
    private static final HttpServer IDENTITY_PROVIDER = identityProvider();
    private static volatile String idToken;

    @LocalServerPort
    int port;

    @Autowired
    UserDao userDao;

    @Autowired
    UserService userService;

    @Autowired
    JwtService jwtService;

    @Autowired
    ServiceKeyService serviceKeys;

    @Autowired
    JdbcTemplate jdbc;

    private final HttpClient client = HttpClient.newHttpClient();
    private User editor;

    @DynamicPropertySource
    static void useLocalIdentityProvider(DynamicPropertyRegistry registry) {
        var base = "http://127.0.0.1:" + IDENTITY_PROVIDER.getAddress().getPort();
        registry.add("spring.security.oauth2.client.provider.azure.token-uri", () -> base + "/token");
        registry.add("spring.security.oauth2.client.provider.azure.jwk-set-uri", () -> base + "/keys");
    }

    private static RSAKey signingKey() {
        try {
            return new RSAKeyGenerator(2048).keyID("test").generate();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static HttpServer identityProvider() {
        try {
            var server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            server.createContext("/keys", exchange -> json(exchange, new JWKSet(SIGNING_KEY.toPublicJWK()).toString()));
            server.createContext("/token", exchange -> json(exchange,
                    "{\"access_token\":\"test\",\"token_type\":\"Bearer\",\"expires_in\":3600,\"id_token\":\"" + idToken + "\"}"));
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void json(HttpExchange exchange, String body) throws IOException {
        var bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    @AfterAll
    static void stopIdentityProvider() {
        IDENTITY_PROVIDER.stop(0);
    }

    @BeforeEach
    void createEditor() {
        editor = userDao.save(User.builder()
                .email("session-" + UUID.randomUUID() + "@std.yildiz.edu.tr")
                .firstName("Session")
                .lastName("Editor")
                .authorities(Set.of(Role.ROLE_USER, Role.ROLE_EDITOR))
                .build());
    }

    @AfterEach
    void removeEditor() {
        jdbc.update("DELETE FROM authorities WHERE user_id = ?", editor.getId());
        jdbc.update("DELETE FROM users WHERE id = ?", editor.getId());
    }

    private HttpResponse<String> send(String method, String path, String bearer, String cookie) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .method(method, HttpRequest.BodyPublishers.noBody());
        if (bearer != null) {
            request.header("Authorization", "Bearer " + bearer);
        }
        if (cookie != null) {
            request.header("Cookie", cookie);
        }
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static Optional<String> sessionCookie(HttpResponse<?> response) {
        return response.headers().allValues("Set-Cookie").stream()
                .filter(cookie -> cookie.startsWith("JSESSIONID="))
                .map(cookie -> cookie.split(";", 2)[0])
                .findFirst();
    }

    @Test
    void jwtRequestLeavesNoSessionBehind() throws Exception {
        var token = jwtService.generateToken(editor);

        for (var response : new HttpResponse<?>[]{
                send("GET", "/api/cms/collections/me", token, null),
                send("GET", "/api/cms/collections/me", null, "access_token=" + token)}) {
            assertEquals(200, response.statusCode());
            assertEquals(Optional.empty(), sessionCookie(response));
        }
    }

    @Test
    void demotedEditorIsRefusedOnTheNextRequest() throws Exception {
        var token = jwtService.generateToken(editor);
        var before = send("GET", "/api/cms/collections/me", token, null);
        assertEquals(200, before.statusCode());

        userService.revokeRole(editor.getId(), Role.ROLE_EDITOR);

        var session = sessionCookie(before).orElse(null);
        assertEquals(403, send("GET", "/api/cms/collections/me", token, session).statusCode());
        assertEquals(401, send("GET", "/api/cms/collections/me", null, session).statusCode());
    }

    @Test
    void revokedServiceKeyIsRefusedOnTheNextRequest() throws Exception {
        var key = serviceKeys.create(new CreateServiceKeyRequestDto(
                "test-bot", "session-identity-test", Set.of(ServiceKeyCapability.CONTENT_WRITE), null));
        var path = "/api/lectures/" + UUID.randomUUID();
        var before = send("DELETE", path, key.key(), null);
        assertEquals(404, before.statusCode());

        serviceKeys.revoke(key.id());

        var session = sessionCookie(before);
        assertEquals(401, send("DELETE", path, key.key(), session.orElse(null)).statusCode());
        assertEquals(Optional.empty(), session);
    }

    // Kiracı bilerek yanlış: işleyiciye varmak state, nonce ve token takasının oturumla çalıştığını
    // gösterir; doğru kiracıda işleyici gerçek Microsoft Graph'ı arardı.
    @Test
    void microsoftLoginStillCompletesThroughItsSession() throws Exception {
        var start = send("GET", "/api/oauth2/microsoft/azure", null, null);
        assertEquals(302, start.statusCode());
        var authorization = UriComponentsBuilder.fromUriString(start.headers().firstValue("Location").orElseThrow())
                .build(true).getQueryParams();
        var session = sessionCookie(start).orElseThrow();
        idToken = idToken(authorization.getFirst("nonce"));
        var callback = "/api/login/oauth2/code/azure?code=test&state=" + authorization.getFirst("state");

        var finished = send("GET", callback, null, session);

        assertEquals(302, finished.statusCode());
        assertTrue(finished.headers().firstValue("Location").orElseThrow().endsWith("/auth/callback?error=tenant"),
                finished.headers().firstValue("Location").orElseThrow());
        assertEquals(401, send("GET", "/api/users/me", null, sessionCookie(finished).orElse(session)).statusCode());
        assertFalse(send("GET", callback, null, null).headers().firstValue("Location").orElse("").contains("error=tenant"));
    }

    private static String idToken(String nonce) throws Exception {
        var now = Instant.now();
        var claims = new JWTClaimsSet.Builder()
                .issuer("https://login.example.test/other-tenant")
                .subject("student")
                .audience(CLIENT_ID)
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(600)))
                .claim("nonce", nonce)
                .claim("tid", "other-tenant")
                .claim("preferred_username", "student@std.yildiz.edu.tr")
                .claim("email", "student@std.yildiz.edu.tr")
                .build();
        var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("test").build(), claims);
        jwt.sign(new RSASSASigner(SIGNING_KEY));
        return jwt.serialize();
    }
}
