package com.matmuh.matmuhsite.core.security.oauth2;

import com.matmuh.matmuhsite.business.abstracts.RefreshTokenService;
import com.matmuh.matmuhsite.business.abstracts.UserService;
import com.matmuh.matmuhsite.core.dtos.auth.response.AuthLoginResponseDto;
import com.matmuh.matmuhsite.core.exceptions.ResourceNotFoundException;
import com.matmuh.matmuhsite.core.helpers.AuthCookieFactory;
import com.matmuh.matmuhsite.core.security.JwtService;
import com.matmuh.matmuhsite.entities.AuthProvider;
import com.matmuh.matmuhsite.entities.Role;
import com.matmuh.matmuhsite.entities.User;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.web.authentication.SimpleUrlAuthenticationSuccessHandler;
import org.springframework.stereotype.Component;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import com.matmuh.matmuhsite.core.helpers.LogMasks;

@Component
public class OAuth2LoginSuccessHandler extends SimpleUrlAuthenticationSuccessHandler {

    private final JwtService jwtService;
    private final UserService userService;

    private final OAuth2AuthorizedClientService authorizedClientService;

    private final RefreshTokenService refreshTokenService;

    private final AuthCookieFactory cookieFactory;

    @org.springframework.beans.factory.annotation.Value("${app.oauth2.allowed-tenant-id}")
    private String allowedTenantId;

    private final LoginReturnAddress returnAddress;

    private String graphDepartmentUrl = "https://graph.microsoft.com/v1.0/me?$select=department";

    // Graph yanıt vermezse giriş isteği thread'i süresiz tutar; süre aşımı öteki Graph hataları gibi "ulaşılamadı" sayılır.
    private Duration graphTimeout = Duration.ofSeconds(10);

    private Logger logger = LoggerFactory.getLogger(OAuth2LoginSuccessHandler.class);

