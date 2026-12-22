package com.matmuh.matmuhsite.core.security.oauth2;

import com.matmuh.matmuhsite.business.abstracts.RefreshTokenService;
import com.matmuh.matmuhsite.business.abstracts.UserService;
import com.matmuh.matmuhsite.core.dtos.auth.response.AuthLoginResponseDto;
import com.matmuh.matmuhsite.core.helpers.AuthCookieFactory;
import com.matmuh.matmuhsite.core.properties.CookieProperties;
import com.matmuh.matmuhsite.core.properties.FrontendProperties;
import com.matmuh.matmuhsite.core.security.JwtService;
import com.matmuh.matmuhsite.entities.User;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.test.util.ReflectionTestUtils;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

// Graph susarsa giriş isteği asılı kalmamalı; süre aşımı bölüm reddi değil, "ulaşılamadı" sayılır.
class OAuth2LoginGraphTimeoutTest {

    private static final String CALLBACK = "https://site.test/auth/callback";
    private static final Duration SHORT = Duration.ofMillis(300);
    private static final Duration PATIENT = Duration.ofSeconds(20);

    private final UserService userService = mock(UserService.class);
    private final RefreshTokenService refreshTokenService = mock(RefreshTokenService.class);
    private final CountDownLatch release = new CountDownLatch(1);
    private final ExecutorService stubThreads = Executors.newCachedThreadPool();

    private OAuth2LoginSuccessHandler handler;

    @BeforeEach
    void setUp() {
        var accessToken = mock(OAuth2AccessToken.class);
        when(accessToken.getTokenValue()).thenReturn("graph-token");
        var client = mock(OAuth2AuthorizedClient.class);
        when(client.getAccessToken()).thenReturn(accessToken);
        var clients = mock(OAuth2AuthorizedClientService.class);
        when(clients.loadAuthorizedClient(anyString(), anyString())).thenReturn(client);

        var frontend = new FrontendProperties();
        frontend.setCallbackUrl(CALLBACK);

        handler = new OAuth2LoginSuccessHandler(mock(JwtService.class), userService, clients, refreshTokenService,
                new AuthCookieFactory(new CookieProperties()), new LoginReturnAddress(frontend));
        ReflectionTestUtils.setField(handler, "allowedTenantId", "school");
    }

    @AfterEach
    void tearDown() {
        release.countDown();
        stubThreads.shutdownNow();
    }

    // https'te askıda kalan adım TLS el sıkışması, http'de yanıtın kendisi.
    @ParameterizedTest
    @ValueSource(strings = {"http", "https"})
    void graphThatNeverAnswersEndsTheLoginLikeAnyOtherGraphFailure(String scheme) throws Exception {
        try (var silent = new ServerSocket(0, 5, InetAddress.getLoopbackAddress())) {
            var response = login(scheme + "://127.0.0.1:" + silent.getLocalPort() + "/me", SHORT);

            assertRejected(response);
        }
    }

    @Test
    void graphSlowerThanTheLimitEndsTheLoginLikeAnyOtherGraphFailure() throws Exception {
        var response = loginAgainstSlowGraph(60_000, SHORT);

        assertRejected(response);
    }

    @Test
    void slowGraphWithinTheLimitStillSignsTheStudentIn() throws Exception {
        when(userService.getUserEntityByEmail(anyString())).thenReturn(new User());
        when(refreshTokenService.issueTokens(any())).thenReturn(new AuthLoginResponseDto("a", "r", 3600));

        var response = loginAgainstSlowGraph(200, PATIENT);

        assertEquals(CALLBACK, response.getRedirectedUrl());
        assertEquals(2, response.getHeaders("Set-Cookie").size());
    }

    private void assertRejected(MockHttpServletResponse response) {
        assertEquals(CALLBACK + "?error=unavailable", response.getRedirectedUrl());
        assertEquals(0, response.getHeaders("Set-Cookie").size());
        verifyNoInteractions(userService, refreshTokenService);
    }

    private MockHttpServletResponse loginAgainstSlowGraph(long delayMillis, Duration timeout) throws Exception {
        var server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 5);
        server.setExecutor(stubThreads);
        server.createContext("/me", exchange -> {
            try {
                release.await(delayMillis, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            var body = "{\"department\":\"052\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            return login("http://127.0.0.1:" + server.getAddress().getPort() + "/me", timeout);
        } finally {
            release.countDown();
            server.stop(0);
        }
    }

    private MockHttpServletResponse login(String graphUrl, Duration timeout) {
        ReflectionTestUtils.setField(handler, "graphDepartmentUrl", graphUrl);
        ReflectionTestUtils.setField(handler, "graphTimeout", timeout);

        var principal = new DefaultOAuth2User(AuthorityUtils.createAuthorityList("OIDC_USER"),
                Map.of("sub", "s", "tid", "school", "email", "x@std.yildiz.edu.tr", "name", "Test Student"), "sub");
        var authentication = new OAuth2AuthenticationToken(principal, principal.getAuthorities(), "azure");
        var response = new MockHttpServletResponse();

        assertTimeoutPreemptively(PATIENT,
                () -> handler.onAuthenticationSuccess(new MockHttpServletRequest(), response, authentication),
                "login is still waiting for Graph");
        return response;
    }
}