    public OAuth2LoginSuccessHandler(JwtService jwtService, UserService userService, OAuth2AuthorizedClientService authorizedClientService, RefreshTokenService refreshTokenService,
                                     AuthCookieFactory cookieFactory,
                                     LoginReturnAddress returnAddress) {
        this.jwtService = jwtService;
        this.userService = userService;
        this.authorizedClientService = authorizedClientService;
        this.refreshTokenService = refreshTokenService;
        this.cookieFactory = cookieFactory;
        this.returnAddress = returnAddress;
    }

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response, Authentication authentication) throws IOException, ServletException {

        OAuth2User oAuth2User = (OAuth2User) authentication.getPrincipal();

        String email = oAuth2User.getAttribute("email");
        if (email == null || email.isEmpty()) {
            email = oAuth2User.getAttribute("preferred_username");
        }

        String name = oAuth2User.getAttribute("name");
        String providerId = oAuth2User.getAttribute("oid");
        String tenantId = oAuth2User.getAttribute("tid");



        if (!allowedTenantId.equals(tenantId)) {
            logger.warn("Hatalı organizasyon girişi: tid={}", tenantId);
            redirectWithError(request, response, LoginErrorCodes.TENANT);
            return;
        }
        if (email == null || !email.endsWith("@std.yildiz.edu.tr")) {
            logger.warn("Öğrenci olmayan e-posta ile giriş denemesi: {}", LogMasks.email(email));
            redirectWithError(request, response, LoginErrorCodes.EMAIL);
            return;
        }


        String rawDepartment;
        try {
            rawDepartment = fetchDepartmentFromGraph(authentication);
        } catch (RuntimeException e) {
            logger.warn("Graph API'den bölüm alınamadı: {}", LoginErrorCodes.describe(e));
            redirectWithError(request, response, LoginErrorCodes.ofMicrosoftFailure(e));
            return;
        }
        String department = normalizeDepartment(rawDepartment);

        logger.debug("Raw department from graph: {}, Normalized department: {}", rawDepartment, department);

        if (department == null){
            logger.warn("Yetkisiz bölüm girişi saptandı: {}", rawDepartment);
            redirectWithError(request, response, LoginErrorCodes.DEPARTMENT);
            return;
        }

        AuthLoginResponseDto tokens;
        try {
            User account = findOrCreateAccount(email, name, department, providerId);
            if (!account.isAccountNonLocked()) {
                logger.warn("Engelli kullanıcının Microsoft girişi reddedildi: {}", account.getId());
                redirectWithError(request, response, LoginErrorCodes.BLOCKED);
                return;
            }
            tokens = refreshTokenService.issueTokens(account);
        } catch (RuntimeException e) {
            logger.error("Microsoft girişi hesap adımında düştü: {}", LoginErrorCodes.describe(e));
            redirectWithError(request, response, LoginErrorCodes.FAILED);
            return;
        }

        response.addHeader("Set-Cookie", cookieFactory.access(tokens.getToken(), jwtService.getTokenValiditySeconds()));
        response.addHeader("Set-Cookie", cookieFactory.refresh(tokens.getRefreshToken()));

        String target = returnAddress.resolve(request);
        endSession(request);

        logger.info("Oturum çerezleri set edildi, frontend'e yönlendiriliyor.");
        getRedirectStrategy().sendRedirect(request, response, target);
    }

    private User findOrCreateAccount(String email, String name, String department, String providerId) {
        String firstName = name;
        String lastName = "";

        if (name != null && name.contains(" ")) {
            int lastSpace = name.lastIndexOf(" ");
            firstName = name.substring(0, lastSpace);
            lastName = name.substring(lastSpace + 1);
        }


        try {
            User account = userService.getUserEntityByEmail(email);
            account.setDepartment(department);
            logger.info("Mevcut kullanıcı ile oturum açılıyor: {}", LogMasks.email(email));
            return account;

        } catch (ResourceNotFoundException e) {
            logger.info("Yeni kullanıcı kaydediliyor: {}", LogMasks.email(email));
            User newUser = User.builder()
                    .email(email)
                    .firstName(firstName)
                    .lastName(lastName)
                    .department(department)
                    .authorities(Set.of(Role.ROLE_USER))
                    .provider(AuthProvider.YTU_MAIL)
                    .providerId(providerId)
                    .isEmailVerified(true)
                    .build();

            userService.createUserFromOauth2(newUser);
            return userService.getUserEntityByEmail(email);
        }
    }

    private void endSession(HttpServletRequest request) {
        var session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        SecurityContextHolder.clearContext();
    }

    private void redirectWithError(HttpServletRequest request, HttpServletResponse response, String code)
            throws IOException {
        var target = returnAddress.resolveWithError(request, code);
        endSession(request);
        getRedirectStrategy().sendRedirect(request, response, target);
    }

    private String normalizeDepartment(String rawDepartment){
        if (rawDepartment == null){
            return null;
        }
        String dept = rawDepartment.trim();
        return switch (dept){
            case "Matematik Mühendisliği", "052" -> "Matematik Mühendisliği";
            case "Matematik Mühendisliği (İngilizce)", "058" -> "Matematik Mühendisliği (İngilizce)";
            default -> null;
        };
    }

    private String fetchDepartmentFromGraph(Authentication authentication) {
        OAuth2AuthenticationToken oauthToken = (OAuth2AuthenticationToken) authentication;
        OAuth2AuthorizedClient client = authorizedClientService.loadAuthorizedClient(
                oauthToken.getAuthorizedClientRegistrationId(),
                oauthToken.getName()
        );

        String accessToken = client.getAccessToken().getTokenValue();

        // İstek fabrikası açıkça yazılı: varsayılanı JDK HttpClient, bağlantı ve proxy davranışı farklı.
        Map<?, ?> profile = RestClient.builder()
                .requestFactory(graphRequestFactory())
                .build()
                .get()
                .uri(graphDepartmentUrl)
                .headers(headers -> headers.setBearerAuth(accessToken))
                .accept(MediaType.APPLICATION_JSON)
                .retrieve()
                .body(Map.class);

        if (profile == null) {
            throw new IllegalStateException("Graph returned an empty body");
        }
        logger.debug("Graph API response received");
        return (String) profile.get("department");
    }

    private SimpleClientHttpRequestFactory graphRequestFactory() {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(graphTimeout);
        factory.setReadTimeout(graphTimeout);
        return factory;
    }

}
